package de.aikanet.reviews.extraction;

import java.time.DateTimeException;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.precheck.CheckInput;
import de.aikanet.reviews.precheck.PrecheckService;

public final class ExtractionCommand {

    private ExtractionCommand() {
    }

    public static int run(String[] args, UnaryOperator<String> environment, Logger logger) {
        return run(args, environment, logger, ExtractionCommand::extract);
    }

    static int run(String[] args, UnaryOperator<String> environment, Logger logger, Operation operation) {
        CheckInput input;
        try {
            input = CheckInput.parse(args);
        } catch (IllegalArgumentException | DateTimeException _) {
            logger.warning("Usage: extract SNAPSHOT_ID AS_OF_DATE [MINIMUM]. Use positive integers and YYYY-MM-DD.");
            return 2;
        }
        String url = environment.apply("ARI_DATABASE_URL");
        String credential = environment.apply("ARI_APP_PASSWORD");
        if (ApplicationDatabase.invalidConfiguration(url, credential)) {
            logger.warning("Application database configuration is required. Set ARI_DATABASE_URL and ARI_APP_PASSWORD.");
            return 2;
        }
        try {
            return operation.extract(input, url, credential).map(result -> writeResult(result, input.snapshotId(), logger))
                    .orElseGet(() -> missingSnapshot(logger));
        } catch (Extractor.Failure failure) {
            logger.warning(failure.getMessage());
            return 1;
        } catch (RuntimeException _) {
            logger.warning("Extraction failed. Check application database access, migration history and snapshot integrity.");
            return 1;
        }
    }

    private static Optional<Extractor.Result> extract(CheckInput input, String url, String credential) {
        Optional<PrecheckService.Selection> selection;
        try (var context = ApplicationDatabase.open(url, credential)) {
            selection = context.getBean(PrecheckService.class).selectForExtraction(input);
        }
        return selection.map(new Extractor(new DeterministicAdapter())::extract);
    }

    private static int writeResult(Extractor.Result result, long snapshotId, Logger logger) {
        if (result.shortfall() > 0) {
            logger.info("Run %d: snapshot=%d status=BLOCKED shortfall=%d"
                    .formatted(result.runId(), snapshotId, result.shortfall()));
            return 3;
        }
        logger.info("Run %d: snapshot=%d status=EXTRACTED eligible=%d needs=%d adapter=%s schema=%d processing=%d"
                .formatted(result.runId(), snapshotId, result.eligibleCount(), result.needs().size(),
                        DeterministicAdapter.VERSION, NeedResponse.SCHEMA_VERSION, Extractor.PROCESSING_VERSION));
        result.needs().forEach(need -> logger.info("need review=%d theme=%s".formatted(need.reviewId(), need.theme())));
        return 0;
    }

    private static int missingSnapshot(Logger logger) {
        logger.warning("Snapshot not found. Use an ID returned by import.");
        return 2;
    }

    @FunctionalInterface
    interface Operation {
        Optional<Extractor.Result> extract(CheckInput input, String url, String credential);
    }
}
