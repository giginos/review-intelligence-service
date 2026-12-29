package de.aikanet.reviews;

import java.io.PrintStream;
import java.util.function.Function;
import java.util.regex.Pattern;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationInitializer;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

final class MigrationCommand {

    private static final Pattern DATABASE_URL =
            Pattern.compile("jdbc:postgresql://[a-zA-Z0-9.-]+(?::[0-9]{1,5})?/[a-zA-Z0-9_-]+");

    private MigrationCommand() {
    }

    static int run(Function<String, String> environment, PrintStream output, PrintStream errors) {
        return run(environment, output, errors, null);
    }

    static int run(Function<String, String> environment, PrintStream output, PrintStream errors,
                   FlywayMigrationStrategy strategy) {
        String url = environment.apply("ARI_MIGRATION_URL");
        String credential = environment.apply("ARI_MIGRATION_PASSWORD");
        if (url == null || !DATABASE_URL.matcher(url).matches() || credential == null || credential.isBlank()) {
            errors.println("Migration database configuration is required. Set ARI_MIGRATION_URL and ARI_MIGRATION_PASSWORD.");
            return 2;
        }
        try {
            Flyway flyway = Flyway.configure()
                    .dataSource(url, "ari_migrator", credential)
                    .schemas("ari")
                    .createSchemas(false)
                    .cleanDisabled(true)
                    .loggers()
                    .load();
            new FlywayMigrationInitializer(flyway, strategy).afterPropertiesSet();
            output.println("Database migrations verified and applied.");
            return 0;
        } catch (Exception failure) {
            errors.println("Migration failed. Check database access and migration history.");
            return 1;
        }
    }
}
