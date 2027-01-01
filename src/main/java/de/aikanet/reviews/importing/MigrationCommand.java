package de.aikanet.reviews.importing;

import java.util.function.UnaryOperator;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationInitializer;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

public final class MigrationCommand {

    private static final Pattern DATABASE_URL =
            Pattern.compile("jdbc:postgresql://[a-zA-Z0-9.-]+(?::\\d{1,5})?/[a-zA-Z0-9_-]+");

    private MigrationCommand() {
    }

    public static int run(UnaryOperator<String> environment, Logger logger) {
        return run(environment, logger, null);
    }

    static int run(UnaryOperator<String> environment, Logger logger,
                   FlywayMigrationStrategy strategy) {
        String url = environment.apply("ARI_MIGRATION_URL");
        String credential = environment.apply("ARI_MIGRATION_PASSWORD");
        if (invalidDatabaseConfiguration(url, credential)) {
            logger.warning("Migration database configuration is required. Set ARI_MIGRATION_URL and ARI_MIGRATION_PASSWORD.");
            return 2;
        }
        try {
            Flyway flyway = flyway(url, "ari_migrator", credential);
            new FlywayMigrationInitializer(flyway, strategy).afterPropertiesSet();
            logger.info("Database migrations verified and applied.");
            return 0;
        } catch (Exception _) {
            logger.warning("Migration failed. Check database access and migration history.");
            return 1;
        }
    }

    static boolean invalidDatabaseConfiguration(String url, String credential) {
        return url == null || !DATABASE_URL.matcher(url).matches() || credential == null || credential.isBlank();
    }

    static Flyway flyway(String url, String role, String credential) {
        return Flyway.configure()
                .dataSource(url, role, credential)
                .schemas("ari")
                .createSchemas(false)
                .cleanDisabled(true)
                .group(true)
                .ignoreMigrationPatterns(new String[0])
                .validateMigrationNaming(true)
                .loggers()
                .load();
    }
}
