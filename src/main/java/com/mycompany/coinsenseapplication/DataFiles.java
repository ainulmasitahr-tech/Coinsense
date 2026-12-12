package com.mycompany.coinsenseapplication;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.*;
import org.dhatim.fastexcel.Workbook;

final class DataFiles {
    private DataFiles() {}

    static void backup(Ledger db, Path destination) throws IOException, SQLException {
        Path target = destination.toAbsolutePath();
        if (Files.exists(target)) throw new IOException("Choose a new path for the backup.");
        Path staged = Files.createTempFile(target.getParent(), "guardian-backup-", ".sqlite");
        try {
            db.vacuum(staged);
            validate(staged);
            Files.move(staged, target);
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    static void validate(Path source) throws IOException, SQLException {
        if (!Files.isRegularFile(source) || Files.size(source) == 0) throw new IOException("Choose a valid CoinSense backup.");
        try (var connection = DriverManager.getConnection("jdbc:sqlite:" + source.toUri() + "?mode=ro")) {
            long version = Ledger.query(connection, "PRAGMA user_version").getFirst().number(0);
            if (version < 1 || version > Ledger.SCHEMA_VERSION
                    || !Ledger.query(connection, "PRAGMA integrity_check").getFirst().text(0).equals("ok")
                    || !Ledger.query(connection, "PRAGMA foreign_key_check").isEmpty()) {
                throw new IOException("Invalid CoinSense backup.");
            }
            for (String table : List.of("setting", "category", "series", "entry", "skipped", "goal",
                    "contribution", "budget", "month_close", "legacy_history")) {
                Ledger.query(connection, "SELECT * FROM " + table + " LIMIT 0");
            }
        }
    }

    static void restore(Ledger db, Path live, Path source) throws IOException, SQLException {
        if (Files.exists(live) && Files.isSameFile(source, live)) throw new IOException("Select a separate backup file.");
        Path staged = Files.createTempFile(live.getParent(), "guardian-restore-", ".sqlite");
        try {
            Files.copy(source, staged, StandardCopyOption.REPLACE_EXISTING);
            validate(staged);
            new Ledger(staged, false);
            if (db == null) {
                if (Files.exists(live.resolveSibling(live.getFileName() + "-wal"))
                        || Files.exists(live.resolveSibling(live.getFileName() + "-journal"))) {
                    throw new IOException("Close any database tools before attempting recovery.");
                }
                if (Files.exists(live)) Files.copy(live, live.resolveSibling("unreadable-" + UUID.randomUUID() + ".sqlite"));
                Files.move(staged, live, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } else {
                synchronized (db) {
                    backup(db, live.resolveSibling("before-restore-" + UUID.randomUUID() + ".sqlite"));
                    Files.move(staged, live, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
                }
            }
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    static void automaticBackup(Ledger db, Path dataDirectory) throws IOException, SQLException {
        if (!Boolean.parseBoolean(db.setting("autoBackup", "true"))) return;
        Path directory = dataDirectory.resolve("backups");
        Files.createDirectories(directory);
        String date = java.time.LocalDate.now().toString();
        Path destination = directory.resolve("daily-" + date + ".sqlite");
        if (Files.notExists(destination)) {
            backup(db, destination);
            db.setSetting("lastBackup", java.time.Instant.now().toString());
        }
        int retention;
        try { retention = Validation.integer(db.setting("backupRetention", "14"), "Backup retention", 1, 90); }
        catch (IllegalArgumentException invalid) { retention = 14; }
        try (var files = Files.list(directory)) {
            var backups = files.filter(p -> p.getFileName().toString().matches("daily-\\d{4}-\\d{2}-\\d{2}\\.sqlite"))
                    .sorted(Comparator.reverseOrder()).toList();
            for (int i = retention; i < backups.size(); i++) Files.deleteIfExists(backups.get(i));
        }
    }

    static void export(Path path, String format, List<List<Object>> rows) throws IOException {
        Path target = path.toAbsolutePath();
        String extension = switch (format) {
            case "CSV" -> ".csv";
            case "Excel" -> ".xlsx";
            case "PDF" -> ".pdf";
            default -> throw new IOException("Unknown export format.");
        };
        if (!target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension)) {
            throw new IOException("Choose a report filename ending in " + extension);
        }
        Path temporary = Files.createTempFile(target.getParent(), "coinsense-report-", ".tmp");
        try {
            switch (format) {
                case "CSV" -> csv(temporary, rows);
                case "Excel" -> excel(temporary, rows);
                case "PDF" -> pdf(temporary, rows);
                default -> throw new IOException("Unknown export format.");
            }
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static void csv(Path file, List<List<Object>> rows) throws IOException {
        try (var writer = Files.newBufferedWriter(file, StandardCharsets.UTF_8)) {
            for (var row : rows) {
                var columns = new StringJoiner(",");
                for (Object value : row) {
                    String cell = value.toString();
                    if (!(value instanceof Number) && cell.stripLeading().matches("(?s)^[=+@-].*")) cell = "'" + cell;
                    columns.add("\"" + cell.replace("\"", "\"\"") + "\"");
                }
                writer.write(columns.toString());
                writer.newLine();
            }
        }
    }

    private static void excel(Path file, List<List<Object>> rows) throws IOException {
        try (var stream = Files.newOutputStream(file); var workbook = new Workbook(stream, "CoinSense Guardian", "2.0")) {
            var sheet = workbook.newWorksheet("Financial report");
            for (int y = 0; y < rows.size(); y++) {
                var row = rows.get(y);
                for (int x = 0; x < row.size(); x++) {
                    Object value = row.get(x);
                    if (value instanceof Number n) sheet.value(y, x, n);
                    else sheet.value(y, x, value.toString());
                }
            }
        }
    }

    private static void pdf(Path file, List<List<Object>> rows) throws IOException {
        try (var doc = new PDDocument()) {
            String windows = System.getenv("WINDIR");
            Path fontPath = windows == null ? null : Path.of(windows, "Fonts", "segoeui.ttf");
            PDFont font = fontPath != null && Files.isRegularFile(fontPath) ? PDType0Font.load(doc, fontPath.toFile())
                    : new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int offset = 0; offset < rows.size(); offset += 40) {
                var page = new PDPage(new PDRectangle(960, 630));
                doc.addPage(page);
                try (var stream = new PDPageContentStream(doc, page)) {
                    for (int i = offset; i < Math.min(rows.size(), offset + 40); i++) {
                        var parts = new StringJoiner("   |   ");
                        for (Object value : rows.get(i)) parts.add(value.toString());
                        String text = printable(font, parts.toString());
                        while (font.getStringWidth(text) * .009f > 880 && !text.isEmpty()) {
                            text = text.substring(0, text.offsetByCodePoints(text.length(), -1));
                        }
                        stream.beginText();
                        stream.setFont(font, 9);
                        stream.newLineAtOffset(35, 592 - (i - offset) * 14);
                        stream.showText(text);
                        stream.endText();
                    }
                }
            }
            doc.save(file.toFile());
        }
    }

    private static String printable(PDFont font, String value) throws IOException {
        StringBuilder text = new StringBuilder();
        for (int character : value.codePoints().toArray()) {
            String glyph = Character.isISOControl(character) ? " " : Character.toString(character);
            try {
                font.encode(glyph);
                text.append(glyph);
            } catch (IllegalArgumentException e) { text.append('?'); }
        }
        return text.toString();
    }
}
