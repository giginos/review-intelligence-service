package de.aikanet.reviews.comparison;

import java.time.DateTimeException;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.function.UnaryOperator;
import java.util.logging.Logger;

import org.springframework.context.ApplicationContext;

import de.aikanet.reviews.importing.ApplicationDatabase;
import de.aikanet.reviews.precheck.CheckInput;

public final class ComparisonCommand {

    private ComparisonCommand() {
    }

    public static int run(String[] args, UnaryOperator<String> environment, Logger logger) {
        Operation operation;
        try {
            operation = parse(args);
        } catch (IllegalArgumentException | DateTimeException _) {
            logger.warning("Use compare TARGET_ID COMPARATOR_ID AS_OF_DATE [MINIMUM] or comparison RESULT_ID.");
            return 2;
        }
        String url = environment.apply("ARI_DATABASE_URL");
        String credential = environment.apply("ARI_APP_PASSWORD");
        if (ApplicationDatabase.invalidConfiguration(url, credential)) {
            logger.warning("Comparison requires ARI_DATABASE_URL and ARI_APP_PASSWORD.");
            return 2;
        }
        return execute(operation, url, credential, logger);
    }

    private static Operation parse(String[] args) {
        if ("compare".equals(args[0])) {
            return new Compare(ComparisonInput.parse(args));
        }
        if ("comparison".equals(args[0]) && args.length == 2) {
            return new Reopen(CheckInput.parseSnapshotId(args[1]));
        }
        throw new IllegalArgumentException("Unsupported comparison arguments.");
    }

    private static int execute(Operation operation, String url, String credential, Logger logger) {
        try (var context = ApplicationDatabase.open(url, credential)) {
            var result = operation.execute(context);
            if (result.isEmpty()) {
                logger.warning("Comparison snapshot or stored result unavailable.");
                return 2;
            }
            var stored = result.orElseThrow();
            write(stored, logger);
            return operation instanceof Reopen ? 0 : exitCode(stored.report().status());
        } catch (RuntimeException _) {
            logger.warning("Comparison could not complete. Check database access, migration history and stored data.");
            return 1;
        }
    }

    private static int exitCode(ComparisonReport.Status status) {
        return switch (status) {
            case COMPLETED -> 0;
            case BLOCKED -> 3;
            case FAILED -> 1;
        };
    }

    static void write(ComparisonResults.Result result, Logger logger) {
        var report = result.report();
        logger.info(String.format(Locale.ROOT, "Comparison %s: status=%s as-of=%s minimum=%d", result.id(),
                report.status(), report.asOfDate(), report.minimum()));
        if (report.reason() != null) {
            logger.info("Reason: " + report.reason());
        }
        if (report.period() != null) {
            logger.info("Shared publication period: " + report.period().from() + " through " + report.period().through());
        }
        if (report.relationship() != null) {
            logger.info(report.relationship());
        }
        logger.info(report.limitations());
        logger.info(String.format(Locale.ROOT, "policy=%d adapter=%s schema=%d processing=%d grouping=%d external-charge=0",
                report.versions().policy(), report.versions().extraction().adapter(), report.versions().extraction().schema(),
                report.versions().extraction().processing(), report.versions().grouping()));
        writeCohort("Target", report.target(), logger);
        writeCohort("Comparator", report.comparator(), logger);
        report.themes().forEach(theme -> writeTheme(theme, logger));
    }

    private static void writeCohort(String role, ComparisonReport.Cohort cohort, Logger logger) {
        var scope = cohort.scope();
        logger.info(String.format(Locale.ROOT,
                "%s %s: snapshot=%s source=%s type=%s language=%s raw=%d retained=%d outside-period=%s eligible=%d shortfall=%d",
                role, scope.companyId(), cohort.snapshotId(), Objects.toString(scope.sourceId(), "mixed or unavailable"),
                scope.reviewType(), scope.language(), cohort.raw(), cohort.retained(),
                Objects.toString(cohort.outsidePeriod(), "unavailable"), cohort.eligible(), cohort.shortfall()));
        logger.info("Import exclusions=" + counts(cohort.exclusions()) + " ages=" + counts(cohort.ages()));
        var distribution = cohort.distribution();
        if (distribution == null) {
            logger.info("Retained scope distributions unavailable.");
            return;
        }
        logger.info("Retained sources=" + counts(distribution.sources()) + " companies=" + counts(distribution.companies())
                + " review-types=" + counts(distribution.reviewTypes()) + " languages=" + counts(distribution.languages()));
    }

    private static String counts(Map<String, Integer> counts) {
        return counts == null ? "unavailable" : new TreeMap<>(counts).toString();
    }

    private static void writeTheme(ComparisonReport.Theme theme, Logger logger) {
        logger.info("Theme: " + theme.name());
        writeSide("Target", theme.target(), logger);
        writeSide("Comparator", theme.comparator(), logger);
        writeRoundedRateNote(theme, logger);
        if (theme.hypothesis() != null) {
            var candidate = theme.hypothesis();
            var support = theme.target().evidence().stream().filter(ComparisonReport.Evidence::supportingRequest)
                    .map(ComparisonReport.Evidence::reviewId).toList();
            logger.info("Unverified hypothesis: " + candidate.hypothesis() + " Supporting reviews: " + support);
            logger.info("KPI=" + candidate.kpi() + " | Validation action: " + candidate.validationAction());
        }
    }

    private static void writeRoundedRateNote(ComparisonReport.Theme theme, Logger logger) {
        int order = theme.target().compareRate(theme.comparator());
        if (order != 0 && theme.target().percent().compareTo(theme.comparator().percent()) == 0) {
            String higher = order > 0 ? "Target" : "Comparator";
            logger.info("Rounded rates match. " + higher + " has the higher exact rate.");
        }
    }

    private static void writeSide(String role, ComparisonReport.Side side, Logger logger) {
        logger.info(String.format(Locale.ROOT, "%s %d/%d (%s%%) reviews=%s", role, side.matched(), side.eligible(),
                side.percent().toPlainString(), side.evidence().stream().map(ComparisonReport.Evidence::reviewId).toList()));
    }

    private sealed interface Operation permits Compare, Reopen {
        Optional<ComparisonResults.Result> execute(ApplicationContext context);
    }

    private record Compare(ComparisonInput input) implements Operation {
        @Override
        public Optional<ComparisonResults.Result> execute(ApplicationContext context) {
            return context.getBean(ComparisonAnalysis.class).compare(input);
        }
    }

    private record Reopen(long id) implements Operation {
        @Override
        public Optional<ComparisonResults.Result> execute(ApplicationContext context) {
            return context.getBean(ComparisonResults.class).find(id);
        }
    }
}
