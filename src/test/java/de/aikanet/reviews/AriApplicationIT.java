package de.aikanet.reviews;

import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.aikanet.reviews.testing.PackagedCli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AriApplicationIT {

    @Test
    void packagedApplicationShowsHelpFromAnEmptyWorkingDirectory(@TempDir Path directory) throws Exception {
        var result = PackagedCli.run(directory, Map.of(), "--help");
        assertEquals(0, result.exitCode(), result.log());
        assertTrue(result.log().contains("Usage:"));
        assertEquals("", result.output());
    }

    @Test
    void packagedMigrationRequiresAnExplicitDatabase(@TempDir Path directory) throws Exception {
        var result = PackagedCli.run(directory, Map.of(), "migrate");
        assertEquals(2, result.exitCode());
        assertEquals("", result.output());
        assertTrue(result.log().contains("Migration database configuration is required."));
    }
}
