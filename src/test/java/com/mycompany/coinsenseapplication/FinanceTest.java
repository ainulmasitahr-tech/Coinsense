package com.mycompany.coinsenseapplication;

import static org.junit.jupiter.api.Assertions.*;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;

class FinanceTest {
    @Test void moneyValidation() {
        assertEquals(1205, Finance.cents("12.05"));
        assertEquals(Finance.MAX, Finance.cents("1000000000.00"));
        for (String invalid : new String[]{"", "-1", "NaN", "1.009", "1000000000.01", "12,00"}) {
            assertThrows(IllegalArgumentException.class, () -> Finance.cents(invalid));
        }
        assertThrows(IllegalArgumentException.class, () -> Finance.positive("0.00"));
    }

    @Test void budgetAllocationReconcilesEveryCent() {
        var allocation = Finance.allocate(10_001, 50, 30, 20);
        assertArrayEquals(new long[]{5001, 3000, 2000}, allocation);
        assertArrayEquals(new long[]{0, 0, 0}, Finance.allocate(-500, 50, 30, 20));
        assertThrows(IllegalArgumentException.class, () -> Finance.allocate(1, 55, 30, 20));
    }

    @Test void taxesUseProgressiveResidentScheduleAndCapRebates() {
        var tax = new Tax();
        assertEquals(150_000, tax.estimate("2025", 5_000_000, Map.of(), 0).annual());
        assertEquals(53_000, tax.estimate("2025", 4_950_000, Map.of("Individual and dependants", 900_000L), 40_000).annual());
        assertEquals(20_000, tax.estimate("2024", 4_400_000, Map.of("Individual and dependants", 900_000L), 0).annual());
        assertEquals(0, tax.estimate("2025", 4_400_000, Map.of("Individual and dependants", 900_000L), 500_000).annual());
        assertThrows(IllegalArgumentException.class, () -> tax.estimate("2026", 2_000_000, Map.of(), 0));
        assertThrows(IllegalArgumentException.class, () -> tax.estimate("2025", 2_000_000, Map.of("Lifestyle", 250_001L), 0));
    }

    @Test void approvedDonationsAreCappedAndDependentReliefsReduceChargeableIncome() {
        var tax = new Tax();
        var result = tax.estimate("2025", 6_000_000, Map.of("Individual and dependants", 900_000L), 0,
                new Tax.Additional(900_000, 1, 1, true));
        assertEquals(3_500_000, result.chargeable());
        assertEquals(0, result.annual());
    }

    @Test void flatAndReducingSchedulesReconcile() {
        var flat = Finance.loan(1_000_000, new BigDecimal("0.06"), 24, true);
        var reducing = Finance.loan(1_000_000, new BigDecimal("0.06"), 24, false);
        assertEquals(120_000, flat.interest());
        assertTrue(reducing.interest() < flat.interest());
        for (var loan : new Finance.Loan[]{flat, reducing}) {
            assertEquals(0, loan.schedule().getLast().balance());
            assertEquals(1_000_000, loan.schedule().stream().mapToLong(Finance.Payment::principal).sum());
            assertEquals(loan.total(), loan.schedule().stream().mapToLong(p -> p.interest() + p.principal()).sum());
        }
        assertEquals(0, Finance.loan(100, BigDecimal.ZERO, 3, false).interest());
        assertThrows(IllegalArgumentException.class, () -> Finance.loan(100, BigDecimal.ZERO, 0, false));
    }

    @Test void goalsRoundRequiredContributionsUp() {
        assertEquals(334, Finance.required(1000, 0, LocalDate.of(2025, 1, 3), LocalDate.of(2025, 3, 1)));
        assertEquals(0, Finance.required(1000, 1100, LocalDate.now(), LocalDate.now()));
    }

    @Test void financialHealthAndCrisisHandleZeroIncome() {
        assertEquals(-1, Finance.health(new Ledger.Month(0, 0, 0, 0, 0, 0, 0), 0));
        assertEquals(100, Finance.health(new Ledger.Month(1000, 1000, 700, 0, 2100, 0, 0), 700));
        var crisis = Finance.crisis(100_000, 40_000, 0, 30_000, 30_000, 10_000);
        assertEquals(60_000, crisis.after());
        assertEquals(2, crisis.runway());
        assertEquals(4, crisis.recovery());
        assertEquals(90_000, crisis.target());
        assertTrue(Double.isInfinite(Finance.crisis(0, 100, 100, 100, 100, 0).recovery()));
    }
}
