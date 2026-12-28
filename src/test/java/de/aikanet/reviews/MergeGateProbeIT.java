package de.aikanet.reviews;

import org.junit.jupiter.api.Test;

class MergeGateProbeIT {
    @Test
    void intentionalVerificationFailure() {
        org.junit.jupiter.api.Assertions.fail("Intentional integration merge-gate verification");
    }
}
