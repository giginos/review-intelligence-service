import os
from pathlib import Path
import shutil
import subprocess
import sys
import tempfile
import unittest

from staged_snapshot import materialize, verify_links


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
        self.git("init", "--quiet")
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

    def test_hook_scans_and_removes_snapshot_with_relative_tmpdir(self):
        hooks = self.repo / ".githooks"
        hooks.mkdir()
        for filename in ("pre-commit", "staged_snapshot.py", "check_secrets.py"):
            shutil.copyfile(Path(__file__).with_name(filename), hooks / filename)
        (self.repo / ".env.example").write_text("API_TOKEN=" + "fixture-value\n")
        tmpdir = self.repo / "relative tmp"
        tmpdir.mkdir()
        self.git("add", ".")
        result = subprocess.run(
            ["sh", ".githooks/pre-commit"], cwd=self.repo, capture_output=True, text=True,
            env=dict(self.git_env, TMPDIR=tmpdir.name),
        )
        self.assertEqual(1, result.returncode)
        self.assertIn(".env.example:1: literal credential value", result.stderr)
        self.assertNotIn("fixture-value", result.stderr)
        self.assertEqual([], list(tmpdir.glob("ari-pre-commit.*")))

    def test_runner_rejects_an_empty_scanner_test_suite(self):
        (self.repo / "test_empty.py").touch()
        result = subprocess.run(
            [sys.executable, str(Path(__file__).with_name("run_tests.py")), str(self.repo), "test_empty.py"],
            capture_output=True, text=True,
        )
        self.assertEqual(1, result.returncode)
        self.assertIn("No tests found", result.stderr)
