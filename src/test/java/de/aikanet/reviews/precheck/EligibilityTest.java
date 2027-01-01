package de.aikanet.reviews.precheck;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.importing.SnapshotEvidence.Review;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class EligibilityTest {

    private static final LocalDate DATE = LocalDate.of(2026, 12, 30);

    @Test
    void appliesDefaultAndConfiguredMinimumsToUniqueRetainedReviews() {
        assertEquals(1, count(499, 500).shortfall());
        assertEquals(0, count(500, 500).shortfall());
        assertEquals(1, count(599, 600).shortfall());
        assertEquals(0, count(600, 600).shortfall());
    }

    @Test
    void reconcilesExclusionsAndReportsEligibleDistributions() {
        var excluded = Map.of("DUPLICATE_ID", 1, "STAR_ONLY", 1, "EMPTY_TEXT", 1,
                "OUT_OF_SCOPE", 1, "INVALID_DATE", 1);
        var reviews = IntStream.of(-1, 0, 30, 31, 90, 91, 365, 366)
                .mapToObj(days -> review(days, DATE.minusDays(days))).toList();
        var report = Eligibility.evaluate(snapshot(reviews, excluded), new CheckInput(1, DATE, 500));

        assertEquals(13, report.rawCount());
        assertEquals(8, report.eligibleCount());
        assertEquals(492, report.shortfall());
        assertEquals(excluded, report.exclusions());
        assertEquals(Map.of("synthetic-store", 8), report.sources());
        assertEquals(Map.of("fictitious-target", 8), report.companies());
        assertEquals(Map.of("merchant", 8), report.reviewTypes());
        assertEquals(Map.of("FUTURE", 1, "DAYS_0_30", 2, "DAYS_31_90", 2, "DAYS_91_365", 2,
                "DAYS_366_PLUS", 1), report.ages());
    }

    @Test
    void failsClosedForDuplicateMissingOrMisattributedMembersAndInconsistentCounts() {
        Review review = review(1, DATE);
        Review wrongType = new Review(2, "synthetic-store", "fictitious-target", "product", "en", DATE);
        var input = new CheckInput(1, DATE, 1);

        assertThrows(IllegalStateException.class, () -> Eligibility.evaluate(snapshot(List.of(review, review), Map.of()), input));
        assertThrows(IllegalStateException.class, () -> Eligibility.evaluate(snapshot(List.of(wrongType), Map.of()), input));
        assertThrows(IllegalStateException.class, () -> Eligibility.evaluate(
                new SnapshotEvidence(1, 2, 1, Map.of(), List.of(review)), input));
        assertThrows(IllegalStateException.class, () -> Eligibility.evaluate(
                new SnapshotEvidence(1, 1, 1, Map.of(), List.of()), input));
    }

    private static Eligibility count(int eligible, int minimum) {
        var reviews = IntStream.range(0, eligible).mapToObj(id -> review(id + 1, DATE)).toList();
        return Eligibility.evaluate(snapshot(reviews, Map.of()), new CheckInput(1, DATE, minimum));
    }

    private static SnapshotEvidence snapshot(List<Review> reviews, Map<String, Integer> excluded) {
        int raw = reviews.size() + excluded.values().stream().mapToInt(Integer::intValue).sum();
        return new SnapshotEvidence(1, raw, reviews.size(), excluded, reviews);
    }

    private static Review review(long id, LocalDate publishedOn) {
        return new Review(id, "synthetic-store", "fictitious-target", "merchant", "en", publishedOn);
    }
}
