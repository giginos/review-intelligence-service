package de.aikanet.reviews.importing;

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

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cs}]");
    private static final Pattern TEXT_CONTROL = Pattern.compile("[\\p{Cc}\\p{Cs}&&[^\\n\\t]]");
    private static final String EMAIL_ATOM = "[\\p{L}\\p{M}\\p{N}!#$%&'*+/=?^_`{|}~.-]";
    private static final String DOMAIN_CHARACTER = "[\\p{L}\\p{M}\\p{N}]";
    private static final String DOMAIN_LABEL = DOMAIN_CHARACTER + "(?:[\\p{L}\\p{M}\\p{N}-]{0,61}"
            + DOMAIN_CHARACTER + ")?";
    private static final String TOP_LEVEL_DOMAIN = "[\\p{L}\\p{M}]{2,63}|xn--[a-z\\d-]{2,59}";
    private static final String DNS_DOMAIN = "(?:" + DOMAIN_LABEL + "\\.){1,20}(?:" + TOP_LEVEL_DOMAIN + ")"
            + "(?![\\p{L}\\p{M}\\p{N}-]|\\." + DOMAIN_CHARACTER + ")";
    private static final String IP_DOMAIN = "\\[(?:(?:\\d{1,3}\\.){3}\\d{1,3}|IPv6:[a-f\\d:.]{2,45})]";
    private static final Pattern EMAIL = Pattern.compile(
            "(?iu)(?<!" + EMAIL_ATOM + ")(?:\"(?:\\\\[^\\r\\n]|[^\"\\\\\\r\\n]){1,62}\"|"
            + EMAIL_ATOM + "{1,64})@(?:" + IP_DOMAIN + "|" + DNS_DOMAIN + ")");
    private static final Pattern TEXT_DATE = Pattern.compile(
            "(?<![\\p{L}\\p{N}-])" + DATE.pattern() + "(?![\\p{L}\\p{N}-])");
    private static final String PARENTHESIZED_AREA = "\\(\\d{2,5}\\)";
    private static final String DOMESTIC_AREA = "0\\d{2,4}";
    private static final Pattern PHONE_PREFIX = Pattern.compile(
            "(?:\\+|(?:\\+\\d{1,3}(?:[\\h./-]{1,3}(?:\\d{1,5}|" + PARENTHESIZED_AREA + "))?|"
            + PARENTHESIZED_AREA + ")[\\h./-]{0,3}|"
            + "(?<![\\p{L}\\p{N}])" + DOMESTIC_AREA + "[./]|"
            + "(?i:\\b(?:call|contact|phone|tel(?:ephone)?)\\b)[\\h:.]{0,4}"
            + DOMESTIC_AREA + "[\\h./-]{0,3})$");
    private static final int PHONE_PREFIX_LOOKBACK = 24;
    private static final Pattern PHONE = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(?:" + PARENTHESIZED_AREA + "[\\h./-]{0,2}\\d(?:[\\h./()-]{0,3}\\d){4,11}"
            + "|\\+?\\d(?:[\\h./()-]{0,3}\\d){6,14})"
            + "(?:\\h{0,3}(?i:ext\\.?|x|#)\\h{0,3}\\d{1,12})?(?![\\p{L}\\p{N}])");
    private static final Pattern COMPLETE_PHONE_BEFORE_DATE = Pattern.compile(PHONE.pattern() + "[\\h./-]{0,3}$");
    private static final int COMPLETE_PHONE_LOOKBACK = 96;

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
        return redactTelephones(text).strip();
    }

    private static String redactTelephones(String text) {
        var dates = TEXT_DATE.matcher(text);
        var redacted = new StringBuilder(text.length());
        int start = 0;
        while (dates.find()) {
            if (date(dates.group()) == null || followsPhonePrefix(text, start, dates.start())) {
                continue;
            }
            redacted.append(PHONE.matcher(text.substring(start, dates.start())).replaceAll("[•••]"));
            redacted.append(dates.group());
            start = dates.end();
        }
        return redacted.append(PHONE.matcher(text.substring(start)).replaceAll("[•••]")).toString();
    }

    private static boolean followsPhonePrefix(String text, int spanStart, int dateStart) {
        return PHONE_PREFIX.matcher(text).region(Math.max(spanStart, dateStart - PHONE_PREFIX_LOOKBACK), dateStart)
                .useTransparentBounds(true).find()
                && !COMPLETE_PHONE_BEFORE_DATE.matcher(text)
                        .region(Math.max(spanStart, dateStart - COMPLETE_PHONE_LOOKBACK), dateStart)
                        .useTransparentBounds(true).find();
    }

    private static LocalDate date(String input) {
        if (input != null && DATE.matcher(input).matches()) {
            try {
                LocalDate date = LocalDate.parse(input);
                return date.getYear() > 0 ? date : null;
            } catch (DateTimeParseException _) {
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
        } catch (IllformedLocaleException _) {
            return null;
        }
    }

    private static String url(String input) {
        if (input == null || input.length() > 2_048) {
            return null;
        }
        try {
            URI uri = URI.create(input);
            return allowedReference(uri) ? uri.toString() : null;
        } catch (IllegalArgumentException _) {
            // An unparseable optional reference is discarded.
        }
        return null;
    }

    private static boolean allowedReference(URI uri) {
        return ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                && uri.getHost() != null && uri.getHost().toLowerCase(Locale.ROOT).endsWith(".invalid")
                && !hasPrivateParts(uri);
    }

    private static boolean hasPrivateParts(URI uri) {
        return uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null;
    }

    private static Outcome quality(StoredReview review) {
        if (review.reviewText().isEmpty()) {
            return review.rating() == null ? Outcome.EMPTY_TEXT : Outcome.STAR_ONLY;
        }
        if (review.reviewText().codePoints().noneMatch(Character::isLetter)) {
            return Outcome.UNUSABLE_TEXT;
        }
        return metadataOutcome(review.publishedOn(), review.language());
    }

    private static Outcome metadataOutcome(LocalDate publishedOn, String language) {
        if (publishedOn == null) {
            return Outcome.INVALID_DATE;
        }
        return LANGUAGE.equals(language) ? Outcome.ELIGIBLE : Outcome.INVALID_LANGUAGE;
    }

    record Candidate(StoredReview review, Outcome outcome) {
    }

    enum Outcome {
        INVALID_SOURCE_KEY, OUT_OF_SCOPE, CONFLICTING_ID, DUPLICATE_ID,
        STAR_ONLY, EMPTY_TEXT, UNUSABLE_TEXT, INVALID_DATE, INVALID_LANGUAGE, ELIGIBLE
    }
}
