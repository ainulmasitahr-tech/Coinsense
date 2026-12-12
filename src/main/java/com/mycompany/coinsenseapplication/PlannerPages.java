package com.mycompany.coinsenseapplication;

import static com.mycompany.coinsenseapplication.Workspace.*;
import static com.mycompany.coinsenseapplication.PageLayout.*;
import java.math.BigDecimal;
import javafx.scene.chart.PieChart;
import java.util.*;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

final class PlannerPages {
    private final Workspace ui;
    PlannerPages(Workspace ui) { this.ui = ui; }

    Map<String, Long> claims(String year) {
        Map<String, Long> result = new LinkedHashMap<>();
        for (String name : ui.tax.reliefs(year).keySet()) {
            result.put(name, Long.parseLong(ui.ledger.setting("relief." + year + "." + name, "0")));
        }
        return result;
    }

    Tax.Additional additional(String year) {
        String prefix = "taxExtra." + year + ".";
        return new Tax.Additional(Long.parseLong(ui.ledger.setting(prefix + "donations", "0")),
                Integer.parseInt(ui.ledger.setting(prefix + "children", "0")),
                Integer.parseInt(ui.ledger.setting(prefix + "students", "0")),
                Boolean.parseBoolean(ui.ledger.setting(prefix + "spouse", "false")));
    }

    void taxPage() {
        String preferred = ui.ledger.setting("taxYear", Integer.toString(ui.month.getYear()));
        boolean verified = ui.tax.years().contains(preferred);
        var year = combo(ui.tax.years(), verified ? preferred : ui.tax.years().getFirst());
        var annual = new TextField(Finance.decimal(ui.ledger.month(ui.month).taxable() * 12));
        var zakat = new TextField();
        var donations = new TextField();
        var children = new TextField();
        var students = new TextField();
        var spouse = new CheckBox("Eligible spouse rebate (confirm HASiL conditions)");
        var reliefs = new VBox(8);
        var result = card("Estimate",
                label("Enter your eligible claims and calculate to see the progressive breakdown.", "muted"));
        Map<String, TextField> fields = new LinkedHashMap<>();
        Runnable load = () -> {
            fields.clear();
            reliefs.getChildren().clear();
            String y = year.getValue();
            var values = claims(y);
            ui.tax.reliefs(y).forEach((name, cap) -> {
                var amount = new TextField(Finance.decimal(values.get(name)));
                fields.put(name, amount);
                reliefs.getChildren().add(validatedField(name + " (maximum " + ui.money(cap) + ")", amount, () -> {
                    if (Finance.cents(amount.getText()) > cap) throw new IllegalArgumentException("Enter an amount within the displayed limit.");
                }));
            });
            var extras = additional(y);
            donations.setText(Finance.decimal(extras.approvedDonations()));
            children.setText(Integer.toString(extras.minorChildren()));
            students.setText(Integer.toString(extras.qualifyingHigherEducationChildren()));
            spouse.setSelected(extras.spouseRebate());
            zakat.setText(Finance.decimal(Long.parseLong(ui.ledger.setting("zakat." + y, "0"))));
        };
        load.run();
        year.setOnAction(e -> ui.safe(load));
        Runnable estimate = () -> {
            String y = year.getValue();
            Map<String, Long> values = new LinkedHashMap<>();
            fields.forEach((name, input) -> values.put(name, Finance.cents(input.getText())));
            long paidZakat = Finance.cents(zakat.getText());
            var extras = new Tax.Additional(Finance.cents(donations.getText()),
                    LedgerPages.whole(children.getText(), "Child count"), LedgerPages.whole(students.getText(), "Student count"),
                    spouse.isSelected());
            var tax = ui.tax.estimate(y, Finance.cents(annual.getText()), values, paidZakat, extras);
            ui.ledger.run(c -> {
                Map<String, String> preferences = new LinkedHashMap<>();
                preferences.put("taxYear", y);
                preferences.put("zakat." + y, Long.toString(paidZakat));
                String prefix = "taxExtra." + y + ".";
                preferences.put(prefix + "donations", Long.toString(extras.approvedDonations()));
                preferences.put(prefix + "children", Integer.toString(extras.minorChildren()));
                preferences.put(prefix + "students", Integer.toString(extras.qualifyingHigherEducationChildren()));
                preferences.put(prefix + "spouse", Boolean.toString(extras.spouseRebate()));
                values.forEach((name, cents) -> preferences.put("relief." + y + "." + name, Long.toString(cents)));
                for (var p : preferences.entrySet()) Ledger.update(c,
                        "INSERT INTO setting VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value", p.getKey(), p.getValue());
                return null;
            });
            result.getChildren().setAll(label("Assessment year " + y, "card-title"),
                    ui.metric("Estimated annual tax", ui.money(tax.annual()), "Monthly estimate " + ui.money(tax.monthly()), "mint"),
                    label("Chargeable income " + ui.money(tax.chargeable()) + "   ·   Before relief " + ui.money(tax.beforeRelief())
                            + "   ·   Applied rebates " + ui.money(tax.rebate()), "muted"),
                    disclosure("Progressive tax bands", table(tax.bands(), column("Chargeable band (RM)", Tax.Band::range),
                            column("Rate", r -> r.rate() + "%"), column("In band", r -> ui.money(r.taxable())),
                            column("Tax", r -> ui.money(r.tax())))));
        };
        var input = card("Financial inputs",
                label(verified ? "Verified tables cover assessment years 2023–2025."
                        : "Assessment year " + preferred + " requires verified configuration. Choose a supported year to model an estimate.", "muted"),
                field("Assessment year", year), validatedField("Annual taxable income before relief", annual, () -> Finance.cents(annual.getText())),
                disclosure("Relief claims", reliefs),
                disclosure("Additional deductions and rebates", new VBox(9,
                        validatedField("Eligible zakat paid", zakat, () -> Finance.cents(zakat.getText())),
                        validatedField("Donations to approved institutions", donations, () -> Finance.cents(donations.getText())),
                        validatedField("Eligible children under 18", children,
                                () -> Validation.integer(children.getText(), "Child count", 0, 100)),
                        validatedField("Eligible adult children in higher education", students,
                                () -> Validation.integer(students.getText(), "Student count", 0, 100)), spouse)),
                ui.primary("Calculate and save relief preferences", estimate));
        validateBefore((Button) input.getChildren().getLast(), input);
        var output = new VBox(12, result, disclosure("How this estimate is calculated",
                label("Eligible deductions and reliefs reduce chargeable income. Progressive rates apply to each band, then eligible rebates reduce tax payable. This is a planning estimate for Malaysian residents. Verify your eligibility and sublimits with HASiL.", "muted")));
        ui.content.getChildren().addAll(pageHeader("Estimate annual and monthly tax using the bundled assessment-year tables."), split(input, output));
    }

    void crisis() {
        var scenario = combo(List.of("Job loss", "Medical emergency", "Car breakdown", "Home repair",
                "Unexpected expenses", "Salary reduction", "Custom emergency"), "Job loss");
        var cost = new TextField("0");
        var reduction = new TextField("100");
        var m = ui.ledger.month(ui.month);
        long scheduled = ui.essential(ui.month);
        long unpaid = ui.ledger.rows("""
            SELECT COALESCE(SUM(cents),0) FROM entry WHERE day BETWEEN ? AND ? AND type='Commitment' AND paid=0
            """, ui.month.atDay(1).toString(), ui.month.atEndOfMonth().toString()).getFirst().number(0);
        long baseExpenses = m.expenses() + unpaid;
        var expenses = new TextField(Finance.decimal(baseExpenses));
        var result = card("Scenario result", label("Run the simulation with your own assumptions.", "muted"));
        scenario.setOnAction(e -> {
            reduction.setText(scenario.getValue().equals("Job loss") ? "100"
                    : scenario.getValue().equals("Salary reduction") ? "25" : "0");
            cost.setText("0");
        });
        var inputs = card("Scenario controls", field("Scenario", scenario),
                validatedField("One-time cost", cost, () -> Finance.cents(cost.getText())),
                validatedField("Income reduction %", reduction, () -> Finance.percentage(reduction.getText())),
                validatedField("Monthly expenses during crisis", expenses, () -> Finance.cents(expenses.getText())),
                ui.primary("Run simulation", () -> {
                    long reduced = m.income() - Finance.portion(m.income(), Finance.percentage(reduction.getText()));
                    long ongoing = Finance.cents(expenses.getText());
                    long oneTime = Finance.cents(cost.getText());
                    var c = Finance.crisis(m.savings(), oneTime, reduced, ongoing,
                            scheduled > 0 ? scheduled : ongoing, m.income() - baseExpenses);
                    result.getChildren().setAll(label(scenario.getValue(), "card-title"),
                            table(List.of(
                                    new Comparison("Monthly income", m.income(), reduced),
                                    new Comparison("Monthly expenses", baseExpenses, ongoing),
                                    new Comparison("Monthly cash flow", m.income() - baseExpenses, c.monthlyCash()),
                                    new Comparison("Savings", c.before(), c.after())),
                                    column("Measure", Comparison::name), column("Before", r -> ui.money(r.before())),
                                    column("After", r -> ui.money(r.after()))),
                            ui.metric("Immediate shortfall", ui.money(c.shortfall()), "Cost beyond available savings",
                                    c.shortfall() > 0 ? "coral" : "mint"),
                            label("Savings runway  " + duration(c.runway(), "No monthly shortfall"), ""),
                            label("Recovery time  " + duration(c.recovery(), "A positive normal surplus is needed"), ""),
                            label("Three-month emergency target  " + ui.money(c.target()), "muted"));
                }));
        validateBefore((Button) inputs.getChildren().getLast(), inputs);
        ui.content.getChildren().addAll(pageHeader("Model an expense or income loss without changing your ledger."), split(inputs, result));
    }

    private record Comparison(String name, long before, long after) {}

    private String duration(double months, String unlimited) {
        return Double.isInfinite(months) ? unlimited : String.format(Locale.ENGLISH, "%.1f months", months);
    }

    void loan() {
        var product = combo(List.of("Housing", "Car", "Personal"), "Housing");
        var method = combo(List.of("Reducing balance", "Flat rate"), "Reducing balance");
        product.setOnAction(e -> method.setValue(product.getValue().equals("Car") ? "Flat rate" : "Reducing balance"));
        var price = new TextField();
        price.setPromptText("Enter purchase or loan amount");
        var down = new TextField("0");
        var term = new TextField();
        term.setPromptText("Enter term in months");
        var rate = new TextField();
        rate.setPromptText("Enter your lender’s rate");
        var threshold = new TextField(ui.debtServicePreference());
        var result = card("Repayment estimate",
                label("Calculate to see the monthly installment and repayment schedule.", "muted"));
        var input = card("Loan details", actions(field("Loan type", product), field("Interest method", method)),
                validatedField("Purchase or loan amount", price, () -> Finance.positive(price.getText())),
                actions(validatedField("Down payment %", down, () -> Finance.percentage(down.getText())),
                        validatedField("Tenure in months", term, () -> Validation.integer(term.getText(), "Loan tenure", 1, 480)),
                        validatedField("Annual interest %", rate, () -> Finance.percentage(rate.getText()))),
                disclosure("Affordability and assumptions", new VBox(9, validatedField("Planning debt-service cap %", threshold, () -> Finance.percentage(threshold.getText())),
                        label("Flat interest uses the initial principal. Reducing-balance interest uses the balance still owed. Fees and lender-specific assessments are excluded.", "muted"))),
                ui.primary("Calculate repayment", () -> {
                    long cost = Finance.positive(price.getText());
                    long principal = cost - Finance.portion(cost, Finance.percentage(down.getText()));
                    int months = LedgerPages.whole(term.getText(), "Tenure");
                    BigDecimal annual = Finance.percentage(rate.getText());
                    BigDecimal maxDsr = Finance.percentage(threshold.getText());
                    var loan = Finance.loan(principal, annual, months, method.getValue().equals("Flat rate"));
                    var m = ui.ledger.month(ui.month);
                    long net = Math.max(0, m.income() - Math.max(0, ui.taxEstimate(m)));
                    double dsr = Finance.ratio(m.commitments() + loan.monthly(), net);
                    long room = Math.max(0, Finance.portion(net, maxDsr) - m.commitments());
                    String affordability = net == 0 ? "Add income to estimate affordability."
                            : String.format(Locale.ENGLISH, "Estimated DSR %.1f%% · Monthly room %s · %s",
                            dsr * 100, ui.money(room), loan.monthly() <= room ? "Within planning cap" : "Above planning cap");
                    result.getChildren().setAll(label(product.getValue() + " loan", "card-title"),
                            ui.metric("Monthly repayment", ui.money(loan.monthly()), "Estimated installment", "mint"),
                            row(label("Total interest", "muted"), label(ui.money(loan.interest()), "field-label")),
                            row(label("Total repayment", "muted"), label(ui.money(loan.total()), "field-label")),
                            repaymentChart(principal, loan.interest()),
                            label(affordability + "   ·   Uses net income and scheduled commitments.", "muted"),
                            label("The final installment may differ by rounding. Approval and terms depend on your lender.", "muted"),
                            disclosure("Repayment schedule", table(loan.schedule(), column("Month", p -> Integer.toString(p.month())),
                                    column("Principal", p -> ui.money(p.principal())), column("Interest", p -> ui.money(p.interest())),
                                    column("Installment", p -> ui.money(p.principal() + p.interest())),
                                    column("Balance", p -> ui.money(p.balance())))));
                }));
        validateBefore((Button) input.getChildren().getLast(), input);
        ui.content.getChildren().addAll(pageHeader("Compare repayment costs and affordability before taking on debt."), split(input, result));
    }

    private javafx.scene.Node repaymentChart(long principal, long interest) {
        if (principal == 0) return label("The down payment covers the full purchase amount.", "muted");
        var chart = new PieChart();
        chart.setAnimated(false);
        chart.setPrefHeight(190);
        chart.setLabelsVisible(false);
        chart.getData().add(new PieChart.Data("Principal  " + ui.money(principal), principal));
        if (interest > 0) chart.getData().add(new PieChart.Data("Interest  " + ui.money(interest), interest));
        return chart;
    }
}
