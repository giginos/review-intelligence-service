package de.aikanet.reviews.importing;

public enum SyntheticCohort {
    TARGET("fictitious-target"),
    COMPARATOR("fictitious-comparator");

    private final String companyId;

    SyntheticCohort(String companyId) {
        this.companyId = companyId;
    }

    public String companyId() {
        return companyId;
    }

    public SnapshotEvidence.Scope scope() {
        return new SnapshotEvidence.Scope(ReviewNormalization.SOURCE, companyId,
                ReviewNormalization.TYPE, ReviewNormalization.LANGUAGE);
    }
}
