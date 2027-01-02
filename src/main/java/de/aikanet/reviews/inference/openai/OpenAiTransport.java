package de.aikanet.reviews.inference.openai;

import java.io.ByteArrayInputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class OpenAiTransport implements AutoCloseable {

    private static final Duration MAX_TIMEOUT = Duration.ofSeconds(60);
    private static final int MAX_RESPONSE_BYTES = 128 * 1024;
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private final HttpClient client;
    private final URI origin;
    private final Duration timeout;

    private OpenAiTransport(int port, Duration timeout) {
        if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException("Invalid inference timeout.");
        }
        this.origin = URI.create("http://127.0.0.1:" + port);
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().proxy(ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout).version(HttpClient.Version.HTTP_1_1).build();
    }

    static OpenAiTransport loopback(int port, Duration timeout) {
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("Invalid loopback port.");
        }
        return new OpenAiTransport(port, timeout);
    }

    JsonNode post(Operation operation, byte[] payload) {
        var call = HttpRequest.newBuilder(origin.resolve(operation.path)).timeout(timeout)
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(singleUseBody(payload)).build();
        var response = exchange(call);
        if (response.statusCode() != 200) {
            throw new IllegalStateException("Unexpected Responses API result.");
        }
        return parse(response.body());
    }

    private static JsonNode parse(byte[] body) {
        JsonNode result;
        try {
            result = JSON.readTree(body);
        } catch (RuntimeException _) {
            throw new IllegalStateException("Invalid Responses API result.");
        }
        if (result == null || !result.isObject()) {
            throw new IllegalStateException("Invalid Responses API result.");
        }
        return result;
    }

    private static HttpRequest.BodyPublisher singleUseBody(byte[] body) {
        var payload = new AtomicReference<>(body);
        var publisher = HttpRequest.BodyPublishers.ofInputStream(() -> {
            byte[] remaining = payload.getAndSet(null);
            return remaining == null ? null : new ByteArrayInputStream(remaining);
        });
        return HttpRequest.BodyPublishers.fromPublisher(publisher, body.length);
    }

    private HttpResponse<byte[]> exchange(HttpRequest call) {
        if (Thread.currentThread().isInterrupted()) {
            throw new NotDispatched();
        }
        var pending = client.sendAsync(call, HttpResponse.BodyHandlers.limiting(
                HttpResponse.BodyHandlers.ofByteArray(), MAX_RESPONSE_BYTES));
        try {
            return pending.get(timeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (InterruptedException _) {
            pending.cancel(true);
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Inference was interrupted.");
        } catch (TimeoutException _) {
            pending.cancel(true);
            throw new IllegalStateException("Inference deadline exceeded.");
        } catch (ExecutionException _) {
            throw new IllegalStateException("Inference exchange failed.");
        }
    }

    static final class NotDispatched extends IllegalStateException {
        private NotDispatched() {
            super("Inference was interrupted before dispatch.");
        }
    }

    enum Operation {
        COUNT("/v1/responses/input_tokens"), GENERATE("/v1/responses");

        private final String path;

        Operation(String path) {
            this.path = path;
        }
    }

    @Override
    public void close() {
        client.close();
    }
}
