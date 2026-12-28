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
    cd "$(git rev-parse --show-toplevel)"
    checkout="$(pwd -P)"
    hook_dir="$(git rev-parse --path-format=absolute --git-common-dir)/ari-hooks"
    active_hooks="$(git rev-parse --path-format=absolute --git-path hooks)"
    reviewed="$(git --no-replace-objects rev-parse --verify HEAD:.githooks/pre-commit)"
    if [ -L "$hook_dir" ] || [ -d "$hook_dir/pre-commit" ]; then
        printf '%s\n' 'The ARI hook destination must accept the reviewed pre-commit file.' >&2
        exit 1
    fi
    if [ -d "$active_hooks" ]; then
        active_hooks="$(CDPATH= cd "$active_hooks" && pwd -P)"
    fi
    if [ "$active_hooks" != "$hook_dir" ]; then
        for hook in "$active_hooks"/*; do
            [ -f "$hook" ] && [ -x "$hook" ] || continue
            case "$hook" in
                *.sample) continue ;;
                "$checkout/.githooks/pre-commit")
                    if [ "$(git hash-object --no-filters -- "$hook")" = "$reviewed" ]; then
                        continue
                    fi ;;
            esac
            printf 'The installer would disable the existing hook %s.\n' "$hook" >&2
            printf '%s\n' 'Keep the current hooks path. Review and migrate your hooks before switching, or integrate the reviewed ARI bootstrap into your existing pre-commit hook.' >&2
            exit 1
        done
    fi
    mkdir -p "$hook_dir"
    bootstrap="$(mktemp "$hook_dir/pre-commit.XXXXXX")"
    trap 'rm -f "$bootstrap"' 0
    git --no-replace-objects cat-file blob "$reviewed" > "$bootstrap"
    chmod 755 "$bootstrap"
    mv "$bootstrap" "$hook_dir/pre-commit"
    git config --local core.hooksPath "$hook_dir"
)
```

If Git already uses another active hook, the installer stops before switching directories. Keep existing checks in the commit and push workflows when integrating the reviewed ARI bootstrap. Run the installation again after reviewing any change to the bootstrap. The installed hook copies the tree Git will commit to a private temporary directory, validates symlink targets, and scans for credentials and local configuration files. It requires a passing test in each Python hook suite and runs `mvn clean verify` against the snapshot’s POM and project configuration. Use the supported Java and Maven versions on your path. The hook skips personal Maven startup scripts and ambient Maven and JVM launcher options. For a flagged path or line, remove the sensitive content and stage the corrected file before retrying. Supply credentials through approved local configuration or environment variables.
