package de.aikanet.reviews.extraction;

import java.util.List;
import java.util.Optional;

import de.aikanet.reviews.extraction.Extractor.Need;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;

final class DeterministicAdapter implements Extractor.Adapter {

    static final String VERSION = "deterministic-fixture-v2";
    private static final List<Rule> RULES = List.of(
            new Rule("easier to open", "packaging-access", "We need packaging that is easier to open."),
            new Rule("clearer instructions", "instruction-clarity", "We need clearer instructions."),
            new Rule("reliable delivery", "delivery-reliability",
                    "We need more reliable delivery because our orders have arrived late."));

    @Override
    public String extract(Extractor.Batch batch) {
        var needs = batch.reviews().stream().map(DeterministicAdapter::match).flatMap(Optional::stream).toList();
        return new NeedResponse(batch.id(), needs).encode();
    }

    private static Optional<Need> match(ReviewText review) {
        return RULES.stream().filter(rule -> review.reviewText().contains(rule.phrase())).findFirst()
                .map(rule -> new Need(review.id(), rule.theme(), rule.excerpt(review.reviewText())));
    }

    static boolean isFixtureRequest(Need need) {
        return RULES.stream().anyMatch(rule -> rule.theme().equals(need.theme()) && rule.request().equals(need.excerpt()));
    }

    static List<String> themes() {
        return RULES.stream().map(Rule::theme).toList();
    }

    private record Rule(String phrase, String theme, String request) {

        String excerpt(String text) {
            return request.equals(text) ? request : phrase;
        }
    }
}
