package de.aikanet.reviews.retention;

import java.util.function.UnaryOperator;
import java.util.logging.Logger;

import org.springframework.dao.ConcurrencyFailureException;

import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.importing.EvidenceRevocation;

public final class RevocationCommand {

    private RevocationCommand() {
    }

    public static int run(String[] args, UnaryOperator<String> environment, Logger logger) {
        return run(args, environment, logger, RevocationCommand::execute);
    }

    static int run(String[] args, UnaryOperator<String> environment, Logger logger, Operation operation) {
        Request request;
        try {
            request = parse(args[1], args[2]);
        } catch (IllegalArgumentException _) {
            return invalidInput(logger);
        }
        return revoke(request, environment, logger, operation);
    }

    private static Request parse(String target, String value) {
        return switch (target) {
            case "review" -> new Review(value);
            case "snapshot" -> new Snapshot(Long.parseLong(value));
            case "invalid-snapshot" -> new InvalidSnapshot(Long.parseLong(value));
            default -> throw new IllegalArgumentException("Invalid revocation target.");
        };
    }

    private static int revoke(Request request, UnaryOperator<String> environment, Logger logger, Operation operation) {
        String url = environment.apply("ARI_DATABASE_URL");
        String credential = environment.apply("ARI_APP_PASSWORD");
        if (ApplicationDatabase.invalidConfiguration(url, credential)) {
            logger.warning("Application database configuration is required. Set ARI_DATABASE_URL and ARI_APP_PASSWORD.");
            return 2;
        }
        try {
            return report(request, operation.execute(request, url, credential), logger);
        } catch (ConcurrencyFailureException _) {
            logger.warning("Revocation conflicted with another transaction. Retry the same command.");
            return 75;
        } catch (RuntimeException _) {
            logger.warning("Revocation failed. Check database access and migration history.");
            return 1;
        }
    }

    private static boolean execute(Request request, String url, String credential) {
        try (var context = ApplicationDatabase.open(url, credential)) {
            return request.apply(context.getBean(EvidenceRevocation.class));
        }
    }

    private static int report(Request request, boolean revoked, Logger logger) {
        if (revoked) {
            logger.info(request instanceof InvalidSnapshot
                    ? "Inconsistent synthetic snapshot invalidated. Review records were retained."
                    : "Synthetic evidence revoked.");
            return 0;
        }
        logger.warning("Synthetic evidence unavailable.");
        return 2;
    }

    private static int invalidInput(Logger logger) {
        logger.warning("Use revoke review SOURCE_REVIEW_ID, revoke snapshot SNAPSHOT_ID, or revoke invalid-snapshot SNAPSHOT_ID.");
        return 2;
    }

    @FunctionalInterface
    interface Operation {
        boolean execute(Request request, String url, String credential);
    }

    sealed interface Request permits Review, Snapshot, InvalidSnapshot {
        boolean apply(EvidenceRevocation revocation);
    }

    record Review(String sourceReviewId) implements Request {
        Review {
            if (!EvidenceRevocation.validSourceReviewId(sourceReviewId)) {
                throw new IllegalArgumentException("Invalid source review ID.");
            }
        }

        @Override
        public boolean apply(EvidenceRevocation revocation) {
            return revocation.revokeReview(sourceReviewId);
        }
    }

    record Snapshot(long id) implements Request {
        Snapshot {
            if (id < 1) {
                throw new IllegalArgumentException("Invalid snapshot ID.");
            }
        }

        @Override
        public boolean apply(EvidenceRevocation revocation) {
            return revocation.revokeSnapshot(id);
        }
    }

    record InvalidSnapshot(long id) implements Request {
        InvalidSnapshot {
            if (id < 1) {
                throw new IllegalArgumentException("Invalid snapshot ID.");
            }
        }

        @Override
        public boolean apply(EvidenceRevocation revocation) {
            return revocation.invalidateMisattributedSnapshot(id);
        }
    }
}
