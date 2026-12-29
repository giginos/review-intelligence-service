package de.aikanet.reviews;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class MigrationCommandTest {
    private static final String DATABASE = "jdbc:postgresql://db:5432/ari";
    private static final String FIXTURE = "synthetic-credential-fixture";

    private final ByteArrayOutputStream output = new ByteArrayOutputStream();
    private final ByteArrayOutputStream errors = new ByteArrayOutputStream();

    @Test
    void requiresAnExplicitTargetAndRejectsJdbcOverrideParameters() {
        var shouldNotMigrate = (FlywayMigrationStrategy) flyway -> fail("Must not start migration");
        assertEquals(2, run(Map.of(), shouldNotMigrate));
        assertEquals(2, run(Map.of("ARI_MIGRATION_URL", DATABASE), shouldNotMigrate));
        assertEquals(2, run(env(DATABASE + "?user=ari_owner"), shouldNotMigrate));
        assertEquals(0, output.size());
        assertFalse(errors.toString(StandardCharsets.UTF_8).contains(FIXTURE));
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
        assertTrue(output.toString(StandardCharsets.UTF_8).contains("Database migrations verified and applied."));
        assertEquals(0, errors.size());
    }

    @Test
    void suppressesInternalFailureDetails() {
        assertEquals(1, run(env(DATABASE), flyway -> {
            throw new IllegalStateException(FIXTURE);
        }));
        assertEquals(0, output.size());
        assertEquals("Migration failed. Check database access and migration history." + System.lineSeparator(),
                errors.toString(StandardCharsets.UTF_8));
    }

    private int run(Map<String, String> environment, FlywayMigrationStrategy strategy) {
        return MigrationCommand.run(environment::get,
                CliLogging.console(new PrintStream(output, true, StandardCharsets.UTF_8),
                        new PrintStream(errors, true, StandardCharsets.UTF_8)), strategy);
    }

    private static Map<String, String> env(String database) {
        return Map.of("ARI_MIGRATION_URL", database, "ARI_MIGRATION_PASSWORD", FIXTURE);
    }
}
