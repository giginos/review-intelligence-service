import hashlib
import json
import os
from pathlib import Path
import shutil
import stat
import subprocess
import tempfile
import unittest


ROOT = Path(__file__).resolve().parents[1]
DOCKER_STUB = r"""#!/usr/bin/env python3
import json, os, sys
from pathlib import Path
args = sys.argv[1:]
secret = Path(os.environ["ARI_DB_PASS_FILE"])
secret_available = secret.is_file() and os.environ.get("ARI_DB_PASS") == secret.read_text().strip()
import_input = sys.stdin.buffer.read().hex() if args[-2] in ("import", "import-comparator") and args[-1] == "-" else None
with open(os.environ["ARI_DOCKER_TEST_LOG"], "a") as log:
    log.write(json.dumps([args, str(secret), secret_available, import_input]) + "\n")
if "run" in args and any(command in args for command in ("tests", "precheck", "extract", "analyze", "result", "compare", "comparison")):
    sys.exit(int(os.environ.get("ARI_DOCKER_TEST_EXIT", "0")))
"""


class DockerWorkflowTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)
        shutil.copy(ROOT / "Makefile", self.root)
        shutil.copy(ROOT / "compose.yaml", self.root)
        (self.root / "ops").mkdir()
        shutil.copy(ROOT / "ops" / "compose.sh", self.root / "ops")
        shutil.copy(ROOT / "ops" / "test-db-roles.sql", self.root / "ops")
        docker = self.root / "docker"
        docker.write_text(DOCKER_STUB, encoding="utf-8")
        docker.chmod(0o755)
        self.trace = self.root / "trace.jsonl"

    def run_make(self, target, test_exit=0):
        env = dict(os.environ, PATH=f"{self.root}:{os.environ['PATH']}",
                   ARI_DOCKER_TEST_LOG=str(self.trace), ARI_DOCKER_TEST_EXIT=str(test_exit),
                   COMPOSE_FILE="unrelated.yaml", COMPOSE_ENV_FILES="unrelated.env")
        for name in ("MAKEFLAGS", "MFLAGS", "GNUMAKEFLAGS", "MAKEFILES"):
            env.pop(name, None)
        return subprocess.run(["make", target], cwd=self.root, env=env, capture_output=True, text=True)

    def local_project(self):
        digest = hashlib.sha256(os.fsencode(self.root.resolve())).hexdigest()
        return f"ari-local-{digest[:16]}"

    def compose_prefix(self, project):
        return [
            "compose", "--project-name", project, "--project-directory", str(self.root.resolve()),
            "--file", str(self.root.resolve() / "compose.yaml"), "--env-file", os.devnull,
        ]

    def test_uses_the_local_compose_file_even_with_ambient_defaults(self):
        result = self.run_make("status")
        self.assertEqual(0, result.returncode, result.stderr)
        call = json.loads(self.trace.read_text())
        self.assertEqual([*self.compose_prefix(self.local_project()), "ps", "--all"], call[0])

    def test_distinct_checkouts_use_distinct_local_projects(self):
        original_root = self.root
        first = self.run_make("status")
        self.assertEqual(0, first.returncode, first.stderr)
        alternate = original_root / "second checkout"
        alternate.mkdir()
        for filename in ("Makefile", "compose.yaml", "docker"):
            shutil.copy(original_root / filename, alternate)
        shutil.copytree(original_root / "ops", alternate / "ops")
        self.root = alternate
        second = self.run_make("status")
        self.assertEqual(0, second.returncode, second.stderr)
        projects = [json.loads(line)[0][2] for line in self.trace.read_text().splitlines()]
        self.assertEqual(2, len(set(projects)))
        self.assertEqual(self.local_project(), projects[-1])

    def test_run_starts_database_before_starting_service(self):
        result = self.run_make("run")
        self.assertEqual(0, result.returncode, result.stderr)
        first, second = [json.loads(line) for line in self.trace.read_text().splitlines()]
        self.assertEqual([*self.compose_prefix(self.local_project()), "up", "-d", "--wait", "--wait-timeout", "60", "postgres"], first[0])
        self.assertEqual([*self.compose_prefix(self.local_project()), "run", "--build", "--no-deps", "--rm", "service", "--help"], second[0])
        secret = Path(first[1])
        self.assertTrue(first[2])
        self.assertEqual(0o600, stat.S_IMODE(secret.stat().st_mode))
        self.assertEqual(64, len(secret.read_text().strip()))
        original = secret.read_text()
        retry = self.run_make("run")
        self.assertEqual(0, retry.returncode, retry.stderr)
        self.assertEqual(original, secret.read_text())

    def test_import_passes_only_application_env_names_and_streams_the_file(self):
        batch = self.root / "batch with spaces.json"
        batch.write_bytes('{"schemaVersion":1,\r\n"reviews":[{"text":"Grüße"}]}\r\n'.encode("utf-8"))
        env = dict(os.environ, PATH=f"{self.root}:{os.environ['PATH']}", ARI_DOCKER_TEST_LOG=str(self.trace))
        for command in ("import", "import-comparator"):
            with self.subTest(command=command):
                result = subprocess.run(["sh", "ops/compose.sh", "run", command, batch.name],
                                        cwd=self.root, env=env, stdin=subprocess.DEVNULL, capture_output=True, text=True)
                self.assertEqual(0, result.returncode, result.stderr)
                calls = [json.loads(line) for line in self.trace.read_text().splitlines()]
                self.assertEqual([*self.compose_prefix(self.local_project()), "run", "-T", "--build", "--no-deps",
                                  "--rm", "-e", "ARI_DATABASE_URL", "-e", "ARI_APP_PASSWORD", "service", command, "-"],
                                 calls[-1][0])
                self.assertEqual(batch.read_bytes().hex(), calls[-1][3])

    def test_snapshot_commands_pass_only_application_env_names_and_keep_the_exit_code(self):
        env = dict(os.environ, PATH=f"{self.root}:{os.environ['PATH']}", ARI_DOCKER_TEST_LOG=str(self.trace),
                   ARI_DOCKER_TEST_EXIT="3")
        for arguments in ([cmd, "42", "2026-12-30", "600"] for cmd in ("precheck", "extract", "analyze")):
            self.assert_application_run(arguments, env)
        for arguments in (["result", "42"], ["compare", "42", "43", "2026-12-30"], ["comparison", "42"]):
            self.assert_application_run(arguments, env)

    def assert_application_run(self, arguments, env):
        with self.subTest(command=arguments[0]):
            result = subprocess.run(["sh", "ops/compose.sh", "run", *arguments], cwd=self.root,
                                    env=env, stdin=subprocess.DEVNULL, capture_output=True, text=True)
            self.assertEqual(3, result.returncode, result.stderr)
            calls = [json.loads(line) for line in self.trace.read_text().splitlines()]
            self.assertEqual([*self.compose_prefix(self.local_project()), "run", "-T", "--build", "--no-deps",
                              "--rm", "-e", "ARI_DATABASE_URL", "-e", "ARI_APP_PASSWORD", "service", *arguments],
                             calls[-1][0])

    def test_dashboard_publishes_to_loopback_and_passes_only_viewer_configuration(self):
        env = dict(os.environ, PATH=f"{self.root}:{os.environ['PATH']}", ARI_DOCKER_TEST_LOG=str(self.trace))
        result = subprocess.run(["sh", "ops/compose.sh", "run", "dashboard"], cwd=self.root, env=env,
                                stdin=subprocess.DEVNULL, capture_output=True, text=True)
        self.assertEqual(0, result.returncode, result.stderr)
        calls = [json.loads(line) for line in self.trace.read_text().splitlines()]
        self.assertEqual([*self.compose_prefix(self.local_project()), "run", "-T", "--build", "--no-deps",
                          "--rm", "--publish", "127.0.0.1:8080:8080", "-e", "ARI_DATABASE_URL",
                          "-e", "ARI_DASHBOARD_PASSWORD", "service", "dashboard", "--container"], calls[-1][0])

    def test_failed_integration_run_removes_only_its_own_project(self):
        result = self.run_make("integration-test", test_exit=9)
        self.assertNotEqual(0, result.returncode)
        calls = [json.loads(line) for line in self.trace.read_text().splitlines()]
        project = calls[0][0][2]
        self.assertTrue(project.startswith("ari-test-"))
        prefix = self.compose_prefix(project)
        self.assertEqual(["up", "exec", "run", "down"], [call[0][len(prefix)] for call in calls])
        self.assertTrue(all(call[0][:len(prefix)] == prefix for call in calls))
        self.assertTrue(all(call[0][2] == project and call[2] for call in calls))
        self.assertEqual(["down", "--volumes", "--remove-orphans", "--rmi", "local"], calls[-1][0][len(prefix):])
        self.assertFalse(Path(calls[0][1]).exists())
        self.assertEqual([], list((self.root / ".ari-local").iterdir()))


if __name__ == "__main__":
    unittest.main()
