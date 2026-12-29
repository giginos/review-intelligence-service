package de.aikanet.reviews;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AriApplicationTest {

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errors = new ByteArrayOutputStream();

    @Test
    void showsUsageForHelp() {
        assertEquals(0, run("--help"));
        String help = output.toString(StandardCharsets.UTF_8);
        assertTrue(help.contains("Usage:"));
        assertTrue(help.contains("migrate"));
        assertEquals(0, errors.size());
    }

    @Test
    @ResourceLock(Resources.SYSTEM_OUT)
    void mainWritesHelpToStandardOutput() {
        PrintStream originalOutput = System.out;
        try (PrintStream captured = new PrintStream(output, true, StandardCharsets.UTF_8)) {
            System.setOut(captured);
            AriApplication.main(new String[]{"--help"});
        } finally {
            System.setOut(originalOutput);
        }
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("Usage:"));
    }

    @Test
    void showsUsageWhenNoCommandIsGiven() {
        assertEquals(0, run());
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("Usage:"));
    }

    @Test
    void rejectsUnsupportedArgumentsWithoutEchoingTheirContents() {
        assertEquals(2, run("--help", "unexpected-input"));
        assertEquals(0, output.size());
        assertEquals("Unsupported arguments. Use --help." + System.lineSeparator(),
                errors.toString(StandardCharsets.UTF_8));
    }

    private int run(String... arguments) {
        return AriApplication.run(arguments,
                CliLogging.console(new PrintStream(output, true, StandardCharsets.UTF_8),
                        new PrintStream(errors, true, StandardCharsets.UTF_8)));
    }
}
