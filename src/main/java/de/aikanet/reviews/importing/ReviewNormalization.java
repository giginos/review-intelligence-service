package de.aikanet.reviews.importing;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.IllformedLocaleException;
import java.util.Locale;
import java.util.regex.Matcher;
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
    private static final String EXTENSION = "\\h{0,3}(?i:ext\\.?|x|#)\\h{0,3}"
            + "(?!" + DATE.pattern() + "(?![\\p{L}\\p{N}-]))\\d{1,12}(?![\\p{L}\\p{N}])";
    private static final Pattern TEXT_DATE = Pattern.compile("(?<![\\p{L}\\p{N}])" + DATE.pattern()
            + "(?:(?![\\p{L}\\p{N}-])|(?=" + EXTENSION + "))");
    private static final String TOKEN_START = "(?<![\\p{L}\\p{N}])";
    private static final String PARENTHESIZED_AREA = "\\(\\d{2,5}\\)";
    private static final String DOMESTIC_AREA = "0\\d{2,4}";
    private static final String SUBSCRIBER_JOIN = "(?:[\\h/-]{0,3}|\\h{0,2}\\.)";
    private static final String BEFORE_HYPHENATED_SUBSCRIBER = "[\\h./-]{0,3}\\d{1,5}-";
    private static final Pattern HORIZONTAL_JOIN = Pattern.compile("\\h*");
    private static final Pattern PHONE_PREFIX = Pattern.compile(TOKEN_START
            + "(?:(?<international>\\+(?:\\d{1,3}(?:[\\h./-]{1,3}(?:\\d{1,5}|" + PARENTHESIZED_AREA
            + "))?(?<join>" + BEFORE_HYPHENATED_SUBSCRIBER + "|" + SUBSCRIBER_JOIN + "))?)|"
            + PARENTHESIZED_AREA + "(?:" + BEFORE_HYPHENATED_SUBSCRIBER + "|" + SUBSCRIBER_JOIN + ")|"
            + "(?<domestic>" + DOMESTIC_AREA + "[./]|\\d{3,5}-)|"
            + "(?<label>(?i:call|contact|phone|tel(?:ephone)?)\\b[\\h:.]{0,4})"
            + DOMESTIC_AREA + SUBSCRIBER_JOIN + ")\\z");
    private static final int PHONE_PREFIX_LOOKBACK = 24;
    private static final Pattern PHONE_EXTENSION = Pattern.compile(EXTENSION);
    private static final Pattern PHONE = Pattern.compile(
            TOKEN_START + "(?:" + PARENTHESIZED_AREA + "[\\h./-]{0,2}\\d(?:[\\h./()-]{0,3}\\d){4,11}"
            + "|\\+?\\d(?:[\\h./()-]{0,3}\\d){6,14})"
            + "(?:" + EXTENSION + ")?(?![\\p{L}\\p{N}])");
    private static final Pattern COMPLETE_PHONE_BEFORE_DATE = Pattern.compile(PHONE.pattern() + "[\\h./-]{0,3}\\z");
    private static final int COMPLETE_PHONE_LOOKBACK = 96;
    private static final int MAX_JOINED_PHONE_DIGITS = 16;
    private static final String JOINED_SUBSCRIBER = "(?!" + DATE.pattern() + "(?![\\p{L}\\p{N}-]))\\d{1,15}";
    private static final Pattern JOINED_DIGITS = Pattern.compile("[./-]" + JOINED_SUBSCRIBER
            + "(?=(?![\\p{L}\\p{N}])|" + EXTENSION + ")|\\h{1,3}" + JOINED_SUBSCRIBER + "(?=" + EXTENSION + ")");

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
            if (dates.start() < start || date(dates.group()) == null) {
                continue;
            }
            int phoneStart = phonePrefixStart(text, start, dates.start());
            if (phoneStart >= 0) {
                redacted.append(PHONE.matcher(text.substring(start, phoneStart)).replaceAll("[•••]")).append("[•••]");
                start = phoneEnd(text, phoneStart, dates.end());
            } else {
                redacted.append(PHONE.matcher(text.substring(start, dates.start())).replaceAll("[•••]")).append(dates.group());
                start = dates.end();
            }
        }
        return redacted.append(PHONE.matcher(text.substring(start)).replaceAll("[•••]")).toString();
    }

    private static int phonePrefixStart(String text, int spanStart, int dateStart) {
        var prefix = PHONE_PREFIX.matcher(text).region(Math.max(spanStart, dateStart - PHONE_PREFIX_LOOKBACK), dateStart)
                .useTransparentBounds(true);
        if (!prefix.find()) {
            return -1;
        }
        String join = prefix.group("join");
        if (join != null && HORIZONTAL_JOIN.matcher(join).matches() && completePhoneEndsAt(text, prefix.start(), dateStart)) {
            return -1;
        }
        return contactStart(text, spanStart, dateStart, prefix);
    }

    private static int contactStart(String text, int spanStart, int dateStart, Matcher prefix) {
        if (prefix.group("domestic") != null && completePhoneEndsAt(text, spanStart, dateStart)
                && !completePhoneEndsAt(text, spanStart, prefix.start())) {
            return -1;
        }
        return prefix.group("label") == null ? prefix.start() : prefix.end("label");
    }

    private static boolean completePhoneEndsAt(String text, int spanStart, int end) {
        return COMPLETE_PHONE_BEFORE_DATE.matcher(text).region(Math.max(spanStart, end - COMPLETE_PHONE_LOOKBACK), end)
                .useTransparentBounds(true).find();
    }

    private static int phoneEnd(String text, int phoneStart, int subscriberEnd) {
        long digits = text.substring(phoneStart, subscriberEnd).chars().filter(Character::isDigit).count();
        int end = subscriberEnd;
        var joined = JOINED_DIGITS.matcher(text);
        while (joined.region(end, text.length()).lookingAt()) {
            long groupDigits = joined.group().chars().filter(Character::isDigit).count();
            if (digits + groupDigits > MAX_JOINED_PHONE_DIGITS
                    && !PHONE.matcher(text).region(phoneStart, joined.end()).matches()) {
                break;
            }
            digits += groupDigits;
            end = joined.end();
        }
        var extension = PHONE_EXTENSION.matcher(text).region(end, text.length());
        return extension.lookingAt() ? extension.end() : end;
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
