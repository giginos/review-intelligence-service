import os
from pathlib import Path
import subprocess
import sys


def materialize(repo, snapshot, env=None):
    git = ["git", "--no-replace-objects", "-C", str(repo)]
    tree = subprocess.check_output([*git, "write-tree"], env=env).strip().decode("ascii")
    entries = subprocess.check_output([*git, "ls-tree", "-r", "-z", tree], env=env)
    links = []
    for entry in entries.split(b"\0"):
        if not entry:
            continue
        metadata, name = entry.split(b"\t", 1)
        mode, kind, oid = metadata.decode("ascii").split()
        if kind != "blob" or mode not in {"100644", "100755", "120000"}:
            raise ValueError("The staged tree contains an unsupported file type.")

        path = snapshot / os.fsdecode(name)
        path.parent.mkdir(parents=True, exist_ok=True)
        blob = [*git, "cat-file", "blob", oid]
        if mode == "120000":
            links.append((path, subprocess.check_output(blob, env=env)))
        else:
            with path.open("xb") as file:
                subprocess.run(blob, stdout=file, env=env, check=True)
            path.chmod(int(mode[-3:], 8))

    # Create links only after writing all files so materialization never traverses a link.
    for path, target in links:
        path.symlink_to(os.fsdecode(target))


def verify_links(snapshot):
    snapshot = snapshot.resolve(strict=True)
    for path in snapshot.rglob("*"):
        if path.is_symlink():
            try:
                target = Path(os.readlink(path))
                if target.is_absolute():
                    raise ValueError
                resolved = path.parent
                for part in target.parts:
                    resolved = (resolved / part).resolve(strict=True)
                    resolved.relative_to(snapshot)
                # Path normalizes trailing separators. The kernel checks the stored target as-is.
                path.stat()
            except (OSError, RuntimeError, ValueError):
                raise ValueError(
                    "A staged symlink is absolute, leaves the snapshot, is dangling or forms a cycle."
                ) from None


if __name__ == "__main__":
    try:
        root = Path(sys.argv[2]).resolve(strict=True)
        materialize(Path(sys.argv[1]), root)
        verify_links(root)
    except (OSError, subprocess.SubprocessError, ValueError) as error:
        # Filesystem and subprocess errors can include unscanned paths or link targets.
        message = str(error) if isinstance(error, ValueError) else "Cannot read the staged snapshot."
        sys.exit(message)
