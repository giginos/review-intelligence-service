package de.aikanet.reviews.importing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.aikanet.reviews.importing.ReviewNormalization.Candidate;
import de.aikanet.reviews.importing.ReviewNormalization.IdentifiedReview;
import de.aikanet.reviews.importing.ReviewNormalization.Outcome;

@Service
class SnapshotImport {

    static final int PROFILE_VERSION = 2;

    private final ReviewRepository reviews;
    private final SnapshotRepository snapshots;
    private final ReviewNormalization normalization;
    private final RevokedReviews revoked;

    SnapshotImport(ReviewRepository reviews, SnapshotRepository snapshots, ReviewNormalization normalization,
                   RevokedReviews revoked) {
        this.reviews = reviews;
        this.snapshots = snapshots;
        this.normalization = normalization;
        this.revoked = revoked;
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public DatasetSnapshot importReviews(List<SyntheticJson.InputReview> input) {
        return importReviews(input, SyntheticCohort.TARGET);
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public DatasetSnapshot importReviews(List<SyntheticJson.InputReview> input, SyntheticCohort cohort) {
        var outcomes = new EnumMap<Outcome, Integer>(Outcome.class);
        var groups = group(input, outcomes, cohort);
        Map<String, StoredReview> existing = groups.isEmpty() ? Map.of()
                : reviews.findBySourceIdAndSourceReviewIdIn(ReviewNormalization.SOURCE, groups.keySet()).stream()
                        .collect(Collectors.toMap(StoredReview::sourceReviewId, review -> review));
        Set<DatasetSnapshot.SnapshotReview> retained = groups.entrySet().stream()
                .map(entry -> retain(entry.getValue(), existing.get(entry.getKey()), outcomes))
                .filter(Objects::nonNull)
                .map(DatasetSnapshot.SnapshotReview::new)
                .collect(Collectors.toUnmodifiableSet());
        var excluded = outcomes.entrySet().stream()
                .filter(entry -> entry.getKey() != Outcome.ELIGIBLE)
                .map(entry -> new DatasetSnapshot.ImportOutcome(entry.getKey().name(), entry.getValue()))
                .collect(Collectors.toUnmodifiableSet());
        String snapshotKey = snapshotKey(retained, outcomes, cohort);
        return snapshots.findBySnapshotKey(snapshotKey).orElseGet(() -> snapshots.save(new DatasetSnapshot(
                null, snapshotKey, PROFILE_VERSION, cohort.companyId(), ReviewNormalization.TYPE,
                ReviewNormalization.LANGUAGE, input.size(), retained.size(), excluded, retained)));
    }

    private Set<String> revokedKeys(List<IdentifiedReview> reviews) {
        var revokedKeys = new HashSet<String>();
        var keys = reviews.stream().map(IdentifiedReview::sourceReviewId).filter(Objects::nonNull)
                .distinct().map(RevokedReviews.Key::digest).toList();
        revoked.findAllById(keys).forEach(key -> revokedKeys.add(key.id()));
        return revokedKeys;
    }

    private Map<String, List<Candidate>> group(List<SyntheticJson.InputReview> input,
                                               Map<Outcome, Integer> outcomes, SyntheticCohort cohort) {
        var identified = input.stream().map(ReviewNormalization::identify).toList();
        var revokedKeys = revokedKeys(identified);
        return identified.stream().map(review -> candidate(review, revokedKeys, cohort))
                .filter(candidate -> {
                    if (candidate.review() != null) {
                        return true;
                    }
                    outcomes.merge(candidate.outcome(), 1, Integer::sum);
                    return false;
                })
                .collect(Collectors.groupingBy(candidate -> candidate.review().sourceReviewId(),
                        TreeMap::new, Collectors.toList()));
    }

    private Candidate candidate(IdentifiedReview review, Set<String> revokedKeys, SyntheticCohort cohort) {
        if (review.sourceReviewId() != null && revokedKeys.contains(RevokedReviews.Key.digest(review.sourceReviewId()))) {
            return new Candidate(null, Outcome.REVOKED_ID);
        }
        return normalization.normalize(review, cohort);
    }

    private Long retain(List<Candidate> group, StoredReview existing, Map<Outcome, Integer> outcomes) {
        Candidate first = group.getFirst();
        if (conflicts(first.review(), group, existing)) {
            outcomes.merge(Outcome.CONFLICTING_ID, group.size(), Integer::sum);
            return null;
        }
        if (group.size() > 1) {
            outcomes.merge(Outcome.DUPLICATE_ID, group.size() - 1, Integer::sum);
        }
        outcomes.merge(first.outcome(), 1, Integer::sum);
        if (first.outcome() != Outcome.ELIGIBLE) {
            return null;
        }
        return existing != null ? existing.id() : reviews.save(first.review()).id();
    }

    private static boolean conflicts(StoredReview candidate, List<Candidate> group, StoredReview existing) {
        return group.stream().anyMatch(other -> !candidate.equals(other.review()))
                || (existing != null && !candidate.equals(existing.withId(null)));
    }

    private static String snapshotKey(Set<DatasetSnapshot.SnapshotReview> retained,
                                      EnumMap<Outcome, Integer> outcomes, SyntheticCohort cohort) {
        // Sorted immutable review identities and counts define an equivalent snapshot within the database.
        String identity = List.of(PROFILE_VERSION, cohort.companyId(), ReviewNormalization.TYPE,
                ReviewNormalization.LANGUAGE, retained.stream().map(DatasetSnapshot.SnapshotReview::reviewId)
                        .sorted().toList(), outcomes).toString();
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(identity.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
