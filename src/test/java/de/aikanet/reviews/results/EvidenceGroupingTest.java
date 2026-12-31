package de.aikanet.reviews.results;

import java.util.List;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.extraction.Extractor.Need;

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
                new Need(1, "packaging-access", "easier to open"),
                new Need(2, "instruction-clarity", "clearer instructions"),
                new Need(3, "delivery-reliability", "reliable delivery"),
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
}
