package de.aikanet.reviews.extraction;

import java.util.ArrayList;
import java.util.List;

import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
import de.aikanet.reviews.precheck.PrecheckService.Selection;

public final class Extractor {

    private static final int PROCESSING_VERSION = 1;
    private static final int BATCH_SIZE = 50;

    private final Adapter adapter;

    public Extractor() {
        this(new DeterministicAdapter());
    }

    Extractor(Adapter adapter) {
        this.adapter = adapter;
    }

    public static Versions versions() {
        return new Versions(DeterministicAdapter.VERSION, NeedResponse.SCHEMA_VERSION, PROCESSING_VERSION);
    }

    public static boolean isFixtureRequest(Need need) {
        return DeterministicAdapter.isFixtureRequest(need);
    }

    public Result extract(Selection selection) {
        if (selection.shortfall() > 0) {
            return new Result(selection.runId(), selection.eligibleCount(), selection.shortfall(), List.of());
        }

        var reviews = selection.reviews();
        var needs = new ArrayList<Need>();
        for (int start = 0; start < reviews.size(); start += BATCH_SIZE) {
            String id = selection.runId() + "-" + (start / BATCH_SIZE + 1);
            var batch = new Batch(id, List.copyOf(reviews.subList(start, Math.min(start + BATCH_SIZE, reviews.size()))));
            needs.addAll(extractBatch(batch));
        }
        return new Result(selection.runId(), selection.eligibleCount(), 0, List.copyOf(needs));
    }

    private List<Need> extractBatch(Batch batch) {
        String response;
        try {
            response = adapter.extract(batch);
        } catch (RuntimeException _) {
            throw new Failure("Extraction adapter failed.");
        }
        try {
            return NeedResponse.validate(response, batch);
        } catch (RuntimeException _) {
            throw new Failure("Extraction adapter returned an invalid response.");
        }
    }

    @FunctionalInterface
    interface Adapter {
        String extract(Batch batch);
    }

    record Batch(String id, List<ReviewText> reviews) {
    }

    public record Versions(String adapter, int schema, int processing) {
    }

    public record Need(long reviewId, String theme, String excerpt) {
    }

    public record Result(long runId, int eligibleCount, int shortfall, List<Need> needs) {
    }

    public static final class Failure extends IllegalStateException {
        private Failure(String message) {
            super(message);
        }
    }
}
