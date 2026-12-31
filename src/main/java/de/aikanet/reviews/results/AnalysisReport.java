package de.aikanet.reviews.results;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.logging.Logger;
import java.util.stream.Collectors;

final class AnalysisReport {

    private AnalysisReport() {
    }

    static void write(StoredAnalysis result, Logger logger) {
        var references = references(result);
        var context = result.context();
        var scope = context.scope();
        var versions = context.versions();
        int analyzed = result.state() == StoredAnalysis.State.COMPLETED ? context.eligibleCount() : 0;
        logger.info("Result %d: status=%s eligible=%d analyzed=%d matched=%d shortfall=%d"
                .formatted(result.id(), status(result), context.eligibleCount(), analyzed,
                        result.matchedCount(), context.shortfall()));
        logger.info("Precheck %d: snapshot=%d minimum=%d as-of=%s mode=standalone company=%s type=%s language=%s source=%s"
                .formatted(context.precheckRunId(), context.snapshotId(), context.minimum(), context.asOfDate(),
                        scope.companyId(), scope.reviewType(), scope.language(), scope.sourceId()));
        logger.info("adapter=%s schema=%d processing=%d grouping=%d external-charge=0"
                .formatted(versions.adapter(), versions.schemaVersion(), versions.processingVersion(),
                        versions.groupingVersion()));
        logger.info(context.limitations());
        switch (result.state()) {
            case COMPLETED -> writeGroups(result, references, logger);
            case FAILED -> logger.info(result.failureReason());
            case BLOCKED -> logger.info("reason=INSUFFICIENT_ELIGIBLE_REVIEWS");
        }
    }

    private static String status(StoredAnalysis result) {
        return result.state() == StoredAnalysis.State.COMPLETED
                && result.groups().stream().noneMatch(group -> group.candidate() != null)
                ? "EMPTY" : result.state().name();
    }

    private static Map<String, List<Long>> references(StoredAnalysis result) {
        Map<String, List<Long>> references = result.evidence().stream().collect(Collectors.groupingBy(
                StoredAnalysis.Evidence::theme, Collectors.mapping(StoredAnalysis.Evidence::reviewId, Collectors.toList())));
        var themes = result.groups().stream().map(StoredAnalysis.Group::theme).collect(Collectors.toSet());
        long matched = result.evidence().stream().map(StoredAnalysis.Evidence::reviewId).distinct().count();
        if (!themes.equals(references.keySet()) || matched != result.matchedCount()
                || (result.state() != StoredAnalysis.State.COMPLETED && !themes.isEmpty())) {
            throw new IllegalStateException("Inconsistent stored evidence.");
        }
        return references;
    }

    private static void writeGroups(StoredAnalysis result, Map<String, List<Long>> references, Logger logger) {
        result.groups().stream().sorted(Comparator.comparing(StoredAnalysis.Group::theme))
                .forEach(group -> writeGroup(group, references.get(group.theme()).stream().sorted().toList(),
                        result.context(), logger));
    }

    private static void writeGroup(StoredAnalysis.Group group, List<Long> ids, StoredAnalysis.Context context,
                                   Logger logger) {
        logger.info("theme=%s supporting=%d denominator=%d reviews=%s"
                .formatted(group.theme(), ids.size(), context.eligibleCount(), ids));
        var candidate = group.candidate();
        if (candidate != null) {
            logger.info("Hypothesis: " + candidate.hypothesis());
            logger.info("Rationale: A fixture phrase matched in %d of %d eligible reviews in this snapshot."
                    .formatted(ids.size(), context.eligibleCount()));
            logger.info("KPI=%s | Validation action: %s | %s"
                    .formatted(candidate.kpi(), candidate.validationAction(), context.uncertainty()));
        }
    }
}
