package de.aikanet.reviews.results;

import java.lang.reflect.Proxy;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
import de.aikanet.reviews.precheck.CheckInput;
import de.aikanet.reviews.precheck.PrecheckService.Selection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.fail;

class ArtifactReuseTest {

    @Test
    void keyBindsTheSnapshotEffectiveInputsAndProcessingVersions() {
        LocalDate date = LocalDate.of(2026, 12, 30);
        var input = new CheckInput(12, date, 500);
        var versions = new StoredAnalysis.Versions("fixture", 1, 1, 1);
        String key = StandaloneAnalysis.reuseKey(input, versions);
        assertEquals(key, StandaloneAnalysis.reuseKey(new CheckInput(12, date, 500), versions));
        for (CheckInput changed : List.of(new CheckInput(13, date, 500), new CheckInput(12, date.plusDays(1), 500),
                new CheckInput(12, date, 501))) {
            assertNotEquals(key, StandaloneAnalysis.reuseKey(changed, versions));
        }
        for (StoredAnalysis.Versions changed : List.of(new StoredAnalysis.Versions("fixture-next", 1, 1, 1),
                new StoredAnalysis.Versions("fixture", 2, 1, 1), new StoredAnalysis.Versions("fixture", 1, 2, 1),
                new StoredAnalysis.Versions("fixture", 1, 1, 2))) {
            assertNotEquals(key, StandaloneAnalysis.reuseKey(input, changed));
        }
    }

    @Test
    void cacheHitSkipsSelectionAndFreshRunsDoNotWriteAReuseKey() {
        var input = new CheckInput(12, LocalDate.of(2026, 12, 30), 1);
        var versions = new StoredAnalysis.Versions("fixture", 1, 1, 1);
        var context = new StoredAnalysis.Context(7, 12, 1, input.asOfDate(), 1, 0,
                SnapshotEvidence.syntheticScope(), versions, EvidenceGrouping.LIMITATION, EvidenceGrouping.UNCERTAINTY, null);
        var previous = StoredAnalysis.completed(context, EvidenceGrouping.group(List.of()), "fixture-key");
        var cached = new StandaloneAnalysis(_ -> fail("Cache hit must skip selection"),
                results(Optional.of(previous), _ -> fail("Cache hit must skip writes")));
        assertSame(previous, cached.analyze(input, false).orElseThrow());

        var fresh = new StandaloneAnalysis(_ -> Optional.of(
                new Selection(8, 1, 0, List.of(new ReviewText(4, "It should be easier to open.")))),
                results(Optional.empty(), result -> {
                    assertNull(result.reuseKey());
                    return result;
                }));
        var regenerated = fresh.analyze(input, true).orElseThrow();
        assertEquals(8, regenerated.context().precheckRunId());
        assertEquals(1, regenerated.evidence().size());
    }

    @Test
    void blockedAnalysisIsStoredWithoutAReuseKey() {
        var input = new CheckInput(12, LocalDate.of(2026, 12, 30), 2);
        var service = new StandaloneAnalysis(_ -> Optional.of(new Selection(9, 1, 1, List.of())),
                results(Optional.empty(), result -> {
                    assertNull(result.reuseKey());
                    return result;
                }));
        assertEquals(StoredAnalysis.State.BLOCKED, service.analyze(input, false).orElseThrow().state());
    }

    private static AnalysisResults results(Optional<StoredAnalysis> existing, UnaryOperator<StoredAnalysis> save) {
        return (AnalysisResults) Proxy.newProxyInstance(AnalysisResults.class.getClassLoader(),
                new Class<?>[]{AnalysisResults.class}, (_, method, arguments) -> switch (method.getName()) {
                    case "findByReuseKey" -> existing;
                    case "save" -> save.apply((StoredAnalysis) arguments[0]);
                    default -> throw new AssertionError(method);
                });
    }
}
