package de.aikanet.reviews.results;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.extraction.Extractor.Need;
import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.testing.TestLog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class AnalysisCommandTest {

    private static final String[] ANALYZE = {"analyze", "12", "2026-12-30", "5"};
    private static final String[] REOPEN = {"result", "27"};
    private static final UnaryOperator<String> ENVIRONMENT = Map.of(
            "ARI_DATABASE_URL", "jdbc:postgresql://db.invalid/ari", "ARI_APP_PASSWORD", "test-fixture")::get;

    private final TestLog log = new TestLog();

    @Test
    void distinguishesStoredFailedBlockedAndEmptyOutcomesFromExecutionErrors() {
        var failed = StoredAnalysis.stopped(context(0), StoredAnalysis.State.FAILED, "Extraction adapter failed.");
        assertEquals(1, run(ANALYZE, failed));
        assertEquals(0, run(REOPEN, failed));
        assertTrue(log.messages().contains("status=FAILED eligible=5 analyzed=0 matched=0"));
        assertTrue(log.messages().contains("Extraction adapter failed."));
        assertEquals(3, run(ANALYZE, StoredAnalysis.stopped(context(1), StoredAnalysis.State.BLOCKED, null)));
        assertTrue(log.messages().contains("reason=INSUFFICIENT_ELIGIBLE_REVIEWS"));
        assertEquals(0, run(ANALYZE, StoredAnalysis.completed(context(0), EvidenceGrouping.group(List.of()), null)));
        assertTrue(log.messages().contains("status=EMPTY eligible=5 analyzed=5 matched=0"));
    }

    @Test
    void reportsCoverageAndTraceableHypothesesWithoutExcerptText() {
        String excerpt = "We need packaging that is easier to open.";
        String themeExcerpt = "A note about packaging.";
        var grouped = EvidenceGrouping.group(List.of(new Need(23, "packaging-access", excerpt),
                new Need(23, "packaging-access", themeExcerpt)));
        var stored = StoredAnalysis.completed(context(0), grouped, null);
        assertEquals(1, stored.evidence().size());
        var evidence = stored.evidence().iterator().next();
        assertEquals(themeExcerpt, evidence.excerpt());
        assertEquals(excerpt, evidence.requestExcerpt());
        assertEquals(0, run(REOPEN, stored));
        String messages = log.messages();
        assertTrue(messages.contains("status=COMPLETED eligible=5 analyzed=5 matched=1"));
        assertTrue(messages.contains("theme=packaging-access supporting=1 denominator=5 reviews=[23]"));
        assertTrue(messages.contains("Hypothesis: Easier-open packaging"));
        assertTrue(messages.contains("external-charge=0"));
        assertTrue(messages.contains("Explicit fixture requests in reviews [23]"));
        assertFalse(messages.contains(excerpt));
        assertFalse(messages.contains(themeExcerpt));
    }

    @Test
    void rejectsInvalidArgumentsAndReportsMissingOrInconsistentResultsWithoutLeakingDetails() {
        assertEquals(2, AnalysisCommand.run(new String[]{"result", "-1"}, _ -> fail("Read environment"),
                log.logger(), (_, _, _) -> fail("Opened database")));
        assertEquals(2, AnalysisCommand.run(REOPEN, _ -> null, log.logger(), (_, _, _) -> fail("Opened database")));
        assertEquals(2, AnalysisCommand.run(REOPEN, ENVIRONMENT, log.logger(), (_, _, _) -> Optional.empty()));
        assertEquals(2, AnalysisCommand.run(ANALYZE, ENVIRONMENT, log.logger(), (_, _, _) -> Optional.empty()));

        var broken = new StoredAnalysis(27L, context(0), StoredAnalysis.State.COMPLETED, null, 1, null,
                Set.of(), Set.of());
        assertEquals(1, run(REOPEN, broken));
        assertTrue(log.messages().contains("Result not found."));
        assertTrue(log.messages().contains("Snapshot not found."));
        assertFalse(log.messages().contains("Inconsistent stored evidence."));
        assertFalse(log.messages().contains("Result 27:"));
    }

    private int run(String[] args, StoredAnalysis result) {
        return AnalysisCommand.run(args, ENVIRONMENT, log.logger(), (_, _, _) -> Optional.of(result));
    }

    private static StoredAnalysis.Context context(int shortfall) {
        return new StoredAnalysis.Context(7, 12, 5, LocalDate.of(2026, 12, 30), 5 - shortfall, shortfall,
                SnapshotEvidence.syntheticScope(), new StoredAnalysis.Versions("fixture", 1, 1, 1),
                EvidenceGrouping.LIMITATION, EvidenceGrouping.UNCERTAINTY, null);
    }
}
