package com.mycompany.coinsenseapplication;

import java.nio.file.*;
import java.time.*;
import java.time.format.*;
import java.util.*;
import java.util.function.Function;
import javafx.animation.FadeTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.chart.*;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.stage.Stage;
import javafx.util.Duration;

final class Workspace {
    final Ledger ledger;
    final Path database;
    final Stage stage;
    final Tax tax = new Tax();
    final BorderPane root = new BorderPane();
    final VBox sidebar = new VBox(4);
    private final ScrollPane navigationScroll = new ScrollPane(sidebar);
    final VBox content = new VBox(18);
    final Label title = label("", "heading");
    final Label period = label("", "muted");
    final ScrollPane scroll = new ScrollPane(content);
    final Map<String, Button> navigation = new LinkedHashMap<>();
    final LedgerPages ledgerPages;
    final PlannerPages planner;
    final ManagementPages management;
    YearMonth month;
    String page = "Welcome";
    boolean collapsed;
    private boolean dark;
    private final Button themeSwitch = new Button();
    private final javafx.animation.PauseTransition toastTimer = new javafx.animation.PauseTransition(Duration.seconds(5));
    private java.util.concurrent.Executor executor = task -> {
        var thread = new Thread(task, "coinsense-test-worker");
        thread.setDaemon(true);
        thread.start();
    };
    private Diagnostics diagnostics;
    private boolean busy;
    private boolean privateOverview;
    private String currency = "RM";
    private String datePattern = "dd MMM yyyy";

    Workspace(Stage stage, Ledger ledger, Path database) {
        this.stage = stage;
        this.ledger = ledger;
        this.database = database;
        this.month = activeMonth();
        collapsed = Boolean.parseBoolean(ledger.setting("sidebarCollapsed", "false"));
        privateOverview = Boolean.parseBoolean(ledger.setting("dashboardPrivacy", "false"));
        ledgerPages = new LedgerPages(this);
        planner = new PlannerPages(this);
        management = new ManagementPages(this);
        sidebar.getStyleClass().add("sidebar");
        navigationScroll.getStyleClass().add("navigation-scroll");
        navigationScroll.setFitToWidth(true);
        navigationScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        root.setLeft(navigationScroll);
        content.getStyleClass().add("page");
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        root.setCenter(scroll);
        Button collapse = button("☰", () -> { collapsed = !collapsed; drawSidebar(); });
        collapse.setAccessibleText("Toggle navigation");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        themeSwitch.getStyleClass().add("theme-switch");
        themeSwitch.setOnAction(event -> safe(() -> {
            ledger.setSetting("theme", dark ? "Light" : "Dark");
            theme();
            refresh();
        }));
        HBox toolbar = row(collapse, title, spacer, period,
                button("‹", () -> changeMonth(month.minusMonths(1))),
                button("›", () -> changeMonth(month.plusMonths(1))),
                button("Select month", this::chooseMonth), themeSwitch);
        toolbar.getStyleClass().add("toolbar");
        root.setTop(toolbar);
        theme();
    }

    String themePreference() {
        return ledger.setting("theme", "Light").equals("Dark") ? "Dark" : "Light";
    }

    void theme() {
        dark = themePreference().equals("Dark");
        root.pseudoClassStateChanged(PseudoClass.getPseudoClass("dark"), dark);
        themeSwitch.setText(dark ? "☀" : "☾");
        themeSwitch.setAccessibleText(dark ? "Switch to light theme" : "Switch to dark theme");
        themeSwitch.setTooltip(new Tooltip(themeSwitch.getAccessibleText()));
        drawSidebar();
    }

    private Node brand(String variant, double width) {
        var resource = getClass().getResource("/branding/coinsense-transparent-" + variant + ".png");
        if (resource == null) return label("CoinSense Guardian", "");
        var view = new javafx.scene.image.ImageView(new javafx.scene.image.Image(resource.toExternalForm()));
        if (variant.startsWith("horizontal")) {
            view.setViewport(new javafx.geometry.Rectangle2D(0, 0, 730, 250));
        }
        view.setFitWidth(width);
        view.setPreserveRatio(true);
        view.setSmooth(true);
        view.setAccessibleText("CoinSense Guardian");
        return view;
    }

    private void drawSidebar() {
        String scheme = dark ? "dark" : "light";
        var identity = new StackPane(brand(collapsed ? "icon" : "horizontal-" + scheme, collapsed ? 35 : 178));
        identity.getStyleClass().add("sidebar-brand");
        identity.setAlignment(collapsed ? Pos.CENTER : Pos.CENTER_LEFT);
        sidebar.getChildren().setAll(identity);
        String[] names = {"Welcome", "Overview", "Transactions", "Commitments", "Budgets",
                "Savings goals", "Tax estimate", "Crisis simulator", "Loan calculator", "Reports", "Settings"};
        String[] icons = {"⌂", "▦", "⇄", "◷", "◫", "◎", "%", "◇", "≋", "▤", "⚙"};
        navigation.clear();
        for (int i = 0; i < names.length; i++) {
            String name = names[i];
            Button item = button(collapsed ? "" : name, () -> open(name));
            item.setGraphic(label(icons[i], "nav-glyph"));
            item.setAccessibleText(name);
            item.setTooltip(new Tooltip(name));
            item.getStyleClass().add("nav");
            item.setMaxWidth(Double.MAX_VALUE);
            navigation.put(name, item);
            sidebar.getChildren().add(item);
        }
        navigationScroll.setPrefWidth(collapsed ? 65 : 205);
        selectNavigation();
    }

    private void selectNavigation() {
        navigation.forEach((name, item) -> item.pseudoClassStateChanged(PseudoClass.getPseudoClass("selected"), page.equals(name)));
    }

    void open(String next) {
        safe(() -> {
            page = next;
            refresh();
            scroll.setVvalue(0);
            FadeTransition fade = new FadeTransition(Duration.millis(120), content);
            fade.setFromValue(.76);
            fade.setToValue(1);
            fade.play();
        });
    }

    void refresh() {
        privateOverview = Boolean.parseBoolean(ledger.setting("dashboardPrivacy", "false"));
        currency = preference("currency", "RM", "MYR");
        datePattern = preference("dateFormat", "dd MMM yyyy", "dd/MM/yyyy", "yyyy-MM-dd");
        ledger.generate(month.isAfter(YearMonth.now()) ? month : YearMonth.now());
        selectNavigation();
        title.setText(page);
        period.setText(month.format(DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH)));
        content.getChildren().clear();
        switch (page) {
            case "Welcome" -> welcome();
            case "Overview" -> overview();
            case "Transactions" -> ledgerPages.entries(false);
            case "Commitments" -> ledgerPages.entries(true);
            case "Budgets" -> ledgerPages.budgets();
            case "Savings goals" -> ledgerPages.goals();
            case "Tax estimate" -> planner.taxPage();
            case "Crisis simulator" -> planner.crisis();
            case "Loan calculator" -> planner.loan();
            case "Reports" -> management.reports();
            case "Settings" -> management.settings();
            default -> throw new IllegalArgumentException("Unknown page.");
        }
    }

    private void chooseMonth() {
        DatePicker date = new DatePicker(month.atDay(1));
        form("Select reporting month", () -> changeMonth(YearMonth.from(requireDate(date))), field("Choose any date in the month", date));
    }

    void changeMonth(YearMonth target) {
        if (target.getYear() < 1900 || target.getYear() > 2100) {
            throw new IllegalArgumentException("Choose a month between 1900 and 2100.");
        }
        month = target;
        refresh();
    }

    private void welcome() {
        var intro = card("Make room for your next goal",
                label("See what comes in, what’s due, and what you can set aside.", "muted"),
                actions(primary("Open financial overview", () -> {
                    ledger.setSetting("welcome", "seen");
                    open("Overview");
                }), button("Import previous CoinSense data", management::importLegacy)));
        intro.getStyleClass().add("welcome-copy");
        intro.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(intro, Priority.ALWAYS);
        var identity = new StackPane(brand(dark ? "dark" : "light", 245));
        identity.getStyleClass().add("welcome-identity");
        var layout = row(intro, identity);
        layout.getStyleClass().add("welcome");
        content.getChildren().add(layout);
    }

    private HBox balanceBanner(Ledger.Month value, Ledger.Month previous) {
        var balance = new VBox(5, label("Available balance", "balance-label"),
                label(money(value.available()), "balance-amount"),
                label(comparison(previous, value.available() - previous.available()), "balance-detail"));
        var emblem = new StackPane(brand("icon", 80));
        emblem.getStyleClass().add("balance-mark");
        var flow = new VBox(5, label("Monthly cash flow", "balance-label"),
                label(money(value.income() - value.expenses()), "balance-flow"));
        flow.getStyleClass().add("balance-flow-box");
        var banner = row(balance, flow, emblem);
        HBox.setHgrow(balance, Priority.ALWAYS);
        banner.getStyleClass().add("balance-banner");
        return banner;
    }

    private void overview() {
        var privacy = button(privateOverview ? "Show amounts" : "Hide amounts", () -> {
            ledger.setSetting("dashboardPrivacy", Boolean.toString(!privateOverview));
            privateOverview = !privateOverview;
            refresh();
        });
        content.getChildren().add(PageLayout.pageHeader("Review your balance, spending and upcoming payments.",
                primary("+ Add transaction", () -> ledgerPages.editor(null, false)), privacy));
        if (privateOverview) {
            content.getChildren().add(card("Dashboard amounts hidden", label("Select Show amounts to reveal your dashboard.", "muted")));
            return;
        }
        Ledger.Month m = ledger.month(month);
        Ledger.Month last = ledger.month(month.minusMonths(1));
        long taxEstimate = taxEstimate(m);
        int score = Finance.health(m, essential(month));
        TilePane metrics = new TilePane(12, 12);
        metrics.setPrefColumns(3);
        metrics.prefTileWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
                () -> Math.max(0, Math.floor((metrics.getWidth() - 24) / 3)), metrics.widthProperty()));
        metrics.getChildren().addAll(metric("Monthly income", money(m.income()), comparison(last, m.income() - last.income()), "mint"),
                metric("Monthly expenses", money(m.expenses()), comparison(last, m.expenses() - last.expenses()), "coral"),
                metric("Total commitments", money(m.commitments()), "Due in the selected month", "gold"),
                metric("Total savings", money(m.savings()), "Across all savings goals", "plum"),
                metric("Estimated monthly tax", taxEstimate < 0 ? "Unavailable" : money(taxEstimate),
                        taxEstimate < 0 ? "Assessment year requires configuration" : "Based on annualised taxable income", "gold"),
                metric("Financial health", score < 0 ? "—" : score + " / 100", "Surplus, buffer and debt", "blue"));
        HBox charts = row(card("Income and expenses", cashChart()), card("Spending by category", spendingChart()));
        charts.getStyleClass().add("chart-row");
        charts.getChildren().forEach(node -> HBox.setHgrow(node, Priority.ALWAYS));
        VBox goals = card("Savings progress");
        for (var r : ledger.rows("""
            SELECT g.name,g.target,COALESCE(SUM(c.cents),0) FROM goal g LEFT JOIN contribution c
            ON g.id=c.goal AND c.day<=? WHERE g.archived=0 GROUP BY g.id ORDER BY g.complete,g.deadline LIMIT 4
            """, month.atEndOfMonth().toString())) {
            goals.getChildren().addAll(label(r.text(0) + "   " + money(r.number(2)) + " / " + money(r.number(1)), ""),
                    progress(r.number(2), r.number(1)));
        }
        if (goals.getChildren().size() == 1) goals.getChildren().add(label("Create a goal to track your savings.", "muted"));
        goals.getChildren().add(button("Manage goals", () -> open("Savings goals")));
        var entries = ledger.entries(month.atDay(1), month.atEndOfMonth());
        var recent = entryTable(entries.stream().filter(e -> !e.type().equals("Commitment") || e.paid()).limit(6).toList());
        var upcoming = entryTable(entries.stream().filter(e -> e.type().equals("Commitment") && !e.paid())
                .sorted(Comparator.comparing(Ledger.Entry::date)).limit(6).toList());
        content.getChildren().addAll(balanceBanner(m, last), metrics, charts,
                card("Recent transactions", recent, button("View transactions", () -> open("Transactions"))),
                card("Upcoming and overdue commitments", upcoming, button("View commitments", () -> open("Commitments"))),
                goals, management.insights(month, m, last));
    }

    private Node cashChart() {
        LineChart<String, Number> chart = new LineChart<>(new CategoryAxis(), new NumberAxis());
        chart.setAnimated(false);
        chart.setMinWidth(260);
        chart.setPrefHeight(245);
        XYChart.Series<String, Number> in = new XYChart.Series<>();
        XYChart.Series<String, Number> out = new XYChart.Series<>();
        in.setName("Income");
        out.setName("Expenses");
        boolean present = false;
        for (int i = 5; i >= 0; i--) {
            YearMonth m = month.minusMonths(i);
            Ledger.Month values = ledger.month(m);
            String name = m.format(DateTimeFormatter.ofPattern("MMM yy", Locale.ENGLISH));
            addPoint(in, name, values.income());
            addPoint(out, name, values.expenses());
            present |= values.income() > 0 || values.expenses() > 0;
        }
        chart.getData().add(in);
        chart.getData().add(out);
        return present ? chart : label("Record income or expenses to see a six-month trend.", "empty");
    }

    void addPoint(XYChart.Series<String, Number> series, String name, long amount) {
        var point = new XYChart.Data<String, Number>(name, java.math.BigDecimal.valueOf(amount, 2));
        point.nodeProperty().addListener((obs, old, node) -> {
            if (node != null) Tooltip.install(node, new Tooltip(name + "  " + money(amount)));
        });
        series.getData().add(point);
    }

    private Node spendingChart() {
        var chart = new PieChart();
        chart.setAnimated(false);
        chart.setMinWidth(215);
        chart.setPrefHeight(245);
        chart.setLabelsVisible(false);
        for (var r : spending(month.atDay(1), month.atEndOfMonth())) {
            var slice = new PieChart.Data(r.text(0), r.number(1));
            slice.nodeProperty().addListener((obs, old, node) -> {
                if (node != null) Tooltip.install(node, new Tooltip(r.text(0) + "  " + money(r.number(1))));
            });
            chart.getData().add(slice);
        }
        return chart.getData().isEmpty() ? label("No expenses recorded for this month.", "empty") : chart;
    }

    List<Ledger.Row> spending(LocalDate start, LocalDate end) {
        return ledger.rows("""
            SELECT category,SUM(cents) FROM entry WHERE day BETWEEN ? AND ?
            AND (type='Expense' OR (type='Commitment' AND paid=1)) GROUP BY category ORDER BY SUM(cents) DESC
            """, start.toString(), end.toString());
    }

    long essential(YearMonth m) {
        return ledger.rows("""
            SELECT COALESCE(SUM(e.cents),0) FROM entry e JOIN category c ON e.category=c.name
            WHERE e.day BETWEEN ? AND ? AND (e.type='Commitment' OR (e.type='Expense' AND c.bucket='Needs'))
            """, m.atDay(1).toString(), m.atEndOfMonth().toString()).getFirst().number(0);
    }

    long taxEstimate(Ledger.Month m) {
        String year = ledger.setting("taxYear", Integer.toString(month.getYear()));
        if (m.taxable() == 0) return 0;
        if (!tax.years().contains(year)) return -1;
        return tax.estimate(year, m.taxable() * 12, planner.claims(year),
                Long.parseLong(ledger.setting("zakat." + year, "0")), planner.additional(year)).monthly();
    }

    String date(LocalDate value) {
        return value.format(DateTimeFormatter.ofPattern(datePattern, Locale.ENGLISH));
    }

    String money(long value) {
        var fmt = java.text.NumberFormat.getNumberInstance(Locale.ENGLISH);
        fmt.setMinimumFractionDigits(2);
        fmt.setMaximumFractionDigits(2);
        return currency + " " + fmt.format(java.math.BigDecimal.valueOf(value, 2));
    }

    private String comparison(Ledger.Month previous, long difference) {
        return previous.income() == 0 && previous.expenses() == 0 && previous.commitments() == 0
                && previous.netTransfers() == 0 ? "No activity recorded last month" : delta(difference);
    }

    String debtServicePreference() {
        String value = ledger.setting("dsr", "40");
        try { Finance.percentage(value); return value; }
        catch (IllegalArgumentException invalid) { return "40"; }
    }

    String delta(long value) {
        return (value >= 0 ? "+" : "−") + money(Math.abs(value)) + " vs last month";
    }

    TableView<Ledger.Entry> entryTable(List<Ledger.Entry> entries) {
        TableColumn<Ledger.Entry, String> date = column("Date", e -> date(e.date()));
        var formatter = DateTimeFormatter.ofPattern(datePattern, Locale.ENGLISH);
        date.setComparator(Comparator.comparing(value -> LocalDate.parse(value, formatter)));
        TableColumn<Ledger.Entry, String> amount = column("Amount", e -> money(e.cents()));
        String prefix = currency;
        amount.setComparator((left, right) -> Long.compare(
                Finance.cents(left.substring(prefix.length()).replace(",", "")),
                Finance.cents(right.substring(prefix.length()).replace(",", ""))));
        amount.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                getStyleClass().removeAll("income-amount", "expense-amount");
                if (empty || getTableRow() == null || getTableRow().getItem() == null) {
                    setText(null);
                    return;
                }
                var entry = getTableRow().getItem();
                boolean income = entry.type().equals("Income");
                boolean posted = !entry.type().equals("Commitment") || entry.paid();
                setText((posted ? income ? "+" : "−" : "") + value);
                if (posted) getStyleClass().add(income ? "income-amount" : "expense-amount");
            }
        });
        TableColumn<Ledger.Entry, String> category = column("Category", Ledger.Entry::category);
        category.setCellFactory(column -> new TableCell<>() {
            @Override protected void updateItem(String value, boolean empty) {
                super.updateItem(value, empty);
                setGraphic(empty ? null : row(PageLayout.symbol(value), label(value, "category-label")));
            }
        });
        var table = table(entries,
                column("Description", Ledger.Entry::name),
                category,
                column("Type", Ledger.Entry::type),
                date, amount,
                column("Status", e -> !e.type().equals("Commitment") ? (e.series() == 0 ? "Recorded" : "Recurring") : e.paid() ? "Paid"
                        : e.date().isBefore(LocalDate.now()) ? "Overdue" : "Unpaid"));
        return table;
    }

    static Label label(String text, String style) {
        Label l = new Label(text);
        l.setWrapText(true);
        if (!style.isEmpty()) l.getStyleClass().add(style);
        return l;
    }

    static HBox row(Node... nodes) {
        HBox h = new HBox(9, nodes);
        h.setAlignment(Pos.CENTER_LEFT);
        return h;
    }

    static FlowPane actions(Node... nodes) {
        FlowPane pane = new FlowPane(8, 8, nodes);
        pane.setAlignment(Pos.CENTER_LEFT);
        return pane;
    }

    static VBox card(String name, Node... nodes) {
        VBox box = new VBox(12);
        box.getStyleClass().add("card");
        box.getChildren().add(label(name, "card-title"));
        box.getChildren().addAll(nodes);
        return box;
    }

    static VBox field(String name, Control value) {
        Label label = label(name, "field-label");
        label.setLabelFor(value);
        value.setMaxWidth(Double.MAX_VALUE);
        return new VBox(5, label, value);
    }

    VBox metric(String name, String value, String hint, String tone) {
        VBox box = new VBox(8, label(name, "metric-label"), label(value, "metric-value"), label(hint, "metric-hint"));
        box.getStyleClass().addAll("card", "metric");
        box.getStyleClass().add("tone-" + tone);
        box.setPrefWidth(188);
        box.setMinHeight(98);
        return box;
    }

    Button button(String label, Runnable action) {
        Button button = new Button(label);
        button.setOnAction(event -> safe(action));
        return button;
    }

    Button primary(String label, Runnable action) {
        Button b = button(label, action);
        b.getStyleClass().add("primary");
        return b;
    }

    static ProgressBar progress(long current, long max) {
        ProgressBar bar = new ProgressBar(Math.max(0, Math.min(1, Finance.ratio(current, max))));
        bar.setMaxWidth(Double.MAX_VALUE);
        bar.setAccessibleText(Math.round(Finance.ratio(current, max) * 100) + " percent");
        return bar;
    }

    static <T> ComboBox<T> combo(Collection<T> values, T selected) {
        var c = new ComboBox<T>(FXCollections.observableArrayList(values));
        c.setValue(selected);
        return c;
    }

    static <T> TableColumn<T, String> column(String name, Function<T, String> value) {
        var column = new TableColumn<T, String>(name);
        column.setCellValueFactory(cell -> new ReadOnlyStringWrapper(value.apply(cell.getValue())));
        return column;
    }

    @SafeVarargs static <T> TableView<T> table(List<T> values, TableColumn<T, String>... columns) {
        var table = new TableView<T>(FXCollections.observableArrayList(values));
        for (var column : columns) table.getColumns().add(column);
        table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
        table.setPlaceholder(label("No records match this view.", "empty"));
        table.setPrefHeight(Math.min(390, 73 + Math.max(2, values.size()) * 35));
        return table;
    }

    static LocalDate requireDate(DatePicker picker) {
        try { if (picker.getSkin() != null) picker.commitValue(); }
        catch (java.time.format.DateTimeParseException e) { throw new IllegalArgumentException("Enter a valid date."); }
        return Validation.date(picker.getValue());
    }

    static String required(String value) {
        return Validation.text(value, "Description", 120, true);
    }

    void safe(Runnable action) {
        try { action.run(); }
        catch (IllegalArgumentException e) { notify(Diagnostics.message(e), "warning"); }
        catch (RuntimeException e) {
            log("Interface operation", e);
            notify(Diagnostics.message(e), "error");
        }
    }

    void attach(java.util.concurrent.Executor executor, Diagnostics diagnostics) {
        this.executor = executor;
        this.diagnostics = diagnostics;
    }

    void log(String operation, Throwable error) {
        if (diagnostics != null) diagnostics.failure(operation, error);
        else java.util.logging.Logger.getLogger(Workspace.class.getName()).warning(operation + ": " + error.getClass().getName());
    }

    YearMonth activeMonth() {
        try {
            var value = YearMonth.parse(ledger.setting("activeMonth", YearMonth.now().toString()));
            if (value.getYear() >= 1900 && value.getYear() <= 2100) return value;
        } catch (DateTimeException e) { return YearMonth.now(); }
        return YearMonth.now();
    }

    String preference(String key, String fallback, String... other) {
        String value = ledger.setting(key, fallback);
        return List.of(other).contains(value) ? value : fallback;
    }

    void saveWindow() {
        ledger.run(c -> {
            for (var entry : Map.of("windowWidth", Double.toString(stage.getWidth()),
                    "windowHeight", Double.toString(stage.getHeight()),
                    "sidebarCollapsed", Boolean.toString(collapsed)).entrySet()) {
                Ledger.update(c, "INSERT INTO setting VALUES (?,?) ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                        entry.getKey(), entry.getValue());
            }
            return null;
        });
    }

    void maintainBackups() {
        if (diagnostics == null) return;
        compute("Checking local backups", () -> {
            DataFiles.automaticBackup(ledger, database.getParent());
            return null;
        }, ignored -> { });
    }

    void notify(String message, String tone) { notify(message, tone, null); }

    void notify(String message, String tone, Runnable undo) {
        var text = label(message, "");
        text.setAccessibleText(message);
        var banner = row(text);
        banner.getStyleClass().addAll("notification", "notification-" + tone);
        if (undo != null) banner.getChildren().add(button("Undo", undo));
        banner.getChildren().add(button("Dismiss", () -> root.setBottom(null)));
        root.setBottom(banner);
        toastTimer.stop();
        toastTimer.setDuration(Duration.seconds(undo == null ? 5 : 12));
        toastTimer.setOnFinished(e -> { if (root.getBottom() == banner) root.setBottom(null); });
        toastTimer.playFromStart();
    }

    private void style(Dialog<?> dialog) {
        dialog.initOwner(stage);
        dialog.getDialogPane().getStylesheets().addAll(root.getScene().getStylesheets());
        dialog.getDialogPane().pseudoClassStateChanged(PseudoClass.getPseudoClass("dark"),
                root.getPseudoClassStates().contains(PseudoClass.getPseudoClass("dark")));
    }

    void form(String title, Runnable save, Node... controls) {
        form(title, "Save", save, controls);
    }

    void form(String title, String saveLabel, Runnable save, Node... controls) {
        var d = new Dialog<ButtonType>();
        style(d);
        d.setTitle(title);
        d.setHeaderText(title);
        VBox fields = new VBox(12, controls);
        fields.getStyleClass().add("form");
        ScrollPane pane = new ScrollPane(fields);
        pane.setFitToWidth(true);
        pane.setPrefViewportWidth(460);
        pane.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        d.setResizable(true);
        pane.setPrefViewportHeight(Math.min(520, 60 + controls.length * 56));
        d.getDialogPane().setContent(pane);
        var saveButton = new ButtonType(saveLabel, ButtonBar.ButtonData.OK_DONE);
        d.getDialogPane().getButtonTypes().addAll(saveButton, ButtonType.CANCEL);
        d.getDialogPane().lookupButton(saveButton).getStyleClass().add("primary");
        var submit = d.getDialogPane().lookupButton(saveButton);
        var snapshot = new java.util.concurrent.atomic.AtomicReference<>(formValues(fields));
        d.setOnShown(event -> snapshot.set(formValues(fields)));
        var saved = new java.util.concurrent.atomic.AtomicBoolean();
        d.setOnCloseRequest(event -> {
            if (!saved.get() && !snapshot.get().equals(formValues(fields)) && !confirm("Discard changes to this form?")) event.consume();
        });
        d.setOnHidden(event -> {
            if (saved.get()) {
                safe(this::refresh);
                notify("Changes saved.", "success");
            }
        });
        submit.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (saved.get() || submit.isDisabled()) { event.consume(); return; }
            submit.setDisable(true);
            fields.getChildren().removeIf(node -> node.getStyleClass().contains("form-error"));
            if (!validateFields(fields)) {
                fields.getChildren().add(label("Check the highlighted fields.", "form-error"));
                submit.setDisable(false);
                event.consume();
                return;
            }
            try {
                save.run();
                saved.set(true);
            } catch (IllegalArgumentException e) {
                fields.getChildren().add(label(Diagnostics.message(e), "form-error"));
                pane.setVvalue(1);
                submit.setDisable(false);
                event.consume();
            } catch (RuntimeException e) {
                log("Saving form", e);
                fields.getChildren().add(label(Diagnostics.message(e), "form-error"));
                pane.setVvalue(1);
                submit.setDisable(false);
                event.consume();
            }
        });
        d.showAndWait();
    }

    boolean confirm(String text) {
        var dialog = new Alert(Alert.AlertType.CONFIRMATION, text, ButtonType.OK, ButtonType.CANCEL);
        style(dialog);
        dialog.setHeaderText("Confirm action");
        return dialog.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK;
    }

    void message(Alert.AlertType type, String text) {
        var dialog = new Alert(type, text);
        style(dialog);
        dialog.setHeaderText(null);
        dialog.showAndWait();
    }

    private static List<Object> formValues(javafx.scene.Parent parent) {
        var result = new ArrayList<Object>();
        for (Node node : parent.getChildrenUnmodifiable()) {
            switch (node) {
                case DatePicker picker -> result.add(picker.getEditor().getText());
                case TextInputControl text -> result.add(text.getText());
                case ComboBox<?> combo -> result.add(combo.getValue());
                case CheckBox check -> result.add(check.isSelected());
                case RadioButton radio -> result.add(radio.isSelected());
                case javafx.scene.Parent nested -> result.addAll(formValues(nested));
                default -> { }
            }
        }
        return result;
    }

    private static boolean validateFields(javafx.scene.Parent parent) {
        boolean valid = true;
        for (Node node : parent.getChildrenUnmodifiable()) {
            if (node instanceof VBox field && field.getProperties().get("validator") instanceof Runnable validator) {
                var control = (Control) field.getChildren().get(1);
                field.getChildren().removeIf(child -> child.getStyleClass().contains("field-error"));
                control.pseudoClassStateChanged(PseudoClass.getPseudoClass("invalid"), false);
                if (field.isManaged() && field.isVisible()) {
                    try { validator.run(); }
                    catch (IllegalArgumentException e) {
                        valid = false;
                        control.pseudoClassStateChanged(PseudoClass.getPseudoClass("invalid"), true);
                        field.getChildren().add(label(Diagnostics.message(e), "field-error"));
                        control.requestFocus();
                    }
                }
            } else if (node instanceof javafx.scene.Parent nested && node.isManaged() && node.isVisible()) {
                valid = validateFields(nested) && valid;
            }
        }
        return valid;
    }

    static void validateBefore(Button button, javafx.scene.Parent panel) {
        button.addEventFilter(javafx.event.ActionEvent.ACTION, event -> {
            if (!validateFields(panel)) event.consume();
        });
    }

    static VBox validatedField(String label, Control control, Runnable validator) {
        var field = field(label, control);
        field.getProperties().put("validator", validator);
        return field;
    }

    boolean isBusy() { return busy; }

    <T> void compute(String operation, java.util.concurrent.Callable<T> work, java.util.function.Consumer<T> done) {
        if (busy) return;
        var task = new Task<T>() {
            @Override protected T call() throws Exception { return work.call(); }
        };
        busy = true;
        root.getTop().setDisable(true);
        navigationScroll.setDisable(true);
        content.setDisable(true);
        var spinner = new ProgressIndicator();
        spinner.setPrefSize(20, 20);
        var loading = row(spinner, label(operation + "…", ""));
        loading.getStyleClass().add("notification");
        root.setBottom(loading);
        task.setOnSucceeded(e -> { finishWork(loading); safe(() -> done.accept(task.getValue())); });
        task.setOnFailed(e -> {
            finishWork(loading);
            log(operation, task.getException());
            notify(Diagnostics.message(task.getException()), "error");
        });
        task.setOnCancelled(e -> finishWork(loading));
        executor.execute(task);
    }

    private void finishWork(Node loading) {
        busy = false;
        root.getTop().setDisable(false);
        navigationScroll.setDisable(false);
        content.setDisable(false);
        if (root.getBottom() == loading) root.setBottom(null);
    }

    void background(String done, java.util.concurrent.Callable<Void> operation) {
        compute("Working with local data", operation, ignored -> {
            theme();
            refresh();
            notify(done, "success");
        });
    }
}
