package com.mycompany.coinsenseapplication;

import static org.junit.jupiter.api.Assertions.*;
import java.io.*;
import java.nio.file.*;
import java.time.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LedgerTest {
    @TempDir Path folder;
    private final YearMonth jan = YearMonth.of(2025, 1);
    private final YearMonth feb = jan.plusMonths(1);

    private Ledger.Entry entry(String name, String type, String category, long amount, boolean paid) {
        return new Ledger.Entry(0, name, type, category, amount, jan.atEndOfMonth(), "", paid, 0);
    }

    @Test void paidCommitmentIsCountedOnceAndAllowanceIsExcludedFromTaxableIncome() {
        var db = new Ledger(folder.resolve("ledger.sqlite"));
        db.add(entry("Salary", "Income", "Salary", 450_000, false), false);
        db.add(entry("Allowance", "Income", "Allowance", 50_000, false), false);
        db.add(entry("Food", "Expense", "Food", 30_000, false), false);
        db.add(entry("House", "Commitment", "Housing", 100_000, true), true);
        var month = db.month(jan);
        assertEquals(500_000, month.income());
        assertEquals(450_000, month.taxable());
        assertEquals(130_000, month.expenses());
        assertEquals(100_000, month.commitments());
        assertEquals(370_000, month.available());
    }

    @Test void recurringRecordsClampDatesAndAreIdempotentOnRestart() {
        Path path = folder.resolve("ledger.sqlite");
        var db = new Ledger(path);
        db.add(entry("House", "Commitment", "Housing", 90_000, false), true);
        db.generate(feb);
        db = new Ledger(path);
        db.generate(feb);
        var items = db.entries(feb.atDay(1), feb.atEndOfMonth());
        assertEquals(1, items.size());
        assertEquals(feb.atEndOfMonth(), items.getFirst().date());
        assertEquals(0, db.month(feb).expenses());
        db.delete(items.getFirst(), false);
        db.generate(feb);
        assertTrue(db.entries(feb.atDay(1), feb.atEndOfMonth()).isEmpty());
    }

    @Test void closingMonthKeepsHistoryAndGeneratesNextMonth() {
        var db = new Ledger(folder.resolve("ledger.sqlite"));
        db.add(entry("House", "Commitment", "Housing", 90_000, false), true);
        db.add(entry("Food", "Expense", "Food", 1000, false), false);
        MonthlyClose.close(db, jan, new int[]{50,30,20});
        MonthlyClose.close(db, jan, new int[]{60,20,20});
        assertEquals(feb.toString(), db.setting("activeMonth", ""));
        assertEquals(50, db.rows("SELECT needs FROM month_close").getFirst().number(0));
        assertEquals(1000, db.month(jan).expenses());
        assertEquals(90_000, db.month(feb).commitments());
        assertEquals(0, db.month(feb).expenses());
    }

    @Test void transferMovesCashWithoutCreatingIncomeOrExpense() {
        var db = new Ledger(folder.resolve("ledger.sqlite"));
        db.add(entry("Salary", "Income", "Salary", 100_000, false), false);
        db.write("INSERT INTO goal(name,target,deadline) VALUES ('Trip',250000,'2026-12-01')");
        long id = db.rows("SELECT id FROM goal").getFirst().number(0);
        assertThrows(IllegalArgumentException.class, () -> db.transfer(id, jan.atDay(1), 10_000));
        db.transfer(id, jan.atEndOfMonth(), 40_000);
        assertThrows(IllegalArgumentException.class, () -> db.transfer(id, jan.atEndOfMonth(), -40_001));
        db.transfer(id, jan.atEndOfMonth(), -500);
        var month = db.month(jan);
        assertEquals(100_000, month.income());
        assertEquals(0, month.expenses());
        assertEquals(39_500, month.savings());
        assertEquals(60_500, month.available());
    }

    @Test void datedWithdrawalsCannotOverdrawAnIntermediateBalance() {
        var db = new Ledger(folder.resolve("ledger.sqlite"));
        db.add(new Ledger.Entry(0, "Salary", "Income", "Salary", 200_000, jan.atDay(1), "", false, 0), false);
        db.write("INSERT INTO goal(name,target,deadline) VALUES ('Trip',250000,'2026-12-01')");
        db.transfer(1, jan.atDay(2), 30_000);
        db.transfer(1, jan.atDay(4), -25_000);
        db.transfer(1, jan.atDay(6), 30_000);
        assertThrows(IllegalArgumentException.class, () -> db.transfer(1, jan.atDay(3), -10_000));
        assertEquals(35_000, db.month(jan).savings());
    }

    @Test void versionOneDatabaseUpgradesInPlace() {
        Path path = folder.resolve("upgrade.sqlite");
        var db = new Ledger(path);
        db.write("ALTER TABLE goal DROP COLUMN archived");
        db.write("PRAGMA user_version=1");
        db.write("INSERT INTO goal(name,target,deadline) VALUES ('Trip',250000,'2026-12-01')");
        var upgraded = new Ledger(path);
        assertEquals(Ledger.SCHEMA_VERSION, upgraded.rows("PRAGMA user_version").getFirst().number(0));
        assertEquals(0, upgraded.rows("SELECT archived FROM goal").getFirst().number(0));
    }

    @Test void backupAndRestorePreserveLedgerAndRejectCorruptInput() throws Exception {
        Path live = folder.resolve("ledger.sqlite");
        Path backup = folder.resolve("backup.sqlite");
        var db = new Ledger(live);
        db.add(entry("Food", "Expense", "Food", 1234, false), false);
        DataFiles.backup(db, backup);
        db.write("DELETE FROM entry");
        DataFiles.restore(db, live, backup);
        assertEquals(1234, db.month(jan).expenses());
        Path damaged = Files.writeString(folder.resolve("damaged.sqlite"), "not sqlite");
        assertThrows(Exception.class, () -> DataFiles.restore(db, live, damaged));
        assertEquals(1234, db.month(jan).expenses());
    }

    @Test void legacyImportPreservesOriginalAndRejectsOtherClasses() throws Exception {
        var db = new Ledger(folder.resolve("ledger.sqlite"));
        Path wrong = folder.resolve("wrong.ser");
        try (var out = new ObjectOutputStream(Files.newOutputStream(wrong))) {
            out.writeObject(new java.util.Date());
        }
        assertThrows(InvalidClassException.class, () -> LegacyImport.load(db, wrong, jan));
        Path legacy = folder.resolve("original.ser");
        State state = new State();
        state.needs.add(new SpendingItem("Groceries", 25.50));
        state.history.add(new MonthlyRecord("December", 5000, 1000, 0, 2000, 3000, 200, 100));
        try (var out = new ObjectOutputStream(Files.newOutputStream(legacy))) { out.writeObject(state); }
        byte[] original = Files.readAllBytes(legacy);
        LegacyImport.load(db, legacy, jan);
        assertArrayEquals(original, Files.readAllBytes(legacy));
        assertEquals(600_000, db.month(jan).income());
        assertEquals(2550, db.month(jan).expenses());
        assertEquals(300_000, db.month(jan).savings());
        assertEquals("December", db.rows("SELECT label FROM legacy_history").getFirst().text(0));
        assertThrows(IllegalArgumentException.class, () -> LegacyImport.load(db, legacy, jan));
    }
}
