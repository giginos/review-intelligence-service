package de.aikanet.reviews.results;

import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;

import de.aikanet.reviews.extraction.Extractor.Usage;
import de.aikanet.reviews.importing.SnapshotEvidence.Scope;

@Service
public class StoredResultReader {

    private final AnalysisResults results;

    StoredResultReader(AnalysisResults results) {
        this.results = results;
    }

    public Optional<Result> find(long id) {
        return results.findById(id).map(StoredResultReader::toResult);
    }

    static Result toResult(StoredAnalysis result) {
        AnalysisReport.references(result);
        var context = result.context();
        var run = new Run(Long.toString(context.snapshotId()), Long.toString(context.precheckRunId()),
                context.asOfDate(), context.scope(), versions(context.versions()), context.usage());
        var coverage = new Coverage(context.minimum(), context.eligibleCount(), AnalysisReport.analyzedCount(result),
                result.matchedCount(), context.shortfall());
        var groups = result.groups().stream().sorted(Comparator.comparing(StoredAnalysis.Group::theme))
                .map(group -> toGroup(group, result)).toList();
        String reason = result.state() == StoredAnalysis.State.BLOCKED
                ? "Insufficient eligible reviews." : result.failureReason();
        return new Result(Long.toString(result.id()), AnalysisReport.status(result), reason, run, coverage,
                context.limitations(), context.uncertainty(), groups);
    }

    private static Versions versions(StoredAnalysis.Versions versions) {
        return new Versions(versions.adapter(), versions.schemaVersion(), versions.processingVersion(),
                versions.groupingVersion());
    }

    private static Group toGroup(StoredAnalysis.Group group, StoredAnalysis result) {
        var evidence = result.evidence().stream().filter(item -> item.theme().equals(group.theme()))
                .sorted(Comparator.comparingLong(StoredAnalysis.Evidence::reviewId))
                .map(item -> new Evidence(Long.toString(item.reviewId()), item.excerpt(), item.requestExcerpt()))
                .toList();
        var candidate = group.candidate();
        var hypothesis = candidate == null ? null
                : new Hypothesis(candidate.hypothesis(), candidate.kpi(), candidate.validationAction());
        return new Group(group.theme(), hypothesis, evidence);
    }

    public record Result(String id, String status, String reason, Run run, Coverage coverage, String limitations,
                         String uncertainty, List<Group> groups) {
    }

    public record Run(String snapshotId, String precheckRunId, LocalDate asOfDate, Scope scope, Versions versions,
                      Usage usage) {
    }

    public record Versions(String adapter, int schemaVersion, int processingVersion, int groupingVersion) {
    }

    public record Coverage(int minimum, int eligible, int analyzed, long matched, int shortfall) {
    }

    public record Group(String theme, Hypothesis hypothesis, List<Evidence> evidence) {
    }

    public record Hypothesis(String text, String kpi, String validationAction) {
    }

    public record Evidence(String reviewId, String excerpt, String requestExcerpt) {
    }
}
