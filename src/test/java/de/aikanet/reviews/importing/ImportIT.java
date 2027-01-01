package de.aikanet.reviews.importing;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import de.aikanet.reviews.testing.PackagedCli;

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
                "SPRING_FLYWAY_ENABLED", "true", "SPRING_DATASOURCE_USERNAME", "ari_owner",
                "JDK_JAVA_OPTIONS", "-Duser.language=ar -Duser.country=EG");

        var migration = PackagedCli.run(temp,
                Map.of("ARI_MIGRATION_URL", DATABASE, "ARI_MIGRATION_PASSWORD", migrator), "migrate");
        assertEquals(0, migration.exitCode(), migration.log());

        String feedback = "Helpful detail. ".repeat(1_000);
        String synthetic = review("shared-id", feedback + "Contact reader@example.invalid. "
                + "Call +1 202 555 0142 ext 123. Delivered 2026-02-02  55 boxes intact.");
        Path input = write(temp, "reviews.json", synthetic + "," + synthetic);
        var first = run(temp, appEnvironment, input);
        assertEquals(0, first.exitCode(), first.log());
        assertTrue(first.log().contains("raw=2 eligible=1"));
        assertTrue(first.log().contains("DUPLICATE_ID=1"));
        assertNoContactDiagnostics(first);

        var repeated = PackagedCli.run(temp, input, appEnvironment, "import", "-");
        assertEquals(0, repeated.exitCode(), repeated.log());
        assertEquals(first.log(), repeated.log());
        var changed = run(temp, appEnvironment, write(temp, "change.json", review("shared-id", "Edited detail.")));
        assertEquals(0, changed.exitCode(), changed.log());
        assertTrue(changed.log().contains("CONFLICTING_ID=1"));

        try (var context = PersistenceIT.openApplication(app)) {
            var reviews = context.getBean(ReviewRepository.class);
            var snapshots = context.getBean(SnapshotRepository.class);
            var retained = reviews.findBySourceIdAndSourceReviewIdIn("synthetic-store", List.of("shared-id"));
            assertEquals(1, retained.size());
            assertEquals(feedback + "Contact [•••]. Call [•••]. Delivered 2026-02-02  55 boxes intact.",
                    retained.getFirst().reviewText());
            long reviewCount = reviews.count();
            long snapshotCount = snapshots.count();
            verifyRedactionFailure(temp, appEnvironment);
            assertEquals(snapshotCount, snapshots.count());
            assertEquals(reviewCount, reviews.count());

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
                assertEquals(1, result.exitCode(), result.log());
                assertEquals(snapshotCount, snapshots.count());
                assertEquals(reviewCount, reviews.count());
                assertFalse(result.log().contains("rollback-id"));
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

    private static void verifyRedactionFailure(Path temp, Map<String, String> environment)
            throws Exception {
        var invalid = new HashMap<>(environment);
        invalid.compute("JDK_JAVA_OPTIONS", (_, options) -> options + " -Dregex.timeout.ms=invalid");
        Path input = write(temp, "redaction-failure.json", review("uncommitted-redaction-failure",
                "Another review. Contact reader@example.invalid or +1 202 555 0142."));
        var failed = run(temp, invalid, input);
        assertEquals(1, failed.exitCode(), failed.log());
        assertTrue(failed.log().contains("Import failed during contact redaction."));
        assertNoContactDiagnostics(failed);
    }

    private static void assertNoContactDiagnostics(PackagedCli.Result result) {
        String diagnostics = result.log() + result.output();
        assertFalse(diagnostics.contains("reader@example.invalid"));
        assertFalse(diagnostics.contains("202 555 0142"));
    }

    private static void verifyConcurrentImport(Path temp, Map<String, String> environment) throws Exception {
        Path input = write(temp, "concurrent.json", review("concurrent-id", "Same concurrent batch."));
        Path other = Files.createDirectory(temp.resolve("other-run"));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> run(temp, environment, input));
            var second = executor.submit(() -> run(other, environment, input));
            var a = first.get(45, TimeUnit.SECONDS);
            var b = second.get(45, TimeUnit.SECONDS);
            var results = List.of(a, b);
            results.forEach(result -> assertTrue(result.exitCode() == 0 || result.exitCode() == 75, result.log()));
            var successful = results.stream().filter(result -> result.exitCode() == 0)
                    .map(PackagedCli.Result::log).distinct().toList();
            assertEquals(1, successful.size(), () -> a.log() + b.log());
            var retry = run(temp, environment, input);
            assertEquals(0, retry.exitCode(), retry.log());
            assertEquals(successful.getFirst(), retry.log());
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

    private static PackagedCli.Result run(Path temp, Map<String, String> environment, Path input)
            throws Exception {
        return PackagedCli.run(temp, environment, "import", input.toString());
    }

    private static String required(String key) {
        String value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }
}
