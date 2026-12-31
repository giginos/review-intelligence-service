package de.aikanet.reviews.extraction;

import java.util.List;
import java.util.Optional;

import de.aikanet.reviews.extraction.Extractor.Need;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;

final class DeterministicAdapter implements Extractor.Adapter {

    static final String VERSION = "deterministic-fixture-v1";
    private static final List<Rule> RULES = List.of(
            new Rule("easier to open", "packaging-access"),
            new Rule("clearer instructions", "instruction-clarity"),
            new Rule("reliable delivery", "delivery-reliability"));

    @Override
    public String extract(Extractor.Batch batch) {
        var needs = batch.reviews().stream().map(DeterministicAdapter::match).flatMap(Optional::stream).toList();
        return new NeedResponse(batch.id(), needs).encode();
    }

    private static Optional<Need> match(ReviewText review) {
        return RULES.stream().filter(rule -> review.reviewText().contains(rule.phrase())).findFirst()
                .map(rule -> new Need(review.id(), rule.theme(), rule.phrase()));
    }

    private record Rule(String phrase, String theme) {
    }
}
