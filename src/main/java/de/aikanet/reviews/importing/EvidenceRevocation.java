package de.aikanet.reviews.importing;

import org.springframework.data.annotation.Id;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class EvidenceRevocation {

    private final ReviewRepository reviews;
    private final SnapshotRepository snapshots;
    private final JdbcAggregateOperations aggregates;

    EvidenceRevocation(ReviewRepository reviews, SnapshotRepository snapshots, JdbcAggregateOperations aggregates) {
        this.reviews = reviews;
        this.snapshots = snapshots;
        this.aggregates = aggregates;
    }

    public static boolean validSourceReviewId(String id) {
        return ReviewNormalization.key(id) != null;
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public boolean revokeReview(String sourceReviewId) {
        String key = ReviewNormalization.key(sourceReviewId);
        if (key == null) {
            return false;
        }
        return reviews.findBySourceIdAndSourceReviewId(ReviewNormalization.SOURCE, key).map(review -> {
            reviews.delete(review);
            return true;
        }).orElse(false);
    }

    @Transactional(isolation = Isolation.SERIALIZABLE)
    public boolean revokeSnapshot(long id) {
        return snapshots.findById(id).filter(SnapshotCatalog::inSyntheticScope)
                .map(this::revoke).orElse(false);
    }

    private boolean revoke(DatasetSnapshot snapshot) {
        if (!snapshot.reviews().isEmpty()) {
            reviews.deleteAllById(snapshot.reviews().stream().map(DatasetSnapshot.SnapshotReview::reviewId)
                    .sorted().toList());
            return true;
        }
        if (!aggregates.existsById(snapshot.id(), EmptySnapshot.class)) {
            return false;
        }
        aggregates.deleteById(snapshot.id(), EmptySnapshot.class);
        return true;
    }

    @Table(name = "empty_synthetic_snapshot", schema = "ari")
    record EmptySnapshot(@Id Long id) {
    }
}
