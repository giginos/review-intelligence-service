package de.aikanet.reviews.inference.openai;

import java.io.ByteArrayInputStream;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import de.aikanet.reviews.inference.InferenceConnector;

/** Responses protocol connector for credential-free loopback verification. */
public final class OpenAiResponsesConnector implements InferenceConnector, AutoCloseable {

    private static final Duration MAX_TIMEOUT = Duration.ofSeconds(60);
    private static final int MAX_REQUEST_BYTES = 64 * 1024;
    private static final int MAX_RESPONSE_BYTES = 128 * 1024;
    private static final int MAX_OUTPUT_TOKENS = 768;
    private static final Pattern SNAPSHOT = Pattern.compile("[a-z][a-z0-9._-]*-\\d{4}-\\d{2}-\\d{2}");
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private final HttpClient client;
    private final URI endpoint;
    private final Identity identity;
    private final Duration timeout;

    public OpenAiResponsesConnector(int loopbackPort, String modelVersion) {
        this(loopbackPort, modelVersion, MAX_TIMEOUT);
    }

    OpenAiResponsesConnector(int loopbackPort, String modelVersion, Duration timeout) {
        if (loopbackPort < 1 || loopbackPort > 65535) {
            throw new IllegalArgumentException("Invalid loopback port.");
        }
        validateTimeout(timeout);
        this.identity = snapshot(modelVersion);
        this.endpoint = URI.create("http://127.0.0.1:" + loopbackPort + "/v1/responses");
        this.timeout = timeout;
        this.client = HttpClient.newBuilder().proxy(ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout).version(HttpClient.Version.HTTP_1_1).build();
    }

    @Override
    public Identity identity() {
        return identity;
    }

    @Override
    public Response complete(Request request) {
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Inference was interrupted.");
        }
        byte[] body = encode(request);
        if (body.length > MAX_REQUEST_BYTES || request.maxOutputTokens() > MAX_OUTPUT_TOKENS) {
            throw new IllegalArgumentException("Inference request exceeds transport limits.");
        }
        var call = HttpRequest.newBuilder(endpoint).timeout(timeout)
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(singleUseBody(body)).build();
        return decode(exchange(call), request.maxOutputTokens());
    }

    private byte[] encode(Request request) {
        return MAPPER.writeValueAsBytes(Map.of(
                "model", identity.modelVersion(), "store", false, "instructions", request.instructions(),
                "input", request.data(), "max_output_tokens", request.maxOutputTokens(),
                "reasoning", Map.of("effort", "none"), "service_tier", "default",
                "text", Map.of("format", Map.of("type", "json_schema", "name", "ari_evidence",
                        "strict", true, "schema", request.schema()))));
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

    private Response decode(HttpResponse<byte[]> response, int maxOutputTokens) {
        require(response.statusCode() == 200);
        var root = MAPPER.readTree(response.body());
        require("completed".equals(root.path("status").stringValue())
                && identity.modelVersion().equals(root.path("model").stringValue()));
        var output = root.path("output");
        require(output.isArray() && output.size() == 1);
        var message = output.path(0);
        require("message".equals(message.path("type").stringValue())
                && "assistant".equals(message.path("role").stringValue())
                && "completed".equals(message.path("status").stringValue()));
        var usage = root.path("usage");
        return new Response(text(message), tokens(usage, maxOutputTokens));
    }

    private static String text(JsonNode message) {
        var content = message.path("content");
        require(content.isArray() && content.size() == 1);
        var text = content.path(0);
        require("output_text".equals(text.path("type").stringValue()) && text.path("text").isString());
        return text.path("text").stringValue();
    }

    private static Tokens tokens(JsonNode usage, int maxOutputTokens) {
        var input = usage.path("input_tokens");
        var output = usage.path("output_tokens");
        require(input.isIntegralNumber() && input.canConvertToInt());
        require(output.isIntegralNumber() && output.canConvertToInt() && output.intValue() <= maxOutputTokens);
        return new Tokens(input.intValue(), output.intValue());
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalStateException("Unexpected Responses API result.");
        }
    }

    private static void validateTimeout(Duration timeout) {
        if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException("Invalid inference timeout.");
        }
    }

    private static Identity snapshot(String version) {
        var identity = new Identity("openai-responses-loopback", version);
        if (!SNAPSHOT.matcher(identity.modelVersion()).matches()) {
            throw new IllegalArgumentException("A dated OpenAI model snapshot is required.");
        }
        return identity;
    }

    @Override
    public void close() {
        client.close();
    }
}
