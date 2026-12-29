package de.aikanet.reviews;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.IllformedLocaleException;
import java.util.Locale;
import java.util.regex.Pattern;

final class ReviewNormalization {

    static final String SOURCE = "synthetic-store";
    static final String COMPANY = "fictitious-target";
    static final String TYPE = "merchant";
    static final String LANGUAGE = "en";

    private static final Pattern DATE = Pattern.compile("[0-9]{4}-[0-9]{2}-[0-9]{2}");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cs}]");
    private static final Pattern TEXT_CONTROL = Pattern.compile("[\\p{Cc}\\p{Cs}&&[^\\n\\t]]");
    private static final Pattern EMAIL = Pattern.compile(
            "(?i)(?<![a-z0-9._%+-])[a-z0-9._%+-]{1,64}@" +
            "(?:[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?\\.){1,20}[a-z]{2,63}(?![a-z0-9-]|\\.[a-z0-9])");
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:\\([0-9]{3}\\)[ .-]?[0-9]{3}[ .-]?[0-9]{4}"
            + "|\\+?[0-9](?:[ .()-]{0,3}[0-9]){9,14})(?![\\p{L}\\p{N}])");

    private ReviewNormalization() {
    }

    static Candidate normalize(SyntheticJson.InputReview input) {
        String source = key(input.sourceId());
        String id = key(input.sourceReviewId());
        if (source == null || id == null) {
            return new Candidate(null, Outcome.INVALID_SOURCE_KEY);
        }
        if (!SOURCE.equals(source)) {
            return new Candidate(null, Outcome.OUT_OF_SCOPE);
        }
        String text = minimize(input.text());
        var review = new StoredReview(null, source, id, COMPANY, TYPE, language(input.language()),
                date(input.publishedOn()), text, input.rating(), url(input.sourceUrl()));
        return new Candidate(review, quality(review));
    }

    private static String key(String input) {
        if (input == null || CONTROL.matcher(input).find()) {
            return null;
        }
        String key = input.strip();
        return key.isEmpty() || key.codePointCount(0, key.length()) > 128 ? null : key;
    }

    private static String minimize(String input) {
        if (input == null) {
            return "";
        }
        String text = input.replace("\r\n", "\n").replace('\r', '\n');
        text = TEXT_CONTROL.matcher(text).replaceAll(" ");
        text = EMAIL.matcher(text).replaceAll("[•••]");
        return PHONE.matcher(text).replaceAll("[•••]").strip();
    }

    private static LocalDate date(String input) {
        if (input != null && DATE.matcher(input).matches()) {
            try {
                LocalDate date = LocalDate.parse(input);
                return date.getYear() > 0 ? date : null;
            } catch (DateTimeParseException ignored) {
                return null;
            }
        }
        return null;
    }

    private static String language(String input) {
        if (input == null || input.isBlank()) {
            return null;
        }
        try {
            return new Locale.Builder().setLanguageTag(input.strip()).build().toLanguageTag();
        } catch (IllformedLocaleException ignored) {
            return null;
        }
    }

    private static String url(String input) {
        if (input == null || input.length() > 2_048) {
            return null;
        }
        try {
            URI uri = URI.create(input);
            if (("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                    && uri.getHost() != null && uri.getHost().toLowerCase(Locale.ROOT).endsWith(".invalid")
                    && uri.getRawUserInfo() == null && uri.getRawQuery() == null && uri.getRawFragment() == null) {
                return uri.toString();
            }
        } catch (IllegalArgumentException ignored) {
            // An unparseable optional reference is discarded.
        }
        return null;
    }

    private static Outcome quality(StoredReview review) {
        if (review.reviewText().isEmpty()) {
            return review.rating() == null ? Outcome.EMPTY_TEXT : Outcome.STAR_ONLY;
        }
        if (!review.reviewText().codePoints().anyMatch(Character::isLetter)) {
            return Outcome.UNUSABLE_TEXT;
        }
        if (review.publishedOn() == null) {
            return Outcome.INVALID_DATE;
        }
        return LANGUAGE.equals(review.language()) ? Outcome.ELIGIBLE : Outcome.INVALID_LANGUAGE;
    }

    record Candidate(StoredReview review, Outcome outcome) {
    }

    enum Outcome {
        INVALID_SOURCE_KEY, OUT_OF_SCOPE, CONFLICTING_ID, DUPLICATE_ID,
        STAR_ONLY, EMPTY_TEXT, UNUSABLE_TEXT, INVALID_DATE, INVALID_LANGUAGE, ELIGIBLE
    }
}
