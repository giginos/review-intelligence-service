package de.aikanet.reviews.results;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.BinaryOperator;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import de.aikanet.reviews.extraction.Extractor;
import de.aikanet.reviews.extraction.Extractor.Need;

public final class EvidenceGrouping {

    public static final int VERSION = 1;
    public static final String LIMITATION = "Synthetic snapshot and literal phrase matching. Only the first configured "
            + "matching theme per review contributes to counts. Themes can fragment. "
            + "Counts describe this snapshot and do not establish representativeness or commercial impact.";
    static final String UNCERTAINTY = "Unvalidated synthetic hypothesis. Cause and effect are unverified.";

    private static final Map<String, Candidate> CANDIDATES = Map.of(
            "packaging-access", new Candidate("Easier-open packaging may reduce opening difficulty.",
                    "First-attempt opening success rate", "Test two packaging designs in a timed opening task."),
            "instruction-clarity", new Candidate("Clearer instructions may improve correct use.",
                    "Unaided task completion rate", "Observe the same task with the current and revised instructions."),
            "delivery-reliability", new Candidate("Checking delivery addresses before dispatch may reduce late deliveries.",
                    "On-time delivery rate",
                    "Compare on-time delivery rates for a pilot with address validation "
                            + "against the current dispatch process."));

    private EvidenceGrouping() {
    }

    public static Grouped group(List<Need> needs) {
        return group(needs, Extractor::isFixtureRequest);
    }

    static Grouped group(List<Need> needs, Predicate<Need> qualifies) {
        var requests = needs.stream().filter(qualifies).collect(Collectors.groupingBy(Need::theme,
                Collectors.toUnmodifiableMap(Need::reviewId, Need::excerpt, BinaryOperator.minBy(String::compareTo))));
        var byTheme = new TreeMap<String, TreeMap<Long, Need>>();
        var selectExcerpt = BinaryOperator.minBy(Comparator.comparing(Need::excerpt));
        needs.forEach(need -> byTheme.computeIfAbsent(need.theme(), _ -> new TreeMap<>())
                .merge(need.reviewId(), need, selectExcerpt));
        var groups = byTheme.entrySet().stream()
                .map(entry -> group(entry.getKey(), List.copyOf(entry.getValue().values()),
                        requests.getOrDefault(entry.getKey(), Map.of())))
                .toList();
        return new Grouped(needs.stream().map(Need::reviewId).distinct().count(), groups);
    }

    private static Group group(String theme, List<Need> evidence, Map<Long, String> requests) {
        var candidate = requests.isEmpty() ? null : CANDIDATES.get(theme);
        return new Group(theme, evidence, requests, candidate);
    }

    public record Grouped(long matchedCount, List<Group> groups) {
    }

    public record Group(String theme, List<Need> evidence, Map<Long, String> requests, Candidate candidate) {
    }

    public record Candidate(String hypothesis, String kpi, String validationAction) {
    }
}
