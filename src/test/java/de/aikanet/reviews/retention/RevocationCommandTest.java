package de.aikanet.reviews.retention;

import java.util.Map;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.springframework.dao.ConcurrencyFailureException;

import de.aikanet.reviews.testing.TestLog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class RevocationCommandTest {

    private static final String[] REVIEW = {"revoke", "review", "fixture-19"};
    private static final UnaryOperator<String> ENVIRONMENT = Map.of(
            "ARI_DATABASE_URL", "jdbc:postgresql://db.invalid/ari", "ARI_APP_PASSWORD", "test-fixture")::get;

    private final TestLog log = new TestLog();

    @Test
    void reportsSuccessAndUnavailableEvidence() {
        assertEquals(0, run(REVIEW, (request, _, _) -> {
            assertEquals(new RevocationCommand.Review("fixture-19"), request);
            return true;
        }));
        assertEquals(2, run(new String[]{"revoke", "snapshot", "21"}, (request, _, _) -> {
            assertEquals(new RevocationCommand.Snapshot(21), request);
            return false;
        }));
        assertTrue(log.messages().contains("Synthetic evidence revoked."));
        assertTrue(log.messages().contains("Synthetic evidence unavailable."));
    }

    @Test
    void rejectsInvalidInputAndSanitizesFailures() {
        assertEquals(2, run(new String[]{"revoke", "snapshot", "unknown"}, (_, _, _) -> fail("Opened database")));
        assertEquals(2, run(new String[]{"revoke", "unknown", "19"}, (_, _, _) -> fail("Opened database")));
        assertEquals(2, RevocationCommand.run(new String[]{"revoke", "review", "bad\nid"},
                _ -> fail("Read environment"), log.logger(), (_, _, _) -> fail("Opened database")));
        assertEquals(2, RevocationCommand.run(REVIEW, _ -> null, log.logger(), (_, _, _) -> fail("Opened database")));
        assertEquals(75, run(REVIEW, (_, _, _) -> { throw new ConcurrencyFailureException("fixture detail"); }));
        assertEquals(1, run(REVIEW, (_, _, _) -> { throw new IllegalStateException("fixture detail"); }));
        assertFalse(log.messages().contains("fixture detail"));
    }

    @Test
    void reportsSnapshotOnlyInvalidationExplicitly() {
        assertEquals(0, run(new String[]{"revoke", "invalid-snapshot", "21"}, (request, _, _) -> {
            assertEquals(new RevocationCommand.InvalidSnapshot(21), request);
            return true;
        }));
        assertTrue(log.messages().contains("Inconsistent synthetic snapshot invalidated. Review records were retained."));
        assertFalse(log.messages().contains("Synthetic evidence revoked."));
        assertEquals(2, run(new String[]{"revoke", "invalid-snapshot", "0"}, (_, _, _) -> fail("Opened database")));
    }

    private int run(String[] args, RevocationCommand.Operation operation) {
        return RevocationCommand.run(args, ENVIRONMENT, log.logger(), operation);
    }
}
