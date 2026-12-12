package com.mycompany.coinsenseapplication;

import java.time.LocalDate;
import java.util.Set;

final class Validation {
    private Validation() {}

    static String text(String value, String field, int max, boolean required) {
        String cleaned = value == null ? "" : value.strip();
        if (required && cleaned.isEmpty()) throw new IllegalArgumentException(field + " is required.");
        if (cleaned.length() > max) throw new IllegalArgumentException(field + " must be at most " + max + " characters.");
        return cleaned;
    }

    static LocalDate date(LocalDate date) {
        if (date == null || date.getYear() < 1900 || date.getYear() > 2100) {
            throw new IllegalArgumentException("Choose a valid date between 1900 and 2100.");
        }
        return date;
    }

    static void entry(Ledger.Entry entry) {
        if (entry == null) throw new IllegalArgumentException("A transaction is required.");
        text(entry.name(), "Description", 120, true);
        text(entry.category(), "Category", 120, true);
        if (entry.notes() == null || entry.notes().length() > 2000) throw new IllegalArgumentException("Notes must be at most 2,000 characters.");
        if (entry.type() == null || !Set.of("Income", "Expense", "Commitment").contains(entry.type())) {
            throw new IllegalArgumentException("Choose a valid transaction type.");
        }
        if (entry.cents() <= 0 || entry.cents() > Finance.MAX) throw new IllegalArgumentException("Enter a positive amount within the supported limit.");
        date(entry.date());
    }

    static int integer(String input, String name, int min, int max) {
        try {
            int value = Integer.parseInt(input.strip());
            if (value >= min && value <= max) return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(name + " must be a whole number.", e);
        }
        throw new IllegalArgumentException(name + " must be between " + min + " and " + max + ".");
    }
}
