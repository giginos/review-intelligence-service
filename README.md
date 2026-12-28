# review-intelligence-service
AI-Powered review analysis to uncover business opportunities and competitive insights.

The current slice provides a local CLI bootstrap. See the [ARI specifications](specs/README.md) for the delivery plan.

Use Java 25 with the approved Corretto 25.0.5.1.2 distribution and Maven 3.10.3. From the repository root, run:

```sh
mvn clean verify
java -jar target/review-intelligence.jar --help
```

Verification runs the unit and integration suites and enforces the unit-only line coverage threshold. The build uses Maven Central.

## Local commit checks

With Python 3 and the project Java and Maven versions on your path, enable the repository hook once per clone:

```sh
git config --local core.hooksPath .githooks
```

The hook checks the staged files for credential patterns and local configuration files, runs the scanner's Python tests, and runs `mvn clean verify` on a temporary copy of the staged snapshot. For a flagged path or line, remove the sensitive content and stage the corrected file before retrying. Supply credentials through approved local configuration or environment variables.
