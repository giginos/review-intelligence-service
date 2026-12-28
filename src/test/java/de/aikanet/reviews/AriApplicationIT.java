package de.aikanet.reviews;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AriApplicationIT {

    @Test
    void packagedApplicationShowsHelpFromAnEmptyWorkingDirectory(@TempDir Path directory) throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin", "java");
        Path jar = Path.of(System.getProperty("ari.application.jar")).toAbsolutePath();
        Path output = directory.resolve("stdout");
        Path errors = directory.resolve("stderr");
        Process process = new ProcessBuilder(java.toString(), "-jar", jar.toString(), "--help")
                .directory(directory.toFile())
                .redirectOutput(output.toFile())
                .redirectError(errors.toFile())
                .start();

        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS), "CLI did not exit");
            assertEquals(0, process.exitValue(), Files.readString(errors));
            assertTrue(Files.readString(output).contains("Usage:"));
            assertEquals("", Files.readString(errors));
        } finally {
            process.destroyForcibly();
        }
    }
}
