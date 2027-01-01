package de.aikanet.reviews.inference;

import java.util.Objects;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;

/** A provider translates a structured text request and reports the usage it observed. */
public interface InferenceConnector {

    /** Returns the immutable configured identity without contacting the provider. */
    Identity identity();

    Response complete(Request request);

    record Identity(String provider, String modelVersion) {

        private static final Pattern IDENTIFIER = Pattern.compile("[a-z][a-z0-9._-]{0,79}");

        public Identity {
            if (!valid(provider) || !valid(modelVersion)) {
                throw new IllegalArgumentException("Invalid inference identity.");
            }
        }

        private static boolean valid(String value) {
            return value != null && IDENTIFIER.matcher(value).matches();
        }
    }

    record Request(String instructions, String data, JsonNode schema, int maxOutputTokens) {

        public Request {
            Objects.requireNonNull(instructions);
            Objects.requireNonNull(data);
            if (maxOutputTokens < 1 || schema == null || !schema.isObject()) {
                throw new IllegalArgumentException("Invalid structured inference request.");
            }
        }
    }

    record Response(String output, Tokens tokens) {

        public Response {
            Objects.requireNonNull(output);
            Objects.requireNonNull(tokens);
        }
    }

    record Tokens(int input, int output) {

        public Tokens {
            if (input < 0 || output < 0) {
                throw new IllegalArgumentException("Invalid inference usage.");
            }
        }
    }
}
