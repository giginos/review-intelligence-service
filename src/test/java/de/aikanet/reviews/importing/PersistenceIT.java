package de.aikanet.reviews.importing;

import java.nio.file.Path;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Map;
import java.util.logging.Logger;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import de.aikanet.reviews.ApplicationConfiguration;
import de.aikanet.reviews.testing.PackagedCli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PersistenceIT {

    private static final Logger LOGGER = Logger.getLogger(PersistenceIT.class.getName());
    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";

    @Test
    void enforcesMigrationHistoryAndRoleBoundariesAcrossRestarts(@TempDir Path directory) throws Exception {
        String migratorCredential = required("ARI_TEST_MIGRATOR_PASS");
        String appCredential = required("ARI_TEST_APP_PASS");

        var rejected = new DriverManagerDataSource(DATABASE, "ari_migrator", "incorrect-fixture");
        assertEquals("28P01", assertThrows(SQLException.class, rejected::getConnection).getSQLState());

        var initial = PackagedCli.run(directory,
                Map.of("ARI_MIGRATION_URL", DATABASE, "ARI_MIGRATION_PASSWORD", migratorCredential), "migrate");
        assertEquals(0, initial.exitCode(), initial.log());
        Long reviewId;
        try (var context = openApplication(appCredential)) {
            var repository = context.getBean(ReviewRepository.class);
            var review = new StoredReview(null, "synthetic-store", "row-1", "fictitious-target",
                    "merchant", "en", LocalDate.of(2026, 12, 1), "Synthetic review", null, null);
            reviewId = repository.save(review).id();
            assertNotNull(reviewId);

            var app = context.getBean(JdbcClient.class);
            assertEquals(1, historyRows(app));
            assertThrows(DataAccessException.class, () -> app.sql("CREATE TABLE ari.forbidden (id integer)").update());
            assertThrows(DataAccessException.class, () -> app.sql("UPDATE ari.flyway_schema_history SET checksum = 0").update());
        }

        assertEquals(0, migrate(migratorCredential));
        try (var context = openApplication(appCredential)) {
            var repository = context.getBean(ReviewRepository.class);
            assertEquals("Synthetic review", repository.findById(reviewId).orElseThrow().reviewText());
            assertEquals(1, historyRows(context.getBean(JdbcClient.class)));
        }

        var admin = JdbcClient.create(new DriverManagerDataSource(DATABASE, "ari_migrator", migratorCredential));
        assertEquals(1, admin.sql("UPDATE ari.flyway_schema_history SET checksum = checksum + 1 WHERE version = '1'").update());
        try {
            assertEquals(1, migrate(migratorCredential));
        } finally {
            admin.sql("UPDATE ari.flyway_schema_history SET checksum = checksum - 1 WHERE version = '1'").update();
        }
    }

    static ConfigurableApplicationContext openApplication(String credential) {
        return new SpringApplicationBuilder(ApplicationConfiguration.class)
                .web(WebApplicationType.NONE)
                .properties(Map.of("spring.datasource.url", DATABASE, "spring.datasource.username", "ari_app",
                        "spring.datasource.password", credential, "spring.flyway.enabled", "false",
                        "spring.main.banner-mode", "off", "spring.main.log-startup-info", "false"))
                .run();
    }

    private static int migrate(String credential) {
        return MigrationCommand.run(Map.of("ARI_MIGRATION_URL", DATABASE, "ARI_MIGRATION_PASSWORD", credential)::get,
                LOGGER);
    }

    private static int historyRows(JdbcClient client) {
        return client.sql("SELECT count(*) FROM ari.flyway_schema_history WHERE version = '1' AND success")
                .query(Integer.class).single();
    }

    private static String required(String key) {
        String value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be supplied by the Docker verification workflow");
        return value;
    }
}
