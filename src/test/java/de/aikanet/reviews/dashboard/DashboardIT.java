package de.aikanet.reviews.dashboard;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessException;
import org.springframework.data.annotation.Id;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.testing.PackagedCli;
import de.aikanet.reviews.testing.PackagedDashboard;

import static de.aikanet.reviews.testing.PackagedDashboard.ADDRESS;
import static de.aikanet.reviews.testing.PackagedDashboard.request;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DashboardIT {

    private static final String DATABASE = "jdbc:postgresql://postgres:5432/ari";
    private static final String HOSTILE = "Packaging is easier to open. <img src='/unexpected'> javascript:invalid()";

    @Test
    void reopensStoredResultAfterRestartAndFollowsRevocation(@TempDir Path temp) throws Exception {
        provisionViewer(temp);
        String result = storeResult(temp);
        String path = "/api/results/" + result;
        long count = runCount();
        var environment = Map.of("ARI_DATABASE_URL", DATABASE,
                "ARI_DASHBOARD_PASSWORD", required("ARI_TEST_VIEWER_PASS"), "SERVER_ADDRESS", "0.0.0.0");
        try (var client = HttpClient.newHttpClient()) {
            try (var _ = PackagedDashboard.start(temp, client, environment)) {
                verifyReadOnlyBoundary(client);
                verifyResult(client, path);
            }
            try (var _ = PackagedDashboard.start(temp, client, environment)) {
                verifyResult(client, path);
                assertEquals(count, runCount());
                assertEquals(0, cli(temp, "revoke", "review", "p7-hostile").exitCode());
                assertEquals(404, request(client, path).statusCode());
            }
        }
    }

    private static void provisionViewer(Path temp) throws Exception {
        String migrationCredential = required("ARI_TEST_MIGRATOR_PASS");
        var migrated = PackagedCli.run(temp, Map.of("ARI_MIGRATION_URL", DATABASE,
                "ARI_MIGRATION_PASSWORD", migrationCredential), "migrate");
        assertEquals(0, migrated.exitCode(), migrated.log());
        PackagedDashboard.grantStandaloneViewer(DATABASE, migrationCredential);
        var viewer = jdbc("ari_viewer", required("ARI_TEST_VIEWER_PASS"));
        assertThrows(DataAccessException.class, () -> viewer.sql("SELECT id FROM ari.review").query(Long.class).list());
        assertThrows(DataAccessException.class, () -> viewer.sql("DELETE FROM ari.analysis_result WHERE false").update());
    }

    private static String storeResult(Path temp) throws Exception {
        Path fixture = Files.writeString(temp.resolve("dashboard-fixture.json"), """
                {"schemaVersion":1,"reviews":[
                    {"sourceId":"synthetic-store","sourceReviewId":"p7-hostile","publishedOn":"2026-12-01",
                     "language":"en","text":"%s"},
                    {"sourceId":"synthetic-store","sourceReviewId":"p7-request","publishedOn":"2026-12-01",
                     "language":"en","text":"We need packaging that is easier to open."}
                ]}
                """.formatted(HOSTILE));
        String snapshot = cliId("Snapshot", cli(temp, "import", fixture.toString()));
        return cliId("Result", cli(temp, "analyze", snapshot, "2026-12-30", "1"));
    }

    private static void verifyReadOnlyBoundary(HttpClient client) throws Exception {
        var page = request(client, "/");
        assertEquals(200, page.statusCode());
        assertTrue(page.body().contains("Analysis results"));
        assertFalse(page.body().contains(HOSTILE));
        assertTrue(page.headers().firstValue("Content-Security-Policy").orElseThrow().contains("default-src 'none'"));
        assertEquals(200, request(client, "/dashboard.css").statusCode());
        assertEquals(200, request(client, "/dashboard.js").statusCode());
        var post = HttpRequest.newBuilder(ADDRESS.resolve("/api/results/1")).timeout(Duration.ofSeconds(2))
                .POST(HttpRequest.BodyPublishers.noBody()).build();
        assertEquals(405, client.send(post, HttpResponse.BodyHandlers.discarding()).statusCode());
        assertEquals(400, request(client, "/api/results/-1").statusCode());
        verifyLoopbackAndHost();
    }

    private static void verifyLoopbackAndHost() throws IOException {
        var containerAddress = InetAddress.getLocalHost();
        assertFalse(containerAddress.isLoopbackAddress());
        try (var socket = new Socket()) {
            assertThrows(IOException.class, () -> socket.connect(new InetSocketAddress(containerAddress, 8080), 1000));
        }
        try (var socket = new Socket("127.0.0.1", 8080)) {
            socket.setSoTimeout(2000);
            socket.getOutputStream().write(("GET / HTTP/1.1\r\nHost: unexpected.invalid:8080\r\n"
                    + "X-Forwarded-Host: 127.0.0.1:8080\r\nConnection: close\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            String response = new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII);
            assertTrue(response.startsWith("HTTP/1.1 400"), response);
        }
    }

    private static void verifyResult(HttpClient client, String path) throws Exception {
        var response = request(client, path);
        assertEquals(200, response.statusCode(), response.body());
        assertEquals("no-store", response.headers().firstValue("Cache-Control").orElseThrow());
        assertEquals("nosniff", response.headers().firstValue("X-Content-Type-Options").orElseThrow());
        assertTrue(response.headers().firstValue("Content-Type").orElseThrow().startsWith("application/json"));
        assertTrue(response.body().contains("\"status\":\"COMPLETED\""), response.body());
        assertTrue(response.body().contains("\"matched\":2"));
        assertTrue(response.body().contains("First-attempt opening success rate"));
        assertTrue(response.body().contains("Unvalidated synthetic hypothesis."));
        assertTrue(response.body().contains("\"requestExcerpt\":\"We need packaging that is easier to open.\""));
        assertTrue(response.body().contains("\"requestExcerpt\":null"));
        assertFalse(response.body().contains(HOSTILE));
    }

    private static PackagedCli.Result cli(Path temp, String... arguments) throws Exception {
        return PackagedCli.run(temp, Map.of("ARI_DATABASE_URL", DATABASE,
                "ARI_APP_PASSWORD", required("ARI_TEST_APP_PASS")), arguments);
    }

    private static String cliId(String prefix, PackagedCli.Result command) {
        assertEquals(0, command.exitCode(), command.log());
        var matcher = Pattern.compile("^" + prefix + " (\\d+):", Pattern.MULTILINE).matcher(command.log());
        assertTrue(matcher.find(), command.log());
        return matcher.group(1);
    }

    private static long runCount() {
        try (var context = ApplicationDatabase.open(DATABASE, required("ARI_TEST_APP_PASS"))) {
            var aggregates = context.getBean(JdbcAggregateOperations.class);
            return aggregates.count(AnalysisRun.class) + aggregates.count(PrecheckRun.class);
        }
    }

    private static JdbcClient jdbc(String role, String credential) {
        return JdbcClient.create(new DriverManagerDataSource(DATABASE, role, credential));
    }

    private static String required(String key) {
        String value = System.getenv(key);
        assertTrue(value != null && !value.isBlank(), () -> key + " must be set by Docker verification");
        return value;
    }

    @Table(name = "analysis_result", schema = "ari")
    record AnalysisRun(@Id Long id) {
    }

    @Table(name = "precheck_run", schema = "ari")
    record PrecheckRun(@Id Long id) {
    }
}
