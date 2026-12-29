from contextlib import redirect_stderr
from io import StringIO
import os
import runpy
from pathlib import Path
import shutil
import signal
import subprocess
import sys
import tempfile
import time
import unittest
from unittest.mock import MagicMock, Mock, call, patch

HOOK = Path(__file__).with_name("pre-commit")
BOOTSTRAP = runpy.run_path(str(HOOK))
materialize = BOOTSTRAP["materialize"]
verify_links = BOOTSTRAP["verify_links"]


class StagedSnapshotTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        root = Path(directory.name)
        self.repo = root / "repo"
        self.repo.mkdir()
        self.snapshot = root / "snapshot"
        self.snapshot.mkdir()
        local_vars = subprocess.check_output(["git", "rev-parse", "--local-env-vars"], text=True).split()
        self.git_env = {key: value for key, value in os.environ.items() if key not in local_vars}
        self.git_env.update(GIT_CONFIG_NOSYSTEM="1", GIT_CONFIG_GLOBAL=os.devnull, GIT_ATTR_NOSYSTEM="1")
        self.git("init", "--quiet", "--template=")
        self.git("config", "core.excludesFile", os.devnull)
        self.git("config", "core.attributesFile", os.devnull)
        self.git("config", "core.autocrlf", "false")

    def git(self, *args):
        return subprocess.check_output(["git", "-C", str(self.repo), *args], env=self.git_env)

    def test_materializes_raw_index_bytes_and_sparse_executable_entries(self):
        (self.repo / ".gitattributes").write_text("filtered.txt text eol=crlf\n")
        (self.repo / "filtered.txt").write_bytes(b"staged\r\n")
        script = self.repo / "script name.sh"
        script.write_text("#!/bin/sh\n")
        script.chmod(0o755)
        self.git("add", ".")
        self.git("update-index", "--skip-worktree", script.name)
        script.unlink()
        (self.repo / "filtered.txt").write_text("unstaged\n")
        materialize(self.repo, self.snapshot, env=self.git_env)
        self.assertEqual(b"staged\n", (self.snapshot / "filtered.txt").read_bytes())
        self.assertEqual(0o755, (self.snapshot / script.name).stat().st_mode & 0o777)

    def test_materializes_distinct_directory_names_only_when_the_filesystem_preserves_them(self):
        fixture = self.repo / "fixture"
        fixture.write_text("staged\n")
        oid = self.git("hash-object", "-w", fixture.name).decode().strip()
        paths = ("Docs/readme.md", "docs/notes.md")
        for path in paths:
            self.git("update-index", "--add", "--cacheinfo", f"100644,{oid},{path}")
        self.assertEqual(list(paths), self.git("ls-files", "-z").decode().split("\0")[:-1])

        probe = self.snapshot / "Probe"
        probe.mkdir()
        aliases_case = (self.snapshot / "probe").is_dir()
        probe.rmdir()
        if aliases_case:
            with self.assertRaisesRegex(ValueError, "collide on the snapshot filesystem"):
                materialize(self.repo, self.snapshot, env=self.git_env)
        else:
            materialize(self.repo, self.snapshot, env=self.git_env)
            for path in paths:
                self.assertEqual("staged\n", (self.snapshot / path).read_text())

    def test_materializes_original_blob_when_a_local_replacement_exists(self):
        item = self.repo / "example.txt"
        item.write_text("original\n")
        self.git("add", item.name)
        original = self.git("rev-parse", ":example.txt").decode().strip()
        item.write_text("alternate\n")
        alternate = self.git("hash-object", "-w", item.name).decode().strip()
        self.git("replace", original, alternate)
        materialize(self.repo, self.snapshot, env=self.git_env)
        self.assertEqual("original\n", (self.snapshot / item.name).read_text())

    def test_excludes_intent_to_add_paths(self):
        (self.repo / "tracked").touch()
        self.git("add", "tracked")
        (self.repo / "new").touch()
        self.git("add", "-N", "new")
        materialize(self.repo, self.snapshot, env=self.git_env)
        self.assertEqual(["tracked"], sorted(path.name for path in self.snapshot.iterdir()))

    def test_preserves_links_to_staged_targets(self):
        (self.repo / "target").touch()
        (self.repo / "link").symlink_to("target")
        self.git("add", ".")
        materialize(self.repo, self.snapshot, env=self.git_env)
        verify_links(self.snapshot)
        self.assertEqual("target", os.readlink(self.snapshot / "link"))

    def test_rejects_escape_through_a_link_chain(self):
        outside = self.snapshot.parent / "outside"
        outside.touch()
        (self.snapshot / "first").symlink_to("second")
        (self.snapshot / "second").symlink_to("../outside")
        with self.assertRaises(ValueError):
            verify_links(self.snapshot)

    def test_rejects_links_that_leave_and_reenter_the_snapshot(self):
        (self.snapshot / "target").touch()
        (self.snapshot / "link").symlink_to("../snapshot/target")
        with self.assertRaises(ValueError):
            verify_links(self.snapshot)

    def test_rejects_dangling_and_cyclic_links(self):
        for target in ("missing", "link"):
            with self.subTest(target=target):
                link = self.snapshot / "link"
                link.symlink_to(target)
                with self.assertRaises(ValueError):
                    verify_links(self.snapshot)
                link.unlink()

    def test_rejects_a_trailing_slash_on_a_regular_file_target(self):
        (self.snapshot / "target").touch()
        (self.snapshot / "link").symlink_to("target/")
        with self.assertRaises(ValueError):
            verify_links(self.snapshot)

    def test_required_suite_must_pass_a_test_even_when_another_suite_passes(self):
        (self.repo / "test_pass.py").write_text("""
import unittest
class Passed(unittest.TestCase):
    def test_ok(self):
        self.assertTrue(True)
""")
        (self.repo / "test_skip.py").write_text("""
import unittest
class Skipped(unittest.TestCase):
    @unittest.skip("fixture")
    def test_unused(self):
        pass
    @unittest.expectedFailure
    def test_expected_failure(self):
        self.fail("fixture")
""")
        result = subprocess.run(
            [sys.executable, str(Path(__file__).with_name("run_tests.py")), str(self.repo),
             "test_pass.py", "test_skip.py"],
            capture_output=True, text=True,
        )
        self.assertEqual(1, result.returncode)
        self.assertIn("No passing tests", result.stderr)

    def test_hook_anchors_maven_to_the_snapshot_and_ignores_shell_defaults(self):
        hooks = self.repo / ".githooks"
        hooks.mkdir()
        for filename in ("pre-commit", "check_secrets.py", "run_tests.py", "verify"):
            shutil.copyfile(Path(__file__).with_name(filename), hooks / filename)
        for test_file in ("test_check_secrets.py", "test_staged_snapshot.py"):
            (hooks / test_file).write_text("""
import unittest
class Fixture(unittest.TestCase):
    def test_passing(self):
        self.assertTrue(True)
""")
        (self.repo / "pom.xml").touch()
        self.git("add", ".")

        tmpdir = self.repo / "nested temp"
        tmpdir.mkdir()
        (self.repo / ".mvn").mkdir()
        toolchain = self.repo / "toolchain"
        toolchain.mkdir()
        maven = toolchain / "mvn"
        maven.write_text("""#!/bin/sh
set -eu
test "$MAVEN_BASEDIR" = "$(pwd -P)"
test "$MAVEN_SKIP_RC" = 1
test -z "$MAVEN_ARGS"
test -z "${MAVEN_OPTS:-}${MAVEN_DEBUG_OPTS:-}${JAVA_TOOL_OPTIONS:-}${JDK_JAVA_OPTIONS:-}${_JAVA_OPTIONS:-}"
test ! -e .mvn
if git rev-parse --show-toplevel >/dev/null 2>&1; then
    printf '%s\\n' 'Maven found the checkout Git root.' >&2
    exit 1
fi
test "$1" = --file
test "$2" = "$MAVEN_BASEDIR/pom.xml"
test "$3" = clean
test "$4" = verify
""")
        maven.chmod(0o755)
        for name in (tmpdir.name, "nested:temp"):
            with self.subTest(tmpdir=name):
                (self.repo / name).mkdir(exist_ok=True)
                result = subprocess.run(
                    ["sh", ".githooks/pre-commit"], cwd=self.repo, capture_output=True, text=True,
                    env=dict(self.git_env, TMPDIR=name, MAVEN_BASEDIR=str(self.repo), MAVEN_ARGS="--version",
                             MAVEN_OPTS="-version", MAVEN_DEBUG_OPTS="-version", JAVA_TOOL_OPTIONS="-version",
                             JDK_JAVA_OPTIONS="-version", _JAVA_OPTIONS="-version",
                             PATH=str(toolchain) + os.pathsep + os.environ["PATH"]),
                )
                self.assertEqual(0, result.returncode, result.stderr)
                self.assertEqual([], list((self.repo / name).glob("ari-pre-commit.*")))

    def test_installed_hook_rejects_an_index_change_during_verification(self):
        hooks = self.repo / ".githooks"
        hooks.mkdir()
        (hooks / "check_secrets.py").touch()
        (hooks / "run_tests.py").touch()
        (hooks / "verify").write_text("""
git -C "$ARI_TEST_FIXTURE_REPO" add second
""")
        (self.repo / "first").touch()
        self.git("add", ".")
        (self.repo / "second").touch()
        installed_hook = self.repo.parent / "installed-pre-commit"
        shutil.copyfile(HOOK, installed_hook)
        result = subprocess.run(
            ["sh", str(installed_hook)], cwd=self.repo, capture_output=True, text=True,
            env=dict(self.git_env, ARI_TEST_FIXTURE_REPO=str(self.repo)),
        )
        self.assertIn(b"second", self.git("ls-files", "-z").split(b"\0"))
        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("The Git index changed during verification", result.stderr)

    def test_hook_scans_and_removes_snapshot_with_relative_tmpdir(self):
        hooks = self.repo / ".githooks"
        hooks.mkdir()
        for filename in ("pre-commit", "check_secrets.py"):
            shutil.copyfile(Path(__file__).with_name(filename), hooks / filename)
        (self.repo / ".env.example").write_text("API_TOKEN" + "=fixture-value\n")
        tmpdir = self.repo / "relative tmp"
        tmpdir.mkdir()
        self.git("add", ".")
        # A checkout-only helper must neither run nor be needed by the bootstrap.
        (hooks / "staged_snapshot.py").write_text('raise SystemExit("unstaged helper ran")\n')
        installed_hook = self.repo.parent / "installed-pre-commit"
        shutil.copyfile(HOOK, installed_hook)
        (hooks / "pre-commit").write_text('printf "unstaged hook ran\\n" >&2\nexit 1\n')
        result = subprocess.run(
            ["sh", str(installed_hook)], cwd=self.repo, capture_output=True, text=True,
            env=dict(self.git_env, TMPDIR=tmpdir.name),
        )
        self.assertEqual(1, result.returncode)
        self.assertIn(".env.example:1: literal credential value", result.stderr)
        self.assertNotIn("unstaged helper ran", result.stderr)
        self.assertNotIn("unstaged hook ran", result.stderr)
        self.assertNotIn("fixture-value", result.stderr)
        self.assertEqual([], list(tmpdir.glob("ari-pre-commit.*")))

    def test_startup_interruption_cleans_the_launched_verifier_group(self):
        worker = """
from pathlib import Path
import signal
import sys

def finish(*_):
    Path(sys.argv[2]).write_text(str(Path.cwd()))
    raise SystemExit(0)

signal.signal(signal.SIGTERM, finish)
signal.alarm(10)
Path(sys.argv[1]).touch()
while True:
    signal.pause()
"""
        popen = subprocess.Popen
        cancellation_signals = (signal.SIGHUP, signal.SIGINT, signal.SIGTERM)
        previous = {sig: signal.getsignal(sig) for sig in cancellation_signals}
        try:
            for index, sig in enumerate(cancellation_signals):
                with self.subTest(signal=sig):
                    cancellation = BOOTSTRAP["Cancellation"]()
                    for installed in cancellation_signals:
                        signal.signal(installed, cancellation.record)
                    ready = self.snapshot / f"ready-{index}"
                    cleaned = self.snapshot / f"cleaned-{index}"
                    command = [sys.executable, "-I", "-B", "-c", worker, str(ready), str(cleaned)]
                    child = None

                    def launch(*args, **kwargs):
                        nonlocal child
                        child = popen(*args, **kwargs)
                        deadline = time.monotonic() + 5
                        while not ready.exists() and child.poll() is None and time.monotonic() < deadline:
                            time.sleep(0.01)
                        self.assertTrue(ready.exists(), "Verifier did not install its cleanup handler.")
                        signal.raise_signal(sig)
                        signal.raise_signal(cancellation_signals[(index + 1) % len(cancellation_signals)])
                        return child

                    try:
                        with patch.object(subprocess, "Popen", side_effect=launch):
                            with self.assertRaises(SystemExit) as result:
                                BOOTSTRAP["run_step"](command, self.snapshot, self.git_env, cancellation)
                        self.assertEqual(128 + sig, result.exception.code)
                        self.assertEqual(self.snapshot.resolve(), Path(cleaned.read_text()))
                        self.assertEqual(0, child.poll())
                        for installed in cancellation_signals:
                            self.assertEqual(cancellation.record, signal.getsignal(installed))
                    finally:
                        if child is not None and child.poll() is None:
                            child.kill()
                            child.wait(timeout=5)
        finally:
            for sig, handler in previous.items():
                signal.signal(sig, handler)

    def test_startup_interruption_takes_precedence_over_a_spawn_failure(self):
        popen = subprocess.Popen
        command = [str(self.snapshot / "missing-verifier")]
        attempts = 0

        def interrupted_launch(*args, **kwargs):
            nonlocal attempts
            signal.raise_signal(signal.SIGINT)
            attempts += 1
            return popen(*args, **kwargs)

        cancellation = BOOTSTRAP["Cancellation"]()
        with self.assertRaises(FileNotFoundError):
            BOOTSTRAP["run_step"](command, self.snapshot, self.git_env, cancellation)
        previous = signal.getsignal(signal.SIGINT)
        signal.signal(signal.SIGINT, cancellation.record)
        try:
            with patch.object(subprocess, "Popen", side_effect=interrupted_launch):
                with self.assertRaises(SystemExit) as result:
                    BOOTSTRAP["run_step"](command, self.snapshot, self.git_env, cancellation)
            self.assertEqual(130, result.exception.code)
            self.assertEqual(1, attempts)
            self.assertEqual(cancellation.record, signal.getsignal(signal.SIGINT))
        finally:
            signal.signal(signal.SIGINT, previous)

    def run_fixture_main(self, verify):
        signals = (signal.SIGHUP, signal.SIGINT, signal.SIGTERM, signal.SIGCHLD)
        previous = {sig: signal.getsignal(sig) for sig in signals}
        main = BOOTSTRAP["main"]
        check_output = subprocess.check_output

        def fixture_git_root(command, **kwargs):
            if command == ["git", "rev-parse", "--show-toplevel"]:
                return os.fsencode(self.repo) + b"\n"
            return check_output(command, **kwargs)

        try:
            with patch.dict(main.__globals__, {"verify_commit": verify}), patch.object(
                subprocess, "check_output", side_effect=fixture_git_root
            ):
                try:
                    return main()
                except SystemExit as error:
                    return error.code
        finally:
            for sig, handler in previous.items():
                signal.signal(sig, handler)

    def test_cancellation_after_verifier_exit_keeps_snapshot_for_worker(self):
        cleaned = self.repo.parent / "worker-cleaned"
        ready = self.repo.parent / "worker-ready"
        worker = """
from pathlib import Path
import signal
import sys
import time

def finish(*_):
    time.sleep(0.1)
    if Path.cwd().is_dir():
        Path(sys.argv[2]).touch()
    raise SystemExit(0)

signal.signal(signal.SIGTERM, finish)
signal.alarm(8)
Path(sys.argv[1]).touch()
while True:
    signal.pause()
"""
        leader = """
from pathlib import Path
import subprocess
import sys
import time

subprocess.Popen([sys.executable, "-c", *sys.argv[1:]], stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
deadline = time.monotonic() + 5
while not Path(sys.argv[2]).exists() and time.monotonic() < deadline:
    time.sleep(0.01)
raise SystemExit(0 if Path(sys.argv[2]).exists() else 1)
"""
        popen = subprocess.Popen
        running = []
        snapshots = []

        check_exited = BOOTSTRAP["verifier_has_exited"]

        def signal_at_handoff(pid):
            exited = check_exited(pid)
            if exited:
                signal.raise_signal(signal.SIGINT)
            return exited

        def launch(*args, **kwargs):
            process = popen(*args, **kwargs)
            if kwargs.get("start_new_session"):
                running.append(process)
            return process

        def verify(_repo, snapshot, *args):
            snapshots.append(snapshot)
            command = [sys.executable, "-c", leader, worker, str(ready), str(cleaned)]
            BOOTSTRAP["run_step"](command, snapshot, self.git_env, *args)

        try:
            with patch.object(subprocess, "Popen", side_effect=launch), patch.dict(
                BOOTSTRAP["run_step"].__globals__, {"verifier_has_exited": signal_at_handoff}
            ):
                result = self.run_fixture_main(verify)
            self.assertTrue(ready.is_file())
            self.assertEqual(130, result)
            self.assertTrue(cleaned.is_file())
            self.assertFalse(snapshots[0].exists())
        finally:
            for process in running:
                if process.returncode is None:
                    try:
                        os.killpg(process.pid, signal.SIGKILL)
                    except (ProcessLookupError, PermissionError):
                        pass
                    process.wait(timeout=5)

    def test_second_signal_during_snapshot_removal_keeps_first_status(self):
        snapshots = []
        rmtree = shutil.rmtree

        def verify(_repo, snapshot, *_):
            snapshots.append(snapshot)
            signal.raise_signal(signal.SIGINT)

        def remove(path, *args, **kwargs):
            if Path(path) in snapshots:
                signal.raise_signal(signal.SIGTERM)
            return rmtree(path, *args, **kwargs)

        with patch.object(shutil, "rmtree", side_effect=remove):
            result = self.run_fixture_main(verify)
        self.assertEqual(130, result)
        self.assertFalse(snapshots[0].exists())

    def test_process_group_ignores_zombies_but_waits_for_live_workers(self):
        with patch.object(
            subprocess, "check_output", side_effect=[
                b"72 Z+\n89 S\n", b"72 Z+\n72 D\n", b"", subprocess.TimeoutExpired("ps", 1)
            ]
        ) as probe:
            self.assertFalse(BOOTSTRAP["has_live_group_members"](72, 1))
            self.assertTrue(BOOTSTRAP["has_live_group_members"](72, 1))
            self.assertTrue(BOOTSTRAP["has_live_group_members"](72, 1))
            self.assertTrue(BOOTSTRAP["has_live_group_members"](72, 1))
        self.assertEqual(1, probe.call_args.kwargs["timeout"])

    def test_run_step_keeps_group_id_reserved_until_all_signals_are_done(self):
        process = Mock(pid=72)
        events = []
        process.wait.side_effect = lambda **kwargs: events.append(("reap", kwargs)) or 0
        process.poll.side_effect = lambda: events.append(("poll", None)) or 0
        run_step = BOOTSTRAP["run_step"]
        with patch.dict(run_step.__globals__, {
            "verifier_has_exited": Mock(return_value=True),
            "has_live_group_members": Mock(side_effect=[True, False]),
        }), patch.object(subprocess, "Popen", return_value=process), patch.object(
            os, "killpg", side_effect=lambda pid, sig: events.append(("signal", sig))
        ):
            run_step(["fixture"], self.snapshot, self.git_env, BOOTSTRAP["Cancellation"]())

        self.assertEqual([("signal", signal.SIGTERM), ("reap", {"timeout": 0})], events)

    def test_run_step_does_not_signal_if_verifier_ownership_is_lost(self):
        process = Mock(pid=72)
        run_step = BOOTSTRAP["run_step"]
        with patch.dict(run_step.__globals__, {
            "verifier_has_exited": Mock(side_effect=ChildProcessError),
        }), patch.object(subprocess, "Popen", return_value=process), patch.object(os, "killpg") as send:
            with self.assertRaises(BOOTSTRAP["VerificationTeardownError"]):
                run_step(["fixture"], self.snapshot, self.git_env, BOOTSTRAP["Cancellation"]())
        send.assert_not_called()
        process.wait.assert_not_called()

    def test_waitid_probes_exit_without_reaping_the_verifier(self):
        observe = BOOTSTRAP["verifier_has_exited"]
        waitid = Mock(side_effect=[None, object()])
        with patch.multiple(os, create=True, P_PID=1, WEXITED=2, WNOHANG=4, WNOWAIT=8, waitid=waitid):
            self.assertFalse(observe(72))
            self.assertTrue(observe(72))
        self.assertEqual([call(1, 72, 14), call(1, 72, 14)], waitid.call_args_list)

    def test_forced_teardown_waits_for_live_workers_after_sending_sigkill(self):
        process = Mock(pid=72)
        stop = BOOTSTRAP["stop_verification_group"]
        probe = Mock(side_effect=[True, True, False])
        with patch.dict(stop.__globals__, {"has_live_group_members": probe}), patch.object(
            os, "killpg"
        ) as send, patch.object(time, "monotonic", side_effect=[0, 45, 45, 46, 47, 49.5]), patch.object(
            time, "sleep"
        ) as pause:
            stop(process)
        self.assertEqual([call(72, signal.SIGTERM), call(72, signal.SIGKILL)], send.call_args_list)
        self.assertEqual([call(72, 1), call(72, 1), call(72, 0.5)], probe.call_args_list)
        pause.assert_called_once()
        process.poll.assert_not_called()
        process.wait.assert_called_once_with(timeout=0)

    def test_unconfirmed_teardown_retains_snapshot_without_waiting_again(self):
        snapshots = []
        process = MagicMock(pid=72)
        run_step = BOOTSTRAP["run_step"]
        stop = BOOTSTRAP["stop_verification_group"]

        def verify(_repo, snapshot, cancellation):
            snapshots.append(snapshot)
            self.addCleanup(shutil.rmtree, snapshot, ignore_errors=True)

            def launch(*args, **kwargs):
                cancellation.record(signal.SIGINT, None)
                return process

            with patch.object(subprocess, "Popen", side_effect=launch), patch.object(
                os, "killpg"
            ), patch.object(time, "monotonic", side_effect=[0, 45, 45, 50]), patch.dict(
                stop.__globals__, {"has_live_group_members": Mock(return_value=True)}
            ):
                run_step(["fixture"], snapshot, self.git_env, cancellation)

        with redirect_stderr(StringIO()) as errors:
            self.assertEqual(130, self.run_fixture_main(verify))
        self.assertIn(str(snapshots[0]), errors.getvalue())
        self.assertTrue(snapshots[0].is_dir())
        self.assertEqual(0o700, snapshots[0].stat().st_mode & 0o777)
        process.wait.assert_not_called()
        process.__exit__.assert_not_called()

    def test_installed_hook_waits_for_build_cleanup_when_terminated(self):
        self.assert_hook_waits_for_cleanup("""
trap 'test -d "$PWD" && touch "$ARI_TEST_CLEANED"; exit 143' TERM
printf '%s\\n' "$PWD" > "$ARI_TEST_STARTED"
attempt=0
while [ "$attempt" -lt 100 ]; do
    sleep 0.1
    attempt=$((attempt + 1))
done
""")

    def test_installed_hook_keeps_snapshot_for_worker_after_verifier_exits(self):
        state = self.assert_hook_waits_for_cleanup("""
leader=$$
trap 'exit 143' TERM
(
    cleanup() {
        attempt=0
        while [ "$attempt" -lt 100 ]; do
            state=$(ps -p "$leader" -o stat=) || exit 1
            case "$state" in
                *Z*) break ;;
            esac
            sleep 0.05
            attempt=$((attempt + 1))
        done
        [ "$attempt" -lt 100 ] || exit 1
        sleep 0.2
        test -d "$PWD" && printf '%s\n' "$state" > "$ARI_TEST_CLEANED"
        exit 143
    }
    trap cleanup TERM
    printf '%s\\n' "$PWD" > "$ARI_TEST_STARTED"
    attempt=0
    while [ "$attempt" -lt 100 ]; do
        sleep 0.1
        attempt=$((attempt + 1))
    done
) &
wait
""")
        self.assertTrue(state.lstrip().startswith("Z"), state)

    def assert_hook_waits_for_cleanup(self, script):
        hooks = self.repo / ".githooks"
        hooks.mkdir()
        (hooks / "check_secrets.py").touch()
        (hooks / "run_tests.py").touch()
        (hooks / "verify").write_text(script)
        self.git("add", ".")
        installed_hook = self.repo.parent / "installed-pre-commit"
        shutil.copyfile(HOOK, installed_hook)
        started = self.repo.parent / "started"
        cleaned = self.repo.parent / "cleaned"
        env = dict(self.git_env, ARI_TEST_STARTED=str(started), ARI_TEST_CLEANED=str(cleaned))
        with subprocess.Popen(["sh", str(installed_hook)], cwd=self.repo, env=env,
                              stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL) as process:
            try:
                deadline = time.monotonic() + 10
                while not started.exists() and process.poll() is None and time.monotonic() < deadline:
                    time.sleep(0.01)
                self.assertTrue(started.exists(), "The fixture build did not start.")
                snapshot = Path(started.read_text().strip())
                process.terminate()
                self.assertEqual(143, process.wait(timeout=10))
            finally:
                if process.poll() is None:
                    process.kill()
        self.assertTrue(cleaned.exists(), "The fixture build did not finish its cleanup.")
        self.assertFalse(snapshot.exists())
        return cleaned.read_text()

    def stage_reviewed_hook(self):
        source = self.repo / ".githooks"
        source.mkdir()
        hook = source / "pre-commit"
        shutil.copyfile(HOOK, hook)
        hook.chmod(0o755)
        self.git("add", ".")
        self.git("-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                 "-c", "commit.gpgsign=false", "-c", "core.hooksPath=/dev/null",
                 "commit", "--quiet", "-m", "Stage reviewed hook")
        return hook

    def run_installer(self, checkout=None, env=None):
        readme = HOOK.parents[1] / "README.md"
        local_checks = readme.read_text().split("## Local commit checks", 1)[1]
        installer = local_checks.split("```sh\n", 1)[1].split("```", 1)[0]
        return subprocess.run(["sh", "-c", installer], cwd=checkout or self.repo, env=env or self.git_env,
                              capture_output=True, text=True, timeout=10)

    def test_installer_refuses_unsupported_python_before_writing_config(self):
        self.stage_reviewed_hook()
        config = self.repo / ".git" / "config"
        before = config.read_bytes()
        shim_dir = self.repo.parent / "older-python"
        shim_dir.mkdir()
        python = shim_dir / "python3"
        python.write_text("""#!/bin/sh
if [ "$3" = -c ]; then
    case "$4" in
        *sys.version_info*) exit 1 ;;
    esac
fi
exec "$ARI_TEST_PYTHON" "$@"
""")
        python.chmod(0o755)
        env = dict(self.git_env, ARI_TEST_PYTHON=sys.executable,
                   PATH=str(shim_dir) + os.pathsep + self.git_env["PATH"])

        result = self.run_installer(env=env)

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("requires Python 3.8", result.stderr)
        self.assertEqual(before, config.read_bytes())
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())

    def test_installer_and_bootstrap_preserve_a_trailing_newline_in_the_checkout(self):
        self.stage_reviewed_hook()
        checkout = self.repo.with_name(self.repo.name + "\n")
        self.git("clone", "--quiet", str(self.repo), str(checkout))
        original_config = self.repo / ".git" / "config"
        before = original_config.read_bytes()

        install = self.run_installer(checkout=checkout)

        self.assertEqual(0, install.returncode, install.stderr)
        self.assertEqual(before, original_config.read_bytes())
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())
        self.assertTrue((checkout / ".git" / "ari-hooks" / "pre-commit").is_file())
        hooks = checkout / ".githooks"
        shutil.copyfile(HOOK.with_name("check_secrets.py"), hooks / "check_secrets.py")
        (checkout / ".env.example").write_text("API_TOKEN" + "=fixture-value\n")
        self.git("-C", str(checkout), "add", ".")
        result = subprocess.run(
            ["git", "-C", str(checkout), "hook", "run", "pre-commit"],
            env=self.git_env, capture_output=True, text=True, timeout=10,
        )
        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn(".env.example:1: literal credential value", result.stderr)
        self.assertNotIn("fixture-value", result.stderr)

    def test_installer_leaves_shared_config_alone_when_a_branch_include_controls_hooks(self):
        self.stage_reviewed_hook()
        self.git("branch", "-M", "main")
        include = self.repo / "branch-hooks.conf"
        include.write_text("[core]\n    hooksPath = included-hooks\n")
        self.git("config", "--local", "core.hooksPath", "original-hooks")
        self.git("config", "--local", "--add", "includeIf.onbranch:main.path", str(include))
        self.assertEqual(b"included-hooks", self.git("config", "--get", "core.hooksPath").strip())
        config = self.repo / ".git" / "config"
        before = config.read_bytes()

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("A Git config include controls core.hooksPath", result.stderr)
        self.assertEqual(before, config.read_bytes())
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())
        self.assertEqual(b"original-hooks", self.git(
            "config", "--local", "--no-includes", "--get", "core.hooksPath"
        ).strip())
        self.git("switch", "--quiet", "-c", "another-branch")
        self.assertEqual(b"original-hooks", self.git("config", "--get", "core.hooksPath").strip())

    def test_installer_does_not_change_hooks_when_an_inactive_branch_has_an_override(self):
        self.stage_reviewed_hook()
        self.git("branch", "-M", "main")
        self.git("branch", "other")
        other_hooks = self.repo / "other-hooks"
        other_hooks.mkdir()
        original = other_hooks / "commit-msg"
        original.write_text("#!/bin/sh\nexit 0\n")
        original.chmod(0o755)
        include = self.repo / "other-config"
        include.write_text("[core]\n    hooksPath = other-hooks\n")
        self.git("config", "--local", "--add", "includeIf.onbranch:other.path", str(include))
        config = self.repo / ".git" / "config"
        with config.open("a") as file:
            file.write("[core]\n    abbrev = 12\n")
        self.git("switch", "--quiet", "other")
        self.assertEqual(b"other-hooks", self.git("config", "--get", "core.hooksPath").strip())
        self.git("switch", "--quiet", "main")
        before = config.read_bytes()

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("Branch-conditional Git config", result.stderr)
        self.assertEqual(before, config.read_bytes())
        self.assertTrue(os.access(original, os.X_OK))
        self.git("switch", "--quiet", "other")
        self.assertEqual(b"other-hooks", self.git("config", "--get", "core.hooksPath").strip())

    def test_installer_leaves_worktree_config_alone_when_an_include_controls_hooks(self):
        self.stage_reviewed_hook()
        self.git("config", "--local", "extensions.worktreeConfig", "true")
        include = self.repo / "worktree-include.conf"
        include.write_text("[core]\n    hooksPath = included-hooks\n")
        self.git("config", "--worktree", "--add", "include.path", str(include))
        config = self.repo / ".git" / "config.worktree"
        before = config.read_bytes()

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("A Git config include controls core.hooksPath", result.stderr)
        self.assertEqual(before, config.read_bytes())
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())

    def test_installer_preserves_shared_branch_hooks_when_writing_worktree_scope(self):
        self.stage_reviewed_hook()
        self.git("branch", "-M", "main")
        self.git("branch", "other")
        self.git("config", "--local", "extensions.worktreeConfig", "true")
        include = self.repo / "branch-hooks.conf"
        include.write_text("[core]\n    hooksPath = other-hooks\n")
        self.git("config", "--local", "--add", "includeIf.onbranch:other.path", str(include))
        config = self.repo / ".git" / "config"
        before = config.read_bytes()

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("Branch-conditional Git config", result.stderr)
        self.assertEqual(before, config.read_bytes())
        self.assertFalse((self.repo / ".git" / "config.worktree").exists())
        self.git("switch", "--quiet", "other")
        self.assertEqual(b"other-hooks", self.git("config", "--get", "core.hooksPath").strip())

    def test_installer_refuses_to_activate_other_executable_hooks_at_destination(self):
        self.stage_reviewed_hook()
        destination = self.repo / ".git" / "ari-hooks"
        destination.mkdir()
        existing = destination / "pre-push"
        existing.write_text("#!/bin/sh\nexit 0\n")
        existing.chmod(0o755)
        config = self.repo / ".git" / "config"
        before = config.read_bytes()

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("The ARI destination contains an existing hook", result.stderr)
        self.assertEqual(before, config.read_bytes())
        self.assertTrue(os.access(existing, os.X_OK))
        self.assertFalse((destination / "pre-commit").exists())

    def test_installer_refuses_unlistable_active_and_destination_hook_directories(self):
        self.stage_reviewed_hook()
        active = self.repo / "custom-hooks"
        active.mkdir()
        destination = self.repo / ".git" / "ari-hooks"
        destination.mkdir()
        self.git("config", "core.hooksPath", active.name)
        config = self.repo / ".git" / "config"
        before = config.read_bytes()

        for directory in (active, destination):
            with self.subTest(directory=directory.name):
                hook = directory / "pre-push"
                hook.write_text("#!/bin/sh\nexit 0\n")
                hook.chmod(0o755)
                directory.chmod(0o300)
                try:
                    if os.access(directory, os.R_OK):
                        self.skipTest("Fixture requires a user subject to directory permissions.")
                    self.assertTrue(os.access(hook, os.X_OK))
                    result = self.run_installer()
                finally:
                    directory.chmod(0o700)
                    hook.unlink()

                self.assertEqual(1, result.returncode, result.stderr)
                self.assertIn("Cannot inspect the existing hooks directory", result.stderr)
                self.assertEqual(before, config.read_bytes())
                self.assertFalse((destination / "pre-commit").exists())

    def test_installer_preserves_receive_hooks_resolved_from_git_directory(self):
        self.stage_reviewed_hook()
        self.git("config", "core.hooksPath", "custom hooks")
        git_dir = self.repo / ".git"
        receive_dir = git_dir / "custom hooks"
        receive_dir.mkdir()
        hook = receive_dir / "pre-receive"
        hook.write_text("#!/bin/sh\n: > received-marker\n")
        hook.chmod(0o755)
        self.git("push", "--quiet", ".", "HEAD:refs/heads/fixture-received")
        self.assertTrue((git_dir / "received-marker").is_file())
        self.assertFalse((self.repo / "custom hooks").exists())
        before = (git_dir / "config").read_bytes()

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("would disable the existing hook", result.stderr)
        self.assertIn("pre-receive", result.stderr)
        self.assertEqual(before, (git_dir / "config").read_bytes())
        self.assertFalse((git_dir / "ari-hooks").exists())

    def test_installer_preserves_active_hooks_directory_ending_in_a_newline(self):
        self.stage_reviewed_hook()
        active = self.repo / "custom hooks\n"
        active.mkdir()
        hook = active / "pre-push"
        hook.write_text("#!/bin/sh\nexit 0\n")
        hook.chmod(0o755)
        self.git("config", "core.hooksPath", active.name)
        config = self.repo / ".git" / "config"
        before = config.read_bytes()

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("would disable the existing hook", result.stderr)
        self.assertEqual(before, config.read_bytes())
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())

    def test_installer_preserves_active_hooks_in_effective_directory(self):
        self.stage_reviewed_hook()
        active = self.repo / "configured hooks"
        active.mkdir()
        pre_push = active / "pre-push"
        pre_push.write_text("#!/bin/sh\nexit 0\n")
        pre_push.chmod(0o755)
        self.git("config", "core.hooksPath", active.name)

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("would disable the existing hook", result.stderr)
        self.assertIn("pre-push", result.stderr)
        self.assertEqual(active.name, self.git("config", "--get", "core.hooksPath").decode().strip())
        self.assertTrue(pre_push.is_file())
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())

    def test_installer_uses_reviewed_bytes_and_preserves_hooks_already_in_ari_directory(self):
        source = self.stage_reviewed_hook()
        expected = source.read_bytes()
        destination = self.repo / ".git" / "ari-hooks"
        template = self.repo / ".git" / "hooks" / "pre-push.sample"
        template.parent.mkdir(exist_ok=True)
        template.touch()
        template.chmod(0o755)
        source.write_text("unstaged fixture")

        result = self.run_installer()

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual(expected, (destination / "pre-commit").read_bytes())
        self.assertEqual(destination.resolve(), Path(self.git("config", "--get", "core.hooksPath").decode().strip()))
        local_hook = destination / "commit-msg"
        local_hook.write_text("#!/bin/sh\nexit 0\n")
        local_hook.chmod(0o755)
        result = self.run_installer()
        self.assertEqual(0, result.returncode, result.stderr)
        self.assertTrue(local_hook.is_file())

    def test_installer_migrates_existing_reviewed_checkout_hook(self):
        self.stage_reviewed_hook()
        self.git("config", "core.hooksPath", ".githooks")

        result = self.run_installer()

        self.assertEqual(0, result.returncode, result.stderr)
        self.assertEqual((self.repo / ".git" / "ari-hooks").resolve(),
                         Path(self.git("config", "--get", "core.hooksPath").decode().strip()))

    def test_installer_refuses_a_shared_migration_when_a_linked_worktree_exists(self):
        self.stage_reviewed_hook()
        self.git("config", "--local", "core.hooksPath", "local hooks")
        linked = self.repo.parent / "linked\nworktree checkout"
        self.git("worktree", "add", "--quiet", "--detach", str(linked), "HEAD")
        active = linked / "local hooks"
        active.mkdir()
        sibling_hook = active / "pre-push"
        sibling_hook.write_text("#!/bin/sh\nexit 0\n")
        sibling_hook.chmod(0o755)
        config = self.repo / ".git" / "config"
        before = config.read_bytes()

        result = self.run_installer()

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("multiple worktrees", result.stderr)
        self.assertEqual(before, config.read_bytes())
        self.assertEqual(active.resolve(), Path(self.git(
            "-C", str(linked), "rev-parse", "--path-format=absolute", "--git-path", "hooks"
        ).decode().strip()))
        self.assertTrue(os.access(sibling_hook, os.X_OK))
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())

    def test_installer_does_not_change_shared_config_if_worktree_listing_fails(self):
        self.stage_reviewed_hook()
        self.git("config", "--local", "core.hooksPath", "local hooks")
        tools = self.repo.parent / "simulated tools"
        tools.mkdir()
        git_shim = tools / "git"
        git_shim.write_text("""#!/bin/sh
if [ "$1" = worktree ] && [ "$2" = list ]; then
    exit 2
fi
exec "$ARI_TEST_GIT" "$@"
""")
        git_shim.chmod(0o755)
        env = dict(self.git_env, ARI_TEST_GIT=shutil.which("git"),
                   PATH=str(tools) + os.pathsep + self.git_env["PATH"])

        result = self.run_installer(env=env)

        self.assertEqual(1, result.returncode, result.stderr)
        self.assertIn("Could not verify the registered worktrees", result.stderr)
        self.assertEqual(b"local hooks", self.git("config", "--get", "core.hooksPath").strip())
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())

    def test_installer_upgrades_an_already_selected_shared_hook_without_a_config_write(self):
        self.stage_reviewed_hook()
        first = self.run_installer()
        self.assertEqual(0, first.returncode, first.stderr)
        linked = self.repo.parent / "linked checkout"
        self.git("worktree", "add", "--quiet", "--detach", str(linked), "HEAD")
        config_lock = self.repo / ".git" / "config.lock"
        config_lock.touch()
        try:
            upgrade = self.run_installer(checkout=linked)
        finally:
            config_lock.unlink()
        self.assertEqual(0, upgrade.returncode, upgrade.stderr)

    def test_installer_updates_only_the_linked_worktree_hooks_path(self):
        self.stage_reviewed_hook()
        self.git("config", "--local", "core.hooksPath", "shared hooks")
        self.git("config", "--local", "extensions.worktreeConfig", "true")
        linked = self.repo.parent / "linked checkout"
        self.git("worktree", "add", "--quiet", "--detach", str(linked), "HEAD")
        self.git("-C", str(linked), "config", "--worktree", "core.hooksPath", "linked hooks")

        result = self.run_installer(checkout=linked)

        self.assertEqual(0, result.returncode, result.stderr)
        git_dir = self.git("-C", str(linked), "rev-parse", "--path-format=absolute", "--git-dir").decode().strip()
        effective = self.git("-C", str(linked), "rev-parse", "--path-format=absolute", "--git-path", "hooks")
        self.assertEqual(Path(git_dir) / "ari-hooks", Path(effective.decode().strip()))
        self.assertTrue((Path(git_dir) / "ari-hooks" / "pre-commit").is_file())
        self.assertEqual(b"shared hooks", self.git("config", "--get", "core.hooksPath").strip())

    def test_installer_refuses_a_command_scope_hooks_override(self):
        self.stage_reviewed_hook()
        self.git("config", "--local", "core.hooksPath", "shared hooks")
        env = dict(self.git_env, GIT_CONFIG_COUNT="1", GIT_CONFIG_KEY_0="core.hooksPath",
                   GIT_CONFIG_VALUE_0="temporary hooks")

        result = self.run_installer(env=env)

        self.assertNotEqual(0, result.returncode)
        self.assertIn("command-scope", result.stderr)
        self.assertEqual(b"shared hooks", self.git("config", "--get", "core.hooksPath").strip())
        self.assertFalse((self.repo / ".git" / "ari-hooks").exists())

    def test_installer_preserves_unrecognized_or_symlinked_destination_hook(self):
        source = self.stage_reviewed_hook()
        destination = self.repo / ".git" / "ari-hooks"
        destination.mkdir()
        target = destination / "pre-commit"
        content = b"fixture custom hook\n"
        (self.repo / "unrelated-file").write_bytes(content)
        self.git("add", "unrelated-file")
        self.git("-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                 "-c", "commit.gpgsign=false", "-c", "core.hooksPath=/dev/null",
                 "commit", "--quiet", "-m", "Stage unrelated file with the same bytes")
        self.git("config", "--local", "core.hooksPath", str(destination))
        for symlink in (False, True):
            with self.subTest(symlink=symlink):
                if symlink:
                    target.symlink_to(source)
                else:
                    target.write_bytes(content)
                result = self.run_installer()
                self.assertNotEqual(0, result.returncode)
                self.assertEqual(symlink, target.is_symlink())
                self.assertEqual(source.read_bytes() if symlink else content, target.read_bytes())
                target.unlink()

    def test_installer_upgrades_an_earlier_reviewed_bootstrap(self):
        source = self.stage_reviewed_hook()
        destination = self.repo / ".git" / "ari-hooks"
        first_install = self.run_installer()
        self.assertEqual(0, first_install.returncode, first_install.stderr)
        source.write_bytes(source.read_bytes() + b"\n# Reviewed fixture update\n")
        self.git("add", ".githooks/pre-commit")
        self.git("-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid",
                 "-c", "commit.gpgsign=false", "-c", "core.hooksPath=/dev/null",
                 "commit", "--quiet", "-m", "Update the reviewed hook")

        second_install = self.run_installer()

        self.assertEqual(0, second_install.returncode, second_install.stderr)
        self.assertEqual(source.read_bytes(), (destination / "pre-commit").read_bytes())

    def test_runner_rejects_an_empty_scanner_test_suite(self):
        (self.repo / "test_empty.py").touch()
        result = subprocess.run(
            [sys.executable, str(Path(__file__).with_name("run_tests.py")), str(self.repo), "test_empty.py"],
            capture_output=True, text=True,
        )
        self.assertEqual(1, result.returncode)
        self.assertIn("No tests found", result.stderr)
