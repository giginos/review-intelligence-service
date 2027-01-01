package de.aikanet.reviews.results;

import java.time.DateTimeException;
import java.util.Optional;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

import org.springframework.dao.DuplicateKeyException;

import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.precheck.CheckInput;

public final class AnalysisCommand {

    private AnalysisCommand() {
    }

    public static int run(String[] args, UnaryOperator<String> environment, Logger logger) {
        return run(args, environment, logger, AnalysisCommand::execute);
    }

    static int run(String[] args, UnaryOperator<String> environment, Logger logger, Operation operation) {
        Request request;
        try {
            request = "result".equals(args[0]) ? new Reopen(positiveId(args[1]))
                    : new Analyze(CheckInput.parse(args), "analyze-fresh".equals(args[0]));
        } catch (IllegalArgumentException | DateTimeException _) {
            logger.warning("Use analyze SNAPSHOT_ID AS_OF_DATE [MINIMUM] or result RESULT_ID.");
            return 2;
        }
        String url = environment.apply("ARI_DATABASE_URL");
        String credential = environment.apply("ARI_APP_PASSWORD");
        if (ApplicationDatabase.invalidConfiguration(url, credential)) {
            logger.warning("Application database configuration is required. Set ARI_DATABASE_URL and ARI_APP_PASSWORD.");
            return 2;
        }
        try {
            return operation.execute(request, url, credential)
                    .map(result -> report(result, request, logger)).orElseGet(() -> missing(request, logger));
        } catch (RuntimeException _) {
            logger.warning("Analysis result operation failed. Check database access, migration history and stored data.");
            return 1;
        }
    }

    private static long positiveId(String argument) {
        long id = Long.parseLong(argument);
        if (id < 1) {
            throw new IllegalArgumentException("Invalid result ID.");
        }
        return id;
    }

    private static Optional<StoredAnalysis> execute(Request request, String url, String credential) {
        try (var context = ApplicationDatabase.open(url, credential)) {
            return switch (request) {
                case Analyze(var input, var fresh) -> analyze(context.getBean(StandaloneAnalysis.class), input, fresh);
                case Reopen(var id) -> context.getBean(AnalysisResults.class).findById(id);
            };
        }
    }

    private static Optional<StoredAnalysis> analyze(StandaloneAnalysis service, CheckInput input, boolean fresh) {
        try {
            return service.analyze(input, fresh);
        } catch (DuplicateKeyException _) {
            // A concurrent compatible run may have committed the reusable result.
            return service.analyze(input, fresh);
        }
    }

    private static int report(StoredAnalysis result, Request request, Logger logger) {
        AnalysisReport.write(result, logger);
        return request instanceof Reopen ? 0 : result.state().exitCode();
    }

    private static int missing(Request request, Logger logger) {
        logger.warning(request instanceof Reopen ? "Result not found." : "Snapshot not found.");
        return 2;
    }

    @FunctionalInterface
    interface Operation {
        Optional<StoredAnalysis> execute(Request request, String url, String credential);
    }

    sealed interface Request permits Analyze, Reopen {
    }

    record Analyze(CheckInput input, boolean fresh) implements Request {
    }

    record Reopen(long id) implements Request {
    }
}
