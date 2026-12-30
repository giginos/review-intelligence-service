package de.aikanet.reviews;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.logging.Logger;
import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;
import javax.xml.parsers.ParserConfigurationException;

import org.w3c.dom.Element;
import org.xml.sax.SAXException;

public final class BuildVerification {

    private static final Logger LOGGER = Logger.getLogger(BuildVerification.class.getName());

    private BuildVerification() {
    }

    public static void main(String[] args) throws IOException, ParserConfigurationException, SAXException {
        requireExecutedTests(Path.of(System.getProperty("ari.unit.reports.directory")), "unit");
        requireExecutedTests(Path.of(System.getProperty("ari.integration.reports.directory")), "integration");
        requireCoverageData(Path.of(System.getProperty("ari.unit.coverage.file")));
        LOGGER.info("Verified current unit and integration test reports and unit coverage data.");
    }

    static void requireCoverageData(Path file) throws IOException {
        if (!Files.isRegularFile(file) || Files.size(file) == 0) {
            throw new IllegalStateException("Expected non-empty unit coverage data for this build: " + file);
        }
    }

    static void requireExecutedTests(Path reports, String suiteName)
            throws IOException, ParserConfigurationException, SAXException {
        if (!Files.isDirectory(reports)) {
            throw new IllegalStateException("Missing " + suiteName + " test reports for this build: " + reports);
        }

        var factory = DocumentBuilderFactory.newDefaultInstance();
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
        factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
        var parser = factory.newDocumentBuilder();
        long executed = 0;
        try (var files = Files.newDirectoryStream(reports, "TEST-*.xml")) {
            for (Path file : files) {
                var suite = parser.parse(file.toFile()).getDocumentElement();
                executed += executedTests(suite, file, suiteName);
            }
        }
        if (executed == 0) {
            throw new IllegalStateException("Expected at least one executed " + suiteName + " test in " + reports);
        }
    }

    private static int executedTests(Element suite, Path file, String suiteName) {
        if (Integer.parseInt(suite.getAttribute("failures")) > 0
                || Integer.parseInt(suite.getAttribute("errors")) > 0) {
            throw new IllegalStateException("Failed " + suiteName + " tests in " + file);
        }
        return Integer.parseInt(suite.getAttribute("tests")) - Integer.parseInt(suite.getAttribute("skipped"));
    }
}
