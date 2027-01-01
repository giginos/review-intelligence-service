package de.aikanet.reviews.importing;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.ReviewNormalization.Outcome;
import de.aikanet.reviews.importing.SyntheticJson.InputReview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReviewNormalizationTest {

    private final ReviewNormalization normalization = new ReviewNormalization();

    @Test
    void redactsContactDetailsAndPreservesFeedback() {
        var normalized = normalize(new InputReview(" synthetic-store ", " record-1 ", "2026-12-01",
                " EN ", "Package arrived damaged. Contact reader+reviews@example.invalid\u00a0or (202) 555-0142.\r\n"
                        + "International callback +44 20 7946 0958 or +1 202 555 0119 ext 123. Order (012) 555-0142.",
                4, "https://source.invalid/review"));
        assertEquals(Outcome.ELIGIBLE, normalized.outcome());
        assertEquals("record-1", normalized.review().sourceReviewId());
        assertEquals("Package arrived damaged. Contact [•••]\u00a0or [•••].\n"
                + "International callback [•••] or [•••]. Order (012) 555-0142.",
                normalized.review().reviewText());
    }

    @Test
    void rejectsRawControlCharactersBeforeTrimmingKeys() {
        for (String id : new String[]{"id\t", "\nid", "i\u0000d", "", "a".repeat(129)}) {
            var normalized = normalize(new InputReview("synthetic-store", id,
                    "2026-12-01", "en", "Usable synthetic text", null, null));
            assertEquals(Outcome.INVALID_SOURCE_KEY, normalized.outcome());
            assertNull(normalized.review());
        }
    }

    @Test
    void evaluatesQualityAndDiscardsDisallowedReferences() {
        assertEquals(Outcome.OUT_OF_SCOPE, normalize(new InputReview("other", "record",
                "2026-12-01", "en", "Usable text", null, null)).outcome());
        assertEquals(Outcome.INVALID_SOURCE_KEY, normalize(new InputReview(null, "record",
                null, null, null, null, null)).outcome());
        assertEquals(Outcome.STAR_ONLY, normalize(new InputReview("synthetic-store", "record",
                null, null, null, 4, null)).outcome());
        assertEquals(Outcome.EMPTY_TEXT, normalize(new InputReview("synthetic-store", "record",
                null, null, null, null, null)).outcome());
        assertEquals(Outcome.UNUSABLE_TEXT, normalize(new InputReview("synthetic-store", "record",
                null, null, "(202) 555-0142", 5, null)).outcome());
        assertEquals(Outcome.INVALID_DATE, normalize(new InputReview("synthetic-store", "record",
                "2026-02-31", null, "Usable text", 5, null)).outcome());
        assertEquals(Outcome.INVALID_LANGUAGE, normalize(new InputReview("synthetic-store", "record",
                "2026-12-01", "en_!", "Usable text", 5, null)).outcome());
        assertNull(normalize(new InputReview("synthetic-store", "record",
                "2026-12-01", "en", "Usable text", 5, "https://source.invalid/ref?filter=sample")).review().sourceUrl());
        assertNull(normalize(new InputReview("synthetic-store", "record",
                "2026-12-01", "en", "Usable text", 5, "https://[")).review().sourceUrl());
    }
    private ReviewNormalization.Candidate normalize(InputReview input) {
        return normalization.normalize(ReviewNormalization.identify(input));
    }
}
