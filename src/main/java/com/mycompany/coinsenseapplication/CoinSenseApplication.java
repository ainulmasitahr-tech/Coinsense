package com.mycompany.coinsenseapplication;

import java.io.IOException;
import java.nio.channels.*;
import java.nio.file.*;
import java.util.Objects;
import java.util.concurrent.*;
import javafx.animation.*;
import javafx.application.*;
import javafx.concurrent.Task;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.layout.VBox;
import javafx.stage.*;
import javafx.util.Duration;

public final class CoinSenseApplication {
    public static void main(String[] args) { Application.launch(Desktop.class, args); }

    public static final class Desktop extends Application {
        private final ExecutorService worker = Executors.newSingleThreadExecutor(task -> {
            var thread = new Thread(task, "coinsense-storage");
            thread.setDaemon(true);
            return thread;
        });
        private Path directory;
        private Path database;
        private FileChannel channel;
        private FileLock lock;
        private Diagnostics diagnostics;
        private Timeline focusRequests;
        private Workspace workspace;
        private boolean starting;
        private volatile boolean stopping;

        @Override public void start(Stage stage) {
            stage.setTitle("CoinSense Guardian");
            stage.setMinWidth(850);
            stage.setMinHeight(600);
            var splash = new VBox(16, new ProgressIndicator(), new Label("Opening CoinSense Guardian…"));
            splash.setAlignment(javafx.geometry.Pos.CENTER);
            try {
                var stylesheet = Objects.requireNonNull(getClass().getResource("/guardian.css"), "Missing desktop stylesheet");
                var scene = new Scene(splash, 900, 620);
                scene.getStylesheets().add(stylesheet.toExternalForm());
                stage.setScene(scene);
                try (var icon = getClass().getResourceAsStream("/branding/coinsense-transparent-icon.png")) {
                    stage.getIcons().add(new Image(Objects.requireNonNull(icon, "Missing CoinSense icon")));
                }
                directory = dataDirectory();
                Files.createDirectories(directory);
                database = directory.resolve("guardian.sqlite");
                channel = FileChannel.open(directory.resolve("guardian.lock"), StandardOpenOption.CREATE, StandardOpenOption.WRITE);
                try { lock = channel.tryLock(); }
                catch (OverlappingFileLockException alreadyOpen) { lock = null; }
                if (lock == null) {
                    Files.writeString(directory.resolve("focus.request"), "focus", StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
                    Platform.exit();
                    return;
                }
                diagnostics = new Diagnostics(directory);
                diagnostics.event("Application startup");
                Thread.setDefaultUncaughtExceptionHandler((thread, error) -> {
                    diagnostics.failure("Uncaught exception on " + thread.getName(), error);
                    if (thread.getName().equals("JavaFX Application Thread") && !stopping) {
                        Platform.runLater(() -> {
                            if (workspace != null) workspace.notify("An unexpected interface error occurred. See Settings → About.", "error");
                        });
                    }
                });
                stage.setOnCloseRequest(event -> {
                    if (starting || (workspace != null && workspace.isBusy())) {
                        event.consume();
                        if (workspace != null) workspace.notify("Wait for the current operation to finish.", "info");
                    }
                });
                stage.show();
                load(stage);
                focusRequests = new Timeline(new KeyFrame(Duration.seconds(1), event -> {
                    try {
                        if (Files.deleteIfExists(directory.resolve("focus.request"))) {
                            stage.setIconified(false);
                            stage.toFront();
                            stage.requestFocus();
                        }
                    } catch (IOException | SecurityException e) { diagnostics.failure("Focus request", e); }
                }));
                focusRequests.setCycleCount(Animation.INDEFINITE);
                focusRequests.play();
            } catch (IOException | RuntimeException e) {
                if (diagnostics != null) diagnostics.failure("Starting application", e);
                fatal(stage, "CoinSense could not start. Check the application files and your data folder permissions.");
            }
        }

        private void load(Stage stage) {
            starting = true;
            var task = new Task<Ledger>() {
                @Override protected Ledger call() {
                    var ledger = new Ledger(database);
                    ledger.generate(java.time.YearMonth.now());
                    return ledger;
                }
            };
            task.setOnSucceeded(event -> {
                starting = false;
                try {
                    var ledger = task.getValue();
                    workspace = new Workspace(stage, ledger, database);
                    workspace.attach(worker, diagnostics);
                    stage.getScene().setRoot(workspace.root);
                    stage.setWidth(dimension(ledger.setting("windowWidth", ""), 1270, 850,
                            Screen.getPrimary().getVisualBounds().getWidth()));
                    stage.setHeight(dimension(ledger.setting("windowHeight", ""), 820, 600,
                            Screen.getPrimary().getVisualBounds().getHeight()));
                    stage.centerOnScreen();
                    workspace.open(ledger.setting("welcome", "new").equals("new") ? "Welcome" : "Overview");
                    workspace.maintainBackups();
                } catch (RuntimeException error) {
                    diagnostics.failure("Initialising user interface", error);
                    fatal(stage, "CoinSense could not initialise its interface. Your data folder is " + directory);
                }
            });
            task.setOnFailed(event -> {
                starting = false;
                diagnostics.failure("Opening or migrating ledger", task.getException());
                recover(stage, task.getException());
            });
            worker.execute(task);
        }

        private void recover(Stage stage, Throwable error) {
            var choose = new ButtonType("Restore a backup");
            var alert = new Alert(Alert.AlertType.ERROR, Diagnostics.message(error)
                    + "\n\nYour current file will be copied before replacement. Data and backups are in " + directory, choose, ButtonType.CLOSE);
            alert.initOwner(stage);
            alert.setHeaderText("Unable to open the ledger");
            if (alert.showAndWait().orElse(ButtonType.CLOSE) != choose) { Platform.exit(); return; }
            var picker = new FileChooser();
            picker.setInitialDirectory(directory.toFile());
            picker.getExtensionFilters().add(new FileChooser.ExtensionFilter("CoinSense database", "*.sqlite"));
            var selected = picker.showOpenDialog(stage);
            if (selected == null) { Platform.exit(); return; }
            var confirm = new Alert(Alert.AlertType.CONFIRMATION, "Replace the current ledger with the selected backup?",
                    ButtonType.OK, ButtonType.CANCEL);
            confirm.initOwner(stage);
            if (confirm.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) { Platform.exit(); return; }
            starting = true;
            var restore = new Task<Void>() {
                @Override protected Void call() throws Exception {
                    DataFiles.restore(null, database, selected.toPath());
                    return null;
                }
            };
            restore.setOnSucceeded(e -> { diagnostics.event("Startup recovery completed"); load(stage); });
            restore.setOnFailed(e -> {
                starting = false;
                diagnostics.failure("Startup recovery failed", restore.getException());
                recover(stage, restore.getException());
            });
            worker.execute(restore);
        }

        @Override public void stop() {
            stopping = true;
            if (focusRequests != null) focusRequests.stop();
            worker.shutdown();
            try {
                if (!worker.awaitTermination(10, TimeUnit.SECONDS)) worker.shutdownNow();
                if (workspace != null) workspace.saveWindow();
            } catch (InterruptedException e) {
                worker.shutdownNow();
                Thread.currentThread().interrupt();
                if (diagnostics != null) diagnostics.failure("Shutdown interrupted", e);
            } catch (RuntimeException e) {
                if (diagnostics != null) diagnostics.failure("Saving window preferences", e);
            } finally {
                try {
                    if (lock != null) lock.close();
                    if (channel != null) channel.close();
                } catch (IOException e) {
                    if (diagnostics != null) diagnostics.failure("Releasing instance lock", e);
                }
                if (diagnostics != null) { diagnostics.event("Application shutdown"); diagnostics.close(); }
            }
        }

        static Path dataDirectory() {
            String configured = System.getProperty("coinsense.dataDir", System.getenv("COINSENSE_DATA_DIR"));
            if (configured != null && !configured.isBlank()) return Path.of(configured).toAbsolutePath().normalize();
            String local = System.getenv("LOCALAPPDATA");
            if (local == null || local.isBlank()) return Path.of(System.getProperty("user.home"), ".coinsense");
            return Path.of(local, "CoinSense Guardian");
        }

        static double dimension(String stored, double fallback, double minimum, double maximum) {
            double value;
            try { value = Double.parseDouble(stored); }
            catch (NumberFormatException e) { value = fallback; }
            if (!Double.isFinite(value) || value < minimum) value = fallback;
            return Math.max(minimum, Math.min(value, maximum));
        }

        private void fatal(Stage owner, String text) {
            var alert = new Alert(Alert.AlertType.ERROR, text);
            if (owner.isShowing()) alert.initOwner(owner);
            alert.setHeaderText("Unable to start CoinSense");
            alert.showAndWait();
            Platform.exit();
        }
    }
}
