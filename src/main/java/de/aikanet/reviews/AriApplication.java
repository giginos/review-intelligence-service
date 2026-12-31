package de.aikanet.reviews;

import java.util.logging.Logger;

import de.aikanet.reviews.extraction.ExtractionCommand;
import de.aikanet.reviews.importing.ImportCommand;
import de.aikanet.reviews.importing.MigrationCommand;
import de.aikanet.reviews.precheck.PrecheckCommand;

public class AriApplication {

    private static final Logger LOGGER = Logger.getLogger(AriApplication.class.getName());

    public static void main(String[] args) {
        int exitCode = run(args, LOGGER);
        if (exitCode != 0) {
            System.exit(exitCode);
        }
    }

    static int run(String[] args, Logger logger) {
        if (args.length == 0) {
            return showHelp(logger);
        }
        return switch (args[0]) {
            case "import" -> importReviews(args, logger);
            case "precheck", "extract" -> snapshotCommand(args, logger);
            case null, default -> singleArgument(args, logger);
        };
    }

    private static int importReviews(String[] args, Logger logger) {
        return args.length == 2 ? ImportCommand.run(args[1], System::getenv, logger) : unsupported(logger);
    }

    private static int snapshotCommand(String[] args, Logger logger) {
        return switch (args.length) {
            case 3, 4 -> "precheck".equals(args[0]) ? PrecheckCommand.run(args, System::getenv, logger)
                    : ExtractionCommand.run(args, System::getenv, logger);
            default -> unsupported(logger);
        };
    }

    private static int singleArgument(String[] args, Logger logger) {
        if (args.length != 1) {
            return unsupported(logger);
        }
        return switch (args[0]) {
            case "--help" -> showHelp(logger);
            case "migrate" -> MigrationCommand.run(System::getenv, logger);
            case null, default -> unsupported(logger);
        };
    }

    private static int showHelp(Logger logger) {
        logger.info("Aikanet Review Intelligence (ARI)");
        logger.info("");
        logger.info("Usage: java -jar review-intelligence.jar COMMAND [ARGUMENTS]");
        logger.info("  --help   Show this help and exit.");
        logger.info("  migrate  Apply and validate migrations on the selected PostgreSQL database.");
        logger.info("  import FILE  Import synthetic JSON into the configured database.");
        logger.info("  precheck SNAPSHOT_ID AS_OF_DATE [MINIMUM]  Check standalone analysis eligibility.");
        logger.info("  extract SNAPSHOT_ID AS_OF_DATE [MINIMUM]  Extract structured needs with the synthetic adapter.");
        return 0;
    }

    private static int unsupported(Logger logger) {
        logger.warning("Unsupported arguments. Use --help.");
        return 2;
    }
}
