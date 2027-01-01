package de.aikanet.reviews.results;

import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.aikanet.reviews.extraction.Extractor;
import de.aikanet.reviews.inference.InferenceConnector;
import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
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
        return analyze(input, fresh, new Extractor());
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Optional<StoredAnalysis> analyzeWithConnector(CheckInput input, boolean fresh, InferenceConnector connector) {
        return analyze(input, fresh, Extractor.using(connector));
    }

    private Optional<StoredAnalysis> analyze(CheckInput input, boolean fresh, Extractor extractor) {
        var versions = versions(extractor);
        String key = fresh ? null : reuseKey(input, versions);
        var reusable = key == null ? Optional.<StoredAnalysis>empty() : results.findByReuseKey(key);
        return reusable.or(() -> select.apply(input)
                .map(selection -> results.save(analyze(input, selection, extractor, key))));
    }

    static String reuseKey(CheckInput input, StoredAnalysis.Versions versions) {
        // The snapshot ID binds the immutable evidence, source scope and import profile.
        return input.snapshotId() + "/" + input.asOfDate() + "/" + input.minimum() + "/"
                + versions.adapter() + "/" + versions.schemaVersion() + "/" + versions.processingVersion()
                + "/" + versions.groupingVersion();
    }

    private static StoredAnalysis analyze(CheckInput input, Selection selection, Extractor extractor,
                                          String reuseKey) {
        if (selection.shortfall() > 0) {
            return StoredAnalysis.stopped(context(input, selection, extractor), StoredAnalysis.State.BLOCKED, null);
        }
        try {
            var extracted = extractor.extract(selection);
            var text = selection.reviews().stream().collect(Collectors.toMap(ReviewText::id, ReviewText::reviewText));
            var evidence = EvidenceGrouping.group(extracted.needs(), need ->
                    Extractor.isFixtureRequest(need) && need.excerpt().equals(text.get(need.reviewId())));
            return StoredAnalysis.completed(context(input, selection, extractor), evidence, reuseKey);
        } catch (Extractor.Failure failure) {
            return StoredAnalysis.stopped(context(input, selection, extractor), StoredAnalysis.State.FAILED,
                    failure.getMessage());
        }
    }

    private static StoredAnalysis.Context context(CheckInput input, Selection selection, Extractor extractor) {
        var usage = extractor.usage();
        String limitations = usage == null ? EvidenceGrouping.LIMITATION
                : "Synthetic snapshot evaluated with a loopback model substitute. Evidence coverage does not measure "
                + "live model quality, representativeness or commercial impact.";
        return new StoredAnalysis.Context(selection.runId(), input.snapshotId(), input.minimum(),
                input.asOfDate(), selection.eligibleCount(), selection.shortfall(), SnapshotEvidence.syntheticScope(),
                versions(extractor), limitations, EvidenceGrouping.UNCERTAINTY, usage);
    }

    private static StoredAnalysis.Versions versions(Extractor extractor) {
        var version = extractor.runVersions();
        return new StoredAnalysis.Versions(version.adapter(), version.schema(), version.processing(), EvidenceGrouping.VERSION);
    }
}
