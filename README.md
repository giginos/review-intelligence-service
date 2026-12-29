# review-intelligence-service
AI-Powered review analysis to uncover business opportunities and competitive insights.

The current slice provides a local CLI bootstrap. See the [ARI specifications](specs/README.md) for the delivery plan.

Use Java 25 with the approved Corretto 25.0.5.1.2 distribution and Maven 3.10.3. From the repository root, run:

```sh
mvn clean verify
java -jar target/review-intelligence.jar --help
```

Verification runs the unit and integration suites and enforces the unit-only line coverage threshold. The build uses Maven Central.

## GitHub verification

GitHub Actions runs `ARI Verify` on pull requests, including PRs in a stack. During rollout, activate the `main` requirement after a successful GitHub Actions run and after the open stack reports the check. See the [repository rules](https://github.com/giginos/review-intelligence-service/rules) for active merge requirements. Run the same verification locally with `sh .github/ci/verify.sh`. See [ENG-008](specs/non-functional-constraints/engineering-quality.md) for the merge requirement.

## Local commit checks

With Python 3.8 or newer on a POSIX system and the project Java and Maven versions on your path, install the reviewed hook outside the checkout:

```sh
(
    set -eu
    if ! python3 -I -B -c 'import os, sys; sys.exit(not (os.name == "posix" and sys.version_info >= (3, 8)))'; then
        printf '%s\n' 'The ARI hook requires Python 3.8 or newer on a POSIX system.' >&2
        exit 1
    fi
    path_end='
.'
    capture_path() {
        # The sentinel keeps command substitution from stripping pathname newlines.
        captured_path="$("$@" && printf .)" || return
        captured_path=${captured_path%"$path_end"}
    }
    physical_directory() (
        CDPATH= cd "$1" && pwd -P
    )

    capture_path git rev-parse --show-toplevel
    cd "$captured_path"
    unset GIT_CONFIG
    capture_path pwd -P
    checkout="$captured_path"
    setting="$(git config --show-scope --get core.hooksPath)" || [ "$?" -eq 1 ]
    case "$setting" in
        command[[:space:]]*)
            printf '%s\n' 'Remove the command-scope hooks override before installing ARI hooks.' >&2
            exit 1 ;;
    esac
    capture_path git rev-parse --path-format=absolute --git-common-dir
    common_dir="$captured_path"
    common_hooks="$common_dir/ari-hooks"
    worktree_config="$(git config --local --type=bool --get extensions.worktreeConfig)" || [ "$?" -eq 1 ]
    if [ "$worktree_config" = true ]; then
        scope=--worktree
        capture_path git rev-parse --path-format=absolute --git-dir
        worktree_dir="$captured_path"
        hook_dir="$worktree_dir/ari-hooks"
        config_file="$worktree_dir/config.worktree"
    else
        scope=--local
        hook_dir="$common_hooks"
        config_file="$common_dir/config"
    fi
    capture_path git rev-parse --path-format=absolute --git-path hooks
    active_hooks="$captured_path"
    reviewed="$(git --no-replace-objects rev-parse --verify HEAD:.githooks/pre-commit)"

    is_reviewed_ari_hook() {
        [ -f "$1" ] && [ ! -L "$1" ] || return 1
        fingerprint="$(git hash-object --no-filters -- "$1")" || return 1
        [ "$fingerprint" = "$reviewed" ] && return 0
        history="$(git --no-replace-objects rev-list --objects HEAD -- .githooks/pre-commit)" || return 1
        printf '%s\n' "$history" | grep -Fxq "$fingerprint .githooks/pre-commit"
    }

    destination="$hook_dir/pre-commit"
    if [ -L "$hook_dir" ]; then
        printf '%s\n' 'The ARI hooks directory must be a physical directory.' >&2
        exit 1
    fi
    if { [ -e "$destination" ] || [ -L "$destination" ]; } && ! is_reviewed_ari_hook "$destination"; then
        printf '%s\n' 'The ARI destination contains an existing hook. Review and migrate it before installing.' >&2
        exit 1
    fi
    if [ -d "$active_hooks" ]; then
        capture_path physical_directory "$active_hooks"
        active_hooks="$captured_path"
    fi
    if [ "$active_hooks" != "$hook_dir" ]; then
        allowed_active=
        case "$active_hooks/pre-commit" in
            "$checkout/.githooks/pre-commit"|"$common_hooks/pre-commit")
                if is_reviewed_ari_hook "$active_hooks/pre-commit"; then
                    allowed_active="$active_hooks/pre-commit"
                fi ;;
        esac
        python3 -I -B - "$scope" "$config_file" "$active_hooks" "$hook_dir" "$allowed_active" <<'PYTHON'
import os
from pathlib import Path
import stat
import subprocess
import sys

scope, config_file, active_hooks, hook_dir, allowed_active = sys.argv[1:]


def executable_hooks(directory):
    try:
        try:
            entries = sorted(Path(directory).iterdir())
        except (FileNotFoundError, NotADirectoryError):
            return
        if not os.access(directory, os.X_OK):
            raise PermissionError
        for entry in entries:
            if entry.name.endswith(".sample"):
                continue
            try:
                mode = entry.stat().st_mode
            except FileNotFoundError:
                continue
            if stat.S_ISREG(mode) and os.access(entry, os.X_OK):
                yield entry
    except OSError:
        sys.exit("Cannot inspect the existing hooks directory. Git configuration was left alone.")


for hook in executable_hooks(hook_dir):
    if hook.name != "pre-commit":
        sys.exit("The ARI destination contains an existing hook. Review and migrate it before installing.")
effective_path = subprocess.run(
    ["git", "config", "--null", "--type=path", "--get", "core.hooksPath"],
    stdout=subprocess.PIPE,
)
active_directories = [Path(active_hooks)]
if effective_path.returncode == 0:
    configured_path = Path(os.fsdecode(effective_path.stdout[:-1]))
    if not configured_path.is_absolute():
        # Receive-side hooks run from the Git directory even in a checkout.
        git_dir = subprocess.check_output(["git", "rev-parse", "--absolute-git-dir"])
        receive_hooks = (Path(os.fsdecode(git_dir[:-1])) / configured_path).resolve()
        if receive_hooks not in (Path(active_hooks), Path(hook_dir)):
            active_directories.append(receive_hooks)
elif effective_path.returncode != 1:
    sys.exit("Could not verify the effective hooks path. Git configuration was left alone.")

for directory in active_directories:
    for hook in executable_hooks(directory):
        if str(hook) != allowed_active:
            sys.exit(
                f"The installer would disable the existing hook {hook}.\n"
                "Keep the current hooks path. Review and migrate your hooks before switching, "
                "or integrate the reviewed ARI bootstrap into your existing pre-commit hook."
            )

result = subprocess.run(
    ["git", "config", scope, "--includes", "--null", "--show-origin", "--get", "core.hooksPath"],
    stdout=subprocess.PIPE,
)
if result.returncode == 0:
    origin = result.stdout.split(b"\0", 1)[0]
    if not origin.startswith(b"file:") or Path(os.fsdecode(origin[5:])).resolve() != Path(config_file).resolve():
        sys.exit("A Git config include controls core.hooksPath in this scope. Migrate the included hooks path before installing.")
elif result.returncode != 1:
    sys.exit("Could not verify the origin of core.hooksPath. Git configuration was left alone.")

branches = subprocess.run(
    ["git", "config", "--includes", "--get-regexp", r"^includeif[.]onbranch:"],
    stdout=subprocess.DEVNULL,
)
if branches.returncode == 0:
    sys.exit("Branch-conditional Git config may select different hooks. Migrate those hooks before switching paths.")
if branches.returncode != 1:
    sys.exit("Could not verify branch-conditional Git config. Git configuration was left alone.")
PYTHON
        if [ "$scope" = --local ]; then
            if ! worktree_count="$(python3 -I -B -c '
import subprocess
try:
    listing = subprocess.check_output(["git", "worktree", "list", "--porcelain", "-z"])
except subprocess.CalledProcessError:
    raise SystemExit(1)
print(sum(field.startswith(b"worktree ") for field in listing.split(b"\0")))
')"; then
                printf '%s\n' 'Could not verify the registered worktrees. Shared hooks configuration was left alone.' >&2
                exit 1
            fi
            if [ "$worktree_count" -ne 1 ]; then
                printf '%s\n' 'Refusing to change shared core.hooksPath with multiple worktrees.' >&2
                printf '%s\n' 'Review Git worktree configuration and migrate each worktree separately.' >&2
                exit 1
            fi
        fi
    fi
    mkdir -p "$hook_dir"
    bootstrap="$(mktemp "$hook_dir/pre-commit.XXXXXX")"
    trap 'rm -f "$bootstrap"' 0
    git --no-replace-objects cat-file blob "$reviewed" > "$bootstrap"
    chmod 755 "$bootstrap"
    mv "$bootstrap" "$destination"
    if [ "$active_hooks" != "$hook_dir" ]; then
        git config "$scope" core.hooksPath "$hook_dir"
    fi
    capture_path git rev-parse --path-format=absolute --git-path hooks
    if [ "$captured_path" != "$hook_dir" ]; then
        printf '%s\n' 'Git is still configured to use a different hooks directory. Check the effective core.hooksPath.' >&2
        exit 1
    fi
)
```

The installer respects worktree-specific Git configuration when enabled. Without worktree-specific configuration, the installer switches a shared hooks path only when the clone has one registered worktree. For linked worktrees, review [Git’s worktree configuration guidance](https://git-scm.com/docs/git-worktree#_configuration_file) and migrate each worktree separately. An already selected ARI hook can be upgraded without changing the configured path. If Git already uses another active hook or the destination contains a custom hook, the installer stops before switching directories. Switching also requires read and search access to the existing hooks directories, including the Git directory resolution of relative receive-side hooks. The installer leaves the hooks path in place when an include controls it or when any Git config scope has branch-conditional includes. Keep existing checks in the commit and push workflows when integrating the reviewed ARI bootstrap. Run the installation again after reviewing any change to the bootstrap. The installed hook copies the tree Git will commit to a private temporary directory, validates symlink targets, and scans for credentials and local configuration files. It requires a passing test in each Python hook suite and runs `mvn clean verify` against the snapshot’s POM and project configuration. Use the supported Java and Maven versions on your path. The hook skips personal Maven startup scripts and ambient Maven and JVM launcher options. For a flagged path or line, remove the sensitive content and stage the corrected file before retrying. Supply credentials through approved local configuration or environment variables.

<!-- Temporary merge-gate verification. -->
