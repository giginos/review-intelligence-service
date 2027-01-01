package de.aikanet.reviews.importing;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public record SnapshotEvidence(long id, int rawCount, int eligibleCount, Map<String, Integer> exclusions,
                               List<Review> reviews) {

    public static Scope syntheticScope() {
        return new Scope(ReviewNormalization.SOURCE, ReviewNormalization.COMPANY, ReviewNormalization.TYPE,
                ReviewNormalization.LANGUAGE);
    }

    public record Scope(String sourceId, String companyId, String reviewType, String language) {
    }

    public record Review(long id, String sourceId, String companyId, String reviewType, String language,
                         LocalDate publishedOn) {

        public boolean inSyntheticScope() {
            return ReviewNormalization.SOURCE.equals(sourceId)
                    && ReviewNormalization.COMPANY.equals(companyId)
                    && ReviewNormalization.TYPE.equals(reviewType)
                    && ReviewNormalization.LANGUAGE.equals(language);
        }
    }

    public record ReviewText(long id, String reviewText) {
    }
}
