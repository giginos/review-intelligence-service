package de.aikanet.reviews.importing;

import java.time.LocalDate;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table(name = "review", schema = "ari")
record StoredReview(@Id Long id, String sourceId, String sourceReviewId, String companyId,
                    String reviewType, String language, LocalDate publishedOn, String reviewText,
                    Integer rating, String sourceUrl) {
    StoredReview withId(Long reviewId) {
        return new StoredReview(reviewId, sourceId, sourceReviewId, companyId, reviewType, language,
                publishedOn, reviewText, rating, sourceUrl);
    }
}
