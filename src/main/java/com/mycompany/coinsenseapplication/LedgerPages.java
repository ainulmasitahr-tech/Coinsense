package com.mycompany.coinsenseapplication;

import static com.mycompany.coinsenseapplication.Workspace.*;
import static com.mycompany.coinsenseapplication.PageLayout.*;
import java.time.*;
import java.util.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.Node;
import javafx.beans.property.ReadOnlyObjectWrapper;

final class LedgerPages {
    private final Workspace ui;
    private final Ledger db;

    LedgerPages(Workspace ui) { this.ui = ui; db = ui.ledger; }

    void entries(boolean commitments) {
        DatePicker from = new DatePicker(ui.month.atDay(1));
        DatePicker to = new DatePicker(ui.month.atEndOfMonth());
        TextField search = new TextField();
        search.setPromptText(commitments ? "Search payments" : "Search transactions");
        search.setAccessibleText(search.getPromptText());
        var names = new ArrayList<>(List.of("All categories"));
        db.rows("SELECT name FROM category ORDER BY name").forEach(r -> names.add(r.text(0)));
        var category = combo(names, names.getFirst());
        var filters = new ToggleGroup();
        var modes = actions();
        var metrics = new VBox();
        var results = new VBox(8);
        var table = ui.entryTable(List.of());
        if (!commitments) {
            var options = new TableColumn<Ledger.Entry, Ledger.Entry>("Actions");
            options.setSortable(false);
            options.setMinWidth(60);
            options.setMaxWidth(70);
            options.setCellValueFactory(e -> new ReadOnlyObjectWrapper<>(e.getValue()));
            options.setCellFactory(c -> new TableCell<>() {
                @Override protected void updateItem(Ledger.Entry entry, boolean empty) {
                    super.updateItem(entry, empty);
                    setGraphic(empty || entry == null ? null : entryMenu(entry));
                }
            });
            table.getColumns().add(options);
            table.setPlaceholder(label("No transactions match this view. Add a transaction or adjust the filters.", "empty"));
            results.getChildren().add(table);
        }

        List<String> choices = commitments ? List.of("Upcoming", "Paid", "Overdue")
                : List.of("All", "Income", "Expenses", "Paid commitments");
        for (String choice : choices) {
            var tab = new ToggleButton(choice);
            tab.setUserData(choice);
            tab.setToggleGroup(filters);
            tab.getStyleClass().add("filter-tab");
            modes.getChildren().add(tab);
        }
        filters.selectToggle(filters.getToggles().getFirst());
        var periodEntries = javafx.collections.FXCollections.<Ledger.Entry>observableArrayList();
        Runnable updateView = () -> {
            String term = search.getText().strip().toLowerCase(Locale.ROOT);
            String current = (String) filters.getSelectedToggle().getUserData();
            var all = periodEntries.stream()
                    .filter(e -> commitments ? e.type().equals("Commitment") : !e.type().equals("Commitment") || e.paid())
                    .filter(e -> category.getValue().equals("All categories") || category.getValue().equals(e.category()))
                    .filter(e -> (e.name() + " " + e.category() + " " + e.notes()).toLowerCase(Locale.ROOT).contains(term))
                    .toList();
            for (Toggle toggle : filters.getToggles()) {
                String name = (String) toggle.getUserData();
                ((ToggleButton) toggle).setText(name + " (" + all.stream().filter(e -> matches(e, name)).count() + ")");
            }
            var shown = all.stream().filter(e -> matches(e, current)).toList();
            if (commitments) {
                long total = all.stream().mapToLong(Ledger.Entry::cents).sum();
                var cards = new ArrayList<Node>();
                shown.stream().sorted(Comparator.comparing(Ledger.Entry::date)).forEach(e -> cards.add(commitmentCard(e)));
                if (cards.isEmpty()) cards.add(card("No " + current.toLowerCase(Locale.ROOT) + " payments",
                        label("Review another tab, change the filters, or add a commitment.", "muted")));
                results.getChildren().setAll(cards);
                var monthly = db.month(ui.month);
                String ratio = monthly.income() == 0 ? "Add income to see your debt-to-income ratio"
                        : percent(monthly.commitments(), monthly.income()) + " of monthly gross income scheduled";
                metrics.getChildren().setAll(ui.metric("Scheduled in filtered period", ui.money(total), ratio, "gold"));
            } else {
                long income = all.stream().filter(e -> e.type().equals("Income")).mapToLong(Ledger.Entry::cents).sum();
                long expenses = all.stream().filter(e -> !e.type().equals("Income")).mapToLong(Ledger.Entry::cents).sum();
                metrics.getChildren().setAll(tiles(ui.content, 168, 3,
                        ui.metric("Income", ui.money(income), "Filtered period", "mint"),
                        ui.metric("Expenses", ui.money(expenses), "Includes paid commitments", "coral"),
                        ui.metric("Net cash flow", ui.money(income - expenses), "Income less expenses", "blue")));
                table.getItems().setAll(shown);
                table.sort();
                table.setPrefHeight(Math.min(510, 76 + Math.max(3, shown.size()) * 39));
            }
        };
        Runnable apply = () -> {
            LocalDate start = requireDate(from);
            LocalDate end = requireDate(to);
            if (end.isBefore(start)) throw new IllegalArgumentException("End date must follow start date.");
            db.generate(YearMonth.from(end));
            periodEntries.setAll(db.entries(start, end));
            updateView.run();
        };
        filters.selectedToggleProperty().addListener((obs, old, selected) -> {
            if (selected == null) { filters.selectToggle(old); return; }
            ui.safe(updateView);
        });
        search.textProperty().addListener((obs, old, value) -> ui.safe(updateView));
        var advanced = disclosure("Date and category filters",
                actions(field("From", from), field("Through", to), field("Category", category), ui.button("Apply filters", apply)));
        var section = card(commitments ? "Payment schedule" : "Transaction ledger", modes, search, advanced, results);
        ui.content.getChildren().addAll(pageHeader(commitments
                ? "Track upcoming payments and reconcile paid commitments."
                : "Find and manage recorded income and expenses.",
                ui.primary(commitments ? "+ Add commitment" : "+ Add transaction", () -> editor(null, commitments))),
                metrics, section);
        apply.run();
    }

    private static boolean matches(Ledger.Entry entry, String filter) {
        return switch (filter) {
            case "Income" -> entry.type().equals("Income");
            case "Expenses" -> !entry.type().equals("Income");
            case "Paid commitments" -> entry.type().equals("Commitment") && entry.paid();
            case "Paid" -> entry.paid();
            case "Upcoming" -> !entry.paid() && !entry.date().isBefore(LocalDate.now());
            case "Overdue" -> !entry.paid() && entry.date().isBefore(LocalDate.now());
            default -> true;
        };
    }

    private HBox commitmentCard(Ledger.Entry entry) {
        var detail = new VBox(4, label(entry.name(), "field-label"),
                label(entry.category() + "  ·  Due " + ui.date(entry.date()), "muted"));
        HBox.setHgrow(detail, Priority.ALWAYS);
        var controls = actions(label(ui.money(entry.cents()), "field-label"));
        if (!entry.paid()) controls.getChildren().add(ui.primary("Mark as paid", () -> markPaid(entry, true)));
        controls.getChildren().add(entryMenu(entry));
        var card = row(symbol(entry.category()), detail, controls);
        card.getStyleClass().addAll("card", "payment-card");
        return card;
    }

    private void markPaid(Ledger.Entry entry, boolean paid) {
        changePayment(entry.id(), !paid, paid);
        ui.refresh();
        ui.notify(paid ? "Commitment marked paid." : "Commitment marked unpaid.", "success", () -> {
            changePayment(entry.id(), paid, !paid);
            ui.refresh();
            ui.notify("Payment status restored.", "info");
        });
    }

    private void changePayment(long id, boolean expected, boolean paid) {
        int changed = db.run(c -> Ledger.update(c, "UPDATE entry SET paid=? WHERE id=? AND type='Commitment' AND paid=?",
                paid ? 1 : 0, id, expected ? 1 : 0));
        if (changed != 1) throw new IllegalArgumentException("This payment has already changed.");
    }

    private MenuButton entryMenu(Ledger.Entry entry) {
        var menu = more("Actions for " + entry.name(), option(ui, "Edit", () -> editor(entry, entry.type().equals("Commitment"))));
        if (entry.type().equals("Commitment") && entry.paid()) {
            menu.getItems().add(option(ui, "Mark as unpaid", () -> markPaid(entry, false)));
        }
        if (entry.series() != 0) menu.getItems().addAll(option(ui, "Edit future occurrences", () -> editSeries(entry)),
                option(ui, "Stop future occurrences", () -> stopSeries(entry)));
        menu.getItems().add(option(ui, "Delete", () -> {
            if (ui.confirm("Delete “" + entry.name() + "” for " + ui.date(entry.date()) + "?")) {
                db.delete(entry, false);
                ui.refresh();
                ui.notify("Record deleted.", "success");
            }
        }));
        return menu;
    }

    private void stopSeries(Ledger.Entry entry) {
        if (!ui.confirm("Stop future occurrences and keep this record?")) return;
        db.run(c -> {
            Ledger.update(c, "UPDATE series SET stop=CASE WHEN stop IS NULL OR stop>? THEN ? ELSE stop END WHERE id=?",
                    entry.date().toString(), entry.date().toString(), entry.series());
            Ledger.update(c, "DELETE FROM entry WHERE series=? AND day>? AND paid=0", entry.series(), entry.date().toString());
            return null;
        });
        ui.refresh();
    }

    void editor(Ledger.Entry original, boolean commitment) {
        LocalDate defaultDay = ui.month.equals(YearMonth.now()) ? LocalDate.now() : ui.month.atDay(1);
        var name = new TextField(original == null ? "" : original.name());
        var amount = new TextField(original == null ? "" : Finance.decimal(original.cents()));
        var allowance = new TextField("0");
        var notes = new TextArea(original == null ? "" : original.notes());
        notes.setPrefRowCount(2);
        var day = new DatePicker(original == null ? defaultDay : original.date());
        var end = new DatePicker();
        end.setPromptText("No end date");
        var types = new ToggleGroup();
        var income = new RadioButton("Income");
        var expense = new RadioButton("Expense");
        income.setToggleGroup(types);
        expense.setToggleGroup(types);
        expense.setSelected(true);
        var typeChoices = actions(income, expense);
        visible(typeChoices, original == null && !commitment);
        var category = new ComboBox<String>();
        var payroll = new CheckBox("Record salary and allowance together");
        var description = validatedField("Description", name, () -> required(name.getText()));
        var amountField = validatedField("Amount", amount, () -> Finance.positive(amount.getText()));
        var categoryField = field("Category", category);
        var salary = new TextField("0");
        var payrollFields = new VBox(9, validatedField("Taxable salary", salary, () -> Finance.cents(salary.getText())),
                validatedField("Non-taxable allowance", allowance, () -> Finance.cents(allowance.getText())));
        var repeat = new CheckBox("Recurring monthly");
        visible(repeat, original == null);
        var recurrence = field("End date (optional)", end);
        visible(recurrence, false);
        repeat.selectedProperty().addListener((obs, old, value) -> visible(recurrence, value));
        var paid = new CheckBox("Payment recorded");
        paid.setSelected(original != null && original.paid());
        visible(paid, commitment);
        if (original != null && original.series() != 0) day.setDisable(true);
        java.util.function.Supplier<String> type = () -> original != null ? original.type() : commitment ? "Commitment"
                : income.isSelected() ? "Income" : "Expense";
        Runnable mode = () -> {
            boolean isIncome = type.get().equals("Income");
            boolean combined = original == null && isIncome && payroll.isSelected();
            visible(payroll, original == null && isIncome);
            visible(payrollFields, combined);
            visible(description, !combined);
            visible(amountField, !combined);
            visible(categoryField, !combined);
        };
        Runnable load = () -> {
            category.getItems().setAll(db.rows("SELECT name FROM category WHERE (bucket='Income')=? ORDER BY name",
                    type.get().equals("Income") ? 1 : 0).stream().map(r -> r.text(0)).toList());
            category.getSelectionModel().selectFirst();
            mode.run();
        };
        load.run();
        if (original != null) category.setValue(original.category());
        types.selectedToggleProperty().addListener((obs, old, selected) -> ui.safe(load));
        payroll.selectedProperty().addListener((obs, old, value) -> mode.run());
        String title = original != null ? "Edit occurrence" : commitment ? "Add commitment" : "Add transaction";
        ui.form(title, commitment ? "Save commitment" : "Save transaction", () -> {
            if (notes.getText().length() > 2000) throw new IllegalArgumentException("Notes can contain up to 2,000 characters.");
            LocalDate date = requireDate(day);
            LocalDate stop = repeat.isSelected() && !end.getEditor().getText().isBlank() ? requireDate(end) : null;
            if (stop != null && stop.isBefore(date)) throw new IllegalArgumentException("The recurrence end date must be on or after the first date.");
            boolean combined = original == null && type.get().equals("Income") && payroll.isSelected();
            if (combined) {
                recordPayroll(Finance.cents(salary.getText()), Finance.cents(allowance.getText()),
                        date, repeat.isSelected(), stop, notes.getText().strip());
            } else {
                if (category.getValue() == null) throw new IllegalArgumentException("Choose a category.");
                var entry = new Ledger.Entry(original == null ? 0 : original.id(), required(name.getText()),
                        type.get(), category.getValue(), Finance.positive(amount.getText()), date,
                        notes.getText().strip(), paid.isSelected(), original == null ? 0 : original.series());
                if (original == null) db.add(entry, repeat.isSelected(), stop);
                else db.edit(entry);
            }
        }, typeChoices, payroll, amountField, description, categoryField, payrollFields, validatedField("Date", day, () -> requireDate(day)),
                paid, repeat, recurrence, field("Notes (optional)", notes));
    }

    private void editSeries(Ledger.Entry current) {
        if (current.series() == 0) throw new IllegalArgumentException("Select a recurring record.");
        var series = db.rows("SELECT name,cents,notes,COALESCE(stop,'') FROM series WHERE id=?", current.series()).getFirst();
        if (!series.text(3).isBlank() && !LocalDate.parse(series.text(3)).isAfter(LocalDate.now())) {
            throw new IllegalArgumentException("This recurrence has ended.");
        }
        var name = new TextField(series.text(0));
        var amount = new TextField(Finance.decimal(series.number(1)));
        var notes = new TextField(series.text(2));
        ui.form("Edit future occurrences", () -> {
            String title = required(name.getText());
            long cents = Finance.positive(amount.getText());
            String detail = notes.getText().strip();
            if (detail.length() > 2000) throw new IllegalArgumentException("Notes can contain up to 2,000 characters.");
            db.run(c -> {
                Ledger.update(c, "UPDATE series SET name=?,cents=?,notes=? WHERE id=?", title, cents, detail, current.series());
                Ledger.update(c, "UPDATE entry SET name=?,cents=?,notes=? WHERE series=? AND day>? AND paid=0",
                        title, cents, detail, current.series(), LocalDate.now().toString());
                return null;
            });
        }, field("Description", name), field("Amount", amount), field("Notes", notes));
    }

    private void recordPayroll(long salary, long allowance, LocalDate date, boolean recurring, LocalDate stop, String notes) {
        if (salary + allowance == 0) throw new IllegalArgumentException("Enter salary or allowance greater than zero.");
        db.run(c -> {
            for (var item : Map.of("Salary", salary, "Allowance", allowance).entrySet()) {
                if (item.getValue() == 0) continue;
                db.add(c, new Ledger.Entry(0, item.getKey(), "Income", item.getKey(), item.getValue(),
                        date, notes, false, 0), recurring, stop);
            }
            return null;
        });
    }

    void category() {
        TextField name = new TextField();
        var bucket = combo(List.of("Needs", "Wants", "Savings", "Income"), "Needs");
        ui.form("New category", () -> {
            String value = required(name.getText());
            if (!db.rows("SELECT 1 FROM category WHERE name=?", value).isEmpty()) {
                throw new IllegalArgumentException("That category already exists.");
            }
            db.write("INSERT INTO category VALUES (?,?)", value, bucket.getValue());
        }, validatedField("Category name", name, () -> Validation.text(name.getText(), "Category name", 120, true)),
                field("Budget group", bucket));
    }

    int[] allocation(YearMonth month) {
        var saved = db.rows("SELECT needs,wants,savings FROM month_close WHERE month=?", month.toString());
        if (!saved.isEmpty()) {
            var p = saved.getFirst();
            return new int[]{(int) p.number(0), (int) p.number(1), (int) p.number(2)};
        }
        return defaultAllocation();
    }

    private int[] defaultAllocation() {
        String[] values = db.setting("allocation", "50/30/20").split("/");
        try {
            int[] result = Arrays.stream(values).mapToInt(Integer::parseInt).toArray();
            if (result.length != 3) return new int[]{50, 30, 20};
            Finance.allocate(0, result[0], result[1], result[2]);
            return result;
        } catch (IllegalArgumentException invalid) { return new int[]{50, 30, 20}; }
    }

    void editAllocation() {
        int[] p = defaultAllocation();
        TextField needs = new TextField(Integer.toString(p[0]));
        TextField wants = new TextField(Integer.toString(p[1]));
        TextField savings = new TextField(Integer.toString(p[2]));
        ui.form("Default budgeting percentages", () -> {
            int n = whole(needs.getText(), "Needs");
            int w = whole(wants.getText(), "Wants");
            int s = whole(savings.getText(), "Savings");
            Finance.allocate(0, n, w, s);
            db.setSetting("allocation", n + "/" + w + "/" + s);
        }, field("Needs %", needs), field("Wants %", wants), field("Savings %", savings));
    }

    static int whole(String value, String name) {
        try { return Integer.parseInt(value.strip()); }
        catch (NumberFormatException e) { throw new IllegalArgumentException(name + " must be a whole number."); }
    }

    record Limit(String category, long base, long limit, long spent, long previous, boolean rollover) {}

    List<Limit> limits(YearMonth month) {
        var result = new ArrayList<Limit>();
        var histories = new LinkedHashMap<String, List<Ledger.Row>>();
        for (var r : db.rows("SELECT month,category,cap,roll FROM budget WHERE month<=? ORDER BY month",
                month.toString())) histories.computeIfAbsent(r.text(1), key -> new ArrayList<>()).add(r);
        if (histories.isEmpty()) return result;
        Map<String, Map<String, Long>> spending = new HashMap<>();
        for (var r : db.rows("""
                SELECT category,substr(day,1,7),SUM(cents) FROM entry
                WHERE day<=? AND (type='Expense' OR (type='Commitment' AND paid=1))
                GROUP BY category,substr(day,1,7)
                """, month.atEndOfMonth().toString())) {
            spending.computeIfAbsent(r.text(0), key -> new HashMap<>()).put(r.text(1), r.number(2));
        }
        histories.forEach((category, history) -> {
            Map<String, Long> usage = spending.getOrDefault(category, Map.of());
            long carry = 0;
            YearMonth last = null;
            for (var r : history) {
                YearMonth current = YearMonth.parse(r.text(0));
                if (last == null || !last.plusMonths(1).equals(current)) carry = 0;
                long base = r.number(2);
                long effective = base + carry;
                long spent = usage.getOrDefault(current.toString(), 0L);
                if (current.equals(month)) result.add(new Limit(category, base, effective, spent,
                        usage.getOrDefault(current.minusMonths(1).toString(), 0L), r.number(3) == 1));
                carry = r.number(3) == 1 ? Math.max(0, effective - spent) : 0;
                last = current;
            }
            if (last != null && last.plusMonths(1).equals(month) && carry > 0) {
                result.add(new Limit(category, 0, carry, usage.getOrDefault(month.toString(), 0L),
                        usage.getOrDefault(last.toString(), 0L), false));
            }
        });
        return result;
    }

    void budgets() {
        int[] p = allocation(ui.month);
        var m = db.month(ui.month);
        long tax = Math.max(0, ui.taxEstimate(m));
        long base = Math.max(0, m.income() - tax);
        long[] caps = Finance.allocate(base, p[0], p[1], p[2]);
        long needs = 0;
        long wants = 0;
        long savingsSpending = 0;
        for (var r : db.rows("""
            SELECT c.bucket,SUM(e.cents) FROM entry e JOIN category c ON c.name=e.category
            WHERE e.day BETWEEN ? AND ? AND (e.type='Expense' OR (e.type='Commitment' AND e.paid=1))
            GROUP BY c.bucket
            """, ui.month.atDay(1).toString(), ui.month.atEndOfMonth().toString())) {
            switch (r.text(0)) {
                case "Needs" -> needs = r.number(1);
                case "Wants" -> wants = r.number(1);
                case "Savings" -> savingsSpending = r.number(1);
                default -> { }
            }
        }
        var allocation = disclosure("Income allocation and default split", card("Needs / Wants / Savings",
                label("Allocation base is monthly income less configured estimated tax.", "muted"),
                tiles(ui.content, 220, 3, budgetCard("Needs (" + p[0] + "%)", needs, caps[0], "mint"),
                        budgetCard("Wants (" + p[1] + "%)", wants, caps[1], "coral"),
                        budgetCard("Savings (" + p[2] + "%)", Math.max(0, m.netTransfers() + savingsSpending), caps[2], "plum")),
                ui.button("Change default split", this::editAllocation)));
        var limitCards = new ArrayList<Node>();
        String[] tones = {"mint", "coral", "blue", "plum", "gold"};
        for (Limit limit : limits(ui.month)) {
            var panel = budgetCard(limit.category, limit.spent, limit.limit, tones[limitCards.size() % tones.length]);
            panel.getChildren().add(actions(label(ui.delta(limit.spent - limit.previous), "muted"),
                    more("Actions for " + limit.category, option(ui, "Edit budget", () -> editLimit(limit)),
                            option(ui, "Remove budget", () -> {
                                if (ui.confirm("Remove the selected month's category limit?")) {
                                    db.write("DELETE FROM budget WHERE month=? AND category=?", ui.month.toString(), limit.category);
                                    ui.refresh();
                                }
                            }))));
            limitCards.add(panel);
        }
        var history = db.rows("SELECT month,category,cap,roll FROM budget ORDER BY month DESC,category");
        ui.content.getChildren().addAll(pageHeader("Set limits and compare spending against this month’s allocations.",
                ui.primary("+ Create budget", () -> editLimit(null)), ui.button("New category", this::category)),
                limitCards.isEmpty() ? card("No category budgets yet",
                        label("Create a budget to track how much remains in a spending category.", "muted"))
                        : tiles(ui.content, 226, 3, limitCards.toArray(Node[]::new)),
                allocation, disclosure("Budget history", table(history,
                        column("Month", r -> r.text(0)), column("Category", r -> r.text(1)),
                        column("Base limit", r -> ui.money(r.number(2))), column("Rollover", r -> r.number(3) == 1 ? "On" : "Off"))));
    }
    private VBox budgetCard(String name, long spent, long limit, String tone) {
        boolean exceeded = spent > limit;
        boolean approaching = !exceeded && limit > 0 && Finance.ratio(spent, limit) >= .8;
        String state = exceeded ? "Over by " + ui.money(spent - limit)
                : (approaching ? "Near limit  ·  " : "") + ui.money(limit - spent) + " remaining";
        var bar = progress(spent, limit);
        if (exceeded) bar.setProgress(1);
        if (exceeded || approaching) bar.getStyleClass().add(exceeded ? "over-limit" : "near-limit");
        var panel = card(name, label(ui.money(spent) + " spent of " + ui.money(limit), "field-label"),
                bar, label(percent(spent, limit) + "  ·  " + state, exceeded ? "form-error" : approaching ? "budget-warning" : "muted"));
        panel.getStyleClass().addAll("metric", "tone-" + tone);
        return panel;
    }

    private void editLimit(Limit limit) {
        List<String> names = db.rows("SELECT name FROM category WHERE bucket<>'Income' ORDER BY name")
                .stream().map(r -> r.text(0)).toList();
        var category = combo(names, limit == null ? names.getFirst() : limit.category);
        category.setDisable(limit != null);
        TextField value = new TextField(limit == null ? "" : Finance.decimal(limit.base));
        CheckBox roll = new CheckBox("Carry unused funds into the next month");
        roll.setSelected(limit != null && limit.rollover);
        ui.form("Monthly category limit", () -> {
            db.write("""
                INSERT INTO budget VALUES (?,?,?,?) ON CONFLICT(month,category)
                DO UPDATE SET cap=excluded.cap,roll=excluded.roll
                """, ui.month.toString(), category.getValue(), Finance.cents(value.getText()), roll.isSelected() ? 1 : 0);
        }, field("Category", category), validatedField("Limit", value, () -> Finance.cents(value.getText())), roll);
    }

    void goals() {
        var balances = db.rows("""
            SELECT g.id,g.name,g.target,g.deadline,g.complete,COALESCE(SUM(c.cents),0)
            FROM goal g LEFT JOIN contribution c ON g.id=c.goal WHERE g.archived=0 GROUP BY g.id ORDER BY g.complete,g.deadline
            """);
        ui.content.getChildren().add(pageHeader("Set a target and move money toward the things you’re saving for.",
                ui.primary("+ New goal", () -> goalEditor(null))));
        if (balances.isEmpty()) ui.content.getChildren().add(card("Your savings goals",
                label("Set a target and log transfers as you make progress.", "empty")));
        for (var r : balances) {
            long id = r.number(0);
            long saved = r.number(5);
            long target = r.number(2);
            LocalDate today = LocalDate.now();
            LocalDate deadline = LocalDate.parse(r.text(3));
            long monthly = Finance.required(target, saved, today, deadline);
            long pace = Finance.divide(db.rows("""
                SELECT COALESCE(SUM(cents),0) FROM contribution WHERE goal=? AND opening=0 AND day>=? AND day<=?
                """, id, YearMonth.now().minusMonths(3).atDay(1).toString(),
                    YearMonth.now().atDay(1).minusDays(1).toString()).getFirst().number(0), 3);
            long monthsToTarget = pace <= 0 || saved >= target ? 0 : (target - saved + pace - 1) / pace;
            String projection = saved >= target ? "Target reached"
                    : pace <= 0 ? "Projection needs a positive three-month net contribution"
                    : monthsToTarget > 1200 ? "Over 100 years at the recent contribution pace"
                    : "Estimated completion: " + YearMonth.now().plusMonths(monthsToTarget);
            var menu = more("Actions for " + r.text(1), option(ui, "Withdraw", () -> contribution(id, true)),
                    option(ui, "Edit goal", () -> goalEditor(r)),
                    option(ui, r.number(4) == 1 ? "Reopen" : "Mark completed", () -> {
                        if (r.number(4) == 0 && saved < target) throw new IllegalArgumentException("Reach the target before completing this goal.");
                        db.write("UPDATE goal SET complete=? WHERE id=?", 1 - r.number(4), id);
                        ui.refresh();
                    }), option(ui, "Remove goal", () -> {
                        if (saved != 0) throw new IllegalArgumentException("Withdraw the remaining balance before removing this goal.");
                        if (ui.confirm("Remove this goal from active goals? Its transfer history will be kept.")) {
                            db.write("UPDATE goal SET archived=1 WHERE id=?", id);
                            ui.refresh();
                        }
                    }));
            var details = new VBox(6, row(symbol(r.text(1)), label(ui.money(saved) + " of " + ui.money(target), "field-label")),
                    progress(saved, target), label(percent(saved, target) + "  ·  Target " + ui.date(deadline)
                            + (r.number(4) == 1 ? "  ·  Completed" : ""), "muted"),
                    label(ui.money(monthly) + " per month required  ·  " + projection, "muted"));
            HBox.setHgrow(details, Priority.ALWAYS);
            var panel = card(r.text(1), details, actions(ui.primary("Add contribution", () -> contribution(id, false)), menu));
            panel.getStyleClass().addAll("metric", "tone-plum");
            ui.content.getChildren().add(panel);
        }
        var history = db.rows("""
            SELECT g.name,c.day,c.cents,c.opening FROM contribution c JOIN goal g ON g.id=c.goal ORDER BY c.day DESC,c.id DESC
            """);
        ui.content.getChildren().add(disclosure("Contribution history", table(history,
                column("Goal", r -> r.text(0)), column("Date", r -> ui.date(LocalDate.parse(r.text(1)))),
                column("Amount", r -> ui.money(r.number(2))),
                column("Type", r -> r.number(3) == 1 ? "Opening balance" : r.number(2) > 0 ? "Contribution" : "Withdrawal"))));
    }

    private void contribution(long id, boolean withdrawal) {
        TextField amount = new TextField();
        DatePicker date = new DatePicker(LocalDate.now());
        ui.form(withdrawal ? "Withdraw savings" : "Contribute savings", () -> {
            LocalDate when = requireDate(date);
            if (when.isAfter(LocalDate.now())) throw new IllegalArgumentException("Use today's date or an earlier date.");
            db.transfer(id, when, Finance.positive(amount.getText()) * (withdrawal ? -1 : 1));
        }, validatedField("Amount", amount, () -> Finance.positive(amount.getText())),
                validatedField("Transfer date", date, () -> requireDate(date)));
    }

    private void goalEditor(Ledger.Row r) {
        TextField name = new TextField(r == null ? "" : r.text(1));
        TextField target = new TextField(r == null ? "" : Finance.decimal(r.number(2)));
        DatePicker deadline = new DatePicker(r == null ? LocalDate.now().plusMonths(6) : LocalDate.parse(r.text(3)));
        ui.form(r == null ? "Create savings goal" : "Edit savings goal", () -> {
            String n = required(name.getText());
            long amount = Finance.positive(target.getText());
            String date = requireDate(deadline).toString();
            if (r == null) db.write("INSERT INTO goal(name,target,deadline) VALUES (?,?,?)", n, amount, date);
            else db.write("UPDATE goal SET name=?,target=?,deadline=?,complete=? WHERE id=?", n, amount, date,
                    amount > r.number(5) ? 0 : r.number(4), r.number(0));
        }, validatedField("Goal name", name, () -> Validation.text(name.getText(), "Goal name", 120, true)),
                validatedField("Target amount", target, () -> Finance.positive(target.getText())),
                validatedField("Target date", deadline, () -> requireDate(deadline)));
    }

}
