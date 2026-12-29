package de.aikanet.reviews.importing;

import java.io.IOException;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

public final class ImportCommand {

    private static final String ROLE = "ari_app";
    private static final Set<String> RETRYABLE_SQL_STATES = Set.of("23505", "40001", "40P01");

    private ImportCommand() {
    }

    public static int run(String file, UnaryOperator<String> environment, Logger logger) {
        return run(file, environment, logger, ImportCommand::persist);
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
        if (MigrationCommand.invalidDatabaseConfiguration(url, credential)) {
            logger.warning("Application database configuration is required. Set ARI_DATABASE_URL and ARI_APP_PASSWORD.");
            return 2;
        }
        try {
            DatasetSnapshot snapshot = operation.store(url, credential, batch);
            logger.info("Snapshot %d: raw=%d eligible=%d".formatted(snapshot.id(), snapshot.rawCount(),
                    snapshot.eligibleCount()));
            snapshot.outcomes().stream().sorted(Comparator.comparing(DatasetSnapshot.ImportOutcome::reason))
                    .forEach(outcome -> logger.info("%s=%d".formatted(outcome.reason(), outcome.recordCount())));
            return 0;
        } catch (RuntimeException failure) {
            if (retryable(failure)) {
                logger.warning("Import conflicted with another transaction. Retry the same file.");
                return 75;
            }
            logger.warning("Import failed. Check application database access and migration history.");
            return 1;
        }
    }

    private static List<SyntheticJson.InputReview> readBatch(String file) throws IOException {
        return "-".equals(file) ? SyntheticJson.read(System.in) : SyntheticJson.read(Path.of(file));
    }

    private static DatasetSnapshot persist(String url, String credential, List<SyntheticJson.InputReview> batch) {
        MigrationCommand.flyway(url, ROLE, credential).validate();
        try (var context = new AnnotationConfigApplicationContext()) {
            var properties = context.getEnvironment().getPropertySources();
            properties.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            properties.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            properties.addFirst(new MapPropertySource("ariImport", Map.of(
                    "spring.datasource.url", url,
                    "spring.datasource.username", ROLE,
                    "spring.datasource.password", credential,
                    "spring.flyway.enabled", "false")));
            context.register(ImportConfiguration.class);
            context.refresh();
            return context.getBean(SnapshotImport.class).importReviews(batch);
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
