package de.aikanet.reviews;

import java.util.logging.Logger;

import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class AriApplication {

    private static final Logger LOGGER = Logger.getLogger(AriApplication.class.getName());

    public static void main(String[] args) {
        int exitCode = run(args, LOGGER);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, Logger logger) {
        if (args.length == 0 || (args.length == 1 && "--help".equals(args[0]))) {
            logger.info("Aikanet Review Intelligence (ARI)");
            logger.info("");
            logger.info("Usage: java -jar review-intelligence.jar [--help | migrate | import FILE]");
            logger.info("  --help   Show this help and exit.");
            logger.info("  migrate  Apply and validate migrations on the selected PostgreSQL database.");
            logger.info("  import FILE  Import synthetic JSON into the configured database.");
            return 0;
        }
        if (args.length == 1 && "migrate".equals(args[0])) {
            return MigrationCommand.run(System::getenv, logger);
        }
        if (args.length == 2 && "import".equals(args[0])) {
            return ImportCommand.run(args[1], System::getenv, logger);
        }
        logger.warning("Unsupported arguments. Use --help.");
        return 2;
    }
}
