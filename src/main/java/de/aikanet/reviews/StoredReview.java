package de.aikanet.reviews;

import java.time.LocalDate;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Table;

@Table(name = "review", schema = "ari")
record StoredReview(@Id Long id, String sourceId, String sourceReviewId, String companyId,
                    String reviewType, String language, LocalDate publishedOn, String reviewText,
                    Integer rating, String sourceUrl) {
}
