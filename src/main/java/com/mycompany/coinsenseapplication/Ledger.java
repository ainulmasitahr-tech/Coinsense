package com.mycompany.coinsenseapplication;

import java.nio.file.Path;
import java.sql.*;
import java.time.*;
import java.util.*;

final class Ledger {
    static final int SCHEMA_VERSION = 2;
    record Entry(long id, String name, String type, String category, long cents,
                 LocalDate date, String notes, boolean paid, long series) {}
    record Month(long income, long taxable, long expenses, long commitments, long savings,
                 long netTransfers, long available) {}

    private final String url;

    Ledger(Path path) { this(path, true); }

    Ledger(Path path, boolean preserveBeforeMigration) {
        url = "jdbc:sqlite:" + path.toAbsolutePath();
        if (java.nio.file.Files.exists(path)) {
            try (var input = java.nio.file.Files.newInputStream(path)) {
                var signature = "SQLite format 3\0".getBytes(java.nio.charset.StandardCharsets.US_ASCII);
                if (!Arrays.equals(signature, input.readNBytes(signature.length))) {
                    throw new Failure("The database header is unreadable. Your database file has been preserved.", null);
                }
            } catch (java.io.IOException e) {
                throw new Failure("CoinSense could not read its existing database file.", e);
            }
        }
        if (preserveBeforeMigration && java.nio.file.Files.isRegularFile(path)
                && rows("PRAGMA user_version").getFirst().number(0) == 1) {
            try {
                var folder = path.toAbsolutePath().getParent().resolve("backups");
                java.nio.file.Files.createDirectories(folder);
                DataFiles.backup(this, folder.resolve("before-migration-" + UUID.randomUUID() + ".sqlite"));
            } catch (java.io.IOException | SQLException e) {
                throw new Failure("A safety backup could not be created. The database upgrade was stopped.", e);
            }
        }
        run(c -> {
            int version;
            try (var s = c.createStatement(); var r = s.executeQuery("PRAGMA user_version")) {
                version = r.next() ? r.getInt(1) : 0;
            }
            if (version > SCHEMA_VERSION) throw new Failure("This database requires a newer version of CoinSense.", null);
            if (version == 0) {
                if (!query(c, "SELECT 1 FROM sqlite_master WHERE name NOT LIKE 'sqlite_%' LIMIT 1").isEmpty()) {
                    throw new Failure("This file is not an empty or recognised CoinSense database.", null);
                }
                try (var input = Ledger.class.getResourceAsStream("/schema.sql")) {
                    String schema = new String(Objects.requireNonNull(input).readAllBytes(),
                            java.nio.charset.StandardCharsets.UTF_8);
                    for (String sql : schema.split(";")) if (!sql.isBlank()) update(c, sql);
                } catch (java.io.IOException e) {
                    throw new SQLException(e);
                }
            }
            if (version == 1) {
                boolean archived = query(c, "PRAGMA table_info(goal)").stream().anyMatch(r -> r.text(1).equals("archived"));
                try (var statement = c.createStatement()) {
                    if (!archived) statement.execute("ALTER TABLE goal ADD COLUMN archived INTEGER NOT NULL DEFAULT 0 CHECK(archived IN (0,1))");
                    statement.execute("PRAGMA user_version=2");
                }
            }
            if (!query(c, "PRAGMA quick_check(1)").getFirst().text(0).equals("ok")) {
                throw new Failure("Database integrity verification failed. Your database file has been preserved.", null);
            }
            return null;
        });
    }

    static final class Failure extends IllegalStateException {
        Failure(String message, Throwable cause) { super(message, cause); }
    }

    interface Work<T> { T run(Connection c) throws SQLException; }

    synchronized <T> T run(Work<T> work) {
        try (var c = DriverManager.getConnection(url)) {
            try (var s = c.createStatement()) {
                s.execute("PRAGMA foreign_keys=ON");
                s.execute("PRAGMA busy_timeout=5000");
            }
            c.setAutoCommit(false);
            try {
                T result = work.run(c);
                c.commit();
                return result;
            } catch (SQLException | RuntimeException e) {
                try { c.rollback(); }
                catch (SQLException rollback) { e.addSuppressed(rollback); }
                throw e;
            }
        } catch (SQLException e) {
            int code = e.getErrorCode() & 255;
            String message = switch (code) {
                case 5, 6 -> "The database is busy. Close other tools using it and try again.";
                case 11, 26 -> "The database is unreadable or damaged. Your database file has been preserved.";
                case 8, 10, 13, 14 -> "CoinSense could not access its database. Check permissions and available disk space.";
                case 19 -> "This change conflicts with an existing record or an account rule.";
                default -> "The database operation could not be completed.";
            };
            throw new Failure(message, e);
        }
    }

    record Row(List<Object> values) {
        String text(int i) { return Objects.toString(values.get(i), ""); }
        long number(int i) { return ((Number) values.get(i)).longValue(); }
    }

    static List<Row> query(Connection c, String sql, Object... args) throws SQLException {
        try (var s = prepare(c, sql, args); var r = s.executeQuery()) {
            List<Row> rows = new ArrayList<>();
            int count = r.getMetaData().getColumnCount();
            while (r.next()) {
                List<Object> values = new ArrayList<>();
                for (int i = 1; i <= count; i++) values.add(r.getObject(i));
                rows.add(new Row(values));
            }
            return rows;
        }
    }

    static int update(Connection c, String sql, Object... args) throws SQLException {
        try (var s = prepare(c, sql, args)) { return s.executeUpdate(); }
    }

    private static PreparedStatement prepare(Connection c, String sql, Object... args) throws SQLException {
        var s = c.prepareStatement(sql);
        try {
            for (int i = 0; i < args.length; i++) s.setObject(i + 1, args[i]);
            return s;
        } catch (SQLException e) {
            try { s.close(); }
            catch (SQLException close) { e.addSuppressed(close); }
            throw e;
        }
    }

    List<Row> rows(String sql, Object... args) { return run(c -> query(c, sql, args)); }
    void write(String sql, Object... args) { run(c -> update(c, sql, args)); }

    String setting(String key, String fallback) {
        return rows("SELECT value FROM setting WHERE key=?", key).stream().findFirst()
                .map(r -> r.text(0)).orElse(fallback);
    }

    void setSetting(String key, String value) {
        write("INSERT INTO setting VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", key, value);
    }

    void setSettings(Map<String, String> settings) {
        run(c -> {
            for (var item : settings.entrySet()) update(c,
                    "INSERT INTO setting VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", item.getKey(), item.getValue());
            return null;
        });
    }

    void generate(YearMonth through) { run(c -> { generate(c, through); return null; }); }

    void generate(Connection c, YearMonth through) throws SQLException {
        var schedules = query(c, """
            SELECT s.id,s.day,s.name,s.type,s.category,s.cents,s.notes,COALESCE(s.stop,''),
                   MAX(COALESCE((SELECT MAX(day) FROM entry WHERE series=s.id),''),
                       COALESCE((SELECT MAX(day) FROM skipped WHERE series=s.id),''))
            FROM series s WHERE s.day<=?
            """, through.atEndOfMonth().toString());
        for (Row r : schedules) {
            LocalDate first = LocalDate.parse(r.text(1));
            LocalDate stop = r.text(7).isBlank() ? through.atEndOfMonth() : LocalDate.parse(r.text(7));
            YearMonth next = r.text(8).isEmpty() ? YearMonth.from(first)
                    : YearMonth.from(LocalDate.parse(r.text(8))).plusMonths(1);
            for (YearMonth m = next; !m.isAfter(through); m = m.plusMonths(1)) {
                LocalDate due = m.atDay(Math.min(first.getDayOfMonth(), m.lengthOfMonth()));
                if (due.isAfter(stop)) break;
                update(c, """
                    INSERT INTO entry(name,type,category,cents,day,notes,paid,series)
                    SELECT ?,?,?,?,?,?,0,? WHERE NOT EXISTS
                    (SELECT 1 FROM skipped WHERE series=? AND day=?)
                    ON CONFLICT(series,day) DO NOTHING
                    """, r.text(2), r.text(3), r.text(4), r.number(5), due.toString(),
                    r.text(6), r.number(0), r.number(0), due.toString());
            }
        }
    }

    synchronized void vacuum(Path destination) throws SQLException {
        try (var c = DriverManager.getConnection(url);
             var statement = prepare(c, "VACUUM INTO ?", destination.toAbsolutePath().toString())) {
            statement.execute();
        }
    }

    List<Entry> entries(LocalDate start, LocalDate end) {
        return rows("SELECT id,name,type,category,cents,day,notes,paid,COALESCE(series,0) FROM entry WHERE day BETWEEN ? AND ? ORDER BY day DESC,id DESC",
                start.toString(), end.toString()).stream()
                .map(r -> new Entry(r.number(0), r.text(1), r.text(2), r.text(3), r.number(4),
                        LocalDate.parse(r.text(5)), r.text(6), r.number(7) == 1, r.number(8))).toList();
    }

    void add(Entry e, boolean repeat) { add(e, repeat, null); }

    void add(Entry e, boolean repeat, LocalDate stop) {
        run(c -> { add(c, e, repeat, stop); return null; });
    }

    void add(Connection c, Entry e, boolean repeat, LocalDate stop) throws SQLException {
        validateCategory(c, e);
        if (stop != null) Validation.date(stop);
        if (repeat) {
            if (stop != null && stop.isBefore(e.date)) throw new IllegalArgumentException("Invalid recurrence end date.");
            update(c, "INSERT INTO series(day,name,type,category,cents,notes,stop) VALUES (?,?,?,?,?,?,?)",
                    e.date.toString(), e.name, e.type, e.category, e.cents, e.notes, stop == null ? null : stop.toString());
            long seriesId = query(c, "SELECT last_insert_rowid()").getFirst().number(0);
            generate(c, YearMonth.from(e.date));
            if (e.paid) update(c, "UPDATE entry SET paid=1 WHERE series=? AND day=?", seriesId, e.date.toString());
        } else {
            update(c, "INSERT INTO entry(name,type,category,cents,day,notes,paid) VALUES (?,?,?,?,?,?,?)",
                    e.name, e.type, e.category, e.cents, e.date.toString(), e.notes, e.paid ? 1 : 0);
        }
    }

    private void validateCategory(Connection c, Entry entry) throws SQLException {
        Validation.entry(entry);
        var category = query(c, "SELECT bucket FROM category WHERE name=?", entry.category);
        if (category.isEmpty()) throw new IllegalArgumentException("Choose an existing category.");
        if (category.getFirst().text(0).equals("Income") != entry.type.equals("Income")) {
            throw new IllegalArgumentException("The selected category does not match the transaction type.");
        }
    }

    void edit(Entry e) {
        run(c -> {
            validateCategory(c, e);
            int changed = update(c, "UPDATE entry SET name=?,category=?,cents=?,day=?,notes=?,paid=? WHERE id=? AND type=? AND (series IS NULL OR day=?)",
                    e.name, e.category, e.cents, e.date.toString(), e.notes, e.paid ? 1 : 0, e.id, e.type, e.date.toString());
            if (changed != 1) throw new IllegalArgumentException("This occurrence is no longer editable.");
            return null;
        });
    }

    void delete(Entry e, boolean stopSeries) {
        run(c -> {
            if (e.series != 0) {
                update(c, "INSERT OR IGNORE INTO skipped VALUES (?,?)", e.series, e.date.toString());
                if (stopSeries) {
                    update(c, "UPDATE series SET stop=? WHERE id=?", e.date.minusDays(1).toString(), e.series);
                    update(c, "DELETE FROM entry WHERE series=? AND day>? AND paid=0", e.series, e.date.toString());
                }
            }
            update(c, "DELETE FROM entry WHERE id=?", e.id);
            return null;
        });
    }

    Month month(YearMonth month) {
        return run(c -> {
            var r = query(c, """
            SELECT COALESCE(SUM(CASE WHEN type='Income' THEN cents ELSE 0 END),0),
                   COALESCE(SUM(CASE WHEN type='Income' AND category<>'Allowance' THEN cents ELSE 0 END),0),
                   COALESCE(SUM(CASE WHEN type='Expense' OR (type='Commitment' AND paid=1) THEN cents ELSE 0 END),0),
                   COALESCE(SUM(CASE WHEN type='Commitment' THEN cents ELSE 0 END),0)
            FROM entry WHERE day BETWEEN ? AND ?
            """, month.atDay(1).toString(), month.atEndOfMonth().toString()).getFirst();
        long savings = query(c, "SELECT COALESCE(SUM(cents),0) FROM contribution WHERE day<=?",
                month.atEndOfMonth().toString()).getFirst().number(0);
        long transfers = query(c, "SELECT COALESCE(SUM(cents),0) FROM contribution WHERE opening=0 AND day BETWEEN ? AND ?",
                month.atDay(1).toString(), month.atEndOfMonth().toString()).getFirst().number(0);
        long cash = query(c, """
            SELECT COALESCE(SUM(CASE WHEN type='Income' THEN cents
                   WHEN type='Expense' OR (type='Commitment' AND paid=1) THEN -cents ELSE 0 END),0)
            FROM entry WHERE day<=?
            """, month.atEndOfMonth().toString()).getFirst().number(0)
            - query(c, "SELECT COALESCE(SUM(cents),0) FROM contribution WHERE opening=0 AND day<=?",
                    month.atEndOfMonth().toString()).getFirst().number(0);
            return new Month(r.number(0), r.number(1), r.number(2), r.number(3), savings, transfers, cash);
        });
    }

    void transfer(long goal, LocalDate day, long cents) {
        Validation.date(day);
        if (day.isAfter(LocalDate.now())) throw new IllegalArgumentException("Transfers cannot be dated in the future.");
        if (cents == 0 || cents < -Finance.MAX || cents > Finance.MAX) throw new IllegalArgumentException("Enter a nonzero transfer within the supported limit.");
        run(c -> {
            if (query(c, "SELECT 1 FROM goal WHERE id=? AND archived=0", goal).isEmpty()) {
                throw new IllegalArgumentException("Choose an active savings goal.");
            }
            long balance = query(c, "SELECT COALESCE(SUM(cents),0) FROM contribution WHERE goal=?",
                    goal).getFirst().number(0);
            if (balance + cents < 0) throw new IllegalArgumentException("This goal has insufficient savings.");
            long cash = query(c, """
                SELECT COALESCE(SUM(CASE WHEN type='Income' THEN cents
                       WHEN type='Expense' OR (type='Commitment' AND paid=1) THEN -cents ELSE 0 END),0)
                FROM entry WHERE day<=?
                """, day.toString()).getFirst().number(0)
                - query(c, "SELECT COALESCE(SUM(cents),0) FROM contribution WHERE opening=0 AND day<=?",
                        day.toString()).getFirst().number(0);
            if (cents < 0) {
                long atDate = query(c, "SELECT COALESCE(SUM(cents),0) FROM contribution WHERE goal=? AND day<=?",
                        goal, day.toString()).getFirst().number(0);
                long lowPoint = query(c, """
                    SELECT MIN(0, COALESCE(MIN(running),0)) FROM (
                        SELECT SUM(SUM(cents)) OVER (ORDER BY day) AS running
                        FROM contribution WHERE goal=? AND day>? GROUP BY day)
                    """, goal, day.toString()).getFirst().number(0);
                if (atDate + lowPoint + cents < 0) {
                    throw new IllegalArgumentException("This withdrawal would leave the goal underfunded on or after that date.");
                }
            }
            if (cents > 0 && cash < cents) {
                throw new IllegalArgumentException("Available funds are insufficient.");
            }
            update(c, "INSERT INTO contribution(goal,day,cents) VALUES (?,?,?)", goal, day.toString(), cents);
            return null;
        });
    }
}
