package de.aikanet.reviews;

import java.io.PrintStream;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

final class CliLogging {

    private CliLogging() {
    }

    static Logger console() {
        return console(System.out, System.err);
    }

    static Logger console(PrintStream standardOutput, PrintStream standardError) {
        Logger logger = Logger.getAnonymousLogger();
        logger.setUseParentHandlers(false);
        logger.setLevel(Level.ALL);
        logger.addHandler(new Handler() {
            @Override
            public void publish(LogRecord record) {
                // Keep command data on stdout and diagnostics on stderr for shell callers.
                PrintStream destination = record.getLevel().intValue() >= Level.WARNING.intValue()
                        ? standardError : standardOutput;
                destination.println(record.getMessage());
            }

            @Override
            public void flush() {
                standardOutput.flush();
                standardError.flush();
            }

            @Override
            public void close() {
                flush();
            }
        });
        return logger;
    }
}
