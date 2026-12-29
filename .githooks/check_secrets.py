import ast
import codecs
from collections import Counter
from io import StringIO
import json
import os
from pathlib import Path
import re
import sys
import tokenize
from xml.parsers import expat


LOCAL_DIRECTORIES = {".ari-local", ".aws", ".gnupg", ".idea", ".m2", ".ssh"}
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
CREDENTIAL_TERM = r"password|pgpassword|passwd|passphrase|secret|api[-_]?(?:key|token)|access[-_]?token|client[-_]?secret|auth[-_]?token"
KEY = rf"[\w.-]*(?:{CREDENTIAL_TERM})[\w.-]*"
ASSIGNMENT = re.compile(rf"""^\s*(?:export\s+)?['"]?({KEY})['"]?\s*([:=])\s*(.*?)\s*,?\s*$""", re.IGNORECASE)
CODE_STRING = r"""(?:"(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*'|\x60(?:\\.|[^\x60\\])*\x60)"""
CODE_NUMBER = r"[+-]?(?:0[xX][0-9a-fA-F_]+|[0-9][0-9_]*(?:\.[0-9_]*)?(?:[eE][+-]?[0-9_]+)?)(?![\w.])"
CODE_ATOM = rf"(?:{CODE_STRING}|{CODE_NUMBER})"
CODE_ATOMS = re.compile(CODE_ATOM)
CODE_OPERAND = rf"(?:\(\s*{CODE_ATOM}\s*\)|{CODE_ATOM})"
CODE_ASSIGNMENT = re.compile(
    rf"""(?<![\w.-])(?:{KEY}|'{KEY}'|"{KEY}")\s*"""
    rf"""(?::\s*[\w.[\]<>?, |&]+\s*=|[:=](?!=))\s*"""
    rf"""(?:\(\s*)*?({CODE_OPERAND}(?:\s*\+\s*{CODE_OPERAND})*)""",
    re.IGNORECASE,
)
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
XML_ENCODING = re.compile(rb"""^<\?xml\s+[^?]*\bencoding\s*=\s*(["'])([A-Za-z][A-Za-z0-9._-]*)\1""")
XML_CREDENTIAL_TAGS = {"password", "privatekey", "passphrase", "accesstoken", "apitoken", "apikey"}
MAVEN_ENV_REFERENCE = re.compile(r"\$\{env\.[A-Za-z_][A-Za-z_0-9]*\}")
ENV_REFERENCE = re.compile(r"\$\{[A-Z_][A-Z_0-9]*:?-?\}")


COMPOSE_SECRET_PATH = re.compile(r"/run/secrets/[a-zA-Z0-9_.-]+")
SECRET_FILE_COMMAND = re.compile(r"""\$\(cat (?:\$[A-Z_][A-Z_0-9]*_FILE|"\$[A-Z_][A-Z_0-9]*_FILE")\)""")
EMBEDDED_SHELL_ASSIGNMENT = re.compile(rf"^[ \t]*(?:export[ \t]+)?({KEY})=(.*)$", re.IGNORECASE)
CODE_SUFFIXES = {".java", ".js", ".kt", ".py", ".ts"}
YAML_LIST_PREFIX = re.compile(r"^ *(?:-[ \t]+)+")
YAML_TOKEN = re.compile(r"""(?:"(?:\\.|[^"\\])*"|'(?:''|[^'])*')|(?P<mapping>:(?=[ \t]|$))|(?P<comment>(?<!\S)#)""")


def yaml_value(value):
    for match in YAML_TOKEN.finditer(value):
        if match["comment"]:
            return value[:match.start()].rstrip()
    return value


def yaml_has_indented_scalar(lines, number, key_line):
    indent = len(key_line) - len(key_line.lstrip(" "))
    for index in range(number, len(lines)):
        line = lines[index]
        node = yaml_value(line.lstrip(" ")).rstrip()
        if not node:
            continue
        if len(line) - len(line.lstrip(" ")) <= indent:
            return False
        # A collection has its own entries; only an indented scalar extends this credential.
        if node.startswith(("[", "{")) or re.match(r"[?:-](?:[ \t]|$)", node):
            return False
        if node.startswith(("'", '"')):
            quoted = YAML_TOKEN.match(node)
            if quoted is None:
                return True
            return re.match(r"[ \t]*:(?=[ \t]|$)", node[quoted.end():]) is None
        return not any(match["mapping"] for match in YAML_TOKEN.finditer(node))
    return False


def is_literal(value):
    value = value.strip().strip("'\x22").strip()
    return bool(value) and not ENV_REFERENCE.fullmatch(value)


def is_literal_assignment(key, value, suffix, shell):
    value = value.strip()
    if (suffix in {".yaml", ".yml"} and key.endswith("_FILE")
            and COMPOSE_SECRET_PATH.fullmatch(value.strip("'\x22"))):
        return False
    if shell:
        if value.startswith("'") and value.endswith("'"):
            return bool(value[1:-1])
        expanded = value[1:-1] if value.startswith('"') and value.endswith('"') else value
        if SECRET_FILE_COMMAND.fullmatch(expanded):
            return False
    return is_literal(value)


def is_source_text_literal(text):
    return bool(text) and ENV_REFERENCE.fullmatch(text) is None


def is_code_literal(expression):
    parts = []
    for match in CODE_ATOMS.finditer(expression):
        value = match[0]
        if value[0] == chr(96) and re.search(r"(?<!\\)\$\{", value):
            return False
        parts.append(value[1:-1] if value[0] in ("'", '"', chr(96)) else value)
    return is_source_text_literal("".join(parts))


def code_literal_lines(contents):
    return {number for number, match in with_line_numbers(contents, CODE_ASSIGNMENT.finditer(contents))
            if is_code_literal(match[1])}


def has_embedded_credential(contents):
    safe_lines = set()
    for number, line in enumerate(contents.splitlines(), start=1):
        shell_assignment = EMBEDDED_SHELL_ASSIGNMENT.fullmatch(line)
        if shell_assignment:
            if is_literal_assignment(*shell_assignment.groups(), ".sh", True):
                return True
            safe_lines.add(number)
        config_assignment = ASSIGNMENT.fullmatch(line)
        if config_assignment and config_assignment[2] == ":":
            key, _, value = config_assignment.groups()
            if is_literal_assignment(key, yaml_value(value), ".yaml", False):
                return True
            safe_lines.add(number)
    return bool(code_literal_lines(contents) - safe_lines)


def python_target_name(target):
    if isinstance(target, ast.Name):
        return target.id
    if isinstance(target, ast.Attribute):
        return target.attr
    if isinstance(target, ast.Subscript):
        target = target.slice
        if isinstance(target, ast.Index):
            target = target.value
    if isinstance(target, ast.Constant) and isinstance(target.value, str):
        return target.value
    return ""


def is_python_literal(value):
    if isinstance(value, ast.Constant):
        if isinstance(value.value, str):
            return is_source_text_literal(value.value)
        if isinstance(value.value, bytes):
            return bool(value.value)
        return isinstance(value.value, (int, float, complex))
    if isinstance(value, ast.UnaryOp) and isinstance(value.op, (ast.UAdd, ast.USub)):
        return isinstance(value.operand, ast.Constant) and is_python_literal(value.operand)
    if isinstance(value, (ast.BinOp, ast.JoinedStr)):
        parts = list(ast.walk(value))
        return all(isinstance(part, (ast.BinOp, ast.Add, ast.JoinedStr, ast.Constant)) for part in parts) and any(
            isinstance(part, ast.Constant) and is_python_literal(part) for part in parts
        )
    return False


def python_credential_lines(contents):
    try:
        tree = ast.parse(contents)
    except (SyntaxError, ValueError, RecursionError):
        return None

    findings = set()
    for node in ast.walk(tree):
        if isinstance(node, ast.Assign):
            bindings = ((python_target_name(target), target.lineno, node.value) for target in node.targets)
        elif isinstance(node, (ast.AnnAssign, ast.NamedExpr)):
            bindings = ((python_target_name(node.target), node.lineno, node.value),)
        elif isinstance(node, ast.Dict):
            bindings = ((python_target_name(key), key.lineno, value)
                        for key, value in zip(node.keys, node.values) if isinstance(key, ast.Constant))
        elif isinstance(node, ast.arguments):
            positional = node.posonlyargs + node.args
            positional_defaults = zip(positional[len(positional) - len(node.defaults):], node.defaults)
            keyword_defaults = zip(node.kwonlyargs, node.kw_defaults)
            bindings = ((arg.arg, value.lineno, value) for arg, value in [*positional_defaults, *keyword_defaults]
                        if value is not None)
        elif isinstance(node, ast.keyword):
            bindings = ((node.arg or "", getattr(node, "lineno", node.value.lineno), node.value),)
        elif isinstance(node, ast.Constant) and isinstance(node.value, str):
            if has_embedded_credential(node.value):
                # Decoded newlines may differ from physical source lines.
                findings.add(node.lineno)
            continue
        else:
            continue
        for key, line, value in bindings:
            if CREDENTIAL_KEY.fullmatch(key) and is_python_literal(value):
                findings.add(line)
    for token in tokenize.generate_tokens(StringIO(contents).readline):
        if token.type == tokenize.COMMENT and any(is_code_literal(match[1]) for match in CODE_ASSIGNMENT.finditer(token.string)):
            findings.add(token.start[0])
    return findings


def decode_property(text):
    def decode(match):
        if match[1]:
            return chr(int(match[1], 16))
        if match[3]:
            raise ValueError("Malformed Unicode escape")
        return PROPERTIES_CONTROL_ESCAPES.get(match[2], match[2])

    return PROPERTIES_ESCAPE.sub(decode, text)


def matching_patterns(*texts):
    for label, pattern in PATTERNS.items():
        if any(pattern.search(text) for text in texts):
            yield label


def property_records(lines):
    first_line = 0
    pieces = []
    for number, line in enumerate(lines, start=1):
        segment = line.lstrip(PROPERTIES_WHITESPACE)
        if not pieces:
            if not segment or segment.startswith(("#", "!")):
                yield number, None, [line]
                continue
            first_line = number
        if PROPERTIES_CONTINUATION.search(segment):
            if len(segment) > 1:
                pieces.append(segment[:-1])
            continue
        pieces.append(segment)
        yield first_line, "".join(pieces), lines[first_line - 1:number]
        pieces.clear()
    if pieces:
        yield first_line, "".join(pieces), lines[first_line - 1:]


def properties_findings(lines):
    for number, entry, physical_lines in property_records(lines):
        if entry is None:
            for label in matching_patterns(*physical_lines):
                yield number, label
            continue

        raw_key, raw_value = PROPERTIES_FIELD.fullmatch(entry).groups()
        try:
            key, value = decode_property(raw_key), decode_property(raw_value)
        except ValueError:
            for label in matching_patterns(*physical_lines):
                yield number, label
            yield number, "malformed Java properties escape"
            continue

        # The physical lines and Java's decoded fields describe one logical entry.
        for label in matching_patterns(*physical_lines, key, value):
            yield number, label
        if CREDENTIAL_KEY.fullmatch(key) and value and not ENV_REFERENCE.fullmatch(value):
            yield number, "literal credential value"


def decode_contents(data, suffix):
    # Check longer signatures first. UTF-32LE's BOM begins with the UTF-16LE BOM.
    signatures = (
        ((codecs.BOM_UTF32_BE, codecs.BOM_UTF32_LE), "utf-32"),
        ((codecs.BOM_UTF16_BE, codecs.BOM_UTF16_LE), "utf-16"),
        (codecs.BOM_UTF8, "utf-8-sig"),
        (b"\x00\x00\x00<", "utf-32-be"),
        (b"<\x00\x00\x00", "utf-32-le"),
        (b"\x00<\x00", "utf-16-be"),
        (b"<\x00", "utf-16-le"),
    )
    for signature, encoding in signatures:
        if data.startswith(signature):
            return data.decode(encoding)
    declaration = XML_ENCODING.match(data)
    if declaration:
        text = data.decode(declaration[2].decode("ascii"))
        if not text.startswith("<?xml"):
            raise UnicodeError("XML declaration does not match the file encoding")
        return text
    if suffix == ".xml":
        return data.decode("utf-8")
    errors = "surrogateescape" if suffix == ".properties" else "ignore"
    return data.decode("utf-8", errors=errors)


def with_line_numbers(contents, matches):
    number = 1
    previous = 0
    for match in matches:
        number += contents.count("\n", previous, match.start())
        previous = match.start()
        yield number, match


class XmlDocumentType(Exception):
    pass


def xml_findings(contents, suffix):
    def literal_xml_value(value):
        value = value.strip()
        return bool(value) and not (ENV_REFERENCE.fullmatch(value) or MAVEN_ENV_REFERENCE.fullmatch(value))

    literals = Counter(number for number, match in with_line_numbers(contents, XML_ASSIGNMENT.finditer(contents))
                       if literal_xml_value(match[2]))
    start = contents.lstrip()
    if start.startswith("<"):
        parser = expat.ParserCreate(namespace_separator="}")
        fields = []
        parsed_literals = Counter()
        parsed_patterns = set()

        def start_element(name, attributes):
            tag = name.rsplit("}", 1)[-1].casefold()
            number = parser.CurrentLineNumber
            fields.append((number, tag, []))
            parsed_patterns.update((number, label) for label in matching_patterns(*attributes.values()))

        def characters(text):
            if fields:
                fields[-1][2].append(text)

        def end_element(_name):
            number, tag, pieces = fields.pop()
            value = "".join(pieces)
            parsed_patterns.update((number, label) for label in matching_patterns(value))
            if tag in XML_CREDENTIAL_TAGS and literal_xml_value(value):
                parsed_literals[number] += 1

        def reject_document_type(name, *_details):
            raise XmlDocumentType(name)

        parser.StartElementHandler = start_element
        parser.CharacterDataHandler = characters
        parser.EndElementHandler = end_element
        # The scanner checks document text locally and does not expand declared entities.
        parser.StartDoctypeDeclHandler = reject_document_type
        xml_file = suffix == ".xml" or start.startswith("<?xml")
        try:
            parser.Parse(contents, True)
        except XmlDocumentType as error:
            if xml_file or error.args[0].casefold() in {"project", "settings"}:
                yield parser.CurrentLineNumber, "XML document type declaration"
                return
        except expat.ExpatError as error:
            if xml_file:
                yield error.lineno, "malformed XML"
                return
        else:
            # Keep raw findings in comments and text, and avoid re-reporting parsed elements.
            literals |= parsed_literals
            yield from sorted(parsed_patterns)

    for number in sorted(literals.elements()):
        yield number, "literal credential value"


def json_literals(contents):
    for number, match in with_line_numbers(contents, JSON_PAIR.finditer(contents)):
        if match[1] is None:
            continue
        try:
            key, value = (json.loads(field, parse_int=str) for field in match.groups())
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
            for label in matching_patterns(target):
                yield f"{name}:1: {label}"
            try:
                source = path.resolve(strict=True)
                source.relative_to(root)
            except (OSError, RuntimeError, ValueError):
                continue
        if not source.is_file():
            continue
        try:
            contents = decode_contents(source.read_bytes(), suffix)
        except (UnicodeError, LookupError):
            yield f"{name}:1: malformed Unicode text"
            continue
        contents = contents.replace("\r\n", "\n").replace("\r", "\n")
        lines = contents.split("\n")
        raw_patterns = set()
        shell = suffix == ".sh" or contents.startswith("#!/bin/sh")
        config = suffix not in CODE_SUFFIXES or shell
        yaml = suffix in {".yaml", ".yml"}
        source_findings = python_credential_lines(contents) if suffix == ".py" else None
        if source_findings is None:
            source_findings = code_literal_lines(contents) if suffix in CODE_SUFFIXES else set()
        for number, line in enumerate(lines, start=1):
            if suffix == ".properties":
                continue
            for label in matching_patterns(line):
                raw_patterns.add((number, label))
                yield f"{name}:{number}: {label}"
            if suffix == ".json":
                continue
            key_line = YAML_LIST_PREFIX.sub(lambda prefix: " " * prefix.end(), line) if yaml else line
            assignment = ASSIGNMENT.fullmatch(key_line) if config else None
            if assignment:
                key, separator, value = assignment.groups()
                if yaml:
                    value = yaml_value(value)
                if is_literal_assignment(key, value, suffix, shell):
                    yield f"{name}:{number}: literal credential value"
                    continue
                # Equals-form list strings continue at sequence indentation. Mapping values use the key column.
                if yaml and yaml_has_indented_scalar(lines, number, line if separator == "=" else key_line):
                    yield f"{name}:{number}: multiline YAML credential value"
                    continue
            if (number in source_findings
                    or any(is_literal(match[1]) for match in JSON_ASSIGNMENT.finditer(line))):
                yield f"{name}:{number}: literal credential value"

        if suffix == ".json":
            for number in json_literals(contents):
                yield f"{name}:{number}: literal credential value"

        if suffix == ".properties":
            for number, finding in properties_findings(lines):
                if finding in PATTERNS:
                    raw_patterns.add((number, finding))
                yield f"{name}:{number}: {finding}"

        for number, finding in xml_findings(contents, suffix):
            if (number, finding) not in raw_patterns:
                yield f"{name}:{number}: {finding}"


if __name__ == "__main__":
    findings = list(scan(Path(sys.argv[1])))
    if findings:
        print("Commit blocked by the staged-secret check:", file=sys.stderr)
        print(*findings, sep="\n", file=sys.stderr)
        sys.exit(1)
