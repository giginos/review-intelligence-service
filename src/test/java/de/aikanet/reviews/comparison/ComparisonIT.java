package de.aikanet.reviews.comparison;

import java.net.http.HttpClient;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import tools.jackson.databind.json.JsonMapper;

import de.aikanet.reviews.testing.PackagedCli;
import de.aikanet.reviews.testing.PackagedDashboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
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
        String shortComparator = snapshot(temp, "comparator", 499);
        String standalone = verifyBlockedAndStandalone(temp, target, shortComparator);
        String comparator = snapshot(temp, "comparator", 500);
        String comparison = compareAndReopen(temp, target, comparator);
        verifyDashboardAndRevocation(temp, comparison, standalone);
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

    private static String verifyBlockedAndStandalone(Path temp, String target, String comparator) throws Exception {
        var blocked = run(temp, "compare", target, comparator, AS_OF);
        assertEquals(3, blocked.exitCode(), blocked.log());
        assertTrue(blocked.log().contains("INSUFFICIENT_COMPARABLE_REVIEWS"));
        assertTrue(blocked.log().contains("eligible=499 shortfall=1"));
        assertFalse(blocked.log().contains("Theme:"));
        var incorrectRole = run(temp, "compare", target, target, AS_OF);
        assertEquals(3, incorrectRole.exitCode(), incorrectRole.log());
        assertTrue(incorrectRole.log().contains("EXPECTED_TARGET_AND_COMPARATOR"));
        assertEquals(1, run(temp, "precheck", comparator, AS_OF).exitCode());
        var standalone = run(temp, "analyze", target, AS_OF);
        assertEquals(0, standalone.exitCode(), standalone.log());
        return id("Result", standalone.log());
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

    private static void verifyDashboardAndRevocation(Path temp, String comparison, String standalone) throws Exception {
        PackagedDashboard.grantViewer(DATABASE, required("ARI_TEST_MIGRATOR_PASS"));
        var viewer = Map.of("ARI_DATABASE_URL", DATABASE, "ARI_DASHBOARD_PASSWORD", required("ARI_TEST_VIEWER_PASS"));
        try (var client = HttpClient.newHttpClient(); var _ = PackagedDashboard.start(temp, client, viewer)) {
            String path = "/api/comparisons/" + comparison;
            var result = PackagedDashboard.request(client, path);
            assertEquals(200, result.statusCode(), result.body());
            assertEquals("no-store", result.headers().firstValue("Cache-Control").orElseThrow());
            var report = JSON.readTree(result.body()).path("report");
            var theme = report.path("themes").get(0);
            assertEquals(500, report.path("comparator").path("eligible").intValue());
            assertEquals(2, theme.path("target").path("matched").intValue());
            assertTrue(theme.path("target").path("evidence").get(0).path("supportingRequest").asBoolean());
            assertEquals(0, run(temp, "revoke", "review", "p9-comparator-0").exitCode());
            assertEquals(404, PackagedDashboard.request(client, path).statusCode());
            assertEquals(2, run(temp, "comparison", comparison).exitCode());
            assertEquals(0, run(temp, "result", standalone).exitCode());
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
}
