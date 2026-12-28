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

With Python 3 and the project Java and Maven versions on your path, install the reviewed hook outside the checkout:

```sh
(
    set -eu
    hook_dir="$(git rev-parse --path-format=absolute --git-common-dir)/ari-hooks"
    mkdir -p "$hook_dir"
    bootstrap="$(mktemp "$hook_dir/pre-commit.XXXXXX")"
    trap 'rm -f "$bootstrap"' 0
    git --no-replace-objects show HEAD:.githooks/pre-commit > "$bootstrap"
    chmod 755 "$bootstrap"
    mv "$bootstrap" "$hook_dir/pre-commit"
    git config --local core.hooksPath "$hook_dir"
)
```

Run the installation again after reviewing any change to the bootstrap. The installed hook copies the tree Git will commit to a private temporary directory, validates symlink targets, and scans for credentials and local configuration files. It requires a passing test in each Python hook suite and runs `mvn clean verify` against the snapshot’s POM and project configuration. Use the supported Java and Maven versions on your path. The hook skips personal Maven startup scripts and ambient Maven and JVM launcher options. For a flagged path or line, remove the sensitive content and stage the corrected file before retrying. Supply credentials through approved local configuration or environment variables.
