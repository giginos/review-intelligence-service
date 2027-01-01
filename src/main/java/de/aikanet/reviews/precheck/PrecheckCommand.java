package de.aikanet.reviews.precheck;

import java.time.DateTimeException;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

import de.aikanet.reviews.importing.ApplicationDatabase;

public final class PrecheckCommand {

    private PrecheckCommand() {
    }

    public static int run(String[] args, UnaryOperator<String> environment, Logger logger) {
        return run(args, environment, logger, PrecheckCommand::check);
    }

    static int run(String[] args, UnaryOperator<String> environment, Logger logger, Operation operation) {
        CheckInput input;
        try {
            input = CheckInput.parse(args);
        } catch (IllegalArgumentException | DateTimeException _) {
            logger.warning("Usage: precheck SNAPSHOT_ID AS_OF_DATE [MINIMUM]. Use positive integers and YYYY-MM-DD.");
            return 2;
        }
        String url = environment.apply("ARI_DATABASE_URL");
        String credential = environment.apply("ARI_APP_PASSWORD");
        if (ApplicationDatabase.invalidConfiguration(url, credential)) {
            logger.warning("Application database configuration is required. Set ARI_DATABASE_URL and ARI_APP_PASSWORD.");
            return 2;
        }
        try {
            return operation.check(input, url, credential).map(report -> writeReport(report, logger))
                    .orElseGet(() -> missingSnapshot(logger));
        } catch (RuntimeException _) {
            logger.warning("Pre-check failed. Check application database access, migration history and snapshot integrity.");
            return 1;
        }
    }

    private static Optional<PrecheckService.Report> check(CheckInput input, String url, String credential) {
        try (var context = ApplicationDatabase.open(url, credential)) {
            return context.getBean(PrecheckService.class).check(input);
        }
    }

    private static int writeReport(PrecheckService.Report report, Logger logger) {
        var run = report.run();
        var result = report.eligibility();
        logger.info(String.format(Locale.ROOT,
                "Run %d: mode=standalone snapshot=%d as-of=%s raw=%d eligible=%d minimum=%d shortfall=%d",
                run.id(), run.snapshotId(), run.asOfDate(), result.rawCount(),
                result.eligibleCount(), run.minimum(), result.shortfall()));
        writeCounts(logger, "excluded", result.exclusions());
        writeCounts(logger, "source", result.sources());
        writeCounts(logger, "company", result.companies());
        writeCounts(logger, "type", result.reviewTypes());
        writeCounts(logger, "age", result.ages());
        logger.info("age.UNKNOWN_EXCLUDED=" + result.exclusions().getOrDefault("INVALID_DATE", 0));
        if (result.shortfall() > 0) {
            logger.info("status=BLOCKED reason=INSUFFICIENT_ELIGIBLE_REVIEWS");
            return 3;
        }
        logger.info("status=ELIGIBLE");
        return 0;
    }

    private static void writeCounts(Logger logger, String dimension, Map<String, Integer> counts) {
        new TreeMap<>(counts).forEach((label, count) ->
                logger.info(String.format(Locale.ROOT, "%s.%s=%d", dimension, label, count)));
    }

    private static int missingSnapshot(Logger logger) {
        logger.warning("Snapshot not found. Use an ID returned by import.");
        return 2;
    }

    @FunctionalInterface
    interface Operation {
        Optional<PrecheckService.Report> check(CheckInput input, String url, String credential);
    }
}
