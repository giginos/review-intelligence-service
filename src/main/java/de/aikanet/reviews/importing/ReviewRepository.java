package de.aikanet.reviews.importing;

import java.util.Collection;
import java.util.List;

import org.springframework.data.repository.CrudRepository;

interface ReviewRepository extends CrudRepository<StoredReview, Long> {
    List<StoredReview> findBySourceIdAndSourceReviewIdIn(String sourceId, Collection<String> ids);

    List<SnapshotEvidence.Review> findAllByIdInAndLanguage(Collection<Long> ids, String language);

    List<SnapshotEvidence.ReviewText> findTextByIdInOrderById(Collection<Long> ids);
}
