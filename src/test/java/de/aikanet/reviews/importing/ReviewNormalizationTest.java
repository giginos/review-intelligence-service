package de.aikanet.reviews.importing;

import java.util.Map;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.ReviewNormalization.Outcome;
import de.aikanet.reviews.importing.SyntheticJson.InputReview;

import static de.aikanet.reviews.importing.ReviewNormalization.normalize;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

class ReviewNormalizationTest {

    @Test
    void redactsContactDetailsIncludingPunctuationAndGroupedNumbers() {
        var normalized = normalize(new InputReview(" synthetic-store ", " record-1 ",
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
                "555-0100", "+49 30 12345", "555-010-2048x123", "555-010-2048ext123",
                "reader@[192.0.2.1]", "reader@[IPv6:2001:db8::1]", "0800-12-34-56", "0800-11-22-33",
                "+49\u00a030\u00a012345", "+49\u202f30\u202f12345", "+1555-01-23", "+49 2026-01-23",
                "+49 30 2026-01-23", "+49 (30) 2026-01-23", "(030) 2026-01-23",
                "030 2026-01-23", "030/2026-01-23", "030.2026-01-23",
                "(030)/2026-01-23", "(030).2026-01-23", "+49/2026-01-23",
                "+49/30/2026-01-23", "+49.30.2026-01-23", "+49-30 2026-01-23",
                "+49 3641 2026-01-23", "+49 (3641) 2026-01-23"
        }) {
            var normalized = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en", "Contact " + contact + ".", null, null));
            assertEquals("Contact [•••].", normalized.review().reviewText(), contact);
        }
        var dated = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en",
                "Packed on 2026-12-01. 555-0100", null, null));
        assertEquals("Packed on 2026-12-01. [•••]", dated.review().reviewText());
        var order = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en",
                "Order 030 2026-01-23.", null, null));
        assertEquals("Order 030 2026-01-23.", order.review().reviewText());
        for (String telephone : new String[]{"555-0100", "(555) 010-2048", "+49 30 12345"}) {
            var beforeDate = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en",
                    "Contact " + telephone + " 2026-12-01.", null, null));
            assertEquals("Contact [•••] 2026-12-01.", beforeDate.review().reviewText(), telephone);
        }
    }

    @Test
    void preservesDatesAfterCompletePhonesAndUnrelatedPrefixLikeText() {
        for (String telephone : new String[]{"555-0100", "555 0100", "+49 30 0100"}) {
            var review = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en",
                    "Call " + telephone + ".2026-01-23.", null, null));
            assertEquals("Call [•••].2026-01-23.", review.review().reviewText(), telephone);
        }
        for (String prefix : new String[]{
                "Order 1030.", "Order REF030.", "Order REF(030).", "Order (30). ", "Plus sign +. ", "Plus sign + ",
                "Call 030\n"
        }) {
            String text = prefix + "2026-01-23.";
            var review = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en", text, null, null));
            assertEquals(text, review.review().reviewText(), prefix);
        }
    }

    @Test
    void redactsOnlyTheSupportedDateShapedContactSpan() {
        var cases = Map.of(
                "Call 2 +123 (12345) 2026-01-23ext123.", "Call 2 [•••].",
                "Call (030) / 2026-01-23.", "Call [•••].",
                "Call (030)-2026-01-23.", "Call [•••].",
                "Call +49 36410/2026-01-23.", "Call [•••].",
                "Call 555-0100 030/2026-01-23.", "Call [•••] [•••].",
                "Call +49 36410 2026-01-23.", "Call [•••] 2026-01-23.",
                "Call +49 36410\u00a02026-01-23.", "Call [•••]\u00a02026-01-23.",
                "Call +49 36410\u202f2026-01-23.", "Call [•••]\u202f2026-01-23.",
                "Call 030/2026-01-23#2026-01-24.", "Call [•••]#2026-01-24.");
        cases.forEach((text, expected) -> {
            var review = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en", text, null, null));
            assertEquals(expected, review.review().reviewText(), text);
        });
    }

    @Test
    void redactsAContactAfterAnUnrelatedStandaloneDate() {
        for (String telephone : new String[]{"030/2026-01-23", "030.2026-01-23"}) {
            var review = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en",
                    "Delivered 2026-01-21. " + telephone + ".", null, null));
            assertEquals("Delivered 2026-01-21. [•••].", review.review().reviewText(), telephone);
        }
    }

    @Test
    void redactsExtensionsBeforeOrdinaryHyphenPunctuation() {
        var cases = Map.of(
                "Call (555) 010-2048ext123-Next.", "Call [•••]-Next.",
                "Call (030)/2026-01-23ext123-Next.", "Call [•••]-Next.",
                "Call 030/2026-01-23#123--Next.", "Call [•••]--Next.");
        cases.forEach((text, expected) -> {
            var review = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en", text, null, null));
            assertEquals(expected, review.review().reviewText(), text);
        });
    }

    @Test
    void redactsJoinedPhoneGroupsAndKeepsASeparateDate() {
        for (String telephone : new String[]{
                "555-2026-01-23", "(555) 010-2026-01-23", "+49 30 2026-01-23/456",
                "+49 30 2026-01-23/45.6", "+49 30 2026-01-23/456x123", "+49 30 55-2026-01-23",
                "(555) 01-2026-01-23", "+1 (212) 555-2026-01-23", "(555)-010-2026-01-23",
                "+49 30 2026-01-23 456x123", "(12345) 2026-01-23/6789"
        }) {
            var review = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en",
                    "Call " + telephone + ". Delivery date 2026-02-02.", null, null));
            assertEquals("Call [•••]. Delivery date 2026-02-02.", review.review().reviewText(), telephone);
        }
        var review = normalize(new InputReview("synthetic-store", "record", "2026-12-01", "en",
                "Call +49 30 2026-01-23/456items. Call +49 30 2026-01-23.123kg.", null, null));
        assertEquals("Call [•••]/456items. Call [•••].123kg.", review.review().reviewText());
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
                null, null, "555-010-2048", 5, null)).outcome());
        assertEquals(Outcome.INVALID_DATE, normalize(new InputReview("synthetic-store", "record",
                "2026-02-31", null, "Usable text", 5, null)).outcome());
        assertEquals(Outcome.INVALID_LANGUAGE, normalize(new InputReview("synthetic-store", "record",
                "2026-12-01", "en_!", "Usable text", 5, null)).outcome());
        assertNull(normalize(new InputReview("synthetic-store", "record",
                "2026-12-01", "en", "Usable text", 5, "https://source.invalid/ref?filter=sample")).review().sourceUrl());
        assertNull(normalize(new InputReview("synthetic-store", "record",
                "2026-12-01", "en", "Usable text", 5, "https://[")).review().sourceUrl());
    }
}
