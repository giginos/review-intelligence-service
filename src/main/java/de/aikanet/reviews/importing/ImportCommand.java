package de.aikanet.reviews.importing;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

public final class ImportCommand {

    private static final Set<String> RETRYABLE_SQL_STATES = Set.of("23505", "40001", "40P01");

    private ImportCommand() {
    }

    public static int run(String file, UnaryOperator<String> environment, Logger logger) {
        return run(file, environment, logger, SyntheticCohort.TARGET);
    }

    public static int run(String file, UnaryOperator<String> environment, Logger logger, SyntheticCohort cohort) {
        return run(file, environment, logger, (url, credential, batch) -> persist(url, credential, batch, cohort));
    }

    static int run(String file, UnaryOperator<String> environment, Logger logger,
                   ImportOperation operation) {
        List<SyntheticJson.InputReview> batch;
        try {
            batch = readBatch(file);
        } catch (IOException | RuntimeException _) {
            logger.warning("Import rejected. Provide a bounded UTF-8 version 1 JSON file.");
            return 2;
        }
        String url = environment.apply("ARI_DATABASE_URL");
        String credential = environment.apply("ARI_APP_PASSWORD");
        if (ApplicationDatabase.invalidConfiguration(url, credential)) {
            logger.warning("Application database configuration is required. Set ARI_DATABASE_URL and ARI_APP_PASSWORD.");
            return 2;
        }
        try {
            DatasetSnapshot snapshot = operation.store(url, credential, batch);
            logger.info(String.format(Locale.ROOT, "Snapshot %d: raw=%d eligible=%d",
                    snapshot.id(), snapshot.rawCount(), snapshot.eligibleCount()));
            snapshot.outcomes().stream().sorted(Comparator.comparing(DatasetSnapshot.ImportOutcome::reason))
                    .forEach(outcome -> logger.info(String.format(Locale.ROOT, "%s=%d",
                            outcome.reason(), outcome.recordCount())));
            return 0;
        } catch (RuntimeException failure) {
            return reportFailure(failure, logger);
        }
    }

    private static int reportFailure(RuntimeException failure, Logger logger) {
        if (failure instanceof ReviewNormalization.ContactRedactionFailure) {
            logger.warning("Import failed during contact redaction. Check the redaction configuration.");
            return 1;
        }
        if (retryable(failure)) {
            logger.warning("Import conflicted with another transaction. Retry the same file.");
            return 75;
        }
        logger.warning("Import failed. Check application database access and migration history.");
        return 1;
    }

    private static List<SyntheticJson.InputReview> readBatch(String file) throws IOException {
        return "-".equals(file) ? SyntheticJson.read(System.in) : SyntheticJson.read(Path.of(file));
    }

    private static DatasetSnapshot persist(String url, String credential, List<SyntheticJson.InputReview> batch,
                                           SyntheticCohort cohort) {
        try (var context = ApplicationDatabase.open(url, credential)) {
            return context.getBean(SnapshotImport.class).importReviews(batch, cohort);
        }
    }

    private static boolean retryable(Throwable failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof SQLException sql && sql.getSQLState() != null
                    && RETRYABLE_SQL_STATES.contains(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    @FunctionalInterface
    interface ImportOperation {
        DatasetSnapshot store(String url, String credential, List<SyntheticJson.InputReview> batch);
    }
}
