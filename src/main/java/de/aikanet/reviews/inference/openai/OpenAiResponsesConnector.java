package de.aikanet.reviews.inference.openai;

import java.time.Duration;
import java.util.Map;
import java.util.regex.Pattern;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import de.aikanet.reviews.inference.InferenceConnector;

/** Responses protocol connector for credential-free loopback verification. */
public final class OpenAiResponsesConnector implements InferenceConnector, AutoCloseable {

    private static final int MAX_REQUEST_BYTES = 64 * 1024;
    private static final int MAX_OUTPUT_TOKENS = 768;
    private static final Pattern SNAPSHOT = Pattern.compile("[a-z][a-z0-9._-]*-\\d{4}-\\d{2}-\\d{2}");
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
            .build();

    private final OpenAiTransport transport;
    private final Identity identity;

    public OpenAiResponsesConnector(int loopbackPort, String modelVersion) {
        this(loopbackPort, modelVersion, Duration.ofSeconds(60));
    }

    OpenAiResponsesConnector(int loopbackPort, String modelVersion, Duration timeout) {
        this.identity = snapshot(modelVersion);
        this.transport = OpenAiTransport.loopback(loopbackPort, timeout, null);
    }

    @Override
    public Identity identity() {
        return identity;
    }

    @Override
    public Response complete(Request request) {
        var payload = prepare(request, identity.modelVersion());
        return decode(transport.post(OpenAiTransport.Operation.GENERATE, payload.generation()), identity.modelVersion());
    }

    static Payload prepare(Request request, String model) {
        var input = MAPPER.<ObjectNode>valueToTree(Map.of(
                "model", model, "instructions", request.instructions(), "input", request.data(),
                "reasoning", Map.of("effort", "none"),
                "text", Map.of("format", Map.of("type", "json_schema", "name", "ari_evidence",
                        "strict", true, "schema", request.schema()))));
        byte[] count = MAPPER.writeValueAsBytes(input);
        input.put("max_output_tokens", request.maxOutputTokens()).put("service_tier", "default").put("store", false);
        byte[] generation = MAPPER.writeValueAsBytes(input);
        if (generation.length > MAX_REQUEST_BYTES || request.maxOutputTokens() > MAX_OUTPUT_TOKENS) {
            throw new IllegalArgumentException("Inference request exceeds transport limits.");
        }
        return new Payload(count, generation);
    }

    static int inputTokens(JsonNode result) {
        var tokens = result.path("input_tokens");
        require("response.input_tokens".equals(result.path("object").stringValue(null)));
        require(tokens.isIntegralNumber() && tokens.canConvertToInt() && tokens.intValue() > 0);
        return tokens.intValue();
    }

    static Response decode(JsonNode root, String model) {
        require("completed".equals(root.path("status").stringValue(null)) && model.equals(root.path("model").stringValue(null)));
        var output = root.path("output");
        require(output.isArray() && output.size() == 1);
        var message = output.path(0);
        require("message".equals(message.path("type").stringValue(null))
                && "assistant".equals(message.path("role").stringValue(null))
                && "completed".equals(message.path("status").stringValue(null)));
        return new Response(text(message), tokens(root.path("usage")));
    }

    static Tokens generationUsage(JsonNode root, String model) {
        require(model.equals(root.path("model").stringValue(null)));
        require("default".equals(root.path("service_tier").stringValue(null)));
        return tokens(root.path("usage"));
    }

    private static String text(JsonNode message) {
        var content = message.path("content");
        require(content.isArray() && content.size() == 1);
        var text = content.path(0);
        require("output_text".equals(text.path("type").stringValue(null)) && text.path("text").isString());
        return text.path("text").stringValue();
    }

    private static Tokens tokens(JsonNode usage) {
        var input = usage.path("input_tokens");
        var output = usage.path("output_tokens");
        require(input.isIntegralNumber() && input.canConvertToInt());
        require(output.isIntegralNumber() && output.canConvertToInt());
        return new Tokens(input.intValue(), output.intValue());
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalStateException("Unexpected Responses API result.");
        }
    }

    private static Identity snapshot(String version) {
        var identity = new Identity("openai-responses-loopback", version);
        if (!SNAPSHOT.matcher(identity.modelVersion()).matches()) {
            throw new IllegalArgumentException("A dated OpenAI model snapshot is required.");
        }
        return identity;
    }

    record Payload(byte[] count, byte[] generation) {
    }

    @Override
    public void close() {
        transport.close();
    }
}
