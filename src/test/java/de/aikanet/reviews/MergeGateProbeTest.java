package de.aikanet.reviews;

import org.junit.jupiter.api.Test;

class MergeGateProbeTest {
    @Test
    void intentionalVerificationFailure() {
        org.junit.jupiter.api.Assertions.fail("Intentional unit merge-gate verification");
    }
}
