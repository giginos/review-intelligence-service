package de.aikanet.reviews.dashboard;

import java.util.Map;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;
import org.springframework.boot.web.server.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.core.env.StandardEnvironment;

import de.aikanet.reviews.testing.TestLog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class DashboardCommandTest {

    private static final String URL = "jdbc:postgresql://db.invalid/ari";
    private static final String FIXTURE = "viewer-fixture";
    private static final UnaryOperator<String> ENVIRONMENT = Map.of(
            "ARI_DATABASE_URL", URL, "ARI_DASHBOARD_PASSWORD", FIXTURE)::get;

    private final TestLog log = new TestLog();

    @Test
    void requiresSeparateViewerConfigurationAndRecognizesOnlyDocumentedArguments() {
        assertEquals(2, DashboardCommand.run(new String[]{"dashboard", "--bad"},
                _ -> fail("Read environment"), log.logger()));
        assertEquals(2, DashboardCommand.run(new String[]{"dashboard"}, _ -> null, log.logger()));
        assertEquals(2, DashboardCommand.run(new String[]{"dashboard"}, Map.of(
                "ARI_DATABASE_URL", URL, "ARI_APP_PASSWORD", FIXTURE)::get, log.logger()));
    }

    @Test
    void bindsLocalByDefaultAndUsesFixedViewerSettings() {
        assertEquals(0, DashboardCommand.run(new String[]{"dashboard"}, ENVIRONMENT, log.logger(),
                access -> assertConfiguration(access, "127.0.0.1")));
        assertEquals(0, DashboardCommand.run(new String[]{"dashboard", "--container"}, ENVIRONMENT, log.logger(),
                access -> assertConfiguration(access, "0.0.0.0")));
        assertTrue(log.messages().contains("http://127.0.0.1:8080/"));
    }

    @Test
    void reportsStartupFailureWithoutCredentialsOrExceptionDetails() {
        assertEquals(1, DashboardCommand.run(new String[]{"dashboard"}, ENVIRONMENT, log.logger(), access -> {
            throw new IllegalStateException("Fixture failure " + access);
        }));
        assertTrue(log.messages().contains("Dashboard could not start."));
        assertFalse(log.messages().contains("Fixture failure"));
        assertFalse(log.messages().contains(FIXTURE));
    }

    private static void assertConfiguration(DashboardCommand.Access access, String address) {
        try (var context = new AnnotationConfigServletWebServerApplicationContext()) {
            DashboardCommand.configure(context, access);
            var environment = context.getEnvironment();
            assertEquals(address, environment.getProperty("server.address"));
            assertEquals("8080", environment.getProperty("server.port"));
            assertEquals("none", environment.getProperty("server.forward-headers-strategy"));
            assertEquals(URL, environment.getProperty("spring.datasource.url"));
            assertEquals("ari_viewer", environment.getProperty("spring.datasource.username"));
            assertEquals(FIXTURE, environment.getProperty("spring.datasource.password"));
            assertEquals("false", environment.getProperty("spring.flyway.enabled"));
            assertFalse(environment.getPropertySources().contains(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME));
            assertFalse(environment.getPropertySources().contains(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME));
        }
    }
}
