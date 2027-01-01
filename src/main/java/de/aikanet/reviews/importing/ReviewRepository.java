package de.aikanet.reviews.importing;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.CrudRepository;

interface ReviewRepository extends CrudRepository<StoredReview, Long> {
    Optional<StoredReview> findBySourceIdAndSourceReviewId(String sourceId, String id);

    List<StoredReview> findBySourceIdAndSourceReviewIdIn(String sourceId, Collection<String> ids);

    List<SnapshotEvidence.Review> findAllByIdInAndLanguage(Collection<Long> ids, String language);

    List<SnapshotEvidence.Review> findAllByIdIn(Collection<Long> ids);

    List<SnapshotEvidence.ReviewText> findTextByIdInOrderById(Collection<Long> ids);
}
