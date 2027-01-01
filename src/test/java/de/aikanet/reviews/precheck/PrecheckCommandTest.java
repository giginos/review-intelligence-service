package de.aikanet.reviews.precheck;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

import de.aikanet.reviews.importing.SnapshotEvidence;
import de.aikanet.reviews.testing.TestLog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

class PrecheckCommandTest {

    private static final UnaryOperator<String> ENVIRONMENT = Map.of(
            "ARI_DATABASE_URL", "jdbc:postgresql://db.invalid/ari", "ARI_APP_PASSWORD", "test-fixture")::get;

    private final TestLog log = new TestLog();

    @Test
    void rejectsMalformedInputsBeforeReadingDatabaseConfiguration() {
        for (String[] args : List.of(
                args("0", "2026-12-30"), args("1", "2026-02-29"), args("1", "0000-01-01"),
                args("9223372036854775808", "2026-12-30"),
                args("1", "2026-12-30", "0"), args("1", "2026-12-30", "-1"),
                args("1", "2026-12-30", "2147483648"))) {
            assertEquals(2, PrecheckCommand.run(args, _ -> fail("Consulted the environment"), log.logger(),
                    (_, _, _) -> fail("Started an invalid check")));
        }
    }

    @Test
    void reportsMissingConfigurationAndUnknownSnapshotsWithoutCreatingRuns() {
        assertEquals(2, PrecheckCommand.run(args("1", "2026-12-30"), _ -> null, log.logger(),
                (_, _, _) -> fail("Connected without configuration")));
        assertEquals(2, PrecheckCommand.run(args("1", "2026-12-30"), ENVIRONMENT, log.logger(),
                (_, _, _) -> Optional.empty()));
        assertTrue(log.messages().contains("Snapshot not found."));
    }

    @Test
    void recordsTheDefaultAndReportsShortfallOnTheBlockedPath() {
        int exit = PrecheckCommand.run(args("8", "2026-12-30"), ENVIRONMENT, log.logger(),
                (input, _, _) -> {
                    assertEquals(new CheckInput(8, LocalDate.of(2026, 12, 30), 500), input);
                    return report(input, List.of());
                });

        assertEquals(3, exit);
        assertTrue(log.messages().contains("snapshot=8 as-of=2026-12-30 raw=0 eligible=0 minimum=500 shortfall=500"));
        assertTrue(log.messages().contains("status=BLOCKED reason=INSUFFICIENT_ELIGIBLE_REVIEWS"));
    }

    @Test
    void reportsPassingChecksAndOmitsUnexpectedExceptionDetails() {
        var review = new SnapshotEvidence.Review(1, "synthetic-store", "fictitious-target", "merchant", "en",
                LocalDate.of(2026, 12, 20));
        assertEquals(0, PrecheckCommand.run(args("8", "2026-12-30", "1"), ENVIRONMENT, log.logger(),
                (input, _, _) -> report(input, List.of(review))));
        assertTrue(log.messages().contains("status=ELIGIBLE"));
        assertTrue(log.messages().contains("age.DAYS_0_30=1"));

        assertEquals(1, PrecheckCommand.run(args("8", "2026-12-30"), ENVIRONMENT, log.logger(),
                (_, _, _) -> {
                    throw new IllegalStateException("private-fixture-details");
                }));
        assertFalse(log.messages().contains("private-fixture-details"));
    }

    private static Optional<PrecheckService.Report> report(CheckInput input, List<SnapshotEvidence.Review> reviews) {
        var evidence = new SnapshotEvidence(input.snapshotId(), reviews.size(), reviews.size(), Map.of(), reviews);
        var run = new PrecheckRun(4L, input.snapshotId(), input.minimum(), input.asOfDate());
        return Optional.of(new PrecheckService.Report(run, Eligibility.evaluate(evidence, input)));
    }

    private static String[] args(String snapshot, String date, String... minimum) {
        return minimum.length == 0 ? new String[]{"precheck", snapshot, date}
                : new String[]{"precheck", snapshot, date, minimum[0]};
    }
}
