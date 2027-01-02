package de.aikanet.reviews.inference.openai;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.ProxySelector;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

final class OpenAiTransport implements AutoCloseable {

    private static final URI OPENAI = URI.create("https://api.openai.com");
    private static final Duration MAX_TIMEOUT = Duration.ofSeconds(60);
    private static final int MAX_RESPONSE_BYTES = 128 * 1024;
    private static final int MAX_KEY_BYTES = 512;
    private static final String HTTP_DIAGNOSTICS = "jdk.httpclient.HttpClient.log";
    private static final Pattern TOKEN = Pattern.compile("[A-Za-z0-9._-]{1,512}");
    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS).build();

    private final HttpClient client;
    private final URI origin;
    private final Duration timeout;
    private final String credential;

    private OpenAiTransport(URI origin, Duration timeout, String credential) {
        if (timeout.isNegative() || timeout.isZero() || timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalArgumentException("Invalid inference timeout.");
        }
        this.origin = origin;
        this.timeout = timeout;
        this.credential = credential;
        this.client = HttpClient.newBuilder().proxy(ProxySelector.of(null)).followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(timeout).version(HttpClient.Version.HTTP_1_1).build();
    }

    static OpenAiTransport live(Path secretFile, Duration timeout) {
        var networking = Path.of(System.getProperty("java.home"), "conf", "net.properties");
        if (System.getProperty("javax.net.debug") != null || httpDiagnosticsEnabled(networking)) {
            throw new IllegalStateException("Disable JVM HTTP and TLS diagnostics before loading the OpenAI credential.");
        }
        return new OpenAiTransport(OPENAI, timeout, readCredential(secretFile));
    }

    static boolean httpDiagnosticsEnabled(Path networking) {
        var defaults = new Properties();
        try (var source = Files.newInputStream(networking)) {
            defaults.load(source);
            return !System.getProperty(HTTP_DIAGNOSTICS, defaults.getProperty(HTTP_DIAGNOSTICS, "")).isBlank();
        } catch (IOException | IllegalArgumentException _) {
            throw new IllegalStateException("JVM HTTP diagnostics configuration unavailable.");
        }
    }

    static OpenAiTransport loopback(int port, Duration timeout, String syntheticCredential) {
        if (port < 1 || port > 65_535) {
            throw new IllegalArgumentException("Invalid loopback port.");
        }
        return new OpenAiTransport(URI.create("http://127.0.0.1:" + port), timeout, syntheticCredential);
    }

    private static String readCredential(Path secretFile) {
        if (secretFile == null || !Files.isRegularFile(secretFile)) {
            throw new IllegalStateException("OpenAI runtime credential unavailable.");
        }
        try (var source = Files.newInputStream(secretFile)) {
            return validatedCredential(source.readNBytes(MAX_KEY_BYTES + 1));
        } catch (IOException _) {
            throw new IllegalStateException("OpenAI runtime credential unavailable.");
        }
    }

    private static String validatedCredential(byte[] bytes) {
        String key = new String(bytes, StandardCharsets.US_ASCII).strip();
        if (bytes.length > MAX_KEY_BYTES || !TOKEN.matcher(key).matches()) {
            throw new IllegalStateException("Invalid OpenAI runtime credential.");
        }
        return key;
    }

    JsonNode post(Operation operation, byte[] payload) {
        if (Thread.currentThread().isInterrupted()) {
            throw new IllegalStateException("Inference was interrupted.");
        }
        var call = HttpRequest.newBuilder(origin.resolve(operation.path)).timeout(timeout)
                .header("Content-Type", "application/json").header("Accept", "application/json")
                .POST(singleUseBody(payload));
        if (credential != null) {
            call.header("Authorization", "Bearer " + credential);
        }
        var response = exchange(call.build());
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
