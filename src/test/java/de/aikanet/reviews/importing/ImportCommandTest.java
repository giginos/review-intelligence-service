package de.aikanet.reviews.importing;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.aikanet.reviews.testing.TestLog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ImportCommandTest {

    private static final String DATABASE = "jdbc:postgresql://db:5432/ari";
    private static final String FIXTURE = "synthetic-import-credential";
    private final TestLog log = new TestLog();

    @Test
    void rejectsMalformedInputAndMissingDatabaseBeforeStartingTransaction(@TempDir Path temp) throws Exception {
        Path input = Files.writeString(temp.resolve("batch.json"), "malformed with " + FIXTURE);
        ImportCommand.ImportOperation unexpected = (url, credential, batch) -> fail("Must not start import");
        assertEquals(2, run(input, database(), unexpected));
        Files.writeString(input, "{\"schemaVersion\":1,\"reviews\":[]}");
        assertEquals(2, run(input, Map.of(), unexpected));
        assertFalse(log.messages().contains(FIXTURE));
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
        assertTrue(log.messages().contains("Snapshot 7: raw=3 eligible=0"));
        assertTrue(log.messages().contains("EMPTY_TEXT=3"));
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
        assertFalse(log.messages().contains(FIXTURE));
    }

    private int run(Path input, Map<String, String> environment, ImportCommand.ImportOperation operation) {
        return ImportCommand.run(input.toString(), environment::get,
                log.logger(), operation);
    }

    private static Map<String, String> database() {
        return Map.of("ARI_DATABASE_URL", DATABASE, "ARI_APP_PASSWORD", FIXTURE);
    }
}
