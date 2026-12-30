package de.aikanet.reviews;

import java.util.logging.Logger;

import de.aikanet.reviews.importing.ImportCommand;
import de.aikanet.reviews.importing.MigrationCommand;

public class AriApplication {

    private static final Logger LOGGER = Logger.getLogger(AriApplication.class.getName());

    public static void main(String[] args) {
        int exitCode = run(args, LOGGER);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, Logger logger) {
        return switch (args.length) {
            case 0 -> showHelp(logger);
            case 1 -> singleArgument(args[0], logger);
            case 2 -> "import".equals(args[0])
                    ? ImportCommand.run(args[1], System::getenv, logger) : unsupported(logger);
            default -> unsupported(logger);
        };
    }

    private static int singleArgument(String argument, Logger logger) {
        return switch (argument) {
            case "--help" -> showHelp(logger);
            case "migrate" -> MigrationCommand.run(System::getenv, logger);
            case null, default -> unsupported(logger);
        };
    }

    private static int showHelp(Logger logger) {
        logger.info("Aikanet Review Intelligence (ARI)");
        logger.info("");
        logger.info("Usage: java -jar review-intelligence.jar [--help | migrate | import FILE]");
        logger.info("  --help   Show this help and exit.");
        logger.info("  migrate  Apply and validate migrations on the selected PostgreSQL database.");
        logger.info("  import FILE  Import synthetic JSON into the configured database.");
        return 0;
    }

    private static int unsupported(Logger logger) {
        logger.warning("Unsupported arguments. Use --help.");
        return 2;
    }
}
