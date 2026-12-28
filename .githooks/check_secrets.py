import os
from pathlib import Path
import re
import sys


LOCAL_DIRECTORIES = {".aws", ".idea", ".ssh", ".gnupg"}
LOCAL_FILES = re.compile(
    r"(?i)^(?:\.env(?!\.(?:example|sample)$)(?:\..*)?|id_(?:rsa|ed25519)|"
    r"credentials\.json|service-account\.json|(?:application-)?secrets?\.(?:json|properties|ya?ml)|"
    r".*\.(?:p12|pfx|pem|key|jks|keystore))$"
)
PATTERNS = {
    "private key": re.compile(r"-----BEGIN (?:[A-Z0-9 ]+ )?PRIVATE KEY-----"),
    "token pattern": re.compile(
        r"\b(?:gh[porsu]_[A-Za-z0-9]{30,}|github_pat_[A-Za-z0-9_]{30,}|"
        r"(?:AKIA|ASIA)[A-Z0-9]{16}|xox[baprs]-[A-Za-z0-9-]{15,}|"
        r"sk-(?:proj-)?[A-Za-z0-9_-]{20,}|AIza[A-Za-z0-9_-]{35})\b"
    ),
    "URL credentials": re.compile(r"\b(?:[a-z][a-z0-9+.-]*:)+//[^/\s:@]+:[^/\s@]+@", re.IGNORECASE),
}
KEY = r"[\w.-]*(?:password|passwd|secret|api[-_]?(?:key|token)|access[-_]?token|client[-_]?secret|auth[-_]?token)[\w.-]*"
ASSIGNMENT = re.compile(rf"""^\s*(?:export\s+)?['"]?{KEY}['"]?\s*[:=]\s*(.*?)\s*,?\s*$""", re.IGNORECASE)
JSON_ASSIGNMENT = re.compile(rf'"{KEY}"\s*:\s*("(?:\\.|[^"\\])*")', re.IGNORECASE)
XML_ASSIGNMENT = re.compile(r"<(password|privateKey|passphrase|accessToken|apiToken|apiKey)>\s*([^<]*)</\1>", re.IGNORECASE)
ENV_REFERENCE = re.compile(r"\$\{[A-Z_][A-Z_0-9]*:?-?\}")


YAML_TOKEN = re.compile(r"""(?:"(?:\\.|[^"\\])*"|'(?:''|[^'])*')|(?P<comment>(?<!\S)#)""")


def yaml_value(value):
    for match in YAML_TOKEN.finditer(value):
        if match["comment"]:
            return value[:match.start()].rstrip()
    return value


def is_literal(value):
    value = value.strip().strip("'\x22").strip()
    return bool(value) and ENV_REFERENCE.fullmatch(value) is None


def scan(root):
    if not root.is_dir():
        raise ValueError("The staged snapshot directory is missing.")
    for path in sorted(root.rglob("*")):
        relative = path.relative_to(root)
        name = relative.as_posix()
        if any(pattern.search(name) for pattern in PATTERNS.values()):
            yield "A staged filename contains a credential pattern"
            continue
        if LOCAL_DIRECTORIES.intersection(relative.parts[:-1]) or LOCAL_FILES.fullmatch(path.name):
            if not path.is_dir() or path.is_symlink():
                yield f"{name}: local configuration or key file"
            continue
        if path.is_symlink():
            contents = os.readlink(path)
        elif path.is_file():
            contents = path.read_bytes().decode("utf-8", errors="ignore")
        else:
            continue
        for number, line in enumerate(contents.splitlines(), start=1):
            for label, pattern in PATTERNS.items():
                if pattern.search(line):
                    yield f"{name}:{number}: {label}"
            assignment = ASSIGNMENT.fullmatch(line)
            if assignment:
                value = yaml_value(assignment[1]) if path.suffix.lower() in {".yaml", ".yml"} else assignment[1]
                if is_literal(value):
                    yield f"{name}:{number}: literal credential value"
                    continue
            if any(is_literal(match[1]) for match in JSON_ASSIGNMENT.finditer(line)):
                yield f"{name}:{number}: literal credential value"

        number = 1
        previous = 0
        for match in XML_ASSIGNMENT.finditer(contents):
            number += contents.count("\n", previous, match.start())
            previous = match.start()
            if is_literal(match[2]):
                yield f"{name}:{number}: literal credential value"


if __name__ == "__main__":
    findings = list(scan(Path(sys.argv[1])))
    if findings:
        print("Commit blocked by the staged-secret check:", file=sys.stderr)
        print(*findings, sep="\n", file=sys.stderr)
        sys.exit(1)
