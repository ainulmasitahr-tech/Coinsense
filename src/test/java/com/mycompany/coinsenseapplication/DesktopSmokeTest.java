package com.mycompany.coinsenseapplication;

import static org.junit.jupiter.api.Assertions.*;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import javafx.application.Platform;
import javafx.scene.*;
import javafx.scene.chart.PieChart;
import javafx.scene.control.*;
import javafx.stage.Stage;
import javafx.stage.Window;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

@EnabledIfSystemProperty(named = "coinsense.uiTest", matches = "true")
class DesktopSmokeTest {
    @TempDir Path folder;

    @Test void pagesAndWorkflowsRenderInBothThemes() throws Exception {
        var finished = new CompletableFuture<Void>();
        Platform.startup(() -> Platform.runLater(() -> {
            Stage stage = new Stage();
            try {
                var path = folder.resolve("guardian.sqlite");
                var db = new Ledger(path);
                db.setSetting("theme", "System");
                var ui = new Workspace(stage, db, path);
                var scene = new Scene(ui.root, 1250, 810);
                scene.getStylesheets().add(getClass().getResource("/guardian.css").toExternalForm());
                stage.setScene(scene);
                stage.show();
                assertEquals("Light", ui.themePreference());
                render(ui, false);
                seed(db);
                for (String theme : List.of("Light", "Dark")) {
                    db.setSetting("theme", theme);
                    ui.theme();
                    assertEquals(theme.equals("Dark"), ui.root.getPseudoClassStates().contains(javafx.css.PseudoClass.getPseudoClass("dark")));
                    stage.setWidth(theme.equals("Dark") ? 850 : 1250);
                    ui.root.resize(theme.equals("Dark") ? 850 : 1250, 810);
                    render(ui, true);
                    switchPage(ui, "Transactions");
                    exerciseTransactionForm(ui, db, theme.equals("Dark"));
                }
                var toggle = (Button) ui.root.lookup(".theme-switch");
                toggle.fire();
                assertEquals("Light", db.setting("theme", ""));
                finished.complete(null);
            } catch (Throwable e) {
                finished.completeExceptionally(e);
            } finally {
                stage.close();
                Platform.exit();
            }
        }));
        finished.get(90, TimeUnit.SECONDS);
    }

    private void seed(Ledger db) {
        var date = LocalDate.now();
        db.add(new Ledger.Entry(0, "Salary", "Income", "Salary", 500_000, date, "", false, 0), false);
        db.add(new Ledger.Entry(0, "Groceries", "Expense", "Food", 25_000, date, "", false, 0), false);
        db.add(new Ledger.Entry(0, "Rent", "Commitment", "Housing", 100_000, date, "", true, 0), true);
        db.write("INSERT INTO goal(name,target,deadline) VALUES ('Trip',250000,?)", date.plusMonths(3).toString());
        db.transfer(1, date, 50_000);
        db.write("INSERT INTO budget VALUES (?,?,?,?)", YearMonth.now().toString(), "Food", 30_000, 1);
    }

    private static void render(Workspace ui, boolean populated) {
        for (String page : List.of("Welcome", "Overview", "Transactions", "Commitments", "Budgets", "Savings goals",
                "Tax estimate", "Crisis simulator", "Loan calculator", "Reports", "Settings")) {
            switchPage(ui, page);
            if (page.equals("Overview") && populated) {
                click(ui, "Hide amounts");
                assertTrue(hasLabel(ui.root, "Dashboard amounts hidden"));
                assertFalse(hasLabel(ui.root, "Available balance"));
                click(ui, "Show amounts");
                assertTrue(hasLabel(ui.root, "Available balance"));
            }
            if (page.equals("Tax estimate")) {
                click(ui, "Calculate and save relief preferences");
                assertTrue(hasLabel(ui.root, "Estimated annual tax"));
            }
            if (page.equals("Crisis simulator")) {
                click(ui, "Run simulation");
                assertTrue(hasLabel(ui.root, "Immediate shortfall"));
            }
            if (page.equals("Loan calculator")) {
                field(ui.root, "Purchase or loan amount", TextField.class).setText("10000");
                field(ui.root, "Tenure in months", TextField.class).setText("24");
                field(ui.root, "Annual interest %", TextField.class).setText("6");
                click(ui, "Calculate repayment");
                assertTrue(hasLabel(ui.root, "Monthly repayment"));
                assertTrue(ui.root.lookupAll(".chart").stream().anyMatch(PieChart.class::isInstance));
            }
            if (page.equals("Transactions") && populated) {
                assertTrue(hasLabel(ui.root, "Net cash flow"));
                toggle(ui, "Income (");
                var ledger = (TableView<?>) ui.root.lookup(".table-view");
                assertFalse(ledger.getItems().isEmpty());
                assertTrue(ledger.getItems().stream().allMatch(row -> ((Ledger.Entry) row).type().equals("Income")));
            }
            if (page.equals("Commitments") && populated) {
                var date = LocalDate.now();
                var item = new Ledger.Entry(0, "Test bill", "Commitment", "Housing", 100, date, "", false, 0);
                ui.ledger.add(item, false);
                ui.refresh();
                click(ui, "Mark as paid");
                toggle(ui, "Paid (");
                assertTrue(hasLabel(ui.root, "Test bill"));
                ui.ledger.entries(date, date).stream().filter(e -> e.name().equals("Test bill"))
                        .forEach(e -> ui.ledger.delete(e, false));
            }
            if (page.equals("Budgets") && populated) assertTrue(hasLabel(ui.root, "Near limit"));
            if (page.equals("Savings goals") && populated) assertNotNull(button(ui, "Add contribution"));
            if (page.equals("Reports")) {
                var export = ui.root.lookupAll(".menu-button").stream().filter(node -> node instanceof MenuButton menu
                        && menu.getText().equals("Export")).map(node -> (MenuButton) node).findFirst().orElseThrow();
                assertEquals(List.of("PDF", "CSV", "Excel"), export.getItems().stream().map(MenuItem::getText).toList());
            }
            if (page.equals("Settings")) {
                for (String section : List.of("Categories", "Data Management", "Preferences", "About", "Appearance")) toggle(ui, section);
                assertEquals(2, ui.root.lookupAll(".theme-choice").size());
            }
        }
    }

    private static void exerciseTransactionForm(Workspace ui, Ledger db, boolean useEndDate) {
        long before = payrollCount(ui, db);
        var error = new AtomicReference<Throwable>();
        Platform.runLater(() -> {
            var pane = Window.getWindows().stream().filter(Window::isShowing)
                    .map(w -> w.getScene().getRoot()).filter(DialogPane.class::isInstance)
                    .map(DialogPane.class::cast).findFirst().orElse(null);
            Window dialogWindow = pane == null ? null : pane.getScene().getWindow();
            try {
                assertNotNull(pane);
                pane.applyCss();
                pane.layout();
                var save = pane.getButtonTypes().stream().filter(type -> type.getText().equals("Save transaction")).findFirst().orElseThrow();
                ((Button) pane.lookupButton(save)).fire();
                assertTrue(pane.getScene().getWindow().isShowing());
                assertNotNull(pane.lookup(".form-error"));
                var income = pane.lookupAll(".radio-button").stream().filter(n -> n instanceof RadioButton radio && radio.getText().equals("Income"))
                        .map(RadioButton.class::cast).findFirst().orElseThrow();
                income.fire();
                ComboBox<?> category = field(pane, "Category", ComboBox.class);
                assertTrue(category.getItems().containsAll(List.of("Salary", "Allowance")));
                assertFalse(category.getItems().contains("Food"));
                var payroll = check(pane, "Record salary and allowance together");
                payroll.fire();
                field(pane, "Taxable salary", TextField.class).setText("25.00");
                field(pane, "Non-taxable allowance", TextField.class).setText("5.00");
                var repeat = check(pane, "Recurring monthly");
                var end = field(pane, "End date (optional)", DatePicker.class);
                assertFalse(end.getParent().isManaged());
                repeat.fire();
                assertTrue(end.getParent().isManaged());
                if (useEndDate) {
                    end.setValue(LocalDate.now().minusDays(1));
                    ((Button) pane.lookupButton(save)).fire();
                    assertTrue(dialogWindow.isShowing());
                    assertTrue(hasLabel(pane, "recurrence end date"));
                    end.setValue(LocalDate.now());
                }
                var submit = (Button) pane.lookupButton(save);
                submit.fire();
                submit.fire();
                assertFalse(dialogWindow.isShowing());
            } catch (Throwable failure) {
                error.set(failure);
            } finally {
                if (dialogWindow != null && dialogWindow.isShowing()) dialogWindow.hide();
            }
        });
        click(ui, "+ Add transaction");
        if (error.get() != null) throw new AssertionError("Transaction dialog", error.get());
        assertEquals(before + 1, payrollCount(ui, db));
        if (useEndDate) assertFalse(db.rows("SELECT id FROM series WHERE category=? AND stop=?",
                "Allowance", LocalDate.now().toString()).isEmpty());
    }

    private static long payrollCount(Workspace ui, Ledger db) {
        return db.entries(ui.month.atDay(1), ui.month.atEndOfMonth()).stream()
                .filter(e -> e.category().equals("Allowance") && e.cents() == 500 && e.series() != 0).count();
    }

    private static CheckBox check(Parent root, String text) {
        return root.lookupAll(".check-box").stream().filter(n -> n instanceof CheckBox check && check.getText().equals(text))
                .map(CheckBox.class::cast).findFirst().orElseThrow();
    }

    private static <T> T field(Parent root, String title, Class<T> type) {
        return root.lookupAll(".field-label").stream().filter(n -> n instanceof Label l && l.getText().equals(title))
                .map(n -> ((Label) n).getLabelFor()).filter(type::isInstance).map(type::cast).findFirst().orElseThrow();
    }

    private static void switchPage(Workspace ui, String page) {
        ui.page = page;
        ui.refresh();
        ui.root.applyCss();
        ui.root.layout();
        assertEquals(page, ui.title.getText());
        assertFalse(ui.content.getChildren().isEmpty());
    }

    private static boolean hasLabel(Parent scope, String text) {
        return scope.lookupAll(".label").stream().anyMatch(n -> n instanceof Label l && l.getText().contains(text));
    }

    private static void toggle(Workspace ui, String caption) {
        ui.root.lookupAll(".toggle-button").stream()
                .filter(n -> n instanceof ToggleButton toggle && toggle.getText().startsWith(caption))
                .map(ToggleButton.class::cast).findFirst().orElseThrow().fire();
        ui.root.applyCss();
        ui.root.layout();
    }

    private static Button button(Workspace ui, String text) {
        return ui.root.lookupAll(".button").stream()
                .filter(n -> n instanceof Button button && button.getText().equals(text))
                .map(Button.class::cast).findFirst().orElseThrow();
    }

    private static void click(Workspace ui, String text) {
        button(ui, text).fire();
        ui.root.applyCss();
        ui.root.layout();
    }
}
