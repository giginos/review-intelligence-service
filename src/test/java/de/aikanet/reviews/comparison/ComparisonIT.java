package de.aikanet.reviews.comparison;

import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.NestedExceptionUtils;
import org.springframework.core.io.ClassPathResource;
import org.springframework.dao.DataAccessException;
import org.springframework.data.annotation.Id;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.JsonNode;

import de.aikanet.reviews.testing.PackagedCli;
import de.aikanet.reviews.testing.PackagedDashboard;
import de.aikanet.reviews.importing.ApplicationDatabase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ComparisonIT {

    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";
    private static final String AS_OF = "2026-12-30";
    private static final String REQUEST = "We need packaging that is easier to open.";
    private static final JsonMapper JSON = new JsonMapper();

    @Test
    void enforcesComparableCoverageThenReopensAndInvalidatesTheStoredResult(@TempDir Path temp) throws Exception {
        migrate(temp);
        String target = snapshot(temp, "target", 501);
        verifyCrossCohortConflict(temp);
        String shortComparator = snapshot(temp, "comparator-short", 499);
        var blocked = verifyBlockedAndStandalone(temp, target, shortComparator);
        String comparator = snapshot(temp, "comparator", 500);
        String comparison = compareAndReopen(temp, target, comparator);
        verifyDashboardAndRevocation(temp, comparison, blocked);
    }

    private static void verifyCrossCohortConflict(Path temp) throws Exception {
        Path contested = Files.writeString(temp.resolve("cross-cohort.json"), """
                {"schemaVersion":1,"reviews":[{"sourceId":"synthetic-store","sourceReviewId":"p9-target-0",
                "publishedOn":"2026-12-15","language":"en","text":"We need packaging that is easier to open."}]}
                """);
        var outcome = run(temp, "import-comparator", contested.toString());
        assertEquals(0, outcome.exitCode(), outcome.log());
        assertTrue(outcome.log().contains("raw=1 eligible=0"), outcome.log());
        assertTrue(outcome.log().contains("CONFLICTING_ID=1"), outcome.log());
    }

    private static BlockedRun verifyBlockedAndStandalone(Path temp, String target, String comparator) throws Exception {
        var blocked = run(temp, "compare", target, comparator, AS_OF);
        assertEquals(3, blocked.exitCode(), blocked.log());
        assertTrue(blocked.log().contains("INSUFFICIENT_COMPARABLE_REVIEWS"));
        assertTrue(blocked.log().contains("eligible=499 shortfall=1"));
        assertFalse(blocked.log().contains("Theme:"));
        String comparison = id("Comparison", blocked.log());
        var reopened = run(temp, "comparison", comparison);
        assertEquals(0, reopened.exitCode(), reopened.log());
        assertEquals(blocked.log(), reopened.log());
        var incorrectRole = run(temp, "compare", target, target, AS_OF);
        assertEquals(3, incorrectRole.exitCode(), incorrectRole.log());
        assertTrue(incorrectRole.log().contains("EXPECTED_TARGET_AND_COMPARATOR"));
        assertFalse(incorrectRole.log().contains("Fictional peer"));
        assertEquals(1, run(temp, "precheck", comparator, AS_OF).exitCode());
        var standalone = run(temp, "analyze", target, AS_OF);
        assertEquals(0, standalone.exitCode(), standalone.log());
        return new BlockedRun(comparison, id("Result", standalone.log()));
    }

    private static String compareAndReopen(Path temp, String target, String comparator) throws Exception {
        var run = run(temp, "compare", target, comparator, AS_OF);
        assertEquals(0, run.exitCode(), run.log());
        assertTrue(run.log().contains("Shared publication period: 2026-12-15 through 2026-12-15"), run.log());
        assertTrue(run.log().contains("outside-period=1 eligible=500 shortfall=0"));
        assertTrue(run.log().contains("Target 2/500 (0.40%)"));
        assertTrue(run.log().contains("Comparator 1/500 (0.20%)"));
        assertTrue(run.log().contains("Unverified hypothesis:"));
        assertFalse(run.log().contains(REQUEST));
        String comparison = id("Comparison", run.log());
        var reopened = run(temp, "comparison", comparison);
        assertEquals(0, reopened.exitCode(), reopened.log());
        assertEquals(run.log(), reopened.log());
        return comparison;
    }

    private static void verifyDashboardAndRevocation(Path temp, String comparison, BlockedRun blocked) throws Exception {
        PackagedDashboard.grantStandaloneViewer(DATABASE, required("ARI_TEST_MIGRATOR_PASS"));
        var viewer = Map.of("ARI_DATABASE_URL", DATABASE, "ARI_DASHBOARD_PASSWORD", required("ARI_TEST_VIEWER_PASS"));
        try (var client = HttpClient.newHttpClient(); var _ = PackagedDashboard.start(temp, client, viewer)) {
            String path = "/api/comparisons/" + comparison;
            verifyBlockedDashboard(client, blocked.comparison());
            var result = PackagedDashboard.request(client, path);
            assertEquals(200, result.statusCode(), result.body());
            assertEquals("no-store", result.headers().firstValue("Cache-Control").orElseThrow());
            var report = JSON.readTree(result.body()).path("report");
            var theme = report.path("themes").get(0);
            assertEquals(500, report.path("comparator").path("eligible").intValue());
            assertEquals(500, report.path("comparator").path("distribution").path("sources")
                    .path("synthetic-store").intValue());
            assertEquals(500, report.path("comparator").path("distribution").path("languages").path("en").intValue());
            assertEquals(2, theme.path("target").path("matched").intValue());
            assertTrue(theme.path("target").path("evidence").get(0).path("supportingRequest").asBoolean());
            verifyMembershipConstraint(report, theme);
            verifyProductionViewerGrants(client, path, "/api/results/" + blocked.standalone());
            String comparator = report.path("comparator").path("snapshotId").stringValue();
            assertEquals(2, run(temp, "revoke", "invalid-snapshot", comparator).exitCode());
            var revoked = run(temp, "revoke", "snapshot", comparator);
            assertEquals(0, revoked.exitCode(), revoked.log());
            assertEquals(404, PackagedDashboard.request(client, path).statusCode());
            assertEquals(2, run(temp, "comparison", comparison).exitCode());
            verifyBlockedDashboard(client, blocked.comparison());
            var reviewRevoked = run(temp, "revoke", "review", "p9-comparator-short-0");
            assertEquals(0, reviewRevoked.exitCode(), reviewRevoked.log());
            assertEquals(404, PackagedDashboard.request(client, "/api/comparisons/" + blocked.comparison()).statusCode());
            assertEquals(2, run(temp, "comparison", blocked.comparison()).exitCode());
            assertEquals(0, run(temp, "result", blocked.standalone()).exitCode());
        }
    }

    private static void verifyBlockedDashboard(HttpClient client, String comparison) throws Exception {
        var response = PackagedDashboard.request(client, "/api/comparisons/" + comparison);
        assertEquals(200, response.statusCode(), response.body());
        var report = JSON.readTree(response.body()).path("report");
        assertEquals("BLOCKED", report.path("status").stringValue());
        assertEquals("INSUFFICIENT_COMPARABLE_REVIEWS", report.path("reason").stringValue());
        assertEquals(1, report.path("comparator").path("shortfall").intValue());
        assertTrue(report.path("themes").isArray());
        assertTrue(report.path("themes").isEmpty());
    }

    private static void verifyProductionViewerGrants(HttpClient client, String comparisonPath, String standalonePath)
            throws Exception {
        var administrator = jdbc("ari_migrator", "ARI_TEST_MIGRATOR_PASS");
        var viewer = jdbc("ari_viewer", "ARI_TEST_VIEWER_PASS");
        administrator.sql("""
                REVOKE SELECT ON ari.flyway_schema_history, ari.analysis_result, ari.analysis_group,
                    ari.analysis_evidence, ari.comparison_result FROM ari_viewer
                """).update();
        var readDenied = assertThrows(DataAccessException.class,
                () -> viewer.sql("SELECT id FROM ari.comparison_result").query(Long.class).list());
        assertPermissionDenied(readDenied);
        var grants = new ClassPathResource("db/dashboard-grants.sql").getContentAsString(StandardCharsets.UTF_8);
        administrator.sql(grants).update();
        assertEquals(200, PackagedDashboard.request(client, comparisonPath).statusCode());
        assertEquals(200, PackagedDashboard.request(client, standalonePath).statusCode());
        assertPermissionDenied(assertThrows(DataAccessException.class,
                () -> viewer.sql("DELETE FROM ari.comparison_result WHERE false").update()));
        assertPermissionDenied(assertThrows(DataAccessException.class,
                () -> viewer.sql("SELECT id FROM ari.review").query(Long.class).list()));
        assertPermissionDenied(assertThrows(DataAccessException.class,
                () -> viewer.sql("DELETE FROM ari.analysis_result WHERE false").update()));
    }

    private static void assertPermissionDenied(DataAccessException failure) {
        var cause = assertInstanceOf(SQLException.class, NestedExceptionUtils.getMostSpecificCause(failure));
        assertEquals("42501", cause.getSQLState());
    }

    private static JdbcClient jdbc(String role, String credentialKey) {
        return JdbcClient.create(new DriverManagerDataSource(DATABASE, role, required(credentialKey)));
    }

    private static void verifyMembershipConstraint(JsonNode report, JsonNode theme) {
        long review = Long.parseLong(theme.path("target").path("evidence").get(0).path("reviewId").stringValue());
        long comparator = Long.parseLong(report.path("comparator").path("snapshotId").stringValue());
        try (var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var aggregates = context.getBean(JdbcAggregateOperations.class);
            var failure = assertThrows(RuntimeException.class, () -> aggregates.insert(new Membership(review, comparator)));
            var cause = assertInstanceOf(SQLException.class, NestedExceptionUtils.getMostSpecificCause(failure));
            assertEquals("23514", cause.getSQLState());
            assertTrue(cause.getMessage().contains("Snapshot membership must match the synthetic cohort"));
        }
    }

    private static String snapshot(Path temp, String cohort, int size) throws Exception {
        var reviews = JSON.createArrayNode();
        for (int index = 0; index < size; index++) {
            reviews.addObject().put("sourceId", "synthetic-store").put("sourceReviewId", "p9-" + cohort + "-" + index)
                    .put("publishedOn", index == 500 ? "2027-01-01" : "2026-12-15").put("language", "en")
                    .put("text", reviewText(cohort, index));
        }
        Path fixture = Files.writeString(temp.resolve(cohort + ".json"),
                JSON.writeValueAsString(Map.of("schemaVersion", 1, "reviews", reviews)));
        String command = "target".equals(cohort) ? "import" : "import-comparator";
        var imported = run(temp, command, fixture.toString());
        assertEquals(0, imported.exitCode(), imported.log());
        return id("Snapshot", imported.log());
    }

    private static String reviewText(String cohort, int index) {
        if (index == 0) {
            return REQUEST;
        }
        return "target".equals(cohort) && index == 1 ? "This parcel was easier to open."
                : "A neutral synthetic review for " + cohort + " package " + index + ".";
    }

    private static void migrate(Path temp) throws Exception {
        var migration = PackagedCli.run(temp, Map.of("ARI_MIGRATION_URL", DATABASE,
                "ARI_MIGRATION_PASSWORD", required("ARI_TEST_MIGRATOR_PASS")), "migrate");
        assertEquals(0, migration.exitCode(), migration.log());
    }

    private static PackagedCli.Result run(Path temp, String... args) throws Exception {
        return PackagedCli.run(temp, Map.of("ARI_DATABASE_URL", DATABASE, "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS"),
                "JDK_JAVA_OPTIONS", "-Duser.language=ar -Duser.country=EG"), args);
    }

    private static String id(String prefix, String log) {
        var matcher = Pattern.compile("^" + prefix + " (\\d+):", Pattern.MULTILINE).matcher(log);
        assertTrue(matcher.find(), log);
        return matcher.group(1);
    }

    private static String required(String key) {
        var value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }

    @Table(name = "snapshot_review", schema = "ari")
    record Membership(@Id Long reviewId, long snapshotId) {
    }

    private record BlockedRun(String comparison, String standalone) {
    }
}
