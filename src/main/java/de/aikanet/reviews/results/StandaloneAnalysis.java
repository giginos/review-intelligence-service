package de.aikanet.reviews.results;

import java.util.Optional;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.aikanet.reviews.extraction.Extractor;
import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.precheck.CheckInput;
import de.aikanet.reviews.precheck.PrecheckService;
import de.aikanet.reviews.precheck.PrecheckService.Selection;

@Service
class StandaloneAnalysis {

    private final PrecheckService precheck;
    private final AnalysisResults results;

    StandaloneAnalysis(PrecheckService precheck, AnalysisResults results) {
        this.precheck = precheck;
        this.results = results;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Optional<StoredAnalysis> analyze(CheckInput input) {
        return precheck.selectForExtraction(input).map(selection -> results.save(analyze(input, selection)));
    }

    private static StoredAnalysis analyze(CheckInput input, Selection selection) {
        var extraction = Extractor.versions();
        var versions = new StoredAnalysis.Versions(extraction.adapter(), extraction.schema(), extraction.processing(),
                EvidenceGrouping.VERSION);
        var context = new StoredAnalysis.Context(selection.runId(), input.snapshotId(), input.minimum(),
                input.asOfDate(), selection.eligibleCount(), selection.shortfall(), SnapshotEvidence.syntheticScope(),
                versions, EvidenceGrouping.LIMITATION, EvidenceGrouping.UNCERTAINTY);
        if (selection.shortfall() > 0) {
            return StoredAnalysis.stopped(context, StoredAnalysis.State.BLOCKED, null);
        }
        try {
            var extracted = new Extractor().extract(selection);
            return StoredAnalysis.completed(context, EvidenceGrouping.group(extracted.needs()));
        } catch (Extractor.Failure failure) {
            return StoredAnalysis.stopped(context, StoredAnalysis.State.FAILED, failure.getMessage());
        }
    }
}
