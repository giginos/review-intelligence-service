package de.aikanet.reviews;

import java.util.logging.Logger;

import de.aikanet.reviews.comparison.ComparisonCommand;
import de.aikanet.reviews.dashboard.DashboardCommand;
import de.aikanet.reviews.extraction.ExtractionCommand;
import de.aikanet.reviews.importing.ImportCommand;
import de.aikanet.reviews.importing.MigrationCommand;
import de.aikanet.reviews.importing.SyntheticCohort;
import de.aikanet.reviews.precheck.PrecheckCommand;
import de.aikanet.reviews.results.AnalysisCommand;
import de.aikanet.reviews.retention.RevocationCommand;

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
        if ("dashboard".equals(args[0])) {
            return DashboardCommand.run(args, System::getenv, logger);
        }
        if ("compare".equals(args[0]) || "comparison".equals(args[0])) {
            return ComparisonCommand.run(args, System::getenv, logger);
        }
        return command(args, logger);
    }

    private static int command(String[] args, Logger logger) {
        return switch (args[0]) {
            case "import", "import-comparator" -> importReviews(args, logger);
            case "precheck", "extract", "analyze", "analyze-fresh" -> snapshotCommand(args, logger);
            case "result", "revoke" -> storedEvidenceCommand(args, logger);
            case null, default -> singleArgument(args, logger);
        };
    }

    private static int importReviews(String[] args, Logger logger) {
        var cohort = "import".equals(args[0]) ? SyntheticCohort.TARGET : SyntheticCohort.COMPARATOR;
        return args.length == 2 ? ImportCommand.run(args[1], System::getenv, logger, cohort) : unsupported(logger);
    }

    private static int storedEvidenceCommand(String[] args, Logger logger) {
        return "result".equals(args[0]) ? reopenResult(args, logger) : revoke(args, logger);
    }

    private static int reopenResult(String[] args, Logger logger) {
        return args.length == 2 ? AnalysisCommand.run(args, System::getenv, logger) : unsupported(logger);
    }

    private static int revoke(String[] args, Logger logger) {
        return args.length == 3 ? RevocationCommand.run(args, System::getenv, logger) : unsupported(logger);
    }

    private static int snapshotCommand(String[] args, Logger logger) {
        if (args.length != 3 && args.length != 4) {
            return unsupported(logger);
        }
        return switch (args[0]) {
            case "precheck" -> PrecheckCommand.run(args, System::getenv, logger);
            case "extract" -> ExtractionCommand.run(args, System::getenv, logger);
            default -> AnalysisCommand.run(args, System::getenv, logger);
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
        logger.info("  analyze SNAPSHOT_ID AS_OF_DATE [MINIMUM]  Run and store standalone synthetic analysis.");
        logger.info("  analyze-fresh SNAPSHOT_ID AS_OF_DATE [MINIMUM]  Recompute for evaluation.");
        logger.info("  result RESULT_ID  Reopen a stored analysis result.");
        logger.info("  import-comparator FILE  Import synthetic merchant reviews for the configured comparator.");
        logger.info("  compare TARGET_ID COMPARATOR_ID AS_OF_DATE [MINIMUM]  Store a comparable synthetic analysis.");
        logger.info("  comparison RESULT_ID  Reopen a stored synthetic comparison.");
        logger.info("  dashboard  Serve stored results on http://127.0.0.1:8080.");
        logger.info("  revoke review SOURCE_REVIEW_ID  Remove a synthetic review and dependent results.");
        logger.info("  revoke snapshot SNAPSHOT_ID  Remove the snapshot's synthetic reviews and dependent results.");
        logger.info("  revoke invalid-snapshot SNAPSHOT_ID  Invalidate a misattributed snapshot and keep review records.");
        return 0;
    }

    private static int unsupported(Logger logger) {
        logger.warning("Unsupported arguments. Use --help.");
        return 2;
    }
}
