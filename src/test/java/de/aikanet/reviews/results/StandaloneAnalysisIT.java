package de.aikanet.reviews.results;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class StandaloneAnalysisIT {

    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";
    private static final String PACKAGING_REQUEST = "We need packaging that is easier to open.";

    @Test
    void persistsCoverageAndExactEvidenceForReopeningInAnotherProcess(@TempDir Path temp) throws Exception {
        migrate(temp);
        var environment = environment();
        String id = snapshot(temp, environment, review("p5-open-1", PACKAGING_REQUEST) + ","
                + review("p5-open-2", "This packaging is easier to open.") + ","
                + review("p5-open-3", PACKAGING_REQUEST) + ","
                + review("p5-unmatched", "A review without a configured phrase."));
        var analyzed = PackagedCli.run(temp, environment, "analyze", id, "2026-12-30", "1");
        assertEquals(0, analyzed.exitCode(), analyzed.log());
        assertTrue(analyzed.log().contains("status=COMPLETED eligible=4 analyzed=4 matched=3"), analyzed.log());
        assertTrue(analyzed.log().contains("theme=packaging-access supporting=3 denominator=4"), analyzed.log());
        assertTrue(analyzed.log().contains("company=fictitious-target"));
        assertTrue(analyzed.log().contains("KPI=First-attempt opening success rate"));
        assertTrue(analyzed.log().contains("Unvalidated synthetic hypothesis."));
        assertFalse(analyzed.log().contains(PACKAGING_REQUEST));
        assertFalse(analyzed.log().contains("easier to open"));

        String runId = id("Result", analyzed.log());
        var reopened = PackagedCli.run(temp, Map.of("ARI_DATABASE_URL", DATABASE,
                "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS"),
                "JDK_JAVA_OPTIONS", "-Duser.language=ar -Duser.country=EG -Dregex.timeout.ms=invalid"),
                "result", runId);
        assertEquals(0, reopened.exitCode(), reopened.log());
        assertEquals(analyzed.log().lines().skip(1).toList(), reopened.log().lines().skip(1).toList());

        try (var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var stored = context.getBean(AnalysisResults.class).findById(Long.parseLong(runId)).orElseThrow();
            assertTrue(analyzed.log().contains("Precheck " + stored.context().precheckRunId()
                    + ": snapshot=" + id + " minimum=1 "), analyzed.log());
            assertEquals(3, stored.evidence().size());
            assertEquals(1, stored.groups().size());
            var requests = stored.evidence().stream().filter(evidence -> evidence.requestExcerpt() != null).toList();
            assertEquals(2, requests.size());
            assertTrue(requests.stream().allMatch(evidence -> PACKAGING_REQUEST.equals(evidence.requestExcerpt())));
            var requestIds = requests.stream().map(StoredAnalysis.Evidence::reviewId).sorted().toList();
            assertTrue(analyzed.log().contains("Explicit fixture requests in reviews " + requestIds), analyzed.log());
        }
    }

    @Test
    void storesBlockedAndEmptyRunsAndRollsBackOnFailedEvidenceWrite(@TempDir Path temp) throws Exception {
        migrate(temp);
        var environment = environment();
        String emptyId = snapshot(temp, environment, review("p5-empty", "Thanks for the reliable delivery."));
        var empty = PackagedCli.run(temp, environment, "analyze", emptyId, "2026-12-30", "1");
        assertEquals(0, empty.exitCode(), empty.log());
        assertTrue(empty.log().contains("status=EMPTY eligible=1 analyzed=1 matched=1"));
        assertTrue(empty.log().contains("theme=delivery-reliability supporting=1 denominator=1"));
        assertFalse(empty.log().contains("Hypothesis:"));
        assertEquals(empty.log(), PackagedCli.run(temp, environment, "result", id("Result", empty.log())).log());

        var blocked = PackagedCli.run(temp, environment, "analyze", emptyId, "2026-12-30", "2");
        assertEquals(3, blocked.exitCode(), blocked.log());
        assertTrue(blocked.log().contains("status=BLOCKED eligible=1 analyzed=0 matched=0 shortfall=1"));
        assertEquals(blocked.log(), PackagedCli.run(temp, environment, "result", id("Result", blocked.log())).log());

        String matchId = snapshot(temp, environment, review("p5-failed", "It should be easier to open."));
        verifyFailedWrite(temp, environment, matchId);
    }

    private static void verifyFailedWrite(Path temp, Map<String, String> environment, String snapshot) throws Exception {
        var admin = JdbcClient.create(new DriverManagerDataSource(DATABASE, "ari_migrator",
                required("ARI_TEST_MIGRATOR_PASS")));
        try (var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var results = context.getBean(AnalysisResults.class);
            var aggregates = context.getBean(JdbcAggregateOperations.class);
            long count = results.count();
            long precheckCount = aggregates.count(StoredPrecheck.class);
            admin.sql("ALTER TABLE ari.analysis_evidence ADD CONSTRAINT fixture_fail CHECK (review_id < 0) NOT VALID")
                    .update();
            try {
                var failed = PackagedCli.run(temp, environment, "analyze", snapshot, "2026-12-30", "1");
                assertEquals(1, failed.exitCode(), failed.log());
                assertEquals(count, results.count());
                assertEquals(precheckCount, aggregates.count(StoredPrecheck.class));
                assertFalse(failed.log().contains("fixture_fail"));
            } finally {
                admin.sql("ALTER TABLE ari.analysis_evidence DROP CONSTRAINT fixture_fail").update();
            }
        }
    }

    private static Map<String, String> environment() {
        return Map.of("ARI_DATABASE_URL", DATABASE, "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS"),
                "JDK_JAVA_OPTIONS", "-Duser.language=ar -Duser.country=EG");
    }

    private static void migrate(Path temp) throws Exception {
        var migration = PackagedCli.run(temp, Map.of("ARI_MIGRATION_URL", DATABASE,
                "ARI_MIGRATION_PASSWORD", required("ARI_TEST_MIGRATOR_PASS")), "migrate");
        assertEquals(0, migration.exitCode(), migration.log());
    }

    private static String snapshot(Path temp, Map<String, String> environment, String reviews) throws Exception {
        Path input = Files.writeString(temp.resolve("analysis.json"),
                "{\"schemaVersion\":1,\"reviews\":[" + reviews + "]}");
        var imported = PackagedCli.run(temp, environment, "import", input.toString());
        assertEquals(0, imported.exitCode(), imported.log());
        return id("Snapshot", imported.log());
    }

    private static String review(String id, String text) {
        return """
                {"sourceId":"synthetic-store","sourceReviewId":"%s","publishedOn":"2026-12-01",
                "language":"en","text":"%s"}
                """.formatted(id, text);
    }

    private static String id(String prefix, String log) {
        var matcher = Pattern.compile("^" + prefix + " (\\d+):", Pattern.MULTILINE).matcher(log);
        assertTrue(matcher.find(), log);
        return matcher.group(1);
    }

    private static String required(String key) {
        String value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }

    @Table(name = "precheck_run", schema = "ari")
    record StoredPrecheck(@Id Long id) {
    }
}
