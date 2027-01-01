package de.aikanet.reviews.results;

import java.time.LocalDate;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.data.annotation.Id;
import org.springframework.data.relational.core.mapping.Embedded;
import org.springframework.data.relational.core.mapping.MappedCollection;
import org.springframework.data.relational.core.mapping.Table;

import de.aikanet.reviews.extraction.Extractor.Usage;
import de.aikanet.reviews.importing.SnapshotEvidence.Scope;

@Table(name = "analysis_result", schema = "ari")
record StoredAnalysis(@Id Long id, @Embedded(onEmpty = Embedded.OnEmpty.USE_EMPTY) Context context,
                      State state, String failureReason, long matchedCount, String reuseKey,
                      @MappedCollection(idColumn = "result_id") Set<Group> groups,
                      @MappedCollection(idColumn = "result_id") Set<Evidence> evidence) {

    static StoredAnalysis completed(Context context, EvidenceGrouping.Grouped grouped, String reuseKey) {
        var groups = grouped.groups().stream().map(group -> new Group(group.theme(), group.candidate()))
                .collect(Collectors.toUnmodifiableSet());
        var evidence = grouped.groups().stream().flatMap(group -> group.evidence().stream()
                .map(need -> new Evidence(context.snapshotId(), need.reviewId(), need.theme(), need.excerpt(),
                        group.requests().get(need.reviewId()))))
                .collect(Collectors.toUnmodifiableSet());
        return new StoredAnalysis(null, context, State.COMPLETED, null, grouped.matchedCount(), reuseKey,
                groups, evidence);
    }

    static StoredAnalysis stopped(Context context, State state, String reason) {
        return new StoredAnalysis(null, context, state, reason, 0, null, Set.of(), Set.of());
    }

    enum State {
        COMPLETED(0), BLOCKED(3), FAILED(1);

        private final int exitCode;

        State(int exitCode) {
            this.exitCode = exitCode;
        }

        int exitCode() {
            return exitCode;
        }
    }

    record Context(long precheckRunId, long snapshotId, int minimum, LocalDate asOfDate, int eligibleCount,
                   int shortfall, @Embedded(onEmpty = Embedded.OnEmpty.USE_EMPTY) Scope scope,
                   @Embedded(onEmpty = Embedded.OnEmpty.USE_EMPTY) Versions versions,
                   String limitations, String uncertainty,
                   @Embedded(onEmpty = Embedded.OnEmpty.USE_NULL, prefix = "inference_") Usage usage) {
    }

    record Versions(String adapter, int schemaVersion, int processingVersion, int groupingVersion) {
    }

    @Table(name = "analysis_group", schema = "ari")
    record Group(String theme, @Embedded(onEmpty = Embedded.OnEmpty.USE_NULL) EvidenceGrouping.Candidate candidate) {
    }

    @Table(name = "analysis_evidence", schema = "ari")
    record Evidence(long snapshotId, long reviewId, String theme, String excerpt, String requestExcerpt) {
    }
}
