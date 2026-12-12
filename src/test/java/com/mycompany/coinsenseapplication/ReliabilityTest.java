package com.mycompany.coinsenseapplication;

import static org.junit.jupiter.api.Assertions.*;
import java.io.IOException;
import java.nio.file.*;
import java.sql.SQLException;
import java.time.*;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReliabilityTest {
    @TempDir Path directory;

    @Test void rejectsInvalidEntriesAndRollsBackRelatedWrites() {
        var db = new Ledger(directory.resolve("guardian.sqlite"));
        var date = LocalDate.of(2024, 1, 31);
        assertThrows(IllegalArgumentException.class, () -> db.add(new Ledger.Entry(0, "  ", "Expense", "Food", 100,
                date, "", false, 0), false));
        assertThrows(IllegalArgumentException.class, () -> db.add(new Ledger.Entry(0, "Example", "Expense", "Missing", 100,
                date, "", false, 0), false));
        assertThrows(IllegalArgumentException.class, () -> db.add(new Ledger.Entry(0, "Example", "Income", "Food", 100,
                date, "", false, 0), false));
        var error = assertThrows(Ledger.Failure.class, () -> db.run(c -> {
            db.add(c, new Ledger.Entry(0, "Example", "Expense", "Food", 100, date, "", false, 0), false, null);
            throw new SQLException("simulated interruption");
        }));
        assertFalse(error.getMessage().contains("simulated interruption"));
        assertTrue(new Ledger(directory.resolve("guardian.sqlite")).entries(date, date).isEmpty());
    }

    @Test void recurrenceIsIdempotentAcrossLeapMonthsAndHonoursEndDate() {
        var path = directory.resolve("guardian.sqlite");
        var first = LocalDate.of(2024, 1, 31);
        var last = LocalDate.of(2024, 3, 31);
        var db = new Ledger(path);
        db.add(new Ledger.Entry(0, "Example", "Expense", "Food", 100, first, "", false, 0), true, last);
        db.generate(YearMonth.of(2024, 5));
        var reopened = new Ledger(path);
        reopened.generate(YearMonth.of(2024, 5));
        assertEquals(java.util.List.of(last, LocalDate.of(2024, 2, 29), first),
                reopened.entries(first, last.plusMonths(2)).stream().map(Ledger.Entry::date).toList());
    }

    @Test void unreadableDatabaseRemainsInPlaceUntilExplicitValidatedRecovery() throws Exception {
        var live = directory.resolve("guardian.sqlite");
        byte[] unreadable = {1, 2, 3, 4, 5, 6, 7};
        Files.write(live, unreadable);
        assertThrows(Ledger.Failure.class, () -> new Ledger(live));
        assertArrayEquals(unreadable, Files.readAllBytes(live));
        Path valid = directory.resolve("valid backup.sqlite");
        var source = new Ledger(directory.resolve("source.sqlite"));
        source.setSetting("theme", "Dark");
        DataFiles.backup(source, valid);
        assertThrows(IOException.class, () -> DataFiles.backup(source, valid));
        DataFiles.restore(null, live, valid);
        assertEquals("Dark", new Ledger(live).setting("theme", ""));
        try (var files = Files.list(directory)) {
            var preserved = files.filter(p -> p.getFileName().toString().startsWith("unreadable-")).findFirst().orElseThrow();
            assertArrayEquals(unreadable, Files.readAllBytes(preserved));
        }
    }

    @Test void automaticBackupsRespectRetentionAndLeaveSafetyCopies() throws Exception {
        var db = new Ledger(directory.resolve("guardian.sqlite"));
        db.setSetting("backupRetention", "1");
        var backups = Files.createDirectory(directory.resolve("backups"));
        var old = Files.writeString(backups.resolve("daily-2000-01-01.sqlite"), "old");
        var safety = Files.writeString(backups.resolve("before-migration-example.sqlite"), "safety");
        DataFiles.automaticBackup(db, directory);
        DataFiles.automaticBackup(db, directory);
        assertFalse(Files.exists(old));
        assertTrue(Files.exists(safety));
        DataFiles.validate(backups.resolve("daily-" + LocalDate.now() + ".sqlite"));
        assertFalse(db.setting("lastBackup", "").isBlank());
    }

    @Test void allocationHandlesLargeValuesAndValidationRejectsInvalidInputs() {
        assertEquals(Long.MAX_VALUE, Arrays.stream(Finance.allocate(Long.MAX_VALUE, 50, 30, 20)).sum());
        assertThrows(IllegalArgumentException.class, () -> Finance.cents(null));
        assertThrows(IllegalArgumentException.class, () -> Finance.percentage("100.01"));
        assertThrows(IllegalArgumentException.class, () -> Validation.date(LocalDate.of(1800, 1, 1)));
        assertEquals(1270, CoinSenseApplication.Desktop.dimension("NaN", 1270, 850, 1920));
    }

    @Test void diagnosticLogKeepsExceptionTypesWithoutSensitiveValues() throws Exception {
        try (var diagnostics = new Diagnostics(directory)) {
            diagnostics.failure("Simulated database error", new SQLException("private account value=012345"));
        }
        var text = Files.readString(directory.resolve("guardian-0.log"));
        assertTrue(text.contains("java.sql.SQLException"));
        assertFalse(text.contains("012345"));
    }
}
