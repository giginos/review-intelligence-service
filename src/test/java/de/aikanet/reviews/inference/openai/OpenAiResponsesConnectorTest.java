package de.aikanet.reviews.inference.openai;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.api.parallel.ResourceLock;
import org.junit.jupiter.api.parallel.Resources;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import de.aikanet.reviews.inference.InferenceConnector.Request;
import de.aikanet.reviews.inference.InferenceConnector.Tokens;
import de.aikanet.reviews.testing.ResponsesStub;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class OpenAiResponsesConnectorTest {

    private static final String MODEL = "gpt-5.4-mini-2026-03-17";
    private static final JsonMapper MAPPER = new JsonMapper();
    private static final String OUTPUT = "{\"batchId\":\"42-1\",\"needs\":[]}";
    private static final Request REQUEST = new Request("Use the evidence contract.", "{\"reviews\":[]}",
            MAPPER.createObjectNode().put("type", "object"), 768);

    @Test
    void translatesStructuredRequestsAndUsageWithoutCredentialsOrTools() throws Exception {
        try (var stub = new ResponsesStub(exchange -> {
            var request = MAPPER.readTree(exchange.getRequestBody());
            assertEquals("POST", exchange.getRequestMethod());
            assertEquals("/v1/responses", exchange.getRequestURI().getPath());
            assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
            assertEquals(MODEL, request.path("model").stringValue());
            assertEquals(REQUEST.data(), request.path("input").stringValue());
            assertFalse(request.path("store").asBoolean(true));
            assertFalse(request.has("tools"));
            assertTrue(request.path("text").path("format").path("strict").asBoolean());
            ResponsesStub.reply(exchange, 200, response(MODEL, "completed", "output_text"));
        }); var connector = new OpenAiResponsesConnector(stub.port(), MODEL, Duration.ofSeconds(2))) {
            var completion = connector.complete(REQUEST);
            assertEquals(OUTPUT, completion.output());
            assertEquals(new Tokens(30, 7), completion.tokens());
        }
    }

    @Test
    void rejectsUnpinnedModelsOversizedRequestsAndInvalidTimeouts() throws Exception {
        assertThrows(IllegalArgumentException.class, () -> new OpenAiResponsesConnector(1, "gpt-6-luna"));
        assertThrows(IllegalArgumentException.class, () -> new OpenAiResponsesConnector(0, MODEL));
        assertThrows(IllegalArgumentException.class, () -> new OpenAiResponsesConnector(1, MODEL, Duration.ZERO));
        try (var connector = new OpenAiResponsesConnector(1, MODEL, Duration.ofSeconds(1))) {
            var oversized = new Request(REQUEST.instructions(), "x".repeat(65_536), REQUEST.schema(), 768);
            assertThrows(IllegalArgumentException.class, () -> connector.complete(oversized));
        }
    }

    @Test
    void rejectsIncompleteRefusedMismatchedAndOversizedResponses() throws Exception {
        assertRejected(response(MODEL, "incomplete", "output_text"));
        assertRejected(response(MODEL, "completed", "refusal"));
        assertRejected(response("other-2026-03-17", "completed", "output_text"));
        assertRejected("x".repeat(131_073));
    }

    @Test
    void loadsASeparateRuntimeCredentialAndRedactsInvalidInput(@TempDir Path temp) throws Exception {
        var path = temp.resolve("runtime-secret");
        var timeout = Duration.ofSeconds(1);
        assertThrows(IllegalStateException.class, () -> OpenAiTransport.live(path, timeout));
        Files.writeString(path, "synthetic-runtime-value\n");
        try (var _ = OpenAiTransport.live(path, timeout)) {
            assertTrue(Files.isRegularFile(path));
        }
        Files.writeString(path, "synthetic invalid value");
        var failure = assertThrows(IllegalStateException.class, () -> OpenAiTransport.live(path, timeout));
        assertEquals("Invalid OpenAI runtime credential.", failure.getMessage());
    }

    @Test
    void readsBilledUsageIndependentlyOfWhetherOutputCanBeUsed() {
        var refusal = (ObjectNode) MAPPER.readTree(response(MODEL, "incomplete", "refusal"));
        assertThrows(IllegalStateException.class, () -> OpenAiResponsesConnector.generationUsage(refusal, MODEL));
        refusal.put("service_tier", "priority");
        assertThrows(IllegalStateException.class, () -> OpenAiResponsesConnector.generationUsage(refusal, MODEL));
        refusal.put("service_tier", "default");
        assertEquals(new Tokens(30, 7), OpenAiResponsesConnector.generationUsage(refusal, MODEL));
        assertThrows(IllegalStateException.class, () -> OpenAiResponsesConnector.decode(refusal, MODEL));
        assertThrows(IllegalStateException.class, () -> OpenAiResponsesConnector.generationUsage(refusal, "other"));

        assertEquals(30, OpenAiResponsesConnector.inputTokens(MAPPER.readTree("""
                {"object":"response.input_tokens","input_tokens":30}
                """)));
        assertThrows(IllegalStateException.class, () -> OpenAiResponsesConnector.inputTokens(MAPPER.readTree("""
                {"object":"response.input_tokens","input_tokens":-1}
                """)));
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void refusesToReadACredentialWhileJvmDiagnosticsAreConfigured() {
        assertDiagnosticsBlocked("jdk.httpclient.HttpClient.log", "headers");
        assertDiagnosticsBlocked("javax.net.debug", "");
    }

    @Test
    @ResourceLock(Resources.SYSTEM_PROPERTIES)
    void checksJdkNetworkingDefaultsAndSystemOverride(@TempDir Path temp) throws Exception {
        var networking = Files.writeString(temp.resolve("net.properties"), "jdk.httpclient.HttpClient.log=headers\n");
        String property = "jdk.httpclient.HttpClient.log";
        String original = System.clearProperty(property);
        try {
            assertTrue(OpenAiTransport.httpDiagnosticsEnabled(networking));
            System.setProperty(property, "");
            assertFalse(OpenAiTransport.httpDiagnosticsEnabled(networking));
        } finally {
            restoreProperty(property, original);
        }
    }

    private static void assertDiagnosticsBlocked(String property, String value) {
        String original = System.setProperty(property, value);
        try {
            var failure = assertThrows(IllegalStateException.class,
                    () -> OpenAiTransport.live(null, Duration.ofSeconds(1)));
            assertEquals("Disable JVM HTTP and TLS diagnostics before loading the OpenAI credential.", failure.getMessage());
        } finally {
            restoreProperty(property, original);
        }
    }

    private static void restoreProperty(String property, String original) {
        if (original == null) {
            System.clearProperty(property);
        } else {
            System.setProperty(property, original);
        }
    }

    @Test
    void rejectsRedirectWithoutFollowingItOrRetrying() throws Exception {
        var requests = new AtomicInteger();
        try (var stub = new ResponsesStub(exchange -> {
            requests.incrementAndGet();
            exchange.getResponseHeaders().set("Location", "/v1/responses?redirected");
            ResponsesStub.reply(exchange, 307, "{}");
        }); var connector = new OpenAiResponsesConnector(stub.port(), MODEL, Duration.ofSeconds(2))) {
            assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
            assertEquals(1, requests.get());
        }
    }

    @Test
    void doesNotReplayTheInferencePayloadAfterThePeerCloses() throws Exception {
        var deliveries = new AtomicInteger();
        try (var stub = new ResponsesStub(exchange -> {
            try (exchange) {
                if (exchange.getRequestBody().readAllBytes().length > 0) {
                    deliveries.incrementAndGet();
                }
            }
        }); var connector = new OpenAiResponsesConnector(stub.port(), MODEL, Duration.ofSeconds(2))) {
            assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
            assertEquals(1, deliveries.get());
        }
    }

    @Test
    void enforcesDeadlineWhileReadingResponseBody() throws Exception {
        var release = new CountDownLatch(1);
        try (var stub = new ResponsesStub(exchange -> {
            try (exchange) {
                exchange.sendResponseHeaders(200, 0);
                exchange.getResponseBody().flush();
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }); var connector = new OpenAiResponsesConnector(stub.port(), MODEL, Duration.ofMillis(500))) {
            try {
                assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
            } finally {
                release.countDown();
            }
        }
    }

    @Test
    void preservesCallerCancellation() {
        try (var connector = new OpenAiResponsesConnector(1, MODEL, Duration.ofSeconds(1))) {
            Thread.currentThread().interrupt();
            try {
                assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
        }
    }

    @Test
    void cancelsAnInFlightExchangeOnInterruption() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        var cancelled = new AtomicBoolean();
        try (var stub = new ResponsesStub(exchange -> {
            try (exchange) {
                entered.countDown();
                release.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException _) {
                Thread.currentThread().interrupt();
            }
        }); var connector = new OpenAiResponsesConnector(stub.port(), MODEL, Duration.ofSeconds(5))) {
            Thread caller = Thread.ofVirtual().start(() -> {
                try {
                    connector.complete(REQUEST);
                } catch (IllegalStateException _) {
                    cancelled.set(Thread.currentThread().isInterrupted());
                }
            });
            try {
                assertTrue(entered.await(2, TimeUnit.SECONDS));
                caller.interrupt();
                assertTrue(caller.join(Duration.ofSeconds(2)));
                assertTrue(cancelled.get());
            } finally {
                release.countDown();
                caller.interrupt();
            }
        }
    }

    private static void assertRejected(String result) throws Exception {
        try (var stub = new ResponsesStub(exchange -> ResponsesStub.reply(exchange, 200, result));
             var connector = new OpenAiResponsesConnector(stub.port(), MODEL, Duration.ofSeconds(2))) {
            assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
        }
    }

    private static String response(String model, String status, String contentType) {
        var text = Map.of("type", contentType, "text", OUTPUT);
        var message = Map.of("type", "message", "role", "assistant", "status", "completed", "content", List.of(text));
        return MAPPER.writeValueAsString(Map.of("model", model, "status", status, "output", List.of(message),
                "usage", Map.of("input_tokens", 30, "output_tokens", 7)));
    }
}
