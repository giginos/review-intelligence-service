package de.aikanet.reviews.importing;

import java.util.List;
import java.util.Map;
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
        return snapshots.findById(id).map(snapshot -> {
            requireSyntheticScope(snapshot);
            return evidence(snapshot, true);
        });
    }

    public Optional<ComparisonSnapshot> forComparison(long id) {
        return snapshots.findById(id).map(this::comparisonSnapshot);
    }

    public boolean exists(long id) {
        return snapshots.existsById(id);
    }

    public List<SnapshotEvidence.ReviewText> readText(SnapshotEvidence snapshot) {
        return readText(snapshot.reviews());
    }

    public List<SnapshotEvidence.ReviewText> readText(List<SnapshotEvidence.Review> members) {
        var ids = members.stream().map(SnapshotEvidence.Review::id).sorted().toList();
        var retained = reviews.findTextByIdInOrderById(ids);
        if (!ids.equals(retained.stream().map(SnapshotEvidence.ReviewText::id).toList())) {
            throw new IllegalStateException("Inconsistent snapshot text membership.");
        }
        return List.copyOf(retained);
    }

    private SnapshotEvidence evidence(DatasetSnapshot snapshot, boolean standalone) {
        var ids = snapshot.reviews().stream().map(DatasetSnapshot.SnapshotReview::reviewId).toList();
        if (ids.size() != snapshot.eligibleCount()) {
            throw new IllegalStateException("Inconsistent snapshot membership.");
        }
        var retained = members(snapshot, ids, standalone);
        return new SnapshotEvidence(snapshot.id(), snapshot.rawCount(), snapshot.eligibleCount(), exclusions(snapshot), retained);
    }

    private List<SnapshotEvidence.Review> members(DatasetSnapshot snapshot, List<Long> ids, boolean standalone) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return standalone ? reviews.findAllByIdInAndLanguage(ids, snapshot.language()) : reviews.findAllByIdIn(ids);
    }

    private ComparisonSnapshot comparisonSnapshot(DatasetSnapshot snapshot) {
        boolean recognized = inSyntheticScope(snapshot);
        var data = recognized ? evidence(snapshot, false) : new SnapshotEvidence(snapshot.id(), snapshot.rawCount(),
                snapshot.eligibleCount(), exclusions(snapshot), List.of());
        String source = recognized ? comparisonSource(data.reviews()) : null;
        var scope = new SnapshotEvidence.Scope(source, snapshot.companyId(), snapshot.reviewType(), snapshot.language());
        return new ComparisonSnapshot(scope, data, recognized);
    }

    private static String comparisonSource(List<SnapshotEvidence.Review> reviews) {
        var sources = reviews.stream().map(SnapshotEvidence.Review::sourceId).distinct().limit(2).toList();
        if (sources.isEmpty()) {
            return ReviewNormalization.SOURCE;
        }
        return sources.size() == 1 ? sources.getFirst() : null;
    }

    private static Map<String, Integer> exclusions(DatasetSnapshot snapshot) {
        return snapshot.outcomes().stream().collect(Collectors.toUnmodifiableMap(
                outcome -> exclusionName(outcome.reason()), DatasetSnapshot.ImportOutcome::recordCount));
    }

    private static void requireSyntheticScope(DatasetSnapshot snapshot) {
        if (!ReviewNormalization.COMPANY.equals(snapshot.companyId()) || !inSyntheticScope(snapshot)) {
            throw new IllegalStateException("Unsupported snapshot profile.");
        }
    }

    static boolean inSyntheticScope(DatasetSnapshot snapshot) {
        return supportedProfile(snapshot.profileVersion())
                && knownCompany(snapshot.companyId())
                && ReviewNormalization.TYPE.equals(snapshot.reviewType())
                && ReviewNormalization.LANGUAGE.equals(snapshot.language());
    }

    private static boolean knownCompany(String companyId) {
        return SyntheticCohort.TARGET.companyId().equals(companyId)
                || SyntheticCohort.COMPARATOR.companyId().equals(companyId);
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

    public record ComparisonSnapshot(SnapshotEvidence.Scope scope, SnapshotEvidence data, boolean recognized) {
    }
}
