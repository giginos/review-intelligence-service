package de.aikanet.reviews;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.logging.Logger;
import java.util.logging.SimpleFormatter;
import java.util.logging.StreamHandler;

final class TestLog {

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final StreamHandler handler = new StreamHandler(output, new SimpleFormatter());
    private final Logger logger = Logger.getAnonymousLogger();

    TestLog() {
        logger.setUseParentHandlers(false);
        logger.addHandler(handler);
    }

    Logger logger() {
        return logger;
    }

    String messages() {
        handler.flush();
        return output.toString(StandardCharsets.UTF_8);
    }
}
