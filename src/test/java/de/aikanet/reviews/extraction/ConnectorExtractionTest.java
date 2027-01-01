package de.aikanet.reviews.extraction;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.UnaryOperator;
import java.util.stream.LongStream;

import org.junit.jupiter.api.Test;

import tools.jackson.databind.json.JsonMapper;

import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
import de.aikanet.reviews.inference.InferenceConnector;
import de.aikanet.reviews.precheck.PrecheckService.Selection;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class ConnectorExtractionTest {

    private static final JsonMapper MAPPER = new JsonMapper();
    private static final String EVIDENCE = "The package was easier to open.";

    @Test
    void appliesGenericBatchingAndValidationWithAnIndependentProvider() {
        var connector = new TestConnector(data -> {
            var input = MAPPER.readTree(data);
            assertTrue(input.path("reviews").size() <= 8);
            long id = input.path("reviews").path(0).path("id").longValue();
            return response(input.path("batchId").stringValue(), id, "packaging-access", "easier to open");
        });
        var extractor = Extractor.using(connector);
        var result = extractor.extract(new Selection(7, 9, 0, reviews(9)));
        assertEquals(2, result.needs().size());
        assertEquals(2, connector.calls().get());
        assertEquals(new Extractor.Usage(2, 20L, 8L), extractor.usage());
        assertEquals("test-provider:immutable-v1", extractor.runVersions().adapter());
    }

    @Test
    void blocksDispatchBeforeSendingAnyIneligibleOrOverBudgetEvidence() {
        var connector = new TestConnector(_ -> fail("Unexpected provider request"));
        var extractor = Extractor.using(connector);
        assertTrue(extractor.extract(new Selection(7, 499, 1, List.of())).needs().isEmpty());
        assertThrows(Extractor.Failure.class, () -> extractor.extract(new Selection(7, 641, 0, reviews(641))));
        assertEquals(0, connector.calls().get());
        assertEquals(new Extractor.Usage(0, 0L, 0L), extractor.usage());
    }

    @Test
    void rejectsUnsupportedThemesFabricatedQuotesAndUnknownProviderUsage() {
        var unsupported = Extractor.using(new TestConnector(_ -> response("7-1", 1, "unapproved", "easier to open")));
        var fabricated = Extractor.using(new TestConnector(_ -> response("7-1", 1, "packaging-access", "fake")));
        var unavailable = Extractor.using(new TestConnector(_ -> { throw new IllegalStateException("Fixture failure"); }));
        var selection = new Selection(7, 1, 0, reviews(1));

        assertThrows(Extractor.Failure.class, () -> unsupported.extract(selection));
        assertThrows(Extractor.Failure.class, () -> fabricated.extract(selection));
        var failure = assertThrows(Extractor.Failure.class, () -> unavailable.extract(selection));
        assertFalse(failure.getMessage().contains("Fixture failure"));
        assertEquals(new Extractor.Usage(1, null, null), unavailable.usage());
    }

    @Test
    void rejectsProviderOutputAboveTheSharedBudgetAndKeepsReportedUsage() {
        var connector = new TestConnector(_ -> response("7-1", 1, "packaging-access", "easier to open"),
                new AtomicInteger(), new InferenceConnector.Tokens(10, 769));
        var extractor = Extractor.using(connector);
        assertThrows(Extractor.Failure.class, () -> extractor.extract(new Selection(7, 1, 0, reviews(1))));
        assertEquals(new Extractor.Usage(1, 10L, 769L), extractor.usage());
    }

    private static List<ReviewText> reviews(int count) {
        return LongStream.rangeClosed(1, count).mapToObj(id -> new ReviewText(id, EVIDENCE)).toList();
    }

    private static String response(String batch, long review, String theme, String excerpt) {
        return """
                {"batchId":"%s","needs":[{"reviewId":%d,"theme":"%s","excerpt":"%s"}]}
                """.formatted(batch, review, theme, excerpt);
    }

    private record TestConnector(UnaryOperator<String> responder, AtomicInteger calls, Tokens tokens)
            implements InferenceConnector {

        TestConnector(UnaryOperator<String> responder) {
            this(responder, new AtomicInteger(), new Tokens(10, 4));
        }

        @Override
        public Identity identity() {
            return new Identity("test-provider", "immutable-v1");
        }

        @Override
        public Response complete(Request request) {
            calls.incrementAndGet();
            return new Response(responder.apply(request.data()), tokens);
        }
    }
}
