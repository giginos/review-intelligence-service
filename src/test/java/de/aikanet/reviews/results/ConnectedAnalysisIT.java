package de.aikanet.reviews.results;

import java.io.IOException;
import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Pattern;

import com.sun.net.httpserver.HttpExchange;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;

import tools.jackson.databind.json.JsonMapper;

import de.aikanet.reviews.extraction.Extractor.Usage;
import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.inference.openai.OpenAiResponsesConnector;
import de.aikanet.reviews.precheck.CheckInput;
import de.aikanet.reviews.testing.PackagedCli;
import de.aikanet.reviews.testing.PackagedDashboard;
import de.aikanet.reviews.testing.ResponsesStub;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ConnectedAnalysisIT {

    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";
    private static final String MODEL = "gpt-5.4-mini-2026-03-17";
    private static final String REQUEST = "We need packaging that is easier to open.";
    private static final String QUOTED_REQUEST = "The label says '" + REQUEST + "' The previous box already worked for me.";
    private static final JsonMapper MAPPER = new JsonMapper();

    @Test
    void verifiesFiveHundredReviewsThroughTheConnectorAndStoredResult(@TempDir Path temp) throws Exception {
        migrate(temp);
        var environment = Map.of("ARI_DATABASE_URL", DATABASE, "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS"));
        String snapshot = seed(temp, environment);
        var checks = new CheckInput(Long.parseLong(snapshot), LocalDate.of(2026, 12, 30), 500);
        var invocations = new AtomicInteger();
        long id = runColdAndWarm(checks, invocations);
        verifyDashboard(temp, id);
        verifyOverBudget(checks);

        var reopenEnvironment = Map.of("ARI_DATABASE_URL", DATABASE, "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS"),
                "JDK_JAVA_OPTIONS", "-Duser.language=ar -Duser.country=EG");
        var reopened = PackagedCli.run(temp, reopenEnvironment, "result", Long.toString(id));
        assertEquals(0, reopened.exitCode(), reopened.log());
        assertTrue(reopened.log().contains("status=COMPLETED eligible=500 analyzed=500 matched=500"));
        assertTrue(reopened.log().contains("Loopback attempts=63 input-tokens=3150 output-tokens=630"));
        assertTrue(reopened.log().contains("external-charge=0"));
        assertFalse(reopened.log().contains(QUOTED_REQUEST));
        assertEquals(63, invocations.get());
        verifyStaleClaimDoesNotBlockRevocation(temp, checks.snapshotId(), id);
    }

    private static void verifyDashboard(Path temp, long id) throws Exception {
        PackagedDashboard.grantStandaloneViewer(DATABASE, required("ARI_TEST_MIGRATOR_PASS"));
        var environment = Map.of("ARI_DATABASE_URL", DATABASE,
                "ARI_DASHBOARD_PASSWORD", required("ARI_TEST_VIEWER_PASS"));
        try (var client = HttpClient.newHttpClient(); var _ = PackagedDashboard.start(temp, client, environment)) {
            var response = PackagedDashboard.request(client, "/api/results/" + id);
            assertEquals(200, response.statusCode());
            var run = MAPPER.readTree(response.body()).path("run");
            assertEquals("openai-responses-loopback:" + MODEL, run.path("versions").path("adapter").stringValue());
            assertEquals(63, run.path("usage").path("requests").intValue());
            assertEquals(3150, run.path("usage").path("inputTokens").intValue());
            assertEquals(630, run.path("usage").path("outputTokens").intValue());
        }
    }

    private static long runColdAndWarm(CheckInput checks, AtomicInteger invocations) throws Exception {
        try (var stub = new ResponsesStub(exchange -> respond(exchange, invocations, 10));
             var connector = new OpenAiResponsesConnector(stub.port(), MODEL);
             var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var service = context.getBean(ConnectedAnalysis.class);
            var cold = concurrentColdRuns(service, checks, connector);
            assertEquals(StoredAnalysis.State.COMPLETED, cold.state(), cold.failureReason());
            assertEquals(500, cold.matchedCount());
            assertEquals(63, invocations.get());

            var result = context.getBean(StoredResultReader.class).find(cold.id()).orElseThrow();
            assertEquals(new Usage(63, 3150L, 630L), result.run().usage());
            assertEquals("openai-responses-loopback:" + MODEL, result.run().versions().adapter());
            var evidence = result.groups().getFirst().evidence();
            assertEquals(500, evidence.size());
            assertEquals(2, evidence.stream().filter(item -> REQUEST.equals(item.excerpt())).count());
            assertEquals(1, evidence.stream().filter(item -> REQUEST.equals(item.requestExcerpt())).count());

            assertEquals(cold.id(), service.analyze(checks, false, connector).orElseThrow().id());
            var blocked = new CheckInput(checks.snapshotId(), checks.asOfDate(), 501);
            assertEquals(StoredAnalysis.State.BLOCKED,
                    service.analyze(blocked, false, connector).orElseThrow().state());
            assertEquals(63, invocations.get());
            assertEquals(0, context.getBean(JdbcAggregateOperations.class).count(ConnectedAnalysis.Claim.class));
            return cold.id();
        }
    }

    private static StoredAnalysis concurrentColdRuns(ConnectedAnalysis service, CheckInput checks,
                                                      OpenAiResponsesConnector connector) throws Exception {
        var ready = new CountDownLatch(2);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var first = executor.submit(() -> analyzeAtBarrier(service, checks, connector, ready));
            var second = executor.submit(() -> analyzeAtBarrier(service, checks, connector, ready));
            try {
                var result = first.get(20, TimeUnit.SECONDS);
                assertEquals(result.id(), second.get(20, TimeUnit.SECONDS).id());
                return result;
            } finally {
                first.cancel(true);
                second.cancel(true);
            }
        }
    }

    private static StoredAnalysis analyzeAtBarrier(ConnectedAnalysis service, CheckInput checks,
                                                    OpenAiResponsesConnector connector, CountDownLatch ready)
            throws InterruptedException {
        ready.countDown();
        assertTrue(ready.await(5, TimeUnit.SECONDS));
        return service.analyze(checks, false, connector).orElseThrow();
    }

    private static void verifyOverBudget(CheckInput checks) throws Exception {
        var calls = new AtomicInteger();
        try (var stub = new ResponsesStub(exchange -> respond(exchange, calls, calls.get() == 0 ? 10 : 769));
             var connector = new OpenAiResponsesConnector(stub.port(), MODEL);
             var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var service = context.getBean(ConnectedAnalysis.class);
            var failed = service.analyze(checks, true, connector).orElseThrow();
            assertEquals(StoredAnalysis.State.FAILED, failed.state());
            assertTrue(failed.evidence().isEmpty());
            assertNull(failed.reuseKey());
            assertEquals(new Usage(2, 100L, 779L), failed.context().usage());
            assertEquals(failed.context().usage(), context.getBean(StoredResultReader.class)
                    .find(failed.id()).orElseThrow().run().usage());
            assertEquals(2, calls.get());
        }
    }

    private static void verifyStaleClaimDoesNotBlockRevocation(Path temp, long snapshotId, long resultId)
            throws Exception {
        String credential = required("ARI_TEST_APP_PASS");
        try (var context = ApplicationDatabase.open(DATABASE, credential)) {
            var aggregates = context.getBean(JdbcAggregateOperations.class);
            aggregates.insert(new ConnectedAnalysis.Claim(snapshotId));
            var revoked = PackagedCli.run(temp, Map.of("ARI_DATABASE_URL", DATABASE, "ARI_APP_PASSWORD", credential),
                    "revoke", "review", "p8-demo-0");
            assertEquals(0, revoked.exitCode(), revoked.log());
            assertFalse(aggregates.existsById(snapshotId, ConnectedAnalysis.Claim.class));
            assertTrue(context.getBean(StoredResultReader.class).find(resultId).isEmpty());
        }
    }

    private static void respond(HttpExchange exchange, AtomicInteger invocations, int outputTokens) throws IOException {
        invocations.incrementAndGet();
        assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
        var envelope = MAPPER.readTree(exchange.getRequestBody());
        var input = MAPPER.readTree(envelope.path("input").stringValue());
        var needs = MAPPER.createArrayNode();
        for (var review : input.path("reviews")) {
            String text = review.path("reviewText").stringValue();
            needs.addObject().put("reviewId", review.path("id").longValue()).put("theme", "packaging-access")
                    .put("excerpt", text.contains(REQUEST) ? REQUEST : "easier to open");
        }
        var output = MAPPER.writeValueAsString(Map.of("batchId", input.path("batchId").stringValue(), "needs", needs));
        var message = Map.of("type", "message", "role", "assistant", "status", "completed",
                "content", List.of(Map.of("type", "output_text", "text", output)));
        ResponsesStub.reply(exchange, 200, MAPPER.writeValueAsString(Map.of("status", "completed", "model", MODEL,
                "output", List.of(message), "usage", Map.of("input_tokens", 50, "output_tokens", outputTokens))));
    }

    private static String seed(Path temp, Map<String, String> environment) throws Exception {
        var reviews = MAPPER.createArrayNode();
        for (int index = 0; index < 500; index++) {
            reviews.addObject().put("sourceId", "synthetic-store").put("sourceReviewId", "p8-demo-" + index)
                    .put("publishedOn", "2026-12-01").put("language", "en").put("text", reviewText(index));
        }
        Path fixture = Files.writeString(temp.resolve("connector-demo.json"),
                MAPPER.writeValueAsString(Map.of("schemaVersion", 1, "reviews", reviews)));
        var result = PackagedCli.run(temp, environment, "import", fixture.toString());
        assertEquals(0, result.exitCode(), result.log());
        var matcher = Pattern.compile("^Snapshot (\\d+):", Pattern.MULTILINE).matcher(result.log());
        assertTrue(matcher.find(), result.log());
        return matcher.group(1);
    }

    private static String reviewText(int index) {
        return switch (index) {
            case 0 -> REQUEST;
            case 1 -> QUOTED_REQUEST;
            default -> "The parcel was easier to open in synthetic review " + index + ".";
        };
    }

    private static void migrate(Path temp) throws Exception {
        var migration = PackagedCli.run(temp, Map.of("ARI_MIGRATION_URL", DATABASE,
                "ARI_MIGRATION_PASSWORD", required("ARI_TEST_MIGRATOR_PASS")), "migrate");
        assertEquals(0, migration.exitCode(), migration.log());
    }

    private static String required(String key) {
        var value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }
}
