package de.aikanet.reviews.precheck;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.importing.SnapshotEvidence.Review;

record Eligibility(int rawCount, int eligibleCount, int shortfall, Map<String, Integer> exclusions,
                   Map<String, Integer> sources, Map<String, Integer> companies,
                   Map<String, Integer> reviewTypes, Map<String, Integer> ages) {

    static Eligibility evaluate(SnapshotEvidence snapshot, CheckInput input) {
        var reviews = snapshot.reviews();
        requireConsistentMembership(snapshot);
        int eligible = reviews.size();
        return new Eligibility(snapshot.rawCount(), eligible, Math.max(0, input.minimum() - eligible),
                snapshot.exclusions(), counts(reviews, Review::sourceId), counts(reviews, Review::companyId),
                counts(reviews, Review::reviewType),
                counts(reviews, review -> ReviewAge.bucket(review.publishedOn(), input.asOfDate())));
    }

    private static void requireConsistentMembership(SnapshotEvidence snapshot) {
        var reviews = snapshot.reviews();
        if (reviews.size() != snapshot.eligibleCount()
                || reviews.stream().map(Review::id).distinct().count() != reviews.size()
                || reviews.stream().anyMatch(review -> !review.inSyntheticScope())) {
            throw new IllegalStateException("Inconsistent snapshot membership.");
        }
        long excluded = snapshot.exclusions().values().stream().mapToLong(Integer::longValue).sum();
        if (snapshot.rawCount() != reviews.size() + excluded) {
            throw new IllegalStateException("Inconsistent snapshot counts.");
        }
    }

    private static Map<String, Integer> counts(List<Review> reviews, Function<Review, String> dimension) {
        return reviews.stream().collect(Collectors.groupingBy(dimension, Collectors.summingInt(_ -> 1)));
    }
}
