package de.aikanet.reviews;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ImportIT {

    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";

    @Test
    void packagedImportReusesSnapshotsAndBlocksInvalidAndPartialWrites(@TempDir Path temp) throws Exception {
        String migrator = required("ARI_TEST_MIGRATOR_PASS");
        String app = required("ARI_TEST_APP_PASS");
        var appEnvironment = Map.of("ARI_DATABASE_URL", DATABASE, "ARI_APP_PASSWORD", app,
                "SPRING_FLYWAY_ENABLED", "true", "SPRING_DATASOURCE_USERNAME", "ari_owner");

        var migration = AriApplicationIT.run(temp,
                Map.of("ARI_MIGRATION_URL", DATABASE, "ARI_MIGRATION_PASSWORD", migrator), "migrate");
        assertEquals(0, migration.exitCode(), migration.errors());

        String synthetic = review("shared-id", "Helpful detail. Contact reader@example.invalid. Call (555) 010-2048.");
        Path input = write(temp, "reviews.json", synthetic + "," + synthetic);
        var first = run(temp, appEnvironment, input);
        assertEquals(0, first.exitCode(), first.errors());
        assertTrue(first.output().contains("raw=2 eligible=1"));
        assertTrue(first.output().contains("DUPLICATE_ID=1"));

        var repeated = AriApplicationIT.run(temp, input, appEnvironment, "import", "-");
        assertEquals(0, repeated.exitCode(), repeated.errors());
        assertEquals(first.output(), repeated.output());
        var changed = run(temp, appEnvironment, write(temp, "change.json", review("shared-id", "Edited detail.")));
        assertEquals(0, changed.exitCode(), changed.errors());
        assertTrue(changed.output().contains("CONFLICTING_ID=1"));

        try (var context = PersistenceIT.openApplication(app)) {
            var reviews = context.getBean(ReviewRepository.class);
            var snapshots = context.getBean(SnapshotRepository.class);
            var retained = reviews.findBySourceIdAndSourceReviewIdIn("synthetic-store", List.of("shared-id"));
            assertEquals(1, retained.size());
            assertEquals("Helpful detail. Contact [•••]. Call [•••].", retained.getFirst().reviewText());
            long reviewCount = reviews.count();
            long snapshotCount = snapshots.count();

            Path malformed = Files.writeString(temp.resolve("broken.json"), "{not-json");
            assertEquals(2, run(temp, appEnvironment, malformed).exitCode());
            assertEquals(snapshotCount, snapshots.count());

            var admin = JdbcClient.create(new DriverManagerDataSource(DATABASE, "ari_migrator", migrator));
            admin.sql("UPDATE ari.flyway_schema_history SET checksum = checksum + 1 WHERE version = '1'").update();
            try {
                Path next = write(temp, "invalid-schema.json", review("next-id", "Must stay uncommitted."));
                assertEquals(1, run(temp, appEnvironment, next).exitCode());
                assertEquals(snapshotCount, snapshots.count());
                assertEquals(reviewCount, reviews.count());
            } finally {
                admin.sql("UPDATE ari.flyway_schema_history SET checksum = checksum - 1 WHERE version = '1'").update();
            }

            // Reject only the final aggregate write, after the review was inserted into its transaction.
            admin.sql("ALTER TABLE ari.dataset_snapshot ADD CONSTRAINT fixture_reject CHECK (raw_count <> 1) NOT VALID")
                    .update();
            try {
                Path fail = write(temp, "reject.json", review("rollback-id", "Must roll back."));
                var result = run(temp, appEnvironment, fail);
                assertEquals(1, result.exitCode(), result.errors());
                assertEquals(snapshotCount, snapshots.count());
                assertEquals(reviewCount, reviews.count());
                assertFalse(result.errors().contains("rollback-id"));
            } finally {
                admin.sql("ALTER TABLE ari.dataset_snapshot DROP CONSTRAINT fixture_reject").update();
            }
        }

        verifyConcurrentImport(temp, appEnvironment);
        try (var context = PersistenceIT.openApplication(app)) {
            var concurrent = context.getBean(ReviewRepository.class)
                    .findBySourceIdAndSourceReviewIdIn("synthetic-store", List.of("concurrent-id"));
            assertEquals(1, concurrent.size());
        }
    }

    private static void verifyConcurrentImport(Path temp, Map<String, String> environment) throws Exception {
        Path input = write(temp, "concurrent.json", review("concurrent-id", "Same concurrent batch."));
        Path other = Files.createDirectory(temp.resolve("other-run"));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> run(temp, environment, input));
            var second = executor.submit(() -> run(other, environment, input));
            var a = first.get(45, TimeUnit.SECONDS);
            var b = second.get(45, TimeUnit.SECONDS);
            assertTrue(a.exitCode() == 0 || b.exitCode() == 0, () -> a.errors() + b.errors());
            assertTrue(a.exitCode() == 0 || a.exitCode() == 75, a.errors());
            assertTrue(b.exitCode() == 0 || b.exitCode() == 75, b.errors());
            if (a.exitCode() == 0 && b.exitCode() == 0) {
                assertEquals(a.output(), b.output());
            }
            var retry = run(temp, environment, input);
            assertEquals(0, retry.exitCode(), retry.errors());
            assertEquals(a.exitCode() == 0 ? a.output() : b.output(), retry.output());
        }
    }

    private static Path write(Path directory, String file, String reviews) throws Exception {
        return Files.writeString(directory.resolve(file), "{\"schemaVersion\":1,\"reviews\":[" + reviews + "]}");
    }

    private static String review(String id, String text) {
        return """
                {"sourceId":"synthetic-store","sourceReviewId":"%s","publishedOn":"2026-12-01",
                 "language":"en","text":"%s"}
                """.formatted(id, text);
    }

    private static AriApplicationIT.CommandResult run(Path temp, Map<String, String> environment, Path input)
            throws Exception {
        return AriApplicationIT.run(temp, environment, "import", input.toString());
    }

    private static String required(String key) {
        String value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }
}
