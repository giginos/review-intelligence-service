package de.aikanet.reviews;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ImportCommandTest {

    private static final String DATABASE = "jdbc:postgresql://db:5432/ari";
    private static final String FIXTURE = "synthetic-import-credential";
    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errors = new ByteArrayOutputStream();

    @Test
    void rejectsMalformedInputAndMissingDatabaseBeforeStartingTransaction(@TempDir Path temp) throws Exception {
        Path input = Files.writeString(temp.resolve("batch.json"), "malformed with " + FIXTURE);
        ImportCommand.ImportOperation unexpected = (url, credential, batch) -> fail("Must not start import");
        assertEquals(2, run(input, database(), unexpected));
        Files.writeString(input, "{\"schemaVersion\":1,\"reviews\":[]}");
        assertEquals(2, run(input, Map.of(), unexpected));
        assertEquals(0, output.size());
        assertFalse(errors.toString(StandardCharsets.UTF_8).contains(FIXTURE));
    }

    @Test
    void printsOnlySnapshotAndOutcomeCounts(@TempDir Path temp) throws Exception {
        Path input = Files.writeString(temp.resolve("batch.json"), "{\"schemaVersion\":1,\"reviews\":[]}");
        assertEquals(0, run(input, database(), (url, credential, batch) -> {
            assertEquals(DATABASE, url);
            assertEquals(FIXTURE, credential);
            assertTrue(batch.isEmpty());
            return new DatasetSnapshot(7L, "fixture", 1, "target", "merchant", "en", 3, 0,
                    Set.of(new DatasetSnapshot.ImportOutcome("EMPTY_TEXT", 3)), Set.of());
        }));
        assertEquals("Snapshot 7: raw=3 eligible=0%nEMPTY_TEXT=3%n".formatted(), output.toString(StandardCharsets.UTF_8));
        assertEquals(0, errors.size());
    }

    @Test
    void distinguishesRetryableConflictAndSuppressesFailureDetails(@TempDir Path temp) throws Exception {
        Path input = Files.writeString(temp.resolve("batch.json"), "{\"schemaVersion\":1,\"reviews\":[]}");
        assertEquals(75, run(input, database(), (url, credential, batch) -> {
            throw new IllegalStateException(new SQLException(FIXTURE, "23505"));
        }));
        assertEquals(1, run(input, database(), (url, credential, batch) -> {
            throw new IllegalStateException(FIXTURE);
        }));
        assertEquals(0, output.size());
        assertFalse(errors.toString(StandardCharsets.UTF_8).contains(FIXTURE));
    }

    private int run(Path input, Map<String, String> environment, ImportCommand.ImportOperation operation) {
        return ImportCommand.run(input.toString(), environment::get,
                CliLogging.console(new PrintStream(output, true, StandardCharsets.UTF_8),
                        new PrintStream(errors, true, StandardCharsets.UTF_8)), operation);
    }

    private static Map<String, String> database() {
        return Map.of("ARI_DATABASE_URL", DATABASE, "ARI_APP_PASSWORD", FIXTURE);
    }
}
