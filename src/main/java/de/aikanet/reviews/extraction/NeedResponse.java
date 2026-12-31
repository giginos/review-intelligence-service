package de.aikanet.reviews.extraction;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;

record NeedResponse(String batchId, List<Need> needs) {

    static final int SCHEMA_VERSION = 1;
    private static final int MAX_RESPONSE_LENGTH = 64 * 1024;
    private static final int MAX_EXCERPT_CODE_POINTS = 160;
    private static final Pattern THEME = Pattern.compile("[a-z][a-z-]{0,39}");
    private static final Pattern UNPAIRED_SURROGATE = Pattern.compile("\\p{Cs}");
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS)
            .build();

    String encode() {
        return MAPPER.writeValueAsString(this);
    }

    static List<Need> validate(String json, Extractor.Batch batch) {
        require(json != null && json.length() <= MAX_RESPONSE_LENGTH);
        JsonNode response = MAPPER.readTree(json);
        require(response.isObject() && response.size() == 2);
        require(batch.id().equals(requiredText(response.path("batchId"))));
        JsonNode needs = response.path("needs");
        require(needs.isArray() && needs.size() <= batch.reviews().size());
        return validateNeeds(needs, batch);
    }

    private static List<Need> validateNeeds(JsonNode needs, Extractor.Batch batch) {
        Map<Long, String> evidence = batch.reviews().stream().collect(
                Collectors.toMap(ReviewText::id, ReviewText::reviewText));
        var used = new HashSet<Long>();
        var validated = new ArrayList<Need>();
        for (JsonNode node : needs) {
            var need = readNeed(node);
            require(used.add(need.reviewId()));
            String text = evidence.get(need.reviewId());
            require(text != null && text.contains(need.excerpt()));
            validated.add(need);
        }
        return List.copyOf(validated);
    }

    private static Need readNeed(JsonNode node) {
        require(node.isObject() && node.size() == 3);
        JsonNode reviewId = node.path("reviewId");
        require(reviewId.isIntegralNumber() && reviewId.canConvertToLong() && reviewId.longValue() > 0);
        String theme = requiredText(node.path("theme"));
        require(THEME.matcher(theme).matches());
        String excerpt = requiredText(node.path("excerpt"));
        require(excerpt.codePointCount(0, excerpt.length()) <= MAX_EXCERPT_CODE_POINTS
                && !UNPAIRED_SURROGATE.matcher(excerpt).find());
        return new Need(reviewId.longValue(), theme, excerpt);
    }

    private static String requiredText(JsonNode node) {
        require(node.isString() && !node.stringValue().isBlank());
        return node.stringValue();
    }

    private static void require(boolean supported) {
        if (!supported) {
            throw new IllegalArgumentException("Invalid extraction response.");
        }
    }

    record Need(long reviewId, String theme, String excerpt) {
    }
}
