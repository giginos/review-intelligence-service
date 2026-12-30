package de.aikanet.reviews;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildVerificationTest {

    @TempDir
    Path directory;

    @Test
    void acceptsNonEmptyCoverageData() throws Exception {
        Path coverage = Files.writeString(directory.resolve("unit.exec"), "coverage");
        assertDoesNotThrow(() -> BuildVerification.requireCoverageData(coverage));
    }

    @Test
    void rejectsMissingOrEmptyCoverageData() throws Exception {
        Path coverage = directory.resolve("unit.exec");
        assertThrows(IllegalStateException.class, () -> BuildVerification.requireCoverageData(coverage));
        Files.createFile(coverage);
        assertThrows(IllegalStateException.class, () -> BuildVerification.requireCoverageData(coverage));
    }

    @Test
    void acceptsAtLeastOneExecutedTestAcrossReports() throws Exception {
        writeReport("skipped", new ReportCounts(1, 1, 0, 0));
        writeReport("executed", new ReportCounts(2, 1, 0, 0));
        assertDoesNotThrow(() -> BuildVerification.requireExecutedTests(directory, "unit"));
    }

    @Test
    void rejectsMissingReports() {
        var missing = assertThrows(IllegalStateException.class,
                () -> BuildVerification.requireExecutedTests(directory.resolve("absent"), "integration"));
        assertTrue(missing.getMessage().contains("integration"));
        assertThrows(IllegalStateException.class,
                () -> BuildVerification.requireExecutedTests(directory, "integration"));
    }

    @Test
    void rejectsAnAllSkippedSuite() throws Exception {
        writeReport("skipped", new ReportCounts(2, 2, 0, 0));
        var skipped = assertThrows(IllegalStateException.class,
                () -> BuildVerification.requireExecutedTests(directory, "integration"));
        assertTrue(skipped.getMessage().contains("executed integration test"));
    }

    @Test
    void rejectsFailedTestsAndErrors() throws Exception {
        writeReport("failed", new ReportCounts(1, 0, 0, 1));
        assertThrows(IllegalStateException.class,
                () -> BuildVerification.requireExecutedTests(directory, "unit"));

        writeReport("failed", new ReportCounts(1, 0, 1, 0));
        assertThrows(IllegalStateException.class,
                () -> BuildVerification.requireExecutedTests(directory, "unit"));
    }

    private void writeReport(String name, ReportCounts counts) throws Exception {
        Files.writeString(directory.resolve("TEST-" + name + ".xml"), """
                <testsuite tests="%d" skipped="%d" errors="%d" failures="%d"/>
                """.formatted(counts.tests(), counts.skipped(), counts.errors(), counts.failures()));
    }

    private record ReportCounts(int tests, int skipped, int errors, int failures) {
    }
}
