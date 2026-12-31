package de.aikanet.reviews.precheck;

import java.util.List;
import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.aikanet.reviews.importing.SnapshotCatalog;
import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;

@Service
public class PrecheckService {

    private final SnapshotCatalog snapshots;
    private final PrecheckRunRepository runs;

    PrecheckService(SnapshotCatalog snapshots, PrecheckRunRepository runs) {
        this.snapshots = snapshots;
        this.runs = runs;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Optional<Report> check(CheckInput input) {
        return snapshots.find(input.snapshotId()).map(snapshot -> assess(input, snapshot));
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Optional<Selection> selectForExtraction(CheckInput input) {
        return snapshots.find(input.snapshotId()).map(snapshot -> {
            var report = assess(input, snapshot);
            int shortfall = report.eligibility().shortfall();
            var reviews = shortfall > 0 ? List.<ReviewText>of() : snapshots.readText(snapshot);
            return new Selection(report.run().id(), report.eligibility().eligibleCount(), shortfall, reviews);
        });
    }

    private Report assess(CheckInput input, SnapshotEvidence snapshot) {
        var eligibility = Eligibility.evaluate(snapshot, input);
        var run = runs.save(new PrecheckRun(null, snapshot.id(), input.minimum(), input.asOfDate()));
        return new Report(run, eligibility);
    }

    record Report(PrecheckRun run, Eligibility eligibility) {
    }

    public record Selection(long runId, int eligibleCount, int shortfall, List<ReviewText> reviews) {
    }
}
