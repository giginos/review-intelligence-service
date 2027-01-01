package de.aikanet.reviews.comparison;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import de.aikanet.reviews.extraction.Extractor;
import de.aikanet.reviews.importing.SnapshotEvidence.Scope;
import de.aikanet.reviews.results.EvidenceGrouping.Candidate;

public record ComparisonReport(Status status, String reason, int minimum, String asOfDate, Period period,
                               Cohort target, Cohort comparator, List<Theme> themes, String relationship,
                               String limitations, Versions versions) {


    public enum Status {
        COMPLETED, BLOCKED, FAILED
    }

    public record Period(String from, String through) {
    }

    public record Versions(int policy, Extractor.Versions extraction, int grouping) {
    }

    public record Cohort(String snapshotId, Scope scope, int raw, int retained, Integer outsidePeriod, int eligible,
                         int shortfall, Map<String, Integer> exclusions, Map<String, Integer> ages, Distribution distribution) {
    }

    public record Distribution(Map<String, Integer> sources, Map<String, Integer> companies, Map<String, Integer> reviewTypes,
                               Map<String, Integer> languages) {
    }

    public record Theme(String name, Side target, Side comparator, Candidate hypothesis) {
    }

    public record Side(int matched, int eligible, BigDecimal percent, List<Evidence> evidence) {
        int compareRate(Side other) {
            return Long.compare((long) matched * other.eligible, (long) other.matched * eligible);
        }
    }

    public record Evidence(String reviewId, String excerpt, boolean supportingRequest) {
    }
}
