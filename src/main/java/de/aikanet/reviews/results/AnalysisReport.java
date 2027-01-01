package de.aikanet.reviews.results;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.logging.Logger;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class AnalysisReport {

    private AnalysisReport() {
    }

    static void write(StoredAnalysis result, Logger logger) {
        var references = references(result);
        var context = result.context();
        var scope = context.scope();
        var versions = context.versions();
        logger.info(String.format(Locale.ROOT, "Result %d: status=%s eligible=%d analyzed=%d matched=%d shortfall=%d",
                result.id(), status(result), context.eligibleCount(), analyzedCount(result), result.matchedCount(),
                context.shortfall()));
        logger.info(String.format(Locale.ROOT,
                "Precheck %d: snapshot=%d minimum=%d as-of=%s mode=standalone company=%s type=%s language=%s source=%s",
                context.precheckRunId(), context.snapshotId(), context.minimum(), context.asOfDate(),
                scope.companyId(), scope.reviewType(), scope.language(), scope.sourceId()));
        logger.info(String.format(Locale.ROOT, "adapter=%s schema=%d processing=%d grouping=%d external-charge=0",
                versions.adapter(), versions.schemaVersion(), versions.processingVersion(), versions.groupingVersion()));
        var usage = context.usage();
        if (usage != null) {
            logger.info(String.format(Locale.ROOT, "Loopback attempts=%d input-tokens=%s output-tokens=%s", usage.requests(),
                    Objects.toString(usage.inputTokens(), "unknown"), Objects.toString(usage.outputTokens(), "unknown")));
        }
        logger.info(context.limitations());
        switch (result.state()) {
            case COMPLETED -> writeGroups(result, references, logger);
            case FAILED -> logger.info(result.failureReason());
            case BLOCKED -> logger.info("reason=INSUFFICIENT_ELIGIBLE_REVIEWS");
        }
    }

    static int analyzedCount(StoredAnalysis result) {
        return result.state() == StoredAnalysis.State.COMPLETED ? result.context().eligibleCount() : 0;
    }

    static String status(StoredAnalysis result) {
        return result.state() == StoredAnalysis.State.COMPLETED
                && result.groups().stream().noneMatch(group -> group.candidate() != null)
                ? "EMPTY" : result.state().name();
    }

    static References references(StoredAnalysis result) {
        var all = byTheme(result.evidence().stream());
        var themes = result.groups().stream().map(StoredAnalysis.Group::theme).collect(Collectors.toSet());
        long matched = result.evidence().stream().map(StoredAnalysis.Evidence::reviewId).distinct().count();
        if (!themes.equals(all.keySet()) || matched != result.matchedCount()
                || (result.state() != StoredAnalysis.State.COMPLETED && !themes.isEmpty())) {
            throw new IllegalStateException("Inconsistent stored evidence.");
        }
        var requests = byTheme(result.evidence().stream().filter(evidence -> evidence.requestExcerpt() != null));
        requireCandidateReferences(result, requests);
        return new References(all, requests);
    }

    private static void requireCandidateReferences(StoredAnalysis result, Map<String, List<Long>> requests) {
        var themes = result.groups().stream().filter(group -> group.candidate() != null)
                .map(StoredAnalysis.Group::theme).collect(Collectors.toSet());
        if (!themes.equals(requests.keySet())) {
            throw new IllegalStateException("Inconsistent stored candidate evidence.");
        }
    }

    private static Map<String, List<Long>> byTheme(Stream<StoredAnalysis.Evidence> evidence) {
        return evidence.collect(Collectors.groupingBy(StoredAnalysis.Evidence::theme,
                Collectors.mapping(StoredAnalysis.Evidence::reviewId, Collectors.toList())));
    }

    private static void writeGroups(StoredAnalysis result, References references, Logger logger) {
        result.groups().stream().sorted(Comparator.comparing(StoredAnalysis.Group::theme))
                .forEach(group -> writeGroup(group, references, result.context(), logger));
    }

    private static void writeGroup(StoredAnalysis.Group group, References references, StoredAnalysis.Context context,
                                   Logger logger) {
        var ids = references.all().get(group.theme()).stream().sorted().toList();
        logger.info(String.format(Locale.ROOT, "theme=%s supporting=%d denominator=%d reviews=%s",
                group.theme(), ids.size(), context.eligibleCount(), ids));
        var candidate = group.candidate();
        if (candidate != null) {
            logger.info("Hypothesis: " + candidate.hypothesis());
            var requests = references.requests().get(group.theme()).stream().sorted().toList();
            logger.info("Rationale: Explicit fixture requests in reviews %s support the candidate in this snapshot."
                    .formatted(requests));
            logger.info("KPI=%s | Validation action: %s | %s"
                    .formatted(candidate.kpi(), candidate.validationAction(), context.uncertainty()));
        }
    }

    record References(Map<String, List<Long>> all, Map<String, List<Long>> requests) {
    }
}
