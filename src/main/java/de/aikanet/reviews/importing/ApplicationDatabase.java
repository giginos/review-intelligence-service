package de.aikanet.reviews.importing;

import java.util.Map;

import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import de.aikanet.reviews.ApplicationConfiguration;

public final class ApplicationDatabase {

    private static final String ROLE = "ari_app";

    private ApplicationDatabase() {
    }

    public static boolean invalidConfiguration(String url, String credential) {
        return MigrationCommand.invalidDatabaseConfiguration(url, credential);
    }

    public static void validate(String url, String role, String credential) {
        MigrationCommand.flyway(url, role, credential).validate();
    }

    public static AnnotationConfigApplicationContext open(String url, String credential) {
        validate(url, ROLE, credential);
        var context = new AnnotationConfigApplicationContext();
        try {
            var properties = context.getEnvironment().getPropertySources();
            properties.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
            properties.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
            properties.addFirst(new MapPropertySource("ariDatabase", Map.of(
                    "spring.datasource.url", url,
                    "spring.datasource.username", ROLE,
                    "spring.datasource.password", credential,
                    "spring.flyway.enabled", "false")));
            context.register(ApplicationConfiguration.class);
            context.refresh();
            return context;
        } catch (RuntimeException failure) {
            context.close();
            throw failure;
        }
    }
}
