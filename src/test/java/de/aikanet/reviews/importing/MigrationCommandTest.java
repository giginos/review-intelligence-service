package de.aikanet.reviews.importing;

import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

import de.aikanet.reviews.testing.TestLog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class MigrationCommandTest {
    private static final String DATABASE = "jdbc:postgresql://db:5432/ari";
    private static final String FIXTURE = "synthetic-credential-fixture";

    private final TestLog log = new TestLog();

    @Test
    void requiresAnExplicitTargetAndRejectsJdbcOverrideParameters() {
        var shouldNotMigrate = (FlywayMigrationStrategy) flyway -> fail("Must not start migration");
        assertEquals(2, run(Map.of(), shouldNotMigrate));
        assertEquals(2, run(Map.of("ARI_MIGRATION_URL", DATABASE), shouldNotMigrate));
        assertEquals(2, run(env(DATABASE + "?user=ari_owner"), shouldNotMigrate));
        assertFalse(log.messages().contains(FIXTURE));
    }

    @Test
    void configuresTheRestrictedMigrationRoleAndDisablesCleanup() {
        assertEquals(0, run(env(DATABASE), flyway -> {
            var configuration = flyway.getConfiguration();
            assertEquals("ari_migrator", configuration.getUser());
            assertEquals(DATABASE, configuration.getUrl());
            assertEquals("ari", configuration.getSchemas()[0]);
            assertFalse(configuration.isCreateSchemas());
            assertTrue(configuration.isCleanDisabled());
        }));
        assertTrue(log.messages().contains("Database migrations verified and applied."));
    }

    @Test
    void suppressesInternalFailureDetails() {
        assertEquals(1, run(env(DATABASE), flyway -> {
            throw new IllegalStateException(FIXTURE);
        }));
        assertTrue(log.messages().contains("Migration failed. Check database access and migration history."));
        assertFalse(log.messages().contains(FIXTURE));
    }

    private int run(Map<String, String> environment, FlywayMigrationStrategy strategy) {
        return MigrationCommand.run(environment::get,
                log.logger(), strategy);
    }

    private static Map<String, String> env(String database) {
        return Map.of("ARI_MIGRATION_URL", database, "ARI_MIGRATION_PASSWORD", FIXTURE);
    }
}
