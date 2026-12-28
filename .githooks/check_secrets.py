import json
import os
from pathlib import Path
import re
import sys


LOCAL_DIRECTORIES = {".aws", ".gnupg", ".idea", ".m2", ".ssh"}
LOCAL_FILES = re.compile(
    r"(?i)^(?:\.env(?!\.(?:example|sample)$)(?:\..*)?|id_(?:rsa|ed25519)|"
    r"\.pgpass|pgpass\.conf|settings-security4?\.xml|credentials\.json|service-account\.json|(?:application-)?secrets?\.(?:json|properties|ya?ml)|"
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
PROPERTIES_WHITESPACE = " \t\f"
PROPERTIES_FIELD = re.compile(r"((?:\\.|[^\\=: \t\f])*)[ \t\f]*[=:]?[ \t\f]*(.*)\Z")
PROPERTIES_ESCAPE = re.compile(r"\\(?:u([0-9a-fA-F]{4})|([^u])|(u))")
PROPERTIES_CONTINUATION = re.compile(r"(?<!\\)(?:\\\\)*\\\Z")
PROPERTIES_CONTROL_ESCAPES = {"t": "\t", "n": "\n", "r": "\r", "f": "\f"}
JSON_STRING = r'"(?:\\[^\r\n]|[^"\\\x00-\x1f])*"'
JSON_SCALAR = r"-?(?:0|[1-9][0-9]*)(?:\.[0-9]+)?(?:[eE][+-]?[0-9]+)?|true|false|null"
JSON_PAIR = re.compile(rf"({JSON_STRING})\s*:\s*({JSON_STRING}|(?:{JSON_SCALAR})(?=\s*[,}}]))|{JSON_STRING}")
CREDENTIAL_KEY = re.compile(KEY, re.IGNORECASE)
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


def decode_property(text):
    def decode(match):
        if match[1]:
            return chr(int(match[1], 16))
        if match[3]:
            raise ValueError("Malformed Unicode escape")
        return PROPERTIES_CONTROL_ESCAPES.get(match[2], match[2])

    return PROPERTIES_ESCAPE.sub(decode, text)


def property_lines(lines):
    first_line = 0
    pieces = []
    for number, line in enumerate(lines, start=1):
        line = line.lstrip(PROPERTIES_WHITESPACE)
        if not pieces:
            if not line or line.startswith(("#", "!")):
                continue
            first_line = number
        if PROPERTIES_CONTINUATION.search(line):
            if len(line) > 1:
                pieces.append(line[:-1])
            continue
        pieces.append(line)
        yield first_line, "".join(pieces)
        pieces.clear()
    if pieces:
        yield first_line, "".join(pieces)


def properties_findings(lines):
    for number, line in property_lines(lines):
        raw_key, raw_value = PROPERTIES_FIELD.fullmatch(line).groups()
        try:
            key, value = decode_property(raw_key), decode_property(raw_value)
        except ValueError:
            yield number, "malformed Java properties escape"
            continue
        if CREDENTIAL_KEY.fullmatch(key) and value and not ENV_REFERENCE.fullmatch(value):
            yield number, "literal credential value"


def with_line_numbers(contents, matches):
    number = 1
    previous = 0
    for match in matches:
        number += contents.count("\n", previous, match.start())
        previous = match.start()
        yield number, match


def json_literals(contents):
    for number, match in with_line_numbers(contents, JSON_PAIR.finditer(contents)):
        if match[1] is None:
            continue
        try:
            key, value = (json.loads(field) for field in match.groups())
        except json.JSONDecodeError:
            key, value = match[1][1:-1], match[2][1:-1]
        if not CREDENTIAL_KEY.fullmatch(key) or value is None:
            continue
        if isinstance(value, str):
            value = value.strip()
            if not value or ENV_REFERENCE.fullmatch(value):
                continue
        yield number


def scan(root):
    if not root.is_dir():
        raise ValueError("The staged snapshot directory is missing.")
    root = root.resolve(strict=True)
    for path in sorted(root.rglob("*")):
        relative = path.relative_to(root)
        name = relative.as_posix()
        if any(pattern.search(name) for pattern in PATTERNS.values()):
            yield "A staged filename contains a credential pattern"
            continue
        symlink = path.is_symlink()
        if any(part.casefold() in LOCAL_DIRECTORIES for part in relative.parts) or LOCAL_FILES.fullmatch(path.name):
            if symlink or not path.is_dir():
                yield f"{name}: local configuration or key file"
            continue
        suffix = path.suffix.lower()
        source = path
        if symlink:
            target = os.readlink(path)
            for label, pattern in PATTERNS.items():
                if pattern.search(target):
                    yield f"{name}:1: {label}"
            try:
                source = path.resolve(strict=True)
                source.relative_to(root)
            except (OSError, RuntimeError, ValueError):
                continue
        if not source.is_file():
            continue
        encoding_errors = "surrogateescape" if suffix == ".properties" else "ignore"
        contents = source.read_bytes().decode("utf-8", errors=encoding_errors)
        contents = contents.replace("\r\n", "\n").replace("\r", "\n")
        lines = contents.split("\n")
        for number, line in enumerate(lines, start=1):
            for label, pattern in PATTERNS.items():
                if pattern.search(line):
                    yield f"{name}:{number}: {label}"
            if suffix in {".json", ".properties"}:
                continue
            assignment = ASSIGNMENT.fullmatch(line)
            if assignment:
                value = yaml_value(assignment[1]) if suffix in {".yaml", ".yml"} else assignment[1]
                if is_literal(value):
                    yield f"{name}:{number}: literal credential value"
                    continue
            if any(is_literal(match[1]) for match in JSON_ASSIGNMENT.finditer(line)):
                yield f"{name}:{number}: literal credential value"

        if suffix == ".json":
            for number in json_literals(contents):
                yield f"{name}:{number}: literal credential value"

        if suffix == ".properties":
            for number, finding in properties_findings(lines):
                yield f"{name}:{number}: {finding}"

        for number, match in with_line_numbers(contents, XML_ASSIGNMENT.finditer(contents)):
            if is_literal(match[2]):
                yield f"{name}:{number}: literal credential value"


if __name__ == "__main__":
    findings = list(scan(Path(sys.argv[1])))
    if findings:
        print("Commit blocked by the staged-secret check:", file=sys.stderr)
        print(*findings, sep="\n", file=sys.stderr)
        sys.exit(1)
