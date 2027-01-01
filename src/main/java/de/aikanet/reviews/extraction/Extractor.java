package de.aikanet.reviews.extraction;

import java.util.ArrayList;
import java.util.List;

import de.aikanet.reviews.inference.InferenceConnector;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
import de.aikanet.reviews.precheck.PrecheckService.Selection;

public final class Extractor {

    private static final int PROCESSING_VERSION = 1;
    private static final int FIXTURE_BATCH_SIZE = 50;

    private final Adapter adapter;

    public Extractor() {
        this(new DeterministicAdapter());
    }

    Extractor(Adapter adapter) {
        this.adapter = adapter;
    }

    /** Creates the extraction state and usage counter for one connector run. */
    public static Extractor using(InferenceConnector connector) {
        return new Extractor(new ConnectorAdapter(connector));
    }

    public static Versions versions() {
        return new Versions(DeterministicAdapter.VERSION, NeedResponse.SCHEMA_VERSION, PROCESSING_VERSION);
    }

    public static boolean isFixtureRequest(Need need) {
        return DeterministicAdapter.isFixtureRequest(need);
    }

    public Versions runVersions() {
        return adapter.versions();
    }

    public Usage usage() {
        return adapter.usage();
    }

    public Result extract(Selection selection) {
        if (selection.shortfall() > 0) {
            return new Result(selection.runId(), selection.eligibleCount(), selection.shortfall(), List.of());
        }

        var reviews = selection.reviews();
        if (reviews.size() > adapter.maximumReviews()) {
            throw new Failure("Extraction request budget exceeded.");
        }
        var needs = new ArrayList<Need>();
        int batchSize = adapter.batchSize();
        for (int start = 0; start < reviews.size(); start += batchSize) {
            String id = selection.runId() + "-" + (start / batchSize + 1);
            var batch = new Batch(id, List.copyOf(reviews.subList(start, Math.min(start + batchSize, reviews.size()))));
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
            var needs = NeedResponse.validate(response, batch);
            if (needs.stream().anyMatch(need -> !adapter.acceptsTheme(need.theme()))) {
                throw new IllegalArgumentException("Unsupported evidence theme.");
            }
            return needs;
        } catch (RuntimeException _) {
            throw new Failure("Extraction adapter returned an invalid response.");
        }
    }

    @FunctionalInterface
    interface Adapter {
        String extract(Batch batch);

        default int batchSize() {
            return FIXTURE_BATCH_SIZE;
        }

        default int maximumReviews() {
            return Integer.MAX_VALUE;
        }

        default Versions versions() {
            return Extractor.versions();
        }

        default boolean acceptsTheme(String theme) {
            return true;
        }

        default Usage usage() {
            return null;
        }
    }

    record Batch(String id, List<ReviewText> reviews) {
    }

    public record Versions(String adapter, int schema, int processing) {
    }

    public record Usage(int requests, Long inputTokens, Long outputTokens) {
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
