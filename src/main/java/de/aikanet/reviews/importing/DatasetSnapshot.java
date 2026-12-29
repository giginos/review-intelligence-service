package de.aikanet.reviews.importing;

import java.util.Set;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.MappedCollection;
import org.springframework.data.relational.core.mapping.Table;

@Table(name = "dataset_snapshot", schema = "ari")
record DatasetSnapshot(@Id Long id, String snapshotKey, int profileVersion, String companyId,
                       String reviewType, String language, int rawCount, int eligibleCount,
                       @MappedCollection(idColumn = "snapshot_id") Set<ImportOutcome> outcomes,
                       @MappedCollection(idColumn = "snapshot_id") Set<SnapshotReview> reviews) {

    @Table(name = "import_outcome", schema = "ari")
    record ImportOutcome(String reason, int recordCount) {
    }

    @Table(name = "snapshot_review", schema = "ari")
    record SnapshotReview(long reviewId) {
    }
}
