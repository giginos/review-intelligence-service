package de.aikanet.reviews.importing;

import java.net.URI;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.EnumSet;
import java.util.IllformedLocaleException;
import java.util.Locale;
import java.util.Properties;
import java.util.regex.Pattern;

import org.nibor.autolink.LinkExtractor;
import org.nibor.autolink.LinkSpan;
import org.nibor.autolink.LinkType;
import org.springframework.stereotype.Component;
import org.springframework.util.function.SingletonSupplier;

import ai.philterd.phileas.PhileasConfiguration;
import ai.philterd.phileas.policy.Policy;
import ai.philterd.phileas.services.context.DefaultContextService;
import ai.philterd.phileas.services.disambiguation.vector.InMemoryVectorService;
import ai.philterd.phileas.services.filters.filtering.PlainTextFilterService;
import ai.philterd.phileas.services.filters.filtering.PlainTextFilterService.PreparedPolicy;

@Component
final class ReviewNormalization {

    static final String SOURCE = "synthetic-store";
    static final String COMPANY = "fictitious-target";
    static final String TYPE = "merchant";
    static final String LANGUAGE = "en";

    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d{2}-\\d{2}");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cc}\\p{Cs}]");
    private static final Pattern TEXT_CONTROL = Pattern.compile("[\\p{Cc}\\p{Cs}&&[^\\n\\t]]");
    private static final LinkExtractor EMAIL_ADDRESSES = LinkExtractor.builder()
            .linkTypes(EnumSet.of(LinkType.EMAIL)).build();
    private static final String PHONE_POLICY = """
            REDACT PHONE_NUMBER WITH REDACT (format = '[•••]') OPTIONS (region = 'US', leniency = 'STRICT_GROUPING');
            """;

    private final SingletonSupplier<PreparedPolicy> contactRedaction =
            SingletonSupplier.of(ReviewNormalization::prepareContactRedaction);

    private static PreparedPolicy prepareContactRedaction() {
        try {
            var filter = new PlainTextFilterService(new PhileasConfiguration(new Properties()),
                    new DefaultContextService(), new InMemoryVectorService(), null);
            return filter.prepare(Policy.fromPhiSQL(PHONE_POLICY));
        } catch (Exception _) {
            throw new ContactRedactionFailure();
        }
    }

    static IdentifiedReview identify(SyntheticJson.InputReview input) {
        String source = key(input.sourceId());
        String id = key(input.sourceReviewId());
        if (source == null || id == null) {
            return new IdentifiedReview(input, null, Outcome.INVALID_SOURCE_KEY);
        }
        if (!SOURCE.equals(source)) {
            return new IdentifiedReview(input, null, Outcome.OUT_OF_SCOPE);
        }
        return new IdentifiedReview(input, id, null);
    }

    Candidate normalize(IdentifiedReview identified) {
        return normalize(identified, SyntheticCohort.TARGET);
    }

    Candidate normalize(IdentifiedReview identified, SyntheticCohort cohort) {
        if (identified.rejection() != null) {
            return new Candidate(null, identified.rejection());
        }
        var input = identified.input();
        String text = minimize(input.text());
        var review = new StoredReview(null, SOURCE, identified.sourceReviewId(), cohort.companyId(), TYPE, language(input.language()),
                date(input.publishedOn()), text, input.rating(), url(input.sourceUrl()));
        return new Candidate(review, quality(review));
    }

    static String key(String input) {
        if (input == null || CONTROL.matcher(input).find()) {
            return null;
        }
        String key = input.strip();
        return key.isEmpty() || key.codePointCount(0, key.length()) > 128 ? null : key;
    }

    private String minimize(String input) {
        if (input == null) {
            return "";
        }
        String text = input.replace("\r\n", "\n").replace('\r', '\n');
        text = TEXT_CONTROL.matcher(text).replaceAll(" ");
        try {
            return contactRedaction.obtain().filter("synthetic-import", redactEmails(text)).getFilteredText().strip();
        } catch (Exception _) {
            throw new ContactRedactionFailure();
        }
    }

    private static String redactEmails(String text) {
        var redacted = new StringBuilder(text.length());
        String matchingText = text.replace('\u00a0', ' ').replace('\u202f', ' ').replace('\u2007', ' ');
        for (var span : EMAIL_ADDRESSES.extractSpans(matchingText)) {
            if (span instanceof LinkSpan) {
                redacted.append("[•••]");
            } else {
                redacted.append(text, span.getBeginIndex(), span.getEndIndex());
            }
        }
        return redacted.toString();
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

    record IdentifiedReview(SyntheticJson.InputReview input, String sourceReviewId, Outcome rejection) {
    }

    static final class ContactRedactionFailure extends RuntimeException {
    }

    enum Outcome {
        INVALID_SOURCE_KEY, OUT_OF_SCOPE, REVOKED_ID, CONFLICTING_ID, DUPLICATE_ID,
        STAR_ONLY, EMPTY_TEXT, UNUSABLE_TEXT, INVALID_DATE, INVALID_LANGUAGE, ELIGIBLE
    }
}
