package de.aikanet.reviews.importing;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

import tools.jackson.core.JsonParser;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.json.JsonMapper;

import static tools.jackson.core.JsonToken.END_ARRAY;
import static tools.jackson.core.JsonToken.END_OBJECT;
import static tools.jackson.core.JsonToken.PROPERTY_NAME;
import static tools.jackson.core.JsonToken.START_ARRAY;
import static tools.jackson.core.JsonToken.START_OBJECT;
import static tools.jackson.core.JsonToken.VALUE_NUMBER_INT;
import static tools.jackson.core.JsonToken.VALUE_STRING;

final class SyntheticJson {

    static final int MAX_FILE_BYTES = 10 * 1024 * 1024;
    private static final int MAX_RECORDS = 5_000;
    private static final int MAX_TEXT = 16_384;
    private static final Set<String> TEXT_FIELDS =
            Set.of("sourceId", "sourceReviewId", "publishedOn", "language", "text", "sourceUrl");
    private static final JsonMapper MAPPER = JsonMapper.builder()
            .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
            .build();

    private SyntheticJson() {
    }

    static List<InputReview> read(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            throw new IOException("Import requires a regular JSON file.");
        }
        try (var input = Files.newInputStream(file)) {
            return read(input);
        }
    }

    static List<InputReview> read(InputStream input) throws IOException {
        byte[] data = input.readNBytes(MAX_FILE_BYTES + 1);
        if (data.length > MAX_FILE_BYTES) {
            throw new IOException("Import file exceeds 10 MiB.");
        }
        return parse(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(data)).toString());
    }

    static List<InputReview> parse(String json) {
        try (JsonParser parser = MAPPER.createParser(json)) {
            require(parser.nextToken() == START_OBJECT);
            boolean supportedVersion = false;
            List<InputReview> records = null;
            while (parser.nextToken() == PROPERTY_NAME) {
                String field = parser.currentName();
                parser.nextToken();
                switch (field) {
                    case "schemaVersion" -> {
                        validateVersion(parser);
                        supportedVersion = true;
                    }
                    case "reviews" -> {
                        require(parser.currentToken() == START_ARRAY);
                        records = readReviews(parser);
                    }
                    default -> throw new IllegalArgumentException("Unexpected import field.");
                }
            }
            return finishDocument(parser, supportedVersion, records);
        }
    }

    private static void validateVersion(JsonParser parser) {
        require(parser.currentToken() == VALUE_NUMBER_INT && parser.getIntValue() == 1);
    }

    private static List<InputReview> finishDocument(JsonParser parser, boolean supportedVersion, List<InputReview> records) {
        if (records == null) {
            throw new IllegalArgumentException("Expected a reviews array.");
        }
        require(parser.currentToken() == END_OBJECT && supportedVersion && parser.nextToken() == null);
        return List.copyOf(records);
    }

    private static List<InputReview> readReviews(JsonParser parser) {
        var records = new ArrayList<InputReview>();
        while (parser.nextToken() == START_OBJECT) {
            require(records.size() < MAX_RECORDS);
            records.add(readReview(parser));
        }
        require(parser.currentToken() == END_ARRAY);
        return records;
    }

    private static InputReview readReview(JsonParser parser) {
        var fields = new HashMap<String, String>();
        Integer rating = null;
        while (parser.nextToken() == PROPERTY_NAME) {
            String name = parser.currentName();
            parser.nextToken();
            if ("rating".equals(name)) {
                rating = readRating(parser);
            } else {
                fields.put(name, readTextField(parser, name));
            }
        }
        require(parser.currentToken() == END_OBJECT);
        return new InputReview(fields.get("sourceId"), fields.get("sourceReviewId"), fields.get("publishedOn"),
                fields.get("language"), fields.get("text"), rating, fields.get("sourceUrl"));
    }

    private static int readRating(JsonParser parser) {
        require(parser.currentToken() == VALUE_NUMBER_INT);
        int rating = parser.getIntValue();
        require(rating >= 1 && rating <= 5);
        return rating;
    }

    private static String readTextField(JsonParser parser, String name) {
        require(TEXT_FIELDS.contains(name) && parser.currentToken() == VALUE_STRING);
        String text = parser.getString();
        require(!"text".equals(name) || text.codePointCount(0, text.length()) <= MAX_TEXT);
        return text;
    }

    private static void require(boolean valid) {
        if (!valid) {
            throw new IllegalArgumentException("Import field, type or size is invalid.");
        }
    }

    record InputReview(String sourceId, String sourceReviewId, String publishedOn, String language,
                       String text, Integer rating, String sourceUrl) {
    }
}
