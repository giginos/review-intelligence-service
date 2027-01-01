package de.aikanet.reviews;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.testing.TestLog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AriApplicationTest {

    private final TestLog log = new TestLog();

    @Test
    void showsUsageForHelp() {
        assertEquals(0, run("--help"));
        String help = log.messages();
        assertTrue(help.contains("Usage:"));
        assertTrue(help.contains("migrate"));
        assertTrue(help.contains("dashboard"));
    }

    @Test
    void showsUsageWhenNoCommandIsGiven() {
        assertEquals(0, run());
        assertTrue(log.messages().contains("Usage:"));
    }

    @Test
    void rejectsUnsupportedArgumentsWithoutEchoingTheirContents() {
        assertEquals(2, run("--help", "unexpected-input"));
        assertTrue(log.messages().contains("Unsupported arguments. Use --help."));
        assertFalse(log.messages().contains("unexpected-input"));
    }

    private int run(String... arguments) {
        return AriApplication.run(arguments, log.logger());
    }
}
