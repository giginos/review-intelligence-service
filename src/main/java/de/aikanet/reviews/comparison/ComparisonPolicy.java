package de.aikanet.reviews.comparison;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import de.aikanet.reviews.importing.SnapshotCatalog.ComparisonSnapshot;
import de.aikanet.reviews.importing.SnapshotEvidence.Review;
import de.aikanet.reviews.importing.SyntheticCohort;
import de.aikanet.reviews.precheck.CheckInput;
import de.aikanet.reviews.precheck.ReviewAge;

final class ComparisonPolicy {

    static final String INVALID_ROLES = "EXPECTED_TARGET_AND_COMPARATOR";
    private static final Comparator<Review> PUBLICATION_DATE = Comparator.comparing(Review::publishedOn);

    private ComparisonPolicy() {
    }

    static Assessment assess(ComparisonInput input, ComparisonSnapshot target, ComparisonSnapshot comparator) {
        String scopeProblem = scopeProblem(target, comparator);
        var date = input.target().asOfDate();
        var window = scopeProblem == null ? sharedWindow(target, comparator, date) : null;
        var targetSlice = slice(target, input.target(), window, scopeProblem == null);
        var comparatorSlice = slice(comparator, input.target(), window, scopeProblem == null);
        String reason = scopeProblem == null ? periodProblem(window, targetSlice, comparatorSlice) : scopeProblem;
        return new Assessment(targetSlice, comparatorSlice, window, reason);
    }

    private static String scopeProblem(ComparisonSnapshot target, ComparisonSnapshot comparator) {
        if (!expectedCohorts(target, comparator)) {
            return INVALID_ROLES;
        }
        if (!target.scope().reviewType().equals(comparator.scope().reviewType())) {
            return "MISMATCHED_REVIEW_TYPE";
        }
        if (!target.scope().language().equals(comparator.scope().language())) {
            return "MISMATCHED_LANGUAGE";
        }
        return membershipProblem(target, comparator);
    }

    private static boolean expectedCohorts(ComparisonSnapshot target, ComparisonSnapshot comparator) {
        return SyntheticCohort.TARGET.companyId().equals(target.scope().companyId())
                && SyntheticCohort.COMPARATOR.companyId().equals(comparator.scope().companyId());
    }

    private static String membershipProblem(ComparisonSnapshot target, ComparisonSnapshot comparator) {
        if (!target.recognized() || !comparator.recognized()) {
            return "UNSUPPORTED_SYNTHETIC_SCOPE";
        }
        verifyCounts(target);
        verifyCounts(comparator);
        return evidenceProblem(target, comparator);
    }

    private static String evidenceProblem(ComparisonSnapshot target, ComparisonSnapshot comparator) {
        if (!expectedSource(target) || !expectedSource(comparator)) {
            return "MISMATCHED_SOURCE";
        }
        if (!expectedLanguage(target) || !expectedLanguage(comparator)) {
            return "MISMATCHED_LANGUAGE";
        }
        return membershipTypeProblem(target, comparator);
    }

    private static String membershipTypeProblem(ComparisonSnapshot target, ComparisonSnapshot comparator) {
        if (!expectedReviewType(target) || !expectedReviewType(comparator)) {
            return "MISMATCHED_REVIEW_TYPE";
        }
        return attributed(target) && attributed(comparator) ? null : "MISMATCHED_ATTRIBUTION";
    }

    private static boolean expectedLanguage(ComparisonSnapshot snapshot) {
        return snapshot.data().reviews().stream().allMatch(review -> snapshot.scope().language().equals(review.language()));
    }

    private static boolean expectedReviewType(ComparisonSnapshot snapshot) {
        return snapshot.data().reviews().stream()
                .allMatch(review -> snapshot.scope().reviewType().equals(review.reviewType()));
    }

    private static void verifyCounts(ComparisonSnapshot snapshot) {
        var data = snapshot.data();
        long excluded = data.exclusions().values().stream().mapToLong(Integer::longValue).sum();
        if (data.reviews().size() != data.eligibleCount() || data.rawCount() != data.eligibleCount() + excluded
                || data.reviews().stream().map(Review::id).distinct().count() != data.eligibleCount()) {
            throw new IllegalStateException("Inconsistent comparison snapshot membership.");
        }
    }

    private static boolean expectedSource(ComparisonSnapshot snapshot) {
        String expected = SyntheticCohort.TARGET.scope().sourceId();
        return expected.equals(snapshot.scope().sourceId())
                && snapshot.data().reviews().stream().allMatch(review -> expected.equals(review.sourceId()));
    }

    private static boolean attributed(ComparisonSnapshot snapshot) {
        return snapshot.data().reviews().stream()
                .allMatch(review -> snapshot.scope().companyId().equals(review.companyId()));
    }

    private static Window sharedWindow(ComparisonSnapshot target, ComparisonSnapshot comparator, LocalDate asOf) {
        var requested = new Window(asOf.minusDays(364), asOf);
        var left = observedWindow(target, requested);
        var right = observedWindow(comparator, requested);
        if (left == null || right == null) {
            return null;
        }
        return left.overlap(right);
    }

    private static Window observedWindow(ComparisonSnapshot snapshot, Window requested) {
        var reviews = snapshot.data().reviews().stream().filter(requested::includes).sorted(PUBLICATION_DATE).toList();
        return reviews.isEmpty() ? null : new Window(reviews.getFirst().publishedOn(), reviews.getLast().publishedOn());
    }

    private static Slice slice(ComparisonSnapshot snapshot, CheckInput input, Window window, boolean dateGateRan) {
        var data = snapshot.data();
        var selected = window == null ? List.<Review>of() : data.reviews().stream().filter(window::includes).toList();
        Map<String, Integer> ages = snapshot.recognized()
                ? counts(data.reviews(), review -> ReviewAge.bucket(review.publishedOn(), input.asOfDate())) : null;
        var counts = new ComparisonReport.Cohort(Long.toString(data.id()), snapshot.scope(), data.rawCount(),
                data.eligibleCount(), dateGateRan ? data.eligibleCount() - selected.size() : null, selected.size(),
                Math.max(0, input.minimum() - selected.size()), data.exclusions(), ages, distribution(snapshot));
        return new Slice(counts, selected);
    }

    private static ComparisonReport.Distribution distribution(ComparisonSnapshot snapshot) {
        if (!snapshot.recognized()) {
            return null;
        }
        var reviews = snapshot.data().reviews();
        return new ComparisonReport.Distribution(counts(reviews, Review::sourceId), counts(reviews, Review::companyId),
                counts(reviews, Review::reviewType), counts(reviews, Review::language));
    }

    private static Map<String, Integer> counts(List<Review> reviews, Function<Review, String> dimension) {
        return reviews.stream().collect(Collectors.groupingBy(dimension, Collectors.summingInt(_ -> 1)));
    }

    private static String periodProblem(Window window, Slice target, Slice comparator) {
        if (window == null) {
            return "NO_SHARED_PUBLICATION_PERIOD";
        }
        return target.counts().shortfall() + (long) comparator.counts().shortfall() > 0
                ? "INSUFFICIENT_COMPARABLE_REVIEWS" : null;
    }

    record Window(LocalDate from, LocalDate through) {
        Window overlap(Window other) {
            var start = from.isAfter(other.from) ? from : other.from;
            var end = through.isBefore(other.through) ? through : other.through;
            return start.isAfter(end) ? null : new Window(start, end);
        }

        boolean includes(Review review) {
            return !review.publishedOn().isBefore(from) && !review.publishedOn().isAfter(through);
        }

        ComparisonReport.Period display() {
            return new ComparisonReport.Period(from.toString(), through.toString());
        }
    }

    record Slice(ComparisonReport.Cohort counts, List<Review> reviews) {
    }

    record Assessment(Slice target, Slice comparator, Window window, String reason) {
    }
}
