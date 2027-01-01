package de.aikanet.reviews.importing;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;

@Service
public class SnapshotCatalog {

    private final SnapshotRepository snapshots;
    private final ReviewRepository reviews;

    SnapshotCatalog(SnapshotRepository snapshots, ReviewRepository reviews) {
        this.snapshots = snapshots;
        this.reviews = reviews;
    }

    public Optional<SnapshotEvidence> find(long id) {
        return snapshots.findById(id).map(this::evidence);
    }

    public boolean exists(long id) {
        return snapshots.existsById(id);
    }

    public List<SnapshotEvidence.ReviewText> readText(SnapshotEvidence snapshot) {
        var ids = snapshot.reviews().stream().map(SnapshotEvidence.Review::id).sorted().toList();
        var retained = reviews.findTextByIdInOrderById(ids);
        if (!ids.equals(retained.stream().map(SnapshotEvidence.ReviewText::id).toList())) {
            throw new IllegalStateException("Inconsistent snapshot text membership.");
        }
        return List.copyOf(retained);
    }

    private SnapshotEvidence evidence(DatasetSnapshot snapshot) {
        requireSyntheticScope(snapshot);
        var ids = snapshot.reviews().stream().map(DatasetSnapshot.SnapshotReview::reviewId).toList();
        if (ids.size() != snapshot.eligibleCount()) {
            throw new IllegalStateException("Inconsistent snapshot membership.");
        }
        var retained = ids.isEmpty() ? List.<SnapshotEvidence.Review>of()
                : reviews.findAllByIdInAndLanguage(ids, snapshot.language());
        var excluded = snapshot.outcomes().stream().collect(Collectors.toUnmodifiableMap(
                outcome -> exclusionName(outcome.reason()), DatasetSnapshot.ImportOutcome::recordCount));
        return new SnapshotEvidence(snapshot.id(), snapshot.rawCount(), snapshot.eligibleCount(), excluded, retained);
    }

    private static void requireSyntheticScope(DatasetSnapshot snapshot) {
        if (!inSyntheticScope(snapshot)) {
            throw new IllegalStateException("Unsupported snapshot profile.");
        }
    }

    static boolean inSyntheticScope(DatasetSnapshot snapshot) {
        return supportedProfile(snapshot.profileVersion())
                && ReviewNormalization.COMPANY.equals(snapshot.companyId())
                && ReviewNormalization.TYPE.equals(snapshot.reviewType())
                && ReviewNormalization.LANGUAGE.equals(snapshot.language());
    }

    private static boolean supportedProfile(int version) {
        return version == 1 || version == SnapshotImport.PROFILE_VERSION;
    }

    private static String exclusionName(String reason) {
        var outcome = ReviewNormalization.Outcome.valueOf(reason);
        if (outcome == ReviewNormalization.Outcome.ELIGIBLE) {
            throw new IllegalStateException("Invalid snapshot exclusion.");
        }
        return outcome.name();
    }
}
