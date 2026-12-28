package de.aikanet.reviews;

import java.nio.file.Files;
import java.nio.file.Path;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertTrue;

class BuildVerificationIT {

    @Test
    void requiresUnitCoverageAndExecutedUnitTestsFromThisMavenRun() throws Exception {
        Path coverageFile = Path.of(System.getProperty("ari.unit.coverage.file"));
        assertTrue(Files.isRegularFile(coverageFile) && Files.size(coverageFile) > 0,
                "Expected a non-empty unit coverage file for this build: " + coverageFile);

        Path reports = Path.of(System.getProperty("ari.unit.reports.directory"));
        var parserFactory = DocumentBuilderFactory.newDefaultInstance();
        parserFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        parserFactory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var parser = parserFactory.newDocumentBuilder();
        int executed = 0;
        try (var files = Files.newDirectoryStream(reports, "TEST-*.xml")) {
            for (Path file : files) {
                var suite = parser.parse(file.toFile()).getDocumentElement();
                executed += Integer.parseInt(suite.getAttribute("tests"))
                        - Integer.parseInt(suite.getAttribute("skipped"));
            }
        }
        assertTrue(executed > 0, "Expected at least one executed unit test");
    }
}
