package com.mycompany.coinsenseapplication;

import java.io.Serializable;
import java.util.*;

class State implements Serializable {
    private static final long serialVersionUID = 1L;

    // Income
    double monthlyTaxableIncome = 5000.0;
    double monthlyAllowance = 1000.0;

    // Fixed commitments
    double fixedCar = 800.0;
    double fixedHouse = 1200.0;
    double fixedOther = 0.0;

    // Non-fixed commitments
    List<SpendingItem> nonFixed = new ArrayList<>();

    // Budget lists
    List<SpendingItem> needs = new ArrayList<>();
    List<SpendingItem> wants = new ArrayList<>();

    // Savings
    double savingsBalance = 3000.0;

    // Tax relief
    double reliefSelf = 9000.0;
    double reliefEPF = 7000.0;
    double reliefSOCSO = 350.0;
    double reliefMedical = 0.0;
    double reliefLifestyle = 2500.0;
    double reliefEducationSelf = 7000.0;
    double reliefSkilling = 2000.0;
    double reliefDonations = 0.0;
    double reliefZakat = 0.0;
    int numChildAbove18 = 0;
    int numChildUnder18 = 0;
    double reliefChildUnder18 = 2000.0;
    double reliefChildAbove18 = 8000.0;
    double reliefChildcareUnder6 = 3000.0;

    // Theme
    boolean darkMode = true;

    // Monthly history
    List<MonthlyRecord> history = new ArrayList<>();

    static State defaults() { return new State(); }
}

class SpendingItem implements Serializable {
    private static final long serialVersionUID = 1L;
    String id;
    String name;
    double amount;
    boolean resetMonthly = true;
    SpendingItem(String name, double amount) {
        this.id = Long.toString(System.currentTimeMillis()) + "_" + Math.abs(name.hashCode());
        this.name = name;
        this.amount = amount;
    }
    @Override public String toString() { return name + " — RM " + String.format("%.2f", amount); }
}

class MonthlyRecord implements Serializable {
    private static final long serialVersionUID = 1L;
    String label;
    double income, allowance, tax, commitments, savingsEnd, needsSpent, wantsSpent;
    MonthlyRecord(String label, double income, double allowance, double tax,
                  double commitments, double savingsEnd, double needsSpent, double wantsSpent) {
        this.label = label; this.income = income; this.allowance = allowance; this.tax = tax;
        this.commitments = commitments; this.savingsEnd = savingsEnd; this.needsSpent = needsSpent; this.wantsSpent = wantsSpent;
    }
}
