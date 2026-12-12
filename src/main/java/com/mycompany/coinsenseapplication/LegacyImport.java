package com.mycompany.coinsenseapplication;

import java.io.*;
import java.math.*;
import java.nio.file.*;
import java.sql.*;
import java.time.*;
import java.util.*;

final class LegacyImport {
    private LegacyImport() {}

    static void load(Ledger db, Path input, YearMonth month) throws IOException, ClassNotFoundException {
        if (Files.size(input) > 8_000_000) throw new IOException("Legacy file exceeds the import size limit.");
        State state;
        try (var stream = new ObjectInputStream(Files.newInputStream(input))) {
            stream.setObjectInputFilter(info -> {
                if (info.depth() > 20 || info.references() > 100_000 || info.arrayLength() > 25_000
                        || info.streamBytes() > 8_000_000) return ObjectInputFilter.Status.REJECTED;
                Class<?> type = info.serialClass();
                if (type == null) return ObjectInputFilter.Status.UNDECIDED;
                return type == State.class || type == SpendingItem.class || type == MonthlyRecord.class
                        || type == ArrayList.class || type == String.class || type == Object[].class
                        ? ObjectInputFilter.Status.ALLOWED : ObjectInputFilter.Status.REJECTED;
            });
            if (!(stream.readObject() instanceof State read)) throw new IOException("Unknown legacy format.");
            state = read;
        }
        String day = month.atDay(1).toString();
        db.run(c -> {
            if (!Ledger.query(c, "SELECT 1 FROM setting WHERE key='legacyImported' UNION SELECT 1 FROM entry UNION SELECT 1 FROM goal").isEmpty()) {
                throw new IllegalArgumentException("Import requires an empty ledger and can run once.");
            }
            series(c, day, "Salary", "Income", "Salary", state.monthlyTaxableIncome);
            series(c, day, "Allowance", "Income", "Allowance", state.monthlyAllowance);
            series(c, day, "Car loan", "Commitment", "Transport", state.fixedCar);
            series(c, day, "Housing loan", "Commitment", "Housing", state.fixedHouse);
            series(c, day, "Other fixed", "Commitment", "Other needs", state.fixedOther);
            for (SpendingItem item : state.nonFixed) {
                if (item.resetMonthly) entry(c, day, item.name, "Commitment", "Other needs", item.amount);
                else series(c, day, item.name, "Commitment", "Other needs", item.amount);
            }
            for (SpendingItem item : state.needs) entry(c, day, item.name, "Expense", "Other needs", item.amount);
            for (SpendingItem item : state.wants) entry(c, day, item.name, "Expense", "Other wants", item.amount);
            long balance = cents(state.savingsBalance);
            if (balance > 0) {
                Ledger.update(c, "INSERT INTO goal(name,target,deadline) VALUES (?,?,?)",
                        "Imported savings", balance, month.plusYears(1).atEndOfMonth().toString());
                long id = Ledger.query(c, "SELECT last_insert_rowid()").getFirst().number(0);
                Ledger.update(c, "INSERT INTO contribution(goal,day,cents,opening) VALUES (?,?,?,1)", id, day, balance);
            }
            for (MonthlyRecord r : state.history) Ledger.update(c,
                    "INSERT INTO legacy_history(label,income,allowance,tax,commitments,savings,needs,wants) VALUES (?,?,?,?,?,?,?,?)",
                    r.label, cents(r.income), cents(r.allowance), cents(r.tax), cents(r.commitments), cents(r.savingsEnd),
                    cents(r.needsSpent), cents(r.wantsSpent));
            Ledger.update(c, "INSERT INTO setting VALUES ('legacyImported','true')");
            Ledger.update(c, "INSERT INTO setting VALUES ('theme',?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                    state.darkMode ? "Dark" : "Light");
            Ledger.update(c, "INSERT INTO setting VALUES ('welcome','seen') ON CONFLICT(key) DO UPDATE SET value=excluded.value");
            db.generate(c, month);
            return null;
        });
    }

    private static void series(Connection c, String day, String name, String type, String category, double amount)
            throws SQLException {
        long value = cents(amount);
        if (value > 0) Ledger.update(c, "INSERT INTO series(day,name,type,category,cents,notes) VALUES (?,?,?,?,?,'Legacy import')",
                day, name, type, category, value);
    }

    private static void entry(Connection c, String day, String name, String type, String category, double amount)
            throws SQLException {
        long value = cents(amount);
        if (value > 0) Ledger.update(c, "INSERT INTO entry(day,name,type,category,cents,notes) VALUES (?,?,?,?,?,'Legacy import')",
                day, Workspace.required(name), type, category, value);
    }

    private static long cents(double original) {
        if (!Double.isFinite(original) || original < 0) throw new IllegalArgumentException("The legacy file contains invalid amounts.");
        return Finance.cents(BigDecimal.valueOf(original).setScale(2, RoundingMode.HALF_UP).toPlainString());
    }
}
