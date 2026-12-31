package de.aikanet.reviews.extraction;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
import de.aikanet.reviews.precheck.PrecheckService.Selection;
import de.aikanet.reviews.testing.TestLog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ExtractionCommandTest {

    private static final String[] ARGS = {"extract", "1", "2026-12-30", "1"};
    private static final UnaryOperator<String> ENVIRONMENT = Map.of(
            "ARI_DATABASE_URL", "jdbc:postgresql://db.invalid/ari", "ARI_APP_PASSWORD", "test-fixture")::get;

    private final TestLog log = new TestLog();

    @Test
    void reportsAdapterFailureAndRejectedOutputWithoutLoggingUntrustedData() {
        var selection = new Selection(72, 1, 0, List.of(new ReviewText(8, "Private synthetic fixture.")));
        assertEquals(1, runWith(selection, _ -> {
            throw new IllegalStateException("private-adapter-fixture");
        }));
        assertEquals(1, runWith(selection, _ -> "{ invalid synthetic fixture"));
        String messages = log.messages();
        assertTrue(messages.contains("Extraction adapter failed."));
        assertTrue(messages.contains("Extraction adapter returned an invalid response."));
        assertFalse(messages.contains("private-adapter-fixture"));
        assertFalse(messages.contains("invalid synthetic fixture"));
        assertFalse(messages.contains("need review="));
    }

    @Test
    void separatesInvalidInputUnknownSnapshotsAndDatabaseFailure() {
        assertEquals(2, ExtractionCommand.run(new String[]{"extract"}, _ -> fail("Read environment"),
                log.logger(), (_, _, _) -> fail("Connected with invalid input")));
        assertEquals(2, ExtractionCommand.run(ARGS, _ -> null, log.logger(),
                (_, _, _) -> fail("Connected without database configuration")));
        assertEquals(2, ExtractionCommand.run(ARGS, ENVIRONMENT, log.logger(), (_, _, _) -> Optional.empty()));
        assertEquals(1, ExtractionCommand.run(ARGS, ENVIRONMENT, log.logger(), (_, _, _) -> {
            throw new IllegalStateException("private-database-fixture");
        }));
        assertTrue(log.messages().contains("Snapshot not found."));
        assertFalse(log.messages().contains("private-database-fixture"));
    }

    @Test
    void reportsOnlyValidatedThemeAndReference() {
        var selection = new Selection(72, 1, 0, List.of(new ReviewText(8, "It should be easier to open.")));
        assertEquals(0, runWith(selection, new DeterministicAdapter()));
        assertTrue(log.messages().contains("need review=8 theme=packaging-access"));
        assertFalse(log.messages().contains("easier to open"));
    }

    private int runWith(Selection selection, Extractor.Adapter adapter) {
        return ExtractionCommand.run(ARGS, ENVIRONMENT, log.logger(),
                (_, _, _) -> Optional.of(new Extractor(adapter).extract(selection)));
    }
}
