package com.mycompany.coinsenseapplication;

import java.math.*;
import java.time.*;
import java.util.*;

final class Finance {
    static final RoundingMode ROUND = RoundingMode.HALF_UP;
    private static final MathContext MC = MathContext.DECIMAL128;
    static final long MAX = 100_000_000_000L;

    static long cents(String raw) {
        if (raw == null || raw.length() > 64) throw new IllegalArgumentException("Enter a valid monetary amount.");
        try {
            BigDecimal value = new BigDecimal(raw.strip());
            if (value.signum() < 0 || value.scale() > 2 || value.compareTo(BigDecimal.valueOf(MAX, 2)) > 0) {
                throw new NumberFormatException();
            }
            return value.movePointRight(2).longValueExact();
        } catch (ArithmeticException | NumberFormatException e) {
            throw new IllegalArgumentException("Enter an amount from 0 to 1,000,000,000 with up to two decimals.");
        }
    }

    static long positive(String raw) {
        long value = cents(raw);
        if (value == 0) throw new IllegalArgumentException("Amount must be greater than zero.");
        return value;
    }

    static String decimal(long cents) { return BigDecimal.valueOf(cents, 2).toPlainString(); }

    static BigDecimal percentage(String value) {
        long basis = cents(value);
        if (basis > 10_000) throw new IllegalArgumentException("Percentage must be between 0 and 100.");
        return BigDecimal.valueOf(basis, 4);
    }

    static long portion(long amount, BigDecimal fraction) {
        return BigDecimal.valueOf(amount).multiply(fraction).setScale(0, ROUND).longValueExact();
    }

    static long divide(long amount, int count) {
        return BigDecimal.valueOf(amount).divide(BigDecimal.valueOf(count), 0, ROUND).longValueExact();
    }

    static double ratio(long part, long whole) { return whole <= 0 ? 0 : (double) part / whole; }

    static long[] allocate(long available, int needs, int wants, int savings) {
        if (needs < 0 || wants < 0 || savings < 0 || needs > 100 || wants > 100 || savings > 100
                || needs + wants + savings != 100) {
            throw new IllegalArgumentException("Budget percentages must add up to 100.");
        }
        long base = Math.max(0, available);
        long whole = base / 100;
        long tail = base % 100;
        long[] result = {whole * needs + tail * needs / 100, whole * wants + tail * wants / 100,
                whole * savings + tail * savings / 100};
        int[] remainder = {(int) (tail * needs % 100), (int) (tail * wants % 100), (int) (tail * savings % 100)};
        long leftover = base - result[0] - result[1] - result[2];
        while (leftover-- > 0) {
            int i = remainder[0] >= remainder[1] && remainder[0] >= remainder[2] ? 0
                    : remainder[1] >= remainder[2] ? 1 : 2;
            result[i]++;
            remainder[i] = -1;
        }
        return result;
    }

    static int health(Ledger.Month m, long essentials) {
        if (m.income() == 0 && m.expenses() == 0 && m.commitments() == 0 && m.savings() == 0) return -1;
        double surplus = m.income() == 0 ? 0 : Math.max(0, Math.min(1, ratio(m.income() - m.expenses(), m.income()) / .2));
        double buffer = Math.min(1, ratio(m.savings(), essentials) / 3);
        double debt = m.income() == 0 ? 0 : Math.max(0, 1 - ratio(m.commitments(), m.income()) / .6);
        return (int) Math.round(40 * surplus + 35 * buffer + 25 * debt);
    }

    record Crisis(long before, long after, long shortfall, long monthlyCash, long target,
                  double runway, double recovery) {}

    static Crisis crisis(long savings, long oneTime, long reducedIncome, long expenses,
                         long essentials, long normalSurplus) {
        long after = Math.max(0, savings - oneTime);
        long cash = reducedIncome - expenses;
        return new Crisis(savings, after, Math.max(0, oneTime - savings), cash, essentials * 3,
                cash < 0 ? ratio(after, -cash) : Double.POSITIVE_INFINITY,
                oneTime == 0 ? 0 : normalSurplus > 0 ? Math.ceil(ratio(oneTime, normalSurplus)) : Double.POSITIVE_INFINITY);
    }

    static long required(long target, long saved, LocalDate now, LocalDate deadline) {
        long months = Math.max(1, java.time.temporal.ChronoUnit.MONTHS.between(YearMonth.from(now),
                YearMonth.from(deadline)) + 1);
        long gap = Math.max(0, target - saved);
        return (gap + months - 1) / months;
    }

    record Payment(int month, long principal, long interest, long balance) {}
    record Loan(long monthly, long interest, long total, List<Payment> schedule) {}

    static Loan loan(long principal, BigDecimal rate, int months, boolean flat) {
        if (principal < 0 || rate.signum() < 0 || rate.compareTo(BigDecimal.ONE) > 0 || months < 1 || months > 480) {
            throw new IllegalArgumentException("Use a tenure between 1 and 480 months and a valid rate.");
        }
        BigDecimal monthlyRate = rate.divide(BigDecimal.valueOf(12), MC);
        BigDecimal balance = BigDecimal.valueOf(principal);
        long flatInterest = flat ? portion(principal, monthlyRate.multiply(BigDecimal.valueOf(months))) : 0;
        long installment;
        if (flat || rate.signum() == 0) {
            installment = divide(principal + flatInterest, months);
        } else {
            BigDecimal factor = BigDecimal.ONE.add(monthlyRate).pow(months, MC);
            installment = balance.multiply(monthlyRate, MC).multiply(factor, MC)
                    .divide(factor.subtract(BigDecimal.ONE), 0, ROUND).longValueExact();
        }
        long remaining = principal;
        long interestTotal = 0;
        List<Payment> schedule = new ArrayList<>();
        for (int i = 1; i <= months; i++) {
            long interest = flat ? (i == months ? flatInterest - interestTotal : flatInterest / months)
                    : portion(remaining, monthlyRate);
            long principalPaid = i == months ? remaining
                    : Math.min(remaining, Math.max(0, installment - interest));
            remaining -= principalPaid;
            interestTotal += interest;
            schedule.add(new Payment(i, principalPaid, interest, remaining));
        }
        return new Loan(installment, interestTotal, principal + interestTotal, List.copyOf(schedule));
    }
}
