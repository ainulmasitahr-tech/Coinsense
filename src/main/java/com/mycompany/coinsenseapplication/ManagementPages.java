package com.mycompany.coinsenseapplication;

import static com.mycompany.coinsenseapplication.Workspace.*;
import static com.mycompany.coinsenseapplication.PageLayout.*;
import java.io.IOException;
import javafx.scene.Node;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import javafx.scene.chart.*;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

final class ManagementPages {
    private final Workspace ui;
    private final Ledger db;
    ManagementPages(Workspace ui) { this.ui = ui; db = ui.ledger; }

    VBox insights(YearMonth month, Ledger.Month m, Ledger.Month previous) {
        VBox panel = card("Financial insights");
        if (m.expenses() > previous.expenses() && previous.expenses() > 0) {
            panel.getChildren().add(label("Spending rose by " + ui.money(m.expenses() - previous.expenses())
                    + " compared with the previous month's recorded expenses.", ""));
        }
        if (m.expenses() > m.income()) panel.getChildren().add(label("Expenses exceed income by "
                + ui.money(m.expenses() - m.income()) + " for this month.", "form-error"));
        if (m.income() > 0 && m.commitments() * 100 >= m.income() * 40) {
            panel.getChildren().add(label("Scheduled commitments consume at least 40% of recorded gross income.", ""));
        }
        long essentials = ui.essential(month);
        if (essentials > 0 && m.savings() < essentials * 3) panel.getChildren().add(label(
                "Savings are " + ui.money(essentials * 3 - m.savings()) + " below three months of commitments and other essential expenses.", ""));
        for (var limit : ui.ledgerPages.limits(month)) {
            if (limit.limit() > 0 && Finance.ratio(limit.spent(), limit.limit()) >= .8) {
                panel.getChildren().add(label(limit.category() + " has used " + Math.round(100 * Finance.ratio(limit.spent(), limit.limit()))
                        + "% of its limit. The calculation includes any rollover.", ""));
            }
        }
        for (var r : db.rows("""
            SELECT g.name,g.deadline,g.target,COALESCE(SUM(c.cents),0) FROM goal g LEFT JOIN contribution c
            ON g.id=c.goal AND c.day<=? WHERE g.complete=0 AND g.archived=0 GROUP BY g.id
            """, month.atEndOfMonth().toString())) {
            if (LocalDate.parse(r.text(1)).isBefore(month.atEndOfMonth()) && r.number(3) < r.number(2)) {
                panel.getChildren().add(label(r.text(0) + " is past its target date and needs "
                        + ui.money(r.number(2) - r.number(3)) + " more.", ""));
            }
        }
        if (m.income() > m.expenses() + Math.max(0, m.netTransfers())) panel.getChildren().add(label(
                "This month has " + ui.money(m.income() - m.expenses() - Math.max(0, m.netTransfers()))
                        + " in recorded surplus after contributions.", ""));
        if (panel.getChildren().size() == 1) panel.getChildren().add(label("No spending or savings rules were triggered for this month.", "muted"));
        return panel;
    }

    record ReportMonth(String label, long income, long expense, long commitment,
                       long savings, long net, long budgetLimit, long budgetSpent, int health) {}

    void reports() {
        var from = new DatePicker(ui.month.atDay(1));
        var to = new DatePicker(ui.month.atEndOfMonth());
        var output = new VBox(14);
        var period = combo(List.of("Selected month", "Selected year", "Custom range"), "Selected month");
        var applied = new javafx.beans.property.SimpleObjectProperty<DateRange>();
        Runnable show = () -> {
            var dates = new DateRange(requireDate(from), requireDate(to));
            validateRange(dates.start(), dates.end());
            if (YearMonth.from(dates.start()).equals(YearMonth.from(dates.end()))
                    && !YearMonth.from(dates.end()).isAfter(YearMonth.now())) {
                presentReport(output, collectReport(dates.start(), dates.end()));
                applied.set(dates);
            } else {
                ui.compute("Preparing report", () -> collectReport(dates.start(), dates.end()), report -> {
                    presentReport(output, report);
                    applied.set(dates);
                });
            }
        };
        var range = actions(field("From", from), field("Through", to), ui.button("Apply dates", show));
        visible(range, false);
        period.setOnAction(e -> ui.safe(() -> {
            boolean custom = period.getValue().equals("Custom range");
            visible(range, custom);
            if (custom) return;
            boolean annual = period.getValue().equals("Selected year");
            from.setValue(annual ? LocalDate.of(ui.month.getYear(), 1, 1) : ui.month.atDay(1));
            to.setValue(annual ? LocalDate.of(ui.month.getYear(), 12, 31) : ui.month.atEndOfMonth());
            show.run();
        }));
        var export = new MenuButton("Export");
        for (String format : List.of("PDF", "CSV", "Excel")) {
            var item = option(ui, format, () -> exportReport(format, applied.get().start(), applied.get().end()));
            item.disableProperty().bind(applied.isNull());
            export.getItems().add(item);
        }
        ui.content.getChildren().addAll(pageHeader("Review income, expenses, savings and spending across a period.", period, export),
                range, output);
        show.run();
    }
    private record DateRange(LocalDate start, LocalDate end) {}

    private void exportReport(String format, LocalDate start, LocalDate end) {
        validateRange(start, end);
        String extension = format.equals("Excel") ? "xlsx" : format.toLowerCase(Locale.ROOT);
        Path target = choose(true, "Export financial report", "coinsense-report." + extension, extension);
        if (target != null && (!Files.exists(target) || ui.confirm("Replace the selected report file?"))) {
            ui.background("Report exported.", () -> {
                db.generate(YearMonth.from(end));
                DataFiles.export(target, format, exportRows(start, end));
                return null;
            });
        }
    }

    private void validateRange(LocalDate start, LocalDate end) {
        if (end.isBefore(start) || ChronoUnit.MONTHS.between(YearMonth.from(start), YearMonth.from(end)) > 119) {
            throw new IllegalArgumentException("Choose an ordered reporting range of up to 120 months.");
        }
    }

    private List<ReportMonth> reportMonths(LocalDate start, LocalDate end) {
        var entries = db.entries(start, end);
        var groups = new HashMap<YearMonth, List<Ledger.Entry>>();
        entries.forEach(e -> groups.computeIfAbsent(YearMonth.from(e.date()), key -> new ArrayList<>()).add(e));
        List<ReportMonth> records = new ArrayList<>();
        for (YearMonth m = YearMonth.from(start); !m.isAfter(YearMonth.from(end)); m = m.plusMonths(1)) {
            long income = 0, expense = 0, commitment = 0;
            for (var entry : groups.getOrDefault(m, List.of())) {
                switch (entry.type()) {
                    case "Income" -> income += entry.cents();
                    case "Expense" -> expense += entry.cents();
                    case "Commitment" -> {
                        commitment += entry.cents();
                        if (entry.paid()) expense += entry.cents();
                    }
                    default -> { }
                }
            }
            LocalDate balanceDate = end.isBefore(m.atEndOfMonth()) ? end : m.atEndOfMonth();
            long saved = db.rows("SELECT COALESCE(SUM(cents),0) FROM contribution WHERE day<=?",
                    balanceDate.toString()).getFirst().number(0);
            var calendarValues = db.month(m);
            var budgets = ui.ledgerPages.limits(m);
            records.add(new ReportMonth(m.toString(), income, expense, commitment, saved, income - expense,
                    budgets.stream().mapToLong(LedgerPages.Limit::limit).sum(),
                    budgets.stream().mapToLong(LedgerPages.Limit::spent).sum(), Finance.health(calendarValues, ui.essential(m))));
        }
        return records;
    }

    private record ReportData(List<ReportMonth> months, List<Ledger.Row> spending, List<Ledger.Row> legacy) {}

    private ReportData collectReport(LocalDate start, LocalDate end) {
        if (YearMonth.from(end).isAfter(YearMonth.now())) db.generate(YearMonth.from(end));
        return new ReportData(reportMonths(start, end), ui.spending(start, end), legacyHistory());
    }

    private void presentReport(VBox output, ReportData data) {
        var report = data.months();
        var trend = new LineChart<String, Number>(new CategoryAxis(), new NumberAxis());
        trend.setAnimated(false);
        trend.setPrefHeight(260);
        XYChart.Series<String, Number> income = new XYChart.Series<>();
        XYChart.Series<String, Number> expenses = new XYChart.Series<>();
        XYChart.Series<String, Number> savings = new XYChart.Series<>();
        XYChart.Series<String, Number> commitments = new XYChart.Series<>();
        income.setName("Income");
        expenses.setName("Expenses");
        savings.setName("Savings balance");
        commitments.setName("Commitments");
        report.forEach(m -> {
            ui.addPoint(income, m.label, m.income);
            ui.addPoint(expenses, m.label, m.expense);
            ui.addPoint(savings, m.label, m.savings);
            ui.addPoint(commitments, m.label, m.commitment);
        });
        trend.setCreateSymbols(report.size() <= 24);
        trend.getData().addAll(List.of(income, expenses, savings, commitments));
        var spending = data.spending();
        long totalIn = report.stream().mapToLong(ReportMonth::income).sum();
        long totalOut = report.stream().mapToLong(ReportMonth::expense).sum();
        long balance = report.getLast().savings();
        var pie = new PieChart();
        pie.setAnimated(false);
        pie.setPrefHeight(260);
        pie.setLabelsVisible(false);
        for (var item : spending) {
            var piece = new PieChart.Data(item.text(0) + "  " + percent(item.number(1), totalOut), item.number(1));
            piece.nodeProperty().addListener((obs, old, node) -> {
                if (node != null) Tooltip.install(node, new Tooltip(item.text(0) + "  " + ui.money(item.number(1))));
            });
            pie.getData().add(piece);
        }
        boolean hasTrend = report.stream().anyMatch(value -> value.income != 0 || value.expense != 0
                || value.savings != 0 || value.commitment != 0);
        output.getChildren().setAll(tiles(output, 145, 4,
                        ui.metric("Total income", ui.money(totalIn), "Selected period", "mint"),
                        ui.metric("Total expenses", ui.money(totalOut), "Selected period", "coral"),
                        ui.metric("Net cash flow", ui.money(totalIn - totalOut), "Income less expenses", "blue"),
                        ui.metric("Savings balance", ui.money(balance), "At period end", "plum")),
                split(card("Monthly trend", hasTrend ? trend : label("Record activity to see a trend for this period.", "empty")),
                        card("Expenses by category", spending.isEmpty() ? label("There are no expenses in this period.", "empty") : pie)),
                disclosure("Month-by-month comparison", new VBox(8,
                        label("Budget and health columns use full calendar months.", "muted"),
                        table(report, column("Month", ReportMonth::label), column("Income", r -> ui.money(r.income)),
                        column("Expenses", r -> ui.money(r.expense)), column("Commitments", r -> ui.money(r.commitment)),
                        column("Savings", r -> ui.money(r.savings)), column("Budget spent / limit",
                                r -> ui.money(r.budgetSpent) + " / " + ui.money(r.budgetLimit)),
                        column("Health", r -> r.health < 0 ? "—" : Integer.toString(r.health))))),
                disclosure("Expense category details", table(spending, column("Category", r -> r.text(0)),
                        column("Recorded expenses", r -> ui.money(r.number(1))))));
        var legacy = data.legacy();
        if (!legacy.isEmpty()) output.getChildren().add(card("Imported history", table(legacy,
                column("Original label", r -> r.text(0)), column("Salary", r -> ui.money(r.number(1))),
                column("Allowance", r -> ui.money(r.number(2))), column("Tax", r -> ui.money(r.number(3))),
                column("Commitments", r -> ui.money(r.number(4))), column("Savings", r -> ui.money(r.number(5))),
                column("Needs", r -> ui.money(r.number(6))), column("Wants", r -> ui.money(r.number(7))))));
    }

    private List<Ledger.Row> legacyHistory() {
        return db.rows("SELECT label,income,allowance,tax,commitments,savings,needs,wants FROM legacy_history ORDER BY id");
    }

    private List<List<Object>> exportRows(LocalDate start, LocalDate end) {
        List<List<Object>> rows = new ArrayList<>();
        rows.add(List.of("CoinSense Guardian financial report", start.toString(), end.toString(), "Amounts in MYR"));
        rows.add(List.of("Month", "Income", "Expenses", "Scheduled commitments", "Savings", "Net cash flow",
                "Full-month budget limit", "Full-month budget spent", "Full-month health"));
        for (var m : reportMonths(start, end)) rows.add(List.of(m.label, value(m.income), value(m.expense),
                value(m.commitment), value(m.savings), value(m.net), value(m.budgetLimit), value(m.budgetSpent),
                m.health < 0 ? "" : m.health));
        rows.add(List.of("Category", "Expenses"));
        ui.spending(start, end).forEach(r -> rows.add(List.of(r.text(0), value(r.number(1)))));
        rows.add(List.of("Date", "Description", "Type", "Category", "Amount", "Payment status", "Notes"));
        for (var e : db.entries(start, end)) rows.add(List.of(e.date().toString(), e.name(), e.type(),
                e.category(), value(e.cents()), e.type().equals("Commitment") ? e.paid() ? "Paid" : "Unpaid" : "", e.notes()));
        var legacy = legacyHistory();
        if (!legacy.isEmpty()) {
            rows.add(List.of("Legacy history (original labels)", "Salary", "Allowance", "Tax", "Commitments",
                    "Savings", "Needs", "Wants"));
            for (var r : legacy) rows.add(List.of(r.text(0), value(r.number(1)), value(r.number(2)),
                    value(r.number(3)), value(r.number(4)), value(r.number(5)), value(r.number(6)), value(r.number(7))));
        }
        return List.copyOf(rows);
    }

    private static BigDecimal value(long cents) { return BigDecimal.valueOf(cents, 2); }

    private String settingsSection = "Appearance";

    void settings() {
        var section = new VBox(10);
        var navigation = actions();
        navigation.getStyleClass().add("settings-navigation");
        var group = new ToggleGroup();
        for (String name : List.of("Appearance", "Categories", "Data Management", "Preferences", "About")) {
            var tab = new ToggleButton(name);
            tab.setUserData(name);
            tab.setToggleGroup(group);
            tab.setSelected(name.equals(settingsSection));
            navigation.getChildren().add(tab);
        }
        group.selectedToggleProperty().addListener((obs, old, selected) -> {
            if (selected == null) { group.selectToggle(old); return; }
            settingsSection = (String) selected.getUserData();
            ui.safe(() -> section.getChildren().setAll(settingsPanel()));
        });
        section.getChildren().setAll(settingsPanel());
        ui.content.getChildren().addAll(pageHeader("Manage appearance, categories, planning preferences and local data."),
                navigation, section);
    }

    private Node settingsPanel() {
        return switch (settingsSection) {
            case "Appearance" -> appearance();
            case "Categories" -> card("Transaction categories",
                    label("Categories organise transactions and determine which budget group receives their spending.", "muted"),
                    ui.primary("+ New category", ui.ledgerPages::category),
                    table(db.rows("SELECT name,bucket FROM category ORDER BY bucket,name"),
                            column("Category", r -> r.text(0)), column("Group", r -> r.text(1))));
            case "Data Management" -> card("Data management",
                    label("Restore and reset create a safety backup before changing your ledger.", "muted"),
                    actions(ui.primary("Back up database", this::backup), ui.button("Restore backup", this::restore),
                            ui.button("Export data", () -> ui.open("Reports")),
                            ui.button("Import legacy .ser", this::importLegacy)),
                    backupPreferences(),
                    disclosure("Monthly close and reset", new VBox(9,
                            label("Monthly close preserves posted records and advances the workspace period.", "muted"),
                            actions(ui.button("Close active month", this::closeMonth),
                                    ui.button("Reset application data", this::reset)))));
            case "Preferences" -> preferences();
            default -> card("About CoinSense Guardian",
                    label("Version 2.0.0  ·  JavaFX desktop app", "muted"),
                    label("Database status: open  ·  SQLite schema " + Ledger.SCHEMA_VERSION, "field-label"),
                    label("Data folder: " + ui.database.getParent(), ""),
                    label("Last successful backup: " + db.setting("lastBackup", "None recorded"), ""),
                    label("Diagnostic logs: guardian-0.log through guardian-2.log in the data folder", ""),
                    label("The local database and backups are stored without application-level encryption. Protect them with Windows account and disk permissions.", "muted"),
                    ui.button("Open data and log folder", this::openDataFolder));
        };
    }

    private Node appearance() {
        var group = new ToggleGroup();
        for (String name : List.of("Light", "Dark")) {
            var tile = new ToggleButton(name.equals("Light") ? "☀  Light" : "☾  Dark");
            tile.getStyleClass().add("theme-choice");
            tile.setUserData(name);
            tile.setToggleGroup(group);
            tile.setSelected(name.equals(ui.themePreference()));
        }
        group.selectedToggleProperty().addListener((obs, old, selected) -> {
            if (selected == null) { group.selectToggle(old); return; }
            ui.safe(() -> {
                db.setSetting("theme", (String) selected.getUserData());
                ui.theme();
                ui.refresh();
            });
        });
        return card("Appearance", label("Choose a theme", "field-label"),
                actions(group.getToggles().stream().map(toggle -> (Node) toggle).toArray(Node[]::new)));
    }

    private Node preferences() {
        var currency = combo(List.of("RM", "MYR"), ui.preference("currency", "RM", "MYR"));
        var date = combo(List.of("dd MMM yyyy", "dd/MM/yyyy", "yyyy-MM-dd"), ui.preference("dateFormat", "dd MMM yyyy", "dd/MM/yyyy", "yyyy-MM-dd"));
        var dsr = new TextField(ui.debtServicePreference());
        return card("Display and planning preferences",
                actions(field("Currency display", currency), field("Date format", date),
                        field("Default planning debt-service cap %", dsr)),
                actions(ui.primary("Save preferences", () -> {
                    Finance.percentage(dsr.getText());
                    db.setSettings(Map.of("currency", currency.getValue(), "dateFormat", date.getValue(),
                            "dsr", dsr.getText().strip()));
                    ui.refresh();
                    ui.notify("Preferences saved.", "success");
                }), ui.button("Default budgeting split", ui.ledgerPages::editAllocation)));
    }

    private Node backupPreferences() {
        var enabled = new CheckBox("Automatic daily backups when CoinSense opens");
        enabled.setSelected(Boolean.parseBoolean(db.setting("autoBackup", "true")));
        var retention = new TextField(db.setting("backupRetention", "14"));
        return disclosure("Backup preferences", new VBox(9, enabled, field("Daily backups to keep (1–90)", retention),
                ui.primary("Save backup preferences", () -> {
                    int count = Validation.integer(retention.getText(), "Backup retention", 1, 90);
                    db.setSettings(Map.of("autoBackup", Boolean.toString(enabled.isSelected()), "backupRetention", Integer.toString(count)));
                    ui.notify("Backup preferences saved.", "success");
                })));
    }

    private void openDataFolder() {
        try { new ProcessBuilder("explorer.exe", ui.database.getParent().toString()).start(); }
        catch (IOException | SecurityException e) {
            ui.log("Opening Windows data folder", e);
            ui.notify(Diagnostics.message(e), "error");
        }
    }

    private void backup() {
        var path = choose(true, "Save database backup", "guardian-" + LocalDate.now() + ".sqlite", "sqlite");
        if (path != null && Files.exists(path)) throw new IllegalArgumentException("Choose a new backup filename.");
        if (path != null) ui.background("Database backup saved.", () -> { DataFiles.backup(db, path); db.setSetting("lastBackup", Instant.now().toString()); return null; });
    }

    private void restore() {
        var path = choose(false, "Open database backup", "", "sqlite");
        if (path != null && ui.confirm("Replace the active database with the selected backup? CoinSense will keep a safety copy.")) {
            ui.background("Database restored. Reopen CoinSense to load the restored startup period.", () -> {
                DataFiles.restore(db, ui.database, path);
                return null;
            });
        }
    }

    void importLegacy() {
        var path = choose(false, "Select your original CoinSense file", "", "ser");
        YearMonth month = ui.month;
        if (path != null && ui.confirm("Import this trusted original CoinSense file into an empty ledger for " + month
                + "? Older tax preferences require re-entry using the supported assessment years.")) {
            ui.background("Legacy data imported. Your original file is still available.", () -> {
                LegacyImport.load(db, path, month);
                return null;
            });
        }
    }

    private void closeMonth() {
        YearMonth actual = ui.activeMonth();
        if (!ui.confirm("Close " + actual + " and start " + actual.plusMonths(1) + "?")) return;
        int[] p = ui.ledgerPages.allocation(actual);
        MonthlyClose.close(db, actual, p);
        ui.changeMonth(actual.plusMonths(1));
    }

    private void reset() {
        if (!ui.confirm("Delete all transactions, budgets, goals, and preferences? CoinSense will keep a safety backup.")) return;
        ui.background("Application data reset.", () -> {
            DataFiles.backup(db, ui.database.resolveSibling("before-reset-" + UUID.randomUUID() + ".sqlite"));
            db.run(c -> {
                for (String table : List.of("contribution", "goal", "entry", "skipped", "series", "budget", "month_close",
                        "legacy_history", "setting")) Ledger.update(c, "DELETE FROM " + table);
                Ledger.update(c, """
                    DELETE FROM category WHERE name NOT IN ('Salary','Allowance','Housing','Food','Transport',
                    'Other needs','Shopping','Entertainment','Other wants','Savings')
                    """);
                return null;
            });
            return null;
        });
    }

    private Path choose(boolean save, String title, String name, String extension) {
        var picker = new FileChooser();
        picker.setTitle(title);
        picker.getExtensionFilters().add(new FileChooser.ExtensionFilter(extension.toUpperCase(Locale.ROOT) + " file", "*." + extension));
        if (save) picker.setInitialFileName(name);
        else if (extension.equals("ser")) {
            Path home = Path.of(System.getProperty("user.home"));
            if (Files.isDirectory(home)) picker.setInitialDirectory(home.toFile());
            picker.setInitialFileName(".coinsense_state.ser");
        }
        var selected = save ? picker.showSaveDialog(ui.stage) : picker.showOpenDialog(ui.stage);
        return selected == null ? null : selected.toPath();
    }

}
