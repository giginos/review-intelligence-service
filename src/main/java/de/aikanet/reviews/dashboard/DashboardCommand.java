package de.aikanet.reviews.dashboard;

import java.util.Map;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

import org.springframework.boot.web.server.servlet.context.AnnotationConfigServletWebServerApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.core.env.StandardEnvironment;

import de.aikanet.reviews.ApplicationConfiguration;
import de.aikanet.reviews.importing.ApplicationDatabase;

public final class DashboardCommand {

    static final int PORT = 8080;
    private static final String ROLE = "ari_viewer";

    private DashboardCommand() {
    }

    public static int run(String[] args, UnaryOperator<String> environment, Logger logger) {
        return run(args, environment, logger, DashboardCommand::open);
    }

    static int run(String[] args, UnaryOperator<String> environment, Logger logger, Launcher launcher) {
        boolean container = args.length == 2 && "--container".equals(args[1]);
        if (args.length != 1 && !container) {
            logger.warning("Unsupported dashboard arguments. Use --help.");
            return 2;
        }
        String url = environment.apply("ARI_DATABASE_URL");
        String credential = environment.apply("ARI_DASHBOARD_PASSWORD");
        if (ApplicationDatabase.invalidConfiguration(url, credential)) {
            logger.warning("Dashboard requires ARI_DATABASE_URL and ARI_DASHBOARD_PASSWORD.");
            return 2;
        }
        return start(new Access(url, credential, container), logger, launcher);
    }

    private static int start(Access access, Logger logger, Launcher launcher) {
        try {
            launcher.open(access);
            logger.info("Dashboard ready at http://127.0.0.1:" + PORT + "/");
            return 0;
        } catch (RuntimeException _) {
            logger.warning("Dashboard could not start. Check database access, migration history and port 8080.");
            return 1;
        }
    }

    private static void open(Access access) {
        ApplicationDatabase.validate(access.url(), ROLE, access.credential());
        var context = new AnnotationConfigServletWebServerApplicationContext();
        try {
            configure(context, access);
            context.refresh();
            context.registerShutdownHook();
        } catch (RuntimeException failure) {
            context.close();
            throw failure;
        }
    }

    static void configure(AnnotationConfigServletWebServerApplicationContext context, Access access) {
        var properties = context.getEnvironment().getPropertySources();
        properties.remove(StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME);
        properties.remove(StandardEnvironment.SYSTEM_PROPERTIES_PROPERTY_SOURCE_NAME);
        properties.addFirst(new MapPropertySource("ariDashboard", properties(access)));
        context.register(ApplicationConfiguration.class);
    }

    private static Map<String, Object> properties(Access access) {
        return Map.ofEntries(
                Map.entry("spring.datasource.url", access.url()),
                Map.entry("spring.datasource.username", ROLE),
                Map.entry("spring.datasource.password", access.credential()),
                Map.entry("spring.flyway.enabled", false),
                Map.entry("spring.web.resources.add-mappings", false),
                Map.entry("server.address", access.container() ? "0.0.0.0" : "127.0.0.1"),
                Map.entry("server.port", PORT),
                Map.entry("server.forward-headers-strategy", "none"),
                Map.entry("server.tomcat.connection-timeout", "5s"));
    }

    @FunctionalInterface
    interface Launcher {
        void open(Access access);
    }

    record Access(String url, String credential, boolean container) {

        @Override
        public String toString() {
            return "Dashboard database access";
        }
    }
}
