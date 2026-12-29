package de.aikanet.reviews;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.ReviewNormalization.Outcome;
import de.aikanet.reviews.SyntheticJson.InputReview;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReviewNormalizationTest {

    @Test
    void redactsContactDetailsIncludingPunctuationAndGroupedNumbers() {
        var normalized = ReviewNormalization.normalize(new InputReview(" synthetic-store ", " record-1 ",
                "2026-12-01", " EN ", "Contact reader@example.invalid. Call (555) 010-2048.", 4,
                "https://source.invalid/review"));
        assertEquals(Outcome.ELIGIBLE, normalized.outcome());
        assertEquals("record-1", normalized.review().sourceReviewId());
        assertEquals("Contact [•••]. Call [•••].", normalized.review().reviewText());
    }

    @Test
    void redactsExtendedEmailAndPhoneFormatsWithoutLeavingPartialContacts() {
        for (String contact : new String[]{
                "support!@example.invalid", "o'connor@example.invalid", "\"reader smith\"@example.invalid",
                "reader@bücher.invalid", "reader@example.xn--p1ai", "030/1234567", "555\t010\t2048",
                "555-0100", "+49 30 12345", "555-010-2048x123", "555-010-2048ext123"
        }) {
            var normalized = review("synthetic-store", "2026-12-01", "en", "Contact " + contact + ".", null, null);
            assertEquals("Contact [•••].", normalized.review().reviewText(), contact);
        }
        var dated = review("synthetic-store", "2026-12-01", "en", "Packed on 2026-12-01. 555-0100", null, null);
        assertEquals("Packed on 2026-12-01. [•••]", dated.review().reviewText());
    }

    @Test
    void rejectsRawControlCharactersBeforeTrimmingKeys() {
        for (String id : new String[]{"id\t", "\nid", "i\u0000d", "", "a".repeat(129)}) {
            var normalized = ReviewNormalization.normalize(new InputReview("synthetic-store", id,
                    "2026-12-01", "en", "Usable synthetic text", null, null));
            assertEquals(Outcome.INVALID_SOURCE_KEY, normalized.outcome());
            assertNull(normalized.review());
        }
    }

    @Test
    void evaluatesQualityAndDiscardsDisallowedReferences() {
        assertEquals(Outcome.OUT_OF_SCOPE, review("other", "2026-12-01", "en", "Usable text", null, null).outcome());
        assertEquals(Outcome.INVALID_SOURCE_KEY, review(null, null, null, null, null, null).outcome());
        assertEquals(Outcome.STAR_ONLY, review("synthetic-store", null, null, null, 4, null).outcome());
        assertEquals(Outcome.EMPTY_TEXT, review("synthetic-store", null, null, null, null, null).outcome());
        assertEquals(Outcome.UNUSABLE_TEXT, review("synthetic-store", null, null, "555-010-2048", 5, null).outcome());
        assertEquals(Outcome.INVALID_DATE, review("synthetic-store", "2026-02-31", null, "Usable text", 5, null).outcome());
        assertEquals(Outcome.INVALID_LANGUAGE, review("synthetic-store", "2026-12-01", "en_!", "Usable text", 5, null).outcome());
        assertNull(review("synthetic-store", "2026-12-01", "en", "Usable text", 5,
                "https://source.invalid/ref?filter=sample").review().sourceUrl());
        assertNull(review("synthetic-store", "2026-12-01", "en", "Usable text", 5,
                "https://[").review().sourceUrl());
    }

    private static ReviewNormalization.Candidate review(String source, String date, String language,
                                                        String text, Integer rating, String url) {
        return ReviewNormalization.normalize(new InputReview(source, "record", date, language, text, rating, url));
    }
}
