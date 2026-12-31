package de.aikanet.reviews.results;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.extraction.Extractor;
import de.aikanet.reviews.extraction.Extractor.Need;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
import de.aikanet.reviews.precheck.PrecheckService.Selection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class EvidenceGroupingTest {

    @Test
    void groupsByThemeWithDeterministicUniqueCountsAndReferences() {
        var input = List.of(
                new Need(9, "packaging-access", "second excerpt"),
                new Need(2, "packaging-access", "first excerpt"),
                new Need(9, "packaging-access", "earlier excerpt"),
                new Need(9, "delivery-reliability", "different theme"));

        var result = EvidenceGrouping.group(input);
        assertEquals(result, EvidenceGrouping.group(input.reversed()));
        assertEquals(2, result.matchedCount());
        assertEquals(List.of("delivery-reliability", "packaging-access"),
                result.groups().stream().map(EvidenceGrouping.Group::theme).toList());
        assertEquals(List.of(2L, 9L), result.groups().getLast().evidence().stream().map(Need::reviewId).toList());
        assertEquals("earlier excerpt", result.groups().getLast().evidence().getLast().excerpt());
    }

    @Test
    void proposesOnlyEvidenceLinkedFixtureCandidatesWithKpisAndValidationActions() {
        var result = EvidenceGrouping.group(List.of(
                new Need(1, "packaging-access", "We need packaging that is easier to open."),
                new Need(2, "instruction-clarity", "We need clearer instructions."),
                new Need(3, "delivery-reliability", "We need more reliable delivery because our orders have arrived late."),
                new Need(4, "novel-theme", "other evidence")));
        assertEquals(4, result.matchedCount());
        var groups = result.groups();
        assertNull(groups.get(2).candidate());
        assertTrue(groups.getFirst().candidate().kpi().contains("delivery"));
        assertTrue(groups.getFirst().candidate().validationAction().contains("against the current dispatch process"));
        assertTrue(groups.get(1).candidate().validationAction().contains("task"));
        assertTrue(groups.getLast().candidate().hypothesis().contains("packaging"));
    }

    @Test
    void acceptsAnEmptyEvidenceSet() {
        assertEquals(new EvidenceGrouping.Grouped(0, List.of()), EvidenceGrouping.group(List.of()));
    }

    @Test
    void countsPraiseAndQuotedRequestsWithoutCreatingACandidate() {
        var reviews = List.of(new ReviewText(1, "Thanks for the reliable delivery."),
                new ReviewText(2, "I did not say: We need more reliable delivery because our orders have arrived late."));
        var extracted = new Extractor().extract(new Selection(72, 2, 0, reviews));
        var result = EvidenceGrouping.group(extracted.needs());

        assertEquals(2, result.matchedCount());
        assertEquals("delivery-reliability", result.groups().getFirst().theme());
        assertNull(result.groups().getFirst().candidate());
    }

    @Test
    void retainsTheFullFixtureRequestAsEvidenceForTheDeliveryCandidate() {
        String request = "We need more reliable delivery because our orders have arrived late.";
        var reviews = List.of(new ReviewText(1, "Thanks for the reliable delivery."), new ReviewText(2, request));
        var extracted = new Extractor().extract(new Selection(72, 2, 0, reviews));
        var group = EvidenceGrouping.group(extracted.needs()).groups().getFirst();

        assertEquals(2, group.evidence().size());
        assertEquals(List.of(new Need(2, "delivery-reliability", request)),
                group.evidence().stream().filter(Extractor::isFixtureRequest).toList());
        assertTrue(group.candidate().hypothesis().contains("before dispatch"));
    }
}
