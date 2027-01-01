package de.aikanet.reviews.results;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.data.annotation.Id;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.testing.PackagedCli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ArtifactLifecycleIT {

    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";
    private static final String SHARED = review("p6-a-shared", "We need packaging that is easier to open.");
    private static final String SURVIVOR = review("p6-z-survivor", "I appreciate the reliable delivery.");
    private static final String EXTRA = review("p6-extra-member", "It should be easier to open.");

    @Test
    void reusesValidatedResultsAndKeepsColdRunsSeparate(@TempDir Path temp) throws Exception {
        migrate(temp);
        String snapshot = importSnapshot(temp, review("p6-cache", "It should be easier to open."));
        String warm = analyzeConcurrently(temp, snapshot);
        assertEquals(warm, analyze(temp, "analyze", snapshot));
        assertNotEquals(warm, analyze(temp, "analyze-fresh", snapshot));
        assertEquals(warm, analyze(temp, "analyze", snapshot));

        var changed = run(temp, "analyze", snapshot, "2026-12-31", "1");
        assertNotEquals(warm, id("Result", changed));
        var blocked = run(temp, "analyze", snapshot, "2026-12-30", "2");
        assertEquals(3, blocked.exitCode(), blocked.log());
        var retried = run(temp, "analyze", snapshot, "2026-12-30", "2");
        assertEquals(3, retried.exitCode(), retried.log());
        assertNotEquals(id("Result", blocked), id("Result", retried));
    }

    @Test
    void revocationRollsBackOnFailureThenRemovesAllDependentResults(@TempDir Path temp) throws Exception {
        migrate(temp);
        String combined = importSnapshot(temp, SHARED + "," + SURVIVOR);
        String shared = importSnapshot(temp, SHARED);
        String survivor = importSnapshot(temp, SURVIVOR);
        String combinedResult = analyze(temp, "analyze", combined);
        String sharedResult = analyze(temp, "analyze", shared);
        String survivorResult = analyze(temp, "analyze", survivor);
        assertRevocationPrivileges();
        verifyOutsideScopeUnavailable(temp);

        verifyRollback(temp, combined, combinedResult);
        revokeDuringReplay(temp);

        assertUnavailable(temp, combined, combinedResult);
        assertUnavailable(temp, shared, sharedResult);
        assertEquals(survivorResult, analyze(temp, "analyze", survivor));
        assertEquals(0, run(temp, "result", survivorResult).exitCode());
        Path replayInput = writeBatch(temp, SHARED);
        var replay = PackagedCli.run(temp, Map.of("ARI_DATABASE_URL", DATABASE,
                "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS"),
                "JDK_JAVA_OPTIONS", "-Dregex.timeout.ms=invalid"), "import", replayInput.toString());
        assertEquals(0, replay.exitCode(), replay.log());
        assertTrue(replay.log().contains("raw=1 eligible=0"), replay.log());
        assertTrue(replay.log().contains("REVOKED_ID=1"), replay.log());
        String empty = id("Snapshot", replay);
        assertEquals(0, run(temp, "revoke", "snapshot", empty).exitCode());
        assertEquals(2, run(temp, "revoke", "snapshot", empty).exitCode());

        String bundle = importSnapshot(temp, SURVIVOR + "," + EXTRA);
        String bundleResult = analyze(temp, "analyze", bundle);
        assertEquals(0, run(temp, "revoke", "snapshot", bundle).exitCode());
        assertEquals(2, run(temp, "result", survivorResult).exitCode());
        assertUnavailable(temp, bundle, bundleResult);
        var staleBundle = importBatch(temp, SURVIVOR + "," + EXTRA);
        assertEquals(0, staleBundle.exitCode(), staleBundle.log());
        assertTrue(staleBundle.log().contains("REVOKED_ID=2"), staleBundle.log());
    }

    private static void verifyOutsideScopeUnavailable(Path temp) throws Exception {
        try (var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var aggregates = context.getBean(JdbcAggregateOperations.class);
            Long id = aggregates.insert(new SnapshotFixture(null, "fixture-outside-scope", 2,
                    "unmapped-fixture", "merchant", "en", 0, 0)).id();
            var result = run(temp, "revoke", "snapshot", id.toString());
            assertEquals(2, result.exitCode(), result.log());
            assertTrue(result.log().contains("Synthetic evidence unavailable."), result.log());
            assertTrue(aggregates.existsById(id, SnapshotFixture.class));
        }
    }

    @Table(name = "dataset_snapshot", schema = "ari")
    record SnapshotFixture(@Id Long id, String snapshotKey, int profileVersion, String companyId,
                           String reviewType, String language, int rawCount, int eligibleCount) {
    }

    private static void assertRevocationPrivileges() {
        var app = JdbcClient.create(new DriverManagerDataSource(DATABASE, "ari_app", required("ARI_TEST_APP_PASS")));
        boolean protectedWrites = app.sql("""
                SELECT NOT has_table_privilege(current_user, 'ari.revoked_review', 'INSERT')
                   AND NOT has_table_privilege(current_user, 'ari.dataset_snapshot', 'DELETE')
                   AND NOT has_function_privilege(current_user, 'ari.revoke_synthetic_review()', 'EXECUTE')
                """).query(Boolean.class).single();
        assertTrue(protectedWrites);
    }

    private static void revokeDuringReplay(Path temp) throws Exception {
        Path other = Files.createDirectory(temp.resolve("racing-import"));
        String distinctBatch = SHARED + "," + review("p6-race-only", "Different feedback.");
        try (var executor = Executors.newFixedThreadPool(2)) {
            var replay = executor.submit(() -> importBatch(other, distinctBatch));
            var revoke = executor.submit(() -> run(temp, "revoke", "review", "p6-a-shared"));
            var imported = replay.get(45, TimeUnit.SECONDS);
            assertTrue(imported.exitCode() == 0 || imported.exitCode() == 75, imported.log());
            var revoked = revoke.get(45, TimeUnit.SECONDS);
            if (revoked.exitCode() == 75) {
                revoked = run(temp, "revoke", "review", "p6-a-shared");
            }
            assertEquals(0, revoked.exitCode(), revoked.log());
            if (imported.exitCode() == 0 && imported.log().contains("eligible=2")) {
                var invalidated = run(temp, "analyze", id("Snapshot", imported), "2026-12-30", "1");
                assertEquals(2, invalidated.exitCode(), invalidated.log());
            }
        }
    }

    private static String analyzeConcurrently(Path temp, String snapshot) throws Exception {
        Path other = Files.createDirectory(temp.resolve("other-analysis"));
        try (var executor = Executors.newFixedThreadPool(2)) {
            var first = executor.submit(() -> analyze(temp, "analyze", snapshot));
            var second = executor.submit(() -> analyze(other, "analyze", snapshot));
            String result = first.get(45, TimeUnit.SECONDS);
            assertEquals(result, second.get(45, TimeUnit.SECONDS));
            return result;
        }
    }

    private static void verifyRollback(Path temp, String snapshot, String result) throws Exception {
        var admin = JdbcClient.create(new DriverManagerDataSource(DATABASE, "ari_migrator",
                required("ARI_TEST_MIGRATOR_PASS")));
        admin.sql("""
                CREATE FUNCTION ari.fixture_reject_revocation() RETURNS trigger LANGUAGE plpgsql
                AS $$ BEGIN RAISE EXCEPTION 'fixture revoked write rejected'; END; $$
                """).update();
        admin.sql("""
                CREATE CONSTRAINT TRIGGER fixture_reject_revocation AFTER INSERT ON ari.revoked_review
                DEFERRABLE INITIALLY DEFERRED FOR EACH ROW
                EXECUTE FUNCTION ari.fixture_reject_revocation()
                """).update();
        try {
            var failed = run(temp, "revoke", "snapshot", snapshot);
            assertEquals(1, failed.exitCode(), failed.log());
            assertEquals(0, run(temp, "result", result).exitCode());
            assertEquals(result, analyze(temp, "analyze", snapshot));
            assertEquals(snapshot, importSnapshot(temp, SHARED + "," + SURVIVOR));
        } finally {
            admin.sql("DROP TRIGGER fixture_reject_revocation ON ari.revoked_review").update();
            admin.sql("DROP FUNCTION ari.fixture_reject_revocation()").update();
        }
    }

    private static void assertUnavailable(Path temp, String snapshot, String result) throws Exception {
        assertEquals(2, run(temp, "result", result).exitCode());
        assertEquals(2, run(temp, "analyze", snapshot, "2026-12-30", "1").exitCode());
        assertEquals(2, run(temp, "analyze-fresh", snapshot, "2026-12-30", "1").exitCode());
        assertEquals(2, run(temp, "precheck", snapshot, "2026-12-30", "1").exitCode());
        assertEquals(2, run(temp, "extract", snapshot, "2026-12-30", "1").exitCode());
    }

    private static String analyze(Path temp, String command, String snapshot) throws Exception {
        var result = run(temp, command, snapshot, "2026-12-30", "1");
        assertEquals(0, result.exitCode(), result.log());
        return id("Result", result);
    }

    private static String importSnapshot(Path temp, String reviews) throws Exception {
        var result = importBatch(temp, reviews);
        assertEquals(0, result.exitCode(), result.log());
        return id("Snapshot", result);
    }

    private static PackagedCli.Result importBatch(Path temp, String reviews) throws Exception {
        return run(temp, "import", writeBatch(temp, reviews).toString());
    }

    private static Path writeBatch(Path temp, String reviews) throws Exception {
        return Files.writeString(temp.resolve("artifact-fixture.json"),
                "{\"schemaVersion\":1,\"reviews\":[" + reviews + "]}");
    }

    private static String id(String kind, PackagedCli.Result result) {
        var match = Pattern.compile("^" + kind + " (\\d+):", Pattern.MULTILINE).matcher(result.log());
        assertTrue(match.find(), result.log());
        return match.group(1);
    }

    private static PackagedCli.Result run(Path temp, String... args) throws Exception {
        return PackagedCli.run(temp, Map.of("ARI_DATABASE_URL", DATABASE,
                "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS")), args);
    }

    private static void migrate(Path temp) throws Exception {
        var result = PackagedCli.run(temp, Map.of("ARI_MIGRATION_URL", DATABASE,
                "ARI_MIGRATION_PASSWORD", required("ARI_TEST_MIGRATOR_PASS")), "migrate");
        assertEquals(0, result.exitCode(), result.log());
    }

    private static String review(String id, String text) {
        return """
                {"sourceId":"synthetic-store","sourceReviewId":"%s","publishedOn":"2026-12-01",
                "language":"en","text":"%s"}""".formatted(id, text);
    }

    private static String required(String key) {
        String value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }
}
