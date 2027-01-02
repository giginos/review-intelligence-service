package de.aikanet.reviews.inference.openai;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpExchange;

import org.aopalliance.intercept.MethodInterceptor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.aop.framework.ProxyFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.data.annotation.Id;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.mapping.Table;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import de.aikanet.reviews.ApplicationConfiguration;
import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.inference.InferenceConnector.Request;
import de.aikanet.reviews.inference.budget.SpendLedger;
import de.aikanet.reviews.inference.budget.SpendLedger.Method;
import de.aikanet.reviews.inference.budget.SpendLedger.Scope;
import de.aikanet.reviews.testing.PackagedCli;
import de.aikanet.reviews.testing.ResponsesStub;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MeteredOpenAiIT {

    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";
    private static final String PRICE = "openai-gpt-5.4-mini-global-v1";
    private static final String DATASET_HASH = "a".repeat(64);
    private static final String REFERENCE_HASH = "b".repeat(64);
    private static final JsonMapper JSON = new JsonMapper();
    private static final Request REQUEST = new Request("Use the evidence contract.", "{\"reviews\":[]}",
            JSON.createObjectNode().put("type", "object"), 768);

    @BeforeEach
    void migrate(@TempDir Path temp) throws Exception {
        var result = PackagedCli.run(temp, Map.of("ARI_MIGRATION_URL", DATABASE,
                "ARI_MIGRATION_PASSWORD", credential("ARI_TEST_MIGRATOR_PASS")), "migrate");
        assertEquals(0, result.exitCode(), result.log());
    }

    @Test
    void authorizesBeforeCountingAndReconcilesTheExactModelUsage() throws Exception {
        var wire = new Wire(30);
        try (var stub = new ResponsesStub(wire::respond); var app = openApp()) {
            var ledger = app.getBean(SpendLedger.class);
            var paid = authorize(PRICE, 1_000_000_000L);
            assertDenied(stub, ledger, new Scope(paid.authorizationId(), REFERENCE_HASH, DATASET_HASH));
            assertDenied(stub, ledger, authorize("unknown", 1_000_000_000L));
            assertDenied(stub, ledger, authorize(PRICE, 1));
            assertDenied(stub, ledger, new Scope(Long.MAX_VALUE, DATASET_HASH, REFERENCE_HASH));
            assertEquals(0, wire.counts.get());

            try (var connector = connect(stub, ledger, paid, Method.BASELINE)) {
                assertEquals("{}", connector.complete(REQUEST).output());
                assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
            }
            assertEquals(1, wire.counts.get());
            assertEquals(1, wire.generations.get());
            var aggregates = app.getBean(JdbcAggregateOperations.class);
            var entry = aggregates.findAll(RecordedReservation.class).stream()
                    .filter(item -> item.authorizationId() == paid.authorizationId()).findFirst().orElseThrow();
            var charge = aggregates.findById(entry.id(), RecordedCharge.class);
            assertEquals(new RecordedCharge(entry.id(), 54_125, 30, 7), charge);
        }
    }

    @Test
    void refusesToGenerateAnOversizedInputAndSettlesOnlyTheCount() throws Exception {
        var wire = new Wire(8_193);
        try (var stub = new ResponsesStub(wire::respond); var app = openApp()) {
            var scope = authorize(PRICE, 1_000_000_000L);
            var ledger = app.getBean(SpendLedger.class);
            try (var connector = connect(stub, ledger, scope, Method.STRUCTURED)) {
                assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
            }
            assertEquals(1, wire.counts.get());
            assertEquals(0, wire.generations.get());
            var aggregates = app.getBean(JdbcAggregateOperations.class);
            var entry = aggregates.findAll(RecordedReservation.class).stream()
                    .filter(item -> item.authorizationId() == scope.authorizationId()).findFirst().orElseThrow();
            assertEquals(new RecordedCharge(entry.id(), 125, 0, 0),
                    aggregates.findById(entry.id(), RecordedCharge.class));
        }
    }

    @Test
    void settlesOnlyPreflightAfterExpiryAndKeepsUnpricedUsageUnresolved() throws Exception {
        var expired = authorize(PRICE, 1_000_000_000L);
        var unpriced = authorize(PRICE, 1_000_000_000L);
        var expiringWire = new Wire(30);
        var unpricedWire = new Wire(30, "priority");
        try (var app = openApp();
             var expiringStub = new ResponsesStub(exchange -> {
                 expire(expired);
                 expiringWire.respond(exchange);
             }); var unpricedStub = new ResponsesStub(unpricedWire::respond)) {
            var ledger = app.getBean(SpendLedger.class);
            assertDenied(expiringStub, ledger, expired);
            assertDenied(unpricedStub, ledger, unpriced);
            assertDenied(unpricedStub, ledger, unpriced);
            assertEquals(1, expiringWire.counts.get());
            assertEquals(0, expiringWire.generations.get());
            assertEquals(1, unpricedWire.counts.get());
            assertEquals(1, unpricedWire.generations.get());
            var aggregates = app.getBean(JdbcAggregateOperations.class);
            long expiredId = reservationId(aggregates, expired);
            assertEquals(new RecordedCharge(expiredId, 125, 0, 0), aggregates.findById(expiredId, RecordedCharge.class));
            assertNull(aggregates.findById(reservationId(aggregates, unpriced), RecordedCharge.class));
        }
    }

    @Test
    void settlesCancellationAtEitherConfirmedPreDispatchHandoff() throws Exception {
        var wire = new Wire(30);
        try (var app = openApp(); var stub = new ResponsesStub(wire::respond)) {
            var ledger = app.getBean(SpendLedger.class);
            var beforeCount = authorize(PRICE, 1_000_000_000L);
            assertCancelled(stub, interruptAfter(ledger, "reserve"), beforeCount);
            assertEquals(0, wire.counts.get());

            var beforeGeneration = authorize(PRICE, 1_000_000_000L);
            assertCancelled(stub, interruptAfter(ledger, "isAuthorized"), beforeGeneration);
            assertEquals(1, wire.counts.get());
            assertEquals(0, wire.generations.get());
            var aggregates = app.getBean(JdbcAggregateOperations.class);
            assertCharge(aggregates, beforeCount, 0);
            assertCharge(aggregates, beforeGeneration, 125);
            try (var connector = connect(stub, ledger, beforeGeneration, Method.STRUCTURED)) {
                assertEquals("{}", connector.complete(REQUEST).output());
            }
            assertEquals(2, wire.counts.get());
            assertEquals(1, wire.generations.get());
        }
    }

    @Test
    void settlesOnlyPreflightWhenAuthorizationLookupTemporarilyFails() throws Exception {
        var wire = new Wire(30);
        var scope = authorize(PRICE, 1_000_000_000L);
        try (var app = openApp(); var stub = new ResponsesStub(wire::respond)) {
            var ledger = app.getBean(SpendLedger.class);
            var proxy = new ProxyFactory(ledger);
            proxy.setProxyTargetClass(true);
            proxy.addAdvice((MethodInterceptor) invocation -> {
                if ("isAuthorized".equals(invocation.getMethod().getName())) {
                    throw new TransientDataAccessResourceException("Synthetic lookup failure");
                }
                return invocation.proceed();
            });
            try (var connector = connect(stub, (SpendLedger) proxy.getProxy(), scope, Method.STRUCTURED)) {
                var failure = assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
                assertEquals("Evaluation authorization unavailable.", failure.getMessage());
            }
            assertEquals(1, wire.counts.get());
            assertEquals(0, wire.generations.get());
            assertCharge(app.getBean(JdbcAggregateOperations.class), scope, 125);
            try (var connector = connect(stub, ledger, scope, Method.STRUCTURED)) {
                assertEquals("{}", connector.complete(REQUEST).output());
            }
        }
    }

    @Test
    void serializesCompetingClaimsAndBlocksAmbiguousChargesAcrossRestart() throws Exception {
        var scope = authorize(PRICE, 1_000_000_000L);
        try (var app = openApp(); var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var ledger = app.getBean(SpendLedger.class);
            var start = new CountDownLatch(1);
            var first = executor.submit(() -> tryReserve(ledger, scope, start));
            var second = executor.submit(() -> tryReserve(ledger, scope, start));
            start.countDown();
            assertTrue(first.get(5, TimeUnit.SECONDS) ^ second.get(5, TimeUnit.SECONDS));
        }

        var afterTimeout = authorize(PRICE, 1_000_000_000L);
        var wire = new Wire(30);
        var release = new CountDownLatch(1);
        try (var app = openApp(); var stub = new ResponsesStub(exchange -> holdResponse(exchange, wire, release));
             var transport = OpenAiTransport.loopback(stub.port(), Duration.ofSeconds(1))) {
            var connector = new MeteredOpenAiConnector(transport, app.getBean(SpendLedger.class), afterTimeout, Method.STRUCTURED);
            try {
                var failure = assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
                assertEquals("Inference deadline exceeded.", failure.getMessage());
            } finally {
                release.countDown();
            }
        }

        try (var app = openApp(); var stub = new ResponsesStub(wire::respond)) {
            var ledger = app.getBean(SpendLedger.class);
            assertDenied(stub, ledger, scope);
            assertDenied(stub, ledger, afterTimeout);
            assertEquals(1, wire.counts.get());
            assertEquals(1, wire.generations.get());
            var aggregates = app.getBean(JdbcAggregateOperations.class);
            var pending = aggregates.findAll(RecordedReservation.class).stream()
                    .filter(item -> item.authorizationId() == afterTimeout.authorizationId()).findFirst().orElseThrow();
            assertNull(aggregates.findById(pending.id(), RecordedCharge.class));
        }
    }

    private static void holdResponse(HttpExchange exchange, Wire wire, CountDownLatch release) throws IOException {
        if ("/v1/responses/input_tokens".equals(exchange.getRequestURI().getPath())) {
            wire.respond(exchange);
            return;
        }
        try (exchange) {
            assertTrue(exchange.getRequestBody().readAllBytes().length > 0);
            wire.generations.incrementAndGet();
            exchange.sendResponseHeaders(200, 0);
            exchange.getResponseBody().flush();
            release.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException _) {
            Thread.currentThread().interrupt();
        }
    }

    private static boolean tryReserve(SpendLedger ledger, Scope scope, CountDownLatch start) throws InterruptedException {
        assertTrue(start.await(3, TimeUnit.SECONDS));
        try {
            ledger.reserve(scope, Method.STRUCTURED, 768);
            return true;
        } catch (IllegalStateException | DataAccessException _) {
            return false;
        }
    }

    private static void assertDenied(ResponsesStub stub, SpendLedger ledger, Scope scope) {
        try (var connector = connect(stub, ledger, scope, Method.BASELINE)) {
            assertThrows(IllegalStateException.class, () -> connector.complete(REQUEST));
        }
    }

    private static SpendLedger interruptAfter(SpendLedger ledger, String method) {
        var proxy = new ProxyFactory(ledger);
        proxy.setProxyTargetClass(true);
        proxy.addAdvice((MethodInterceptor) invocation -> {
            var result = invocation.proceed();
            if (method.equals(invocation.getMethod().getName())) {
                Thread.currentThread().interrupt();
            }
            return result;
        });
        return (SpendLedger) proxy.getProxy();
    }

    private static void assertCancelled(ResponsesStub stub, SpendLedger ledger, Scope scope) {
        try (var connector = connect(stub, ledger, scope, Method.STRUCTURED)) {
            try {
                assertThrows(OpenAiTransport.NotDispatched.class, () -> connector.complete(REQUEST));
                assertTrue(Thread.currentThread().isInterrupted());
            } finally {
                Thread.interrupted();
            }
        }
    }

    private static void assertCharge(JdbcAggregateOperations aggregates, Scope scope, long expected) {
        long id = reservationId(aggregates, scope);
        assertEquals(new RecordedCharge(id, expected, 0, 0), aggregates.findById(id, RecordedCharge.class));
    }

    private static long reservationId(JdbcAggregateOperations aggregates, Scope scope) {
        return aggregates.findAll(RecordedReservation.class).stream()
                .filter(item -> item.authorizationId() == scope.authorizationId()).findFirst().orElseThrow().id();
    }

    private static MeteredOpenAiConnector connect(ResponsesStub stub, SpendLedger ledger, Scope scope, Method method) {
        return new MeteredOpenAiConnector(OpenAiTransport.loopback(stub.port(), Duration.ofSeconds(2)),
                ledger, scope, method);
    }

    private static Scope authorize(String price, long cap) {
        try (var context = openAdmin()) {
            var fixture = context.getBean(JdbcAggregateOperations.class).insert(
                    new ProvisionedAuthorization(null, DATASET_HASH, REFERENCE_HASH, price, cap, 125,
                            Instant.now().plusSeconds(120)));
            return new Scope(fixture.id(), DATASET_HASH, REFERENCE_HASH);
        }
    }

    private static void expire(Scope scope) {
        try (var context = openAdmin()) {
            var aggregates = context.getBean(JdbcAggregateOperations.class);
            aggregates.update(new ProvisionedAuthorization(scope.authorizationId(), DATASET_HASH, REFERENCE_HASH,
                    PRICE, 1_000_000_000L, 999, Instant.EPOCH));
        }
    }

    private static AnnotationConfigApplicationContext openAdmin() {
        var context = new AnnotationConfigApplicationContext();
        var properties = context.getEnvironment().getPropertySources();
        properties.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        properties.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        properties.addFirst(new MapPropertySource("testProvisioning", Map.of(
                "spring.datasource.url", DATABASE,
                "spring.datasource.username", "ari_migrator",
                "spring.datasource.password", credential("ARI_TEST_MIGRATOR_PASS"),
                "spring.flyway.enabled", false)));
        context.register(ApplicationConfiguration.class);
        context.refresh();
        return context;
    }

    private static AnnotationConfigApplicationContext openApp() {
        return ApplicationDatabase.open(DATABASE, credential("ARI_TEST_APP_PASS"));
    }

    private static String credential(String key) {
        String value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }

    private static final class Wire {
        private final int inputTokens;
        private final String serviceTier;
        private final AtomicInteger counts = new AtomicInteger();
        private final AtomicInteger generations = new AtomicInteger();
        private final AtomicReference<ObjectNode> counted = new AtomicReference<>();

        private Wire(int inputTokens) {
            this(inputTokens, "default");
        }

        private Wire(int inputTokens, String serviceTier) {
            this.inputTokens = inputTokens;
            this.serviceTier = serviceTier;
        }

        private void respond(HttpExchange exchange) throws IOException {
            assertNull(exchange.getRequestHeaders().getFirst("Authorization"));
            var request = assertInstanceOf(ObjectNode.class, JSON.readTree(exchange.getRequestBody()));
            assertFalse(request.has("tools"));
            if ("/v1/responses/input_tokens".equals(exchange.getRequestURI().getPath())) {
                counts.incrementAndGet();
                assertFalse(request.has("max_output_tokens"));
                counted.set(request);
                ResponsesStub.reply(exchange, 200, JSON.writeValueAsString(Map.of("object", "response.input_tokens",
                        "input_tokens", inputTokens)));
                return;
            }
            generations.incrementAndGet();
            assertEquals("/v1/responses", exchange.getRequestURI().getPath());
            assertFalse(request.path("store").asBoolean(true));
            assertEquals(768, request.path("max_output_tokens").intValue());
            request.remove(List.of("store", "service_tier", "max_output_tokens"));
            assertEquals(counted.get(), request);
            var output = Map.of("type", "message", "role", "assistant", "status", "completed",
                    "content", List.of(Map.of("type", "output_text", "text", "{}")));
            ResponsesStub.reply(exchange, 200, JSON.writeValueAsString(Map.of("model", SpendLedger.MODEL,
                    "status", "completed", "service_tier", serviceTier, "output", List.of(output),
                    "usage", Map.of("input_tokens", 30, "output_tokens", 7))));
        }
    }

    @Table(name = "inference_authorization", schema = "ari")
    record ProvisionedAuthorization(@Id Long id, String datasetHash, String referenceHash, String priceVersion,
                                    long capNanodollars, long preflightNanodollars, Instant expiresAt) {
    }

    @Table(name = "inference_reservation", schema = "ari")
    record RecordedReservation(@Id Long id, long authorizationId) {
    }

    @Table(name = "inference_charge", schema = "ari")
    record RecordedCharge(@Id Long reservationId, long chargedNanodollars, int inputTokens, int outputTokens) {
    }
}
