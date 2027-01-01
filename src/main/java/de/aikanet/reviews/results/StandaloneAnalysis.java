package de.aikanet.reviews.results;

import java.util.Optional;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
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

    private final Function<CheckInput, Optional<Selection>> select;
    private final AnalysisResults results;

    @Autowired
    StandaloneAnalysis(PrecheckService precheck, AnalysisResults results) {
        this(precheck::selectForExtraction, results);
    }

    StandaloneAnalysis(Function<CheckInput, Optional<Selection>> select, AnalysisResults results) {
        this.select = select;
        this.results = results;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Optional<StoredAnalysis> analyze(CheckInput input, boolean fresh) {
        var extraction = Extractor.versions();
        var versions = new StoredAnalysis.Versions(extraction.adapter(), extraction.schema(), extraction.processing(),
                EvidenceGrouping.VERSION);
        String key = fresh ? null : reuseKey(input, versions);
        var reusable = key == null ? Optional.<StoredAnalysis>empty() : results.findByReuseKey(key);
        return reusable.or(() -> select.apply(input)
                .map(selection -> results.save(analyze(input, selection, versions, key))));
    }

    static String reuseKey(CheckInput input, StoredAnalysis.Versions versions) {
        // The snapshot ID binds the immutable evidence, source scope and import profile.
        return input.snapshotId() + "/" + input.asOfDate() + "/" + input.minimum() + "/"
                + versions.adapter() + "/" + versions.schemaVersion() + "/" + versions.processingVersion()
                + "/" + versions.groupingVersion();
    }

    private static StoredAnalysis analyze(CheckInput input, Selection selection, StoredAnalysis.Versions versions,
                                          String reuseKey) {
        var context = new StoredAnalysis.Context(selection.runId(), input.snapshotId(), input.minimum(),
                input.asOfDate(), selection.eligibleCount(), selection.shortfall(), SnapshotEvidence.syntheticScope(),
                versions, EvidenceGrouping.LIMITATION, EvidenceGrouping.UNCERTAINTY);
        if (selection.shortfall() > 0) {
            return StoredAnalysis.stopped(context, StoredAnalysis.State.BLOCKED, null);
        }
        try {
            var extracted = new Extractor().extract(selection);
            return StoredAnalysis.completed(context, EvidenceGrouping.group(extracted.needs()), reuseKey);
        } catch (Extractor.Failure failure) {
            return StoredAnalysis.stopped(context, StoredAnalysis.State.FAILED, failure.getMessage());
        }
    }
}
