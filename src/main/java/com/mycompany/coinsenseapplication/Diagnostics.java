package com.mycompany.coinsenseapplication;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.logging.*;

final class Diagnostics implements AutoCloseable {
    private final Logger logger = Logger.getAnonymousLogger();

    Diagnostics(Path folder) throws IOException {
        logger.setUseParentHandlers(false);
        var handler = new FileHandler(folder.resolve("guardian-%g.log").toString(), 256_000, 3, true);
        handler.setFormatter(new SimpleFormatter());
        logger.addHandler(handler);
    }

    void event(String operation) { logger.info(operation); }

    void failure(String operation, Throwable error) {
        var detail = new StringBuilder(operation);
        for (Throwable cause = error; cause != null; cause = cause.getCause()) {
            detail.append(System.lineSeparator()).append(cause.getClass().getName());
            if (cause instanceof SQLException sql) detail.append(" SQLite code ").append(sql.getErrorCode());
            for (StackTraceElement frame : cause.getStackTrace()) {
                if (frame.getClassName().startsWith("com.mycompany.coinsenseapplication.")) {
                    detail.append(System.lineSeparator()).append("  at ").append(frame);
                }
            }
        }
        logger.warning(detail.toString());
    }

    static String message(Throwable error) {
        if (error instanceof Ledger.Failure failure) return failure.getMessage();
        if (error instanceof IllegalArgumentException && !(error instanceof NumberFormatException)) return error.getMessage();
        if (error instanceof SecurityException) return "Windows denied access. Check the selected location and permissions.";
        if (error instanceof java.nio.file.NoSuchFileException || error instanceof java.io.FileNotFoundException) {
            return "The selected file or folder no longer exists.";
        }
        if (error instanceof IOException) return "The file operation failed. Check the selected file, folder and available disk space.";
        if (error instanceof ArithmeticException) return "The value is outside the supported calculation range.";
        return "The operation could not be completed. See Settings → About for diagnostics.";
    }

    @Override public void close() {
        for (var handler : logger.getHandlers()) {
            logger.removeHandler(handler);
            handler.close();
        }
    }
}
