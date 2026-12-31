package de.aikanet.reviews.precheck;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.aikanet.reviews.importing.SnapshotCatalog;

@Service
class PrecheckService {

    private final SnapshotCatalog snapshots;
    private final PrecheckRunRepository runs;

    PrecheckService(SnapshotCatalog snapshots, PrecheckRunRepository runs) {
        this.snapshots = snapshots;
        this.runs = runs;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Optional<Report> check(CheckInput input) {
        return snapshots.find(input.snapshotId()).map(snapshot -> {
            Eligibility eligibility = Eligibility.evaluate(snapshot, input);
            var run = runs.save(new PrecheckRun(null, snapshot.id(), input.minimum(), input.asOfDate()));
            return new Report(run, eligibility);
        });
    }

    record Report(PrecheckRun run, Eligibility eligibility) {
    }
}
