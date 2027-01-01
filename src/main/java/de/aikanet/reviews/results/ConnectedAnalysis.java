package de.aikanet.reviews.results;

import java.util.Optional;

import org.springframework.data.annotation.Id;
import org.springframework.data.jdbc.core.JdbcAggregateOperations;
import org.springframework.data.relational.core.mapping.Table;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.aikanet.reviews.extraction.Extractor;
import de.aikanet.reviews.importing.SnapshotCatalog;
import de.aikanet.reviews.inference.InferenceConnector;
import de.aikanet.reviews.precheck.CheckInput;

@Service
class ConnectedAnalysis {

    private final StandaloneAnalysis analysis;
    private final SnapshotCatalog snapshots;
    private final JdbcAggregateOperations aggregates;

    ConnectedAnalysis(StandaloneAnalysis analysis, SnapshotCatalog snapshots, JdbcAggregateOperations aggregates) {
        this.analysis = analysis;
        this.snapshots = snapshots;
        this.aggregates = aggregates;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Optional<StoredAnalysis> analyze(CheckInput input, boolean fresh, InferenceConnector connector) {
        long snapshotId = input.snapshotId();
        if (!snapshots.exists(snapshotId)) {
            return Optional.empty();
        }
        // A concurrent insert waits for this transaction. Its subsequent cache read sees our committed result.
        aggregates.insert(new Claim(snapshotId));
        var result = analysis.analyze(input, fresh, Extractor.using(connector));
        aggregates.deleteById(snapshotId, Claim.class);
        return result;
    }

    @Table(name = "analysis_connector_claim", schema = "ari")
    record Claim(@Id Long snapshotId) {
    }
}
