package de.aikanet.reviews.results;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.extraction.Extractor.Need;
import de.aikanet.reviews.importing.SnapshotEvidence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class StoredResultReaderTest {

    private static final long REVIEW_ID = 9_007_199_254_740_993L;
    private static final String REQUEST = "We need packaging that is easier to open.";

    @Test
    void showsTheStoredRunCoverageAndExactSupportingReview() {
        var grouped = EvidenceGrouping.group(List.of(new Need(REVIEW_ID, "packaging-access", REQUEST)));
        var result = view(StoredAnalysis.completed(context(0), grouped, null));

        assertEquals("COMPLETED", result.status());
        assertEquals("42", result.run().snapshotId());
        assertEquals("15", result.run().precheckRunId());
        assertEquals(new StoredResultReader.Coverage(5, 5, 5, 1, 0), result.coverage());
        assertEquals(EvidenceGrouping.UNCERTAINTY, result.uncertainty());
        assertEquals(EvidenceGrouping.LIMITATION, result.limitations());
        var group = result.groups().getFirst();
        assertEquals("packaging-access", group.theme());
        assertEquals("First-attempt opening success rate", group.hypothesis().kpi());
        assertEquals(List.of(new StoredResultReader.Evidence(Long.toString(REVIEW_ID), REQUEST, REQUEST)),
                group.evidence());
    }

    @Test
    void distinguishesEmptyBlockedAndFailedCoverage() {
        var grouped = EvidenceGrouping.group(List.of(new Need(23, "packaging-access", "A note about packaging.")));
        var empty = view(StoredAnalysis.completed(context(0), grouped, null));
        assertEquals("EMPTY", empty.status());
        assertEquals(new StoredResultReader.Coverage(5, 5, 5, 1, 0), empty.coverage());
        assertNull(empty.groups().getFirst().hypothesis());

        var blocked = view(StoredAnalysis.stopped(context(1), StoredAnalysis.State.BLOCKED, null));
        assertEquals("BLOCKED", blocked.status());
        assertEquals(new StoredResultReader.Coverage(5, 4, 0, 0, 1), blocked.coverage());
        assertEquals("Insufficient eligible reviews.", blocked.reason());

        var failed = view(StoredAnalysis.stopped(context(0), StoredAnalysis.State.FAILED, "Extraction adapter failed."));
        assertEquals("FAILED", failed.status());
        assertEquals(new StoredResultReader.Coverage(5, 5, 0, 0, 0), failed.coverage());
        assertEquals("Extraction adapter failed.", failed.reason());
    }

    @Test
    void rejectsInconsistentEvidenceBeforeReturningAResult() {
        var broken = new StoredAnalysis(27L, context(0), StoredAnalysis.State.COMPLETED, null, 1, null,
                Set.of(), Set.of());
        assertThrows(IllegalStateException.class, () -> StoredResultReader.toResult(broken));
    }

    private static StoredResultReader.Result view(StoredAnalysis analysis) {
        return StoredResultReader.toResult(new StoredAnalysis(27L, analysis.context(), analysis.state(),
                analysis.failureReason(), analysis.matchedCount(), null, analysis.groups(), analysis.evidence()));
    }

    private static StoredAnalysis.Context context(int shortfall) {
        return new StoredAnalysis.Context(15, 42, 5, LocalDate.of(2026, 12, 30), 5 - shortfall, shortfall,
                SnapshotEvidence.syntheticScope(), new StoredAnalysis.Versions("fixture", 1, 1, 1),
                EvidenceGrouping.LIMITATION, EvidenceGrouping.UNCERTAINTY, null);
    }
}
