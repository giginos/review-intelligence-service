package de.aikanet.reviews.precheck;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.testing.PackagedCli;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PrecheckIT {

    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";

    @Test
    void checksPersistedSnapshotsAcrossCliProcesses(@TempDir Path temp) throws Exception {
        var migration = PackagedCli.run(temp, Map.of("ARI_MIGRATION_URL", DATABASE,
                "ARI_MIGRATION_PASSWORD", required("ARI_TEST_MIGRATOR_PASS")), "migrate");
        assertEquals(0, migration.exitCode(), migration.log());
        var environment = Map.of("ARI_DATABASE_URL", DATABASE,
                "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS"),
                "SPRING_FLYWAY_ENABLED", "true", "SPRING_DATASOURCE_USERNAME", "ari_owner",
                "JDK_JAVA_OPTIONS", "-Duser.language=ar -Duser.country=EG");

        String blockedId = importReviews(temp, environment, 499);
        var blocked = PackagedCli.run(temp, environment, "precheck", blockedId, "2026-12-30");
        assertEquals(3, blocked.exitCode(), blocked.log());
        assertTrue(blocked.log().contains("raw=504 eligible=499 minimum=500 shortfall=1"));
        assertTrue(blocked.log().contains("INSUFFICIENT_ELIGIBLE_REVIEWS"));
        assertTrue(blocked.log().contains("UNKNOWN_EXCLUDED=1"));
        for (String reason : new String[]{"STAR_ONLY", "EMPTY_TEXT", "DUPLICATE_ID", "OUT_OF_SCOPE", "INVALID_DATE"}) {
            assertTrue(blocked.log().contains("excluded." + reason + "=1"), blocked.log());
        }

        String passingId = importReviews(temp, environment, 500);
        var passing = PackagedCli.run(temp, environment, "precheck", passingId, "2026-12-30");
        assertEquals(0, passing.exitCode(), passing.log());
        assertTrue(passing.log().contains("raw=505 eligible=500 minimum=500 shortfall=0"));
        assertTrue(passing.log().contains("source.synthetic-store=500"));
        assertTrue(passing.log().contains("age.DAYS_0_30=500"));
        assertFalse(passing.log().contains("Private fixture review"));
        assertEquals("", passing.output());

        String configuredId = importReviews(temp, environment, 599);
        var configured = PackagedCli.run(temp, environment, "precheck", configuredId, "2026-11-30", "600");
        assertEquals(3, configured.exitCode(), configured.log());
        assertTrue(configured.log().contains("raw=604 eligible=599 minimum=600 shortfall=1"));
        assertTrue(configured.log().contains("age.FUTURE=599"));
        verifyRecordedRun(configuredId, configured.log());
        verifyMissingSnapshot(temp, environment);
    }

    private static void verifyMissingSnapshot(Path temp, Map<String, String> environment) throws Exception {
        try (var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var runs = context.getBean(PrecheckRunRepository.class);
            long before = runs.count();
            var missing = PackagedCli.run(temp, environment, "precheck", Long.toString(Long.MAX_VALUE), "2026-12-30");
            assertEquals(2, missing.exitCode(), missing.log());
            assertTrue(missing.log().contains("Snapshot not found."));
            assertEquals(before, runs.count());
        }
    }

    private static void verifyRecordedRun(String snapshotId, String log) {
        String runId = id("Run", log);
        try (var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var run = context.getBean(PrecheckRunRepository.class).findById(Long.parseLong(runId)).orElseThrow();
            assertEquals(Long.parseLong(snapshotId), run.snapshotId());
            assertEquals(600, run.minimum());
            assertEquals("2026-11-30", run.asOfDate().toString());
        }
    }

    private static String importReviews(Path temp, Map<String, String> environment, int count) throws Exception {
        var reviews = IntStream.range(0, count)
                .mapToObj(i -> review("synthetic-store", "precheck-" + i, "2026-12-01",
                        "\"text\":\"Private fixture review\""))
                .collect(Collectors.joining(","));
        String excluded = String.join(",",
                review("synthetic-store", "precheck-0", "2026-12-01", "\"text\":\"Private fixture review\""),
                review("synthetic-store", "precheck-star", "2026-12-01", "\"rating\":4"),
                review("synthetic-store", "precheck-empty", "2026-12-01", "\"text\":\"\""),
                review("other-store", "precheck-unmapped", "2026-12-01", "\"text\":\"Reviews\""),
                review("synthetic-store", "precheck-undated", "invalid", "\"text\":\"Reviews\""));
        Path input = Files.writeString(temp.resolve("precheck.json"),
                "{\"schemaVersion\":1,\"reviews\":[" + reviews + "," + excluded + "]}");
        var imported = PackagedCli.run(temp, environment, "import", input.toString());
        assertEquals(0, imported.exitCode(), imported.log());
        return id("Snapshot", imported.log());
    }

    private static String review(String source, String id, String date, String content) {
        return """
                {"sourceId":"%s","sourceReviewId":"%s","publishedOn":"%s","language":"en",%s}
                """.formatted(source, id, date, content);
    }

    private static String id(String prefix, String log) {
        var match = Pattern.compile("^" + prefix + " (\\d+):", Pattern.MULTILINE).matcher(log);
        assertTrue(match.find(), log);
        return match.group(1);
    }

    private static String required(String key) {
        String value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }
}
