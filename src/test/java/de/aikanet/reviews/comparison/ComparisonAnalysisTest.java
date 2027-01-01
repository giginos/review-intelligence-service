package de.aikanet.reviews.comparison;

import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.SnapshotEvidence.Review;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
import de.aikanet.reviews.importing.SyntheticCohort;
import de.aikanet.reviews.testing.TestLog;

import static de.aikanet.reviews.comparison.ComparisonPolicyTest.DATE;
import static de.aikanet.reviews.comparison.ComparisonPolicyTest.INPUT;
import static de.aikanet.reviews.comparison.ComparisonPolicyTest.snapshot;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ComparisonAnalysisTest {

    private static final String REQUEST = "We need packaging that is easier to open.";
    private final ComparisonResults results = new ComparisonResults(repository());
    private final TestLog log = new TestLog();

    @Test
    void storesTheSampleEvidenceRatesAndOnlyQualifyingTargetHypotheses() {
        var service = service(500, reviews -> reviews.stream().map(ComparisonAnalysisTest::review).toList());
        var result = service.compare(INPUT).orElseThrow();
        assertEquals(result, results.find(41).orElseThrow());
        var report = result.report();
        assertEquals(ComparisonReport.Status.COMPLETED, report.status());
        var theme = report.themes().getFirst();
        assertEquals(2, theme.target().matched());
        assertEquals(1, theme.comparator().matched());
        assertEquals("0.40", theme.target().percent().toPlainString());
        assertEquals("0.20", theme.comparator().percent().toPlainString());
        assertEquals(REQUEST, theme.target().evidence().getFirst().excerpt());
        assertTrue(theme.target().evidence().getFirst().supportingRequest());
        assertFalse(theme.target().evidence().getLast().supportingRequest());
        assertNotNull(theme.hypothesis());

        ComparisonCommand.write(result, log.logger());
        assertTrue(log.messages().contains("Target 2/500 (0.40%)"));
        assertTrue(log.messages().contains("Unverified hypothesis:"));
        assertTrue(log.messages().contains("Only the first configured matching theme per review"));
        assertTrue(log.messages().contains("external-charge=0"));
        assertFalse(log.messages().contains(REQUEST));
    }

    @Test
    void doesNotClaimAPeerRelationshipWhenTheSelectedRolesAreWrong() {
        var target = snapshot(SyntheticCohort.TARGET, 500, DATE, DATE);
        var service = new ComparisonAnalysis(_ -> Optional.of(target), _ -> fail("Unexpected text read"), results);
        var blocked = service.compare(INPUT).orElseThrow();
        assertNull(blocked.report().relationship());
        ComparisonCommand.write(blocked, log.logger());
        assertTrue(log.messages().contains("EXPECTED_TARGET_AND_COMPARATOR"));
        assertFalse(log.messages().contains("Fictional peer"));
    }

    @Test
    void leavesEqualRatesAsObservedEvidenceEvenWithAQualifyingRequest() {
        var service = service(500, reviews -> reviews.stream().map(item ->
                new ReviewText(item.id(), item.id() == 1 || item.id() == 1001 ? REQUEST : "Neutral text.")).toList());
        var report = service.compare(INPUT).orElseThrow().report();
        assertEquals(ComparisonReport.Status.COMPLETED, report.status());
        assertNull(report.themes().getFirst().hypothesis());
    }

    @Test
    void higherTargetRateStillRequiresAQualifyingTargetRequest() {
        var service = service(500, reviews -> reviews.stream().map(item -> switch ((int) item.id()) {
            case 1, 2 -> new ReviewText(item.id(), "This parcel was easier to open.");
            case 1001 -> new ReviewText(item.id(), REQUEST);
            default -> new ReviewText(item.id(), "Neutral text.");
        }).toList());
        service.compare(INPUT).orElseThrow();
        var theme = results.find(41).orElseThrow().report().themes().getFirst();
        assertEquals(2, theme.target().matched());
        assertEquals(1, theme.comparator().matched());
        assertTrue(theme.comparator().evidence().getFirst().supportingRequest());
        assertNull(theme.hypothesis());
    }

    @Test
    void explainsDifferentExactRatesWhenDisplayedRatesTie() {
        var service = service(501, 502, reviews -> reviews.stream().map(item ->
                new ReviewText(item.id(), item.id() == 1 || item.id() == 1001 ? REQUEST : "Neutral text.")).toList());
        var result = service.compare(INPUT).orElseThrow();
        var theme = result.report().themes().getFirst();
        assertEquals(theme.target().percent(), theme.comparator().percent());
        assertNotNull(theme.hypothesis());
        ComparisonCommand.write(result, log.logger());
        assertTrue(log.messages().contains("Rounded rates match. Target has the higher exact rate."));
    }

    @Test
    void storesBlockedOutcomesWithoutLoadingTextAndRejectsUnknownSnapshots() {
        var service = service(499, _ -> fail("Blocked comparison read review text"));
        var blocked = service.compare(INPUT).orElseThrow();
        assertEquals(ComparisonReport.Status.BLOCKED, blocked.report().status());
        assertEquals(1, blocked.report().comparator().shortfall());
        assertTrue(blocked.report().themes().isEmpty());
        assertTrue(service.compare(new ComparisonInput(INPUT.target(), 99)).isEmpty());
        assertTrue(results.find(99).isEmpty());
        ComparisonCommand.write(blocked, log.logger());
        assertTrue(log.messages().contains("INSUFFICIENT_COMPARABLE_REVIEWS"));
    }

    @Test
    void validatesCommandInputsWithoutAccessingTheDatabase() {
        assertEquals(2, ComparisonCommand.run(new String[]{"compare", "1", "2", "2026-12-30", "499"},
                _ -> fail("Read environment before validating the minimum"), log.logger()));
        assertEquals(2, ComparisonCommand.run(new String[]{"compare", "1", "2", "2026-12-30"}, _ -> null, log.logger()));
        assertEquals(2, ComparisonCommand.run(new String[]{"comparison", "-1"}, _ -> null, log.logger()));
        assertEquals(2, ComparisonCommand.run(new String[]{"comparison", "1"}, _ -> null, log.logger()));
        assertEquals(600, ComparisonInput.parse(new String[]{"compare", "1", "2", "2026-12-30", "600"}).target().minimum());
        assertThrows(IllegalArgumentException.class, () -> ComparisonInput.parse(new String[]{"compare"}));
    }

    private ComparisonAnalysis service(int comparatorSize, Function<List<Review>, List<ReviewText>> text) {
        return service(500, comparatorSize, text);
    }

    private ComparisonAnalysis service(int targetSize, int comparatorSize, Function<List<Review>, List<ReviewText>> text) {
        var data = Map.of(1L, snapshot(SyntheticCohort.TARGET, targetSize, DATE, DATE),
                2L, snapshot(SyntheticCohort.COMPARATOR, comparatorSize, DATE, DATE));
        return new ComparisonAnalysis(id -> Optional.ofNullable(data.get(id)), text, results);
    }

    private static ReviewText review(Review item) {
        String text = switch ((int) item.id()) {
            case 1 -> REQUEST;
            case 2, 1001 -> "A package that was easier to open.";
            default -> "Neutral text.";
        };
        return new ReviewText(item.id(), text);
    }

    private static StoredComparisons repository() {
        var stored = new AtomicReference<StoredComparison>();
        return (StoredComparisons) Proxy.newProxyInstance(StoredComparisons.class.getClassLoader(),
                new Class<?>[]{StoredComparisons.class}, (_, method, args) -> switch (method.getName()) {
                    case "save" -> {
                        var row = (StoredComparison) args[0];
                        assertEquals(1, row.targetSnapshotId());
                        assertEquals(2, row.comparatorSnapshotId());
                        stored.set(new StoredComparison(41L, row.targetSnapshotId(), row.comparatorSnapshotId(), row.report()));
                        yield stored.get();
                    }
                    case "findById" -> Optional.ofNullable(stored.get()).filter(row -> row.id().equals(args[0]));
                    default -> throw new AssertionError(method);
                });
    }
}
