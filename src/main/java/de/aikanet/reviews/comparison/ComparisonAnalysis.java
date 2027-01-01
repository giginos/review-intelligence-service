package de.aikanet.reviews.comparison;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import de.aikanet.reviews.comparison.ComparisonPolicy.Assessment;
import de.aikanet.reviews.comparison.ComparisonPolicy.Slice;
import de.aikanet.reviews.comparison.ComparisonReport.Status;
import de.aikanet.reviews.extraction.Extractor;
import de.aikanet.reviews.importing.SnapshotCatalog;
import de.aikanet.reviews.importing.SnapshotCatalog.ComparisonSnapshot;
import de.aikanet.reviews.importing.SnapshotEvidence.Review;
import de.aikanet.reviews.importing.SnapshotEvidence.ReviewText;
import de.aikanet.reviews.precheck.PrecheckService.Selection;
import de.aikanet.reviews.results.EvidenceGrouping;
import de.aikanet.reviews.results.EvidenceGrouping.Group;

@Service
class ComparisonAnalysis {

    private final Function<Long, Optional<ComparisonSnapshot>> snapshots;
    private final Function<List<Review>, List<ReviewText>> text;
    private final ComparisonResults results;

    @Autowired
    ComparisonAnalysis(SnapshotCatalog snapshots, ComparisonResults results) {
        this(snapshots::forComparison, snapshots::readText, results);
    }

    ComparisonAnalysis(Function<Long, Optional<ComparisonSnapshot>> snapshots,
                       Function<List<Review>, List<ReviewText>> text, ComparisonResults results) {
        this.snapshots = snapshots;
        this.text = text;
        this.results = results;
    }

    @Transactional(isolation = Isolation.REPEATABLE_READ)
    public Optional<ComparisonResults.Result> compare(ComparisonInput input) {
        var target = snapshots.apply(input.target().snapshotId());
        var comparator = snapshots.apply(input.comparatorId());
        if (target.isEmpty() || comparator.isEmpty()) {
            return Optional.empty();
        }
        var assessment = ComparisonPolicy.assess(input, target.orElseThrow(), comparator.orElseThrow());
        return Optional.of(results.save(input, analyze(input, assessment)));
    }

    private ComparisonReport analyze(ComparisonInput input, Assessment assessment) {
        if (assessment.reason() != null) {
            return report(input, assessment, Status.BLOCKED, List.of());
        }
        try {
            return report(input, assessment, Status.COMPLETED, themes(assessment));
        } catch (Extractor.Failure _) {
            return report(input, assessment, Status.FAILED, List.of());
        }
    }

    private List<ComparisonReport.Theme> themes(Assessment assessment) {
        var left = extract(assessment.target());
        var right = extract(assessment.comparator());
        var names = new TreeSet<>(left.keySet());
        names.addAll(right.keySet());
        return names.stream().map(name -> theme(name, left.get(name), right.get(name), assessment)).toList();
    }

    private Map<String, Group> extract(Slice slice) {
        var reviews = text.apply(slice.reviews());
        long id = Long.parseLong(slice.counts().snapshotId());
        var extracted = new Extractor().extract(new Selection(id, reviews.size(), 0, reviews));
        return EvidenceGrouping.group(extracted.needs()).groups().stream()
                .collect(Collectors.toMap(Group::theme, Function.identity()));
    }

    private static ComparisonReport.Theme theme(String name, Group target, Group comparator, Assessment assessment) {
        var left = side(target, assessment.target().counts().eligible());
        var right = side(comparator, assessment.comparator().counts().eligible());
        boolean higherTargetRate = (long) left.matched() * right.eligible() > (long) right.matched() * left.eligible();
        var hypothesis = target != null && higherTargetRate ? target.candidate() : null;
        return new ComparisonReport.Theme(name, left, right, hypothesis);
    }

    private static ComparisonReport.Side side(Group group, int eligible) {
        var evidence = group == null ? List.<ComparisonReport.Evidence>of() : group.evidence().stream()
                .map(need -> new ComparisonReport.Evidence(Long.toString(need.reviewId()), need.excerpt(),
                        group.requests().containsKey(need.reviewId()))).toList();
        var percent = BigDecimal.valueOf(evidence.size()).movePointRight(2)
                .divide(BigDecimal.valueOf(eligible), 2, RoundingMode.HALF_UP);
        return new ComparisonReport.Side(evidence.size(), eligible, percent, evidence);
    }

    private static ComparisonReport report(ComparisonInput input, Assessment assessment, Status status,
                                           List<ComparisonReport.Theme> themes) {
        var period = assessment.window() == null ? null : assessment.window().display();
        String reason = status == Status.FAILED ? "EXTRACTION_FAILED" : assessment.reason();
        String relationship = ComparisonPolicy.INVALID_ROLES.equals(reason) ? null
                : "Fictional peer in the same simulated merchant category.";
        return new ComparisonReport(status, reason, input.target().minimum(), input.target().asOfDate().toString(), period,
                assessment.target().counts(), assessment.comparator().counts(), themes,
                relationship, EvidenceGrouping.LIMITATION + " Sample sizes and timing may differ. Offerings are unverified.",
                new ComparisonReport.Versions(1, Extractor.versions(), EvidenceGrouping.VERSION));
    }
}
