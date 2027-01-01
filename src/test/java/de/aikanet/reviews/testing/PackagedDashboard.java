package de.aikanet.reviews.testing;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

public record PackagedDashboard(Process process) implements AutoCloseable {

    public static final URI ADDRESS = URI.create("http://127.0.0.1:8080");

    public static void grantStandaloneViewer(String database, String migrationCredential) {
        var dataSource = new DriverManagerDataSource(database, "ari_migrator", migrationCredential);
        // Give the existing viewer only its V6 grants. V7 must grant access to comparisons.
        JdbcClient.create(dataSource).sql("""
                GRANT SELECT ON ari.flyway_schema_history, ari.analysis_result, ari.analysis_group,
                    ari.analysis_evidence TO ari_viewer
                """).update();
    }

    public static PackagedDashboard start(Path directory, HttpClient client, Map<String, String> environment)
            throws Exception {
        Path log = directory.resolve("dashboard.log");
        var process = PackagedCli.process(directory, environment, "dashboard")
                .redirectErrorStream(true).redirectOutput(log.toFile()).start();
        var dashboard = new PackagedDashboard(process);
        try {
            waitForDashboard(process, client);
            return dashboard;
        } catch (Exception | AssertionError failure) {
            dashboard.close();
            throw new AssertionError(Files.readString(log), failure);
        }
    }

    public static HttpResponse<String> request(HttpClient client, String path) throws Exception {
        var request = HttpRequest.newBuilder(ADDRESS.resolve(path)).timeout(Duration.ofSeconds(2)).build();
        return client.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private static void waitForDashboard(Process process, HttpClient client) throws Exception {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (process.isAlive() && System.nanoTime() < deadline) {
            try {
                assertEquals(200, request(client, "/").statusCode());
                return;
            } catch (IOException _) {
                Thread.sleep(100);
            }
        }
        fail("Dashboard did not start");
    }

    @Override
    public void close() throws InterruptedException {
        process.destroy();
        if (!process.waitFor(5, TimeUnit.SECONDS)) {
            process.destroyForcibly();
            assertTrue(process.waitFor(5, TimeUnit.SECONDS));
        }
    }
}
