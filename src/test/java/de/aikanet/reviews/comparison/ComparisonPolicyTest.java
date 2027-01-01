package de.aikanet.reviews.comparison;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.SnapshotCatalog.ComparisonSnapshot;
import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.importing.SnapshotEvidence.Review;
import de.aikanet.reviews.importing.SnapshotEvidence.Scope;
import de.aikanet.reviews.importing.SyntheticCohort;
import de.aikanet.reviews.precheck.CheckInput;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ComparisonPolicyTest {

    static final LocalDate DATE = LocalDate.of(2026, 12, 30);
    static final ComparisonInput INPUT = new ComparisonInput(new CheckInput(1, DATE, 500), 2);

    @Test
    void requiresTheMinimumWithinTheActualSharedDateRangeOnBothSides() {
        var target = snapshot(SyntheticCohort.TARGET, 550, DATE, DATE.minusDays(1));
        var comparator = snapshot(SyntheticCohort.COMPARATOR, 499, DATE, DATE);
        var blocked = ComparisonPolicy.assess(INPUT, target, comparator);
        assertEquals("INSUFFICIENT_COMPARABLE_REVIEWS", blocked.reason());
        assertEquals(499, blocked.comparator().counts().eligible());
        assertEquals(1, blocked.comparator().counts().shortfall());
        assertEquals(1, blocked.target().counts().outsidePeriod());
        assertEquals(new ComparisonPolicy.Window(DATE, DATE), blocked.window());

        var eligible = snapshot(SyntheticCohort.COMPARATOR, 500, DATE, DATE);
        assertNull(ComparisonPolicy.assess(INPUT, target, eligible).reason());
        var raised = new ComparisonInput(new CheckInput(1, DATE, 600), 2);
        assertEquals(100, ComparisonPolicy.assess(raised, target, eligible).comparator().counts().shortfall());
    }

    @Test
    void usesInclusiveWindowAndBlocksDisjointOrUnavailablePeriods() {
        var first = DATE.minusDays(364);
        var target = snapshot(SyntheticCohort.TARGET, 501, first, first.minusDays(1));
        var comparator = snapshot(SyntheticCohort.COMPARATOR, 501, first, DATE.plusDays(1));
        var assessed = ComparisonPolicy.assess(INPUT, target, comparator);
        assertNull(assessed.reason());
        assertEquals(new ComparisonPolicy.Window(first, first), assessed.window());
        assertEquals(500, assessed.target().counts().eligible());
        assertEquals(1, assessed.comparator().counts().ages().get("FUTURE"));

        var apart = snapshot(SyntheticCohort.COMPARATOR, 500, DATE, DATE);
        var noOverlap = ComparisonPolicy.assess(INPUT, target, apart);
        assertEquals("NO_SHARED_PUBLICATION_PERIOD", noOverlap.reason());
        assertEquals(501, noOverlap.target().counts().outsidePeriod());
        assertEquals(500, noOverlap.comparator().counts().outsidePeriod());
        var old = snapshot(SyntheticCohort.TARGET, 500, first.minusDays(1), first.minusDays(1));
        assertEquals("NO_SHARED_PUBLICATION_PERIOD", ComparisonPolicy.assess(INPUT, old, apart).reason());
    }

    @Test
    void rejectsWrongRolesMismatchedDimensionsAndUnrecognizedProfiles() {
        var target = snapshot(SyntheticCohort.TARGET, 500, DATE, DATE);
        var comparator = snapshot(SyntheticCohort.COMPARATOR, 500, DATE, DATE);
        assertEquals("EXPECTED_TARGET_AND_COMPARATOR", ComparisonPolicy.assess(INPUT, target, target).reason());
        var otherType = new Scope("synthetic-store", "fictitious-comparator", "product", "en");
        assertEquals("MISMATCHED_REVIEW_TYPE", reasonWithScope(target, comparator, otherType));
        var otherLanguage = new Scope("synthetic-store", "fictitious-comparator", "merchant", "de");
        assertEquals("MISMATCHED_LANGUAGE", reasonWithScope(target, comparator, otherLanguage));
        var otherSource = new Scope("different-source", "fictitious-comparator", "merchant", "en");
        assertEquals("MISMATCHED_SOURCE", reasonWithScope(target, comparator, otherSource));
        var unrecognized = new ComparisonSnapshot(comparator.scope(), comparator.data(), false);
        var unsupported = ComparisonPolicy.assess(INPUT, target, unrecognized);
        assertEquals("UNSUPPORTED_SYNTHETIC_SCOPE", unsupported.reason());
        assertNull(unsupported.comparator().counts().ages());
        assertNull(unsupported.comparator().counts().distribution());
        var inconsistent = new SnapshotEvidence(2, 500, 500, Map.of(), List.of());
        assertThrows(IllegalStateException.class, () -> ComparisonPolicy.assess(INPUT, target,
                new ComparisonSnapshot(comparator.scope(), inconsistent, true)));
    }

    @Test
    void identifiesTheSourceOfAnInconsistentMemberEvenWithTheConfiguredScope() {
        var target = snapshot(SyntheticCohort.TARGET, 500, DATE, DATE);
        var scope = SyntheticCohort.COMPARATOR.scope();
        var wrongSource = new Review(1001, "different-source", scope.companyId(), scope.reviewType(), scope.language(), DATE);
        var data = new SnapshotEvidence(2, 1, 1, Map.of(), List.of(wrongSource));
        var assessment = ComparisonPolicy.assess(INPUT, target, new ComparisonSnapshot(scope, data, true));
        assertEquals("MISMATCHED_SOURCE", assessment.reason());
        assertNull(assessment.target().counts().outsidePeriod());
        assertNull(assessment.comparator().counts().outsidePeriod());
        assertEquals(Map.of("different-source", 1), assessment.comparator().counts().distribution().sources());
    }

    @Test
    void reportsTheActualWrongLanguageWithoutDiscardingTheMember() {
        var target = snapshot(SyntheticCohort.TARGET, 500, DATE, DATE);
        var scope = SyntheticCohort.COMPARATOR.scope();
        var wrongLanguage = new Review(1001, scope.sourceId(), scope.companyId(), scope.reviewType(), "de", DATE);
        var data = new SnapshotEvidence(2, 1, 1, Map.of(), List.of(wrongLanguage));
        var assessment = ComparisonPolicy.assess(INPUT, target, new ComparisonSnapshot(scope, data, true));
        assertEquals("MISMATCHED_LANGUAGE", assessment.reason());
        assertEquals(Map.of("de", 1), assessment.comparator().counts().distribution().languages());
        assertEquals(1, assessment.comparator().counts().retained());
        assertEquals(Map.of("DAYS_0_30", 1), assessment.comparator().counts().ages());
    }

    @Test
    void identifiesTheReviewTypeOfAnInconsistentMember() {
        var target = snapshot(SyntheticCohort.TARGET, 500, DATE, DATE);
        var scope = SyntheticCohort.COMPARATOR.scope();
        var wrongType = new Review(1001, scope.sourceId(), scope.companyId(), "product", scope.language(), DATE);
        var data = new SnapshotEvidence(2, 1, 1, Map.of(), List.of(wrongType));
        var assessment = ComparisonPolicy.assess(INPUT, target, new ComparisonSnapshot(scope, data, true));
        assertEquals("MISMATCHED_REVIEW_TYPE", assessment.reason());
        assertEquals(Map.of("product", 1), assessment.comparator().counts().distribution().reviewTypes());
    }

    private static String reasonWithScope(ComparisonSnapshot target, ComparisonSnapshot comparator, Scope scope) {
        return ComparisonPolicy.assess(INPUT, target, new ComparisonSnapshot(scope, comparator.data(), true)).reason();
    }

    static ComparisonSnapshot snapshot(SyntheticCohort cohort, int size, LocalDate main, LocalDate first) {
        var scope = cohort.scope();
        long offset = cohort == SyntheticCohort.TARGET ? 0 : 1000;
        var members = LongStream.rangeClosed(1, size).mapToObj(index -> new Review(index + offset,
                scope.sourceId(), scope.companyId(), scope.reviewType(), scope.language(), index == 1 ? first : main)).toList();
        var data = new SnapshotEvidence(1 + cohort.ordinal(), size + 1, size, Map.of("EMPTY_TEXT", 1), members);
        return new ComparisonSnapshot(scope, data, true);
    }
}
