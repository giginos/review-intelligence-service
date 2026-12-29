import ast
import codecs
import json
import os
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from check_secrets import property_records, scan


class CheckSecretsTest(unittest.TestCase):
    def setUp(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        self.root = Path(directory.name)

    def write(self, name, content):
        file = self.root / name
        file.parent.mkdir(parents=True, exist_ok=True)
        file.write_text(content, encoding="utf-8")

    def test_allows_empty_values_and_environment_references(self):
        self.write("application.yml", "password: ${DB_PASSWORD}\napi-key: ''\n")
        self.write(".env.example", "API_TOKEN=${ARI_TOKEN}\n")
        self.assertEqual([], list(scan(self.root)))

    def test_rejects_literal_credentials_without_showing_values(self):
        value = "example-test-value"
        self.write("application.properties", f"spring.datasource.password={value}\n")
        findings = list(scan(self.root))
        self.assertEqual(1, len(findings))
        self.assertIn("application.properties:1", findings[0])
        self.assertNotIn(value, findings[0])

    def test_flags_a_literal_api_token_in_a_public_environment_example(self):
        value = "fixture-value"
        self.write(".env.example", f"API_TOKEN={value}\n")
        self.assertEqual([".env.example:1: literal credential value"], list(scan(self.root)))

    def test_allows_yaml_comments_after_empty_values_and_environment_references(self):
        self.write("application.yml", "\n".join([
            "password" + ":" + " ${DB_PASSWORD} # supplied at runtime",
            "api-token" + ":" + ' "${ARI_TOKEN}" # also supplied at runtime',
            "api-key" + ":" + " # intentionally empty",
        ]))
        self.assertEqual([], list(scan(self.root)))

    def test_preserves_a_hash_inside_a_quoted_or_unspaced_yaml_value(self):
        self.write("application.yml", "\n".join([
            "password" + ":" + ' "${DB_PASSWORD} # literal" # comment',
            "api-key" + ":" + " ${ARI_KEY}#literal",
        ]))
        self.assertEqual([
            "application.yml:1: literal credential value",
            "application.yml:2: literal credential value",
        ], list(scan(self.root)))

    def test_rejects_multiline_yaml_credential_scalars_preserving_nested_collections(self):
        self.write("application.yml", "\n".join([
            "password:",
            "  # A comment can precede the value.",
            "  synthetic-value",
            "auth-token: ${ARI_TOKEN}",
            "  synthetic-suffix",
            "api-key:",
            '  "synthetic: quoted"',
            "secrets:",
            "  postgres-password:",
            "    environment: ARI_DB_PASS",
            "other-secrets:",
            "  - source: public-label",
            "api-token:",
            "plain-setting: value",
        ]))
        findings = list(scan(self.root))
        self.assertEqual([
            "application.yml:1: multiline YAML credential value",
            "application.yml:4: multiline YAML credential value",
            "application.yml:6: multiline YAML credential value",
        ], findings)
        self.assertNotIn("synthetic", "\n".join(findings))

    def test_scans_yaml_credential_keys_at_the_start_of_list_items(self):
        self.write("application.yml", "\n".join([
            "accounts:",
            "  - password: synthetic-inline",
            "  - api-key:",
            "      synthetic-indented",
            "  - auth-token:",
            "    label: public",
            "  - access-token: ${ARI_TOKEN}",
            "    label: public",
            "environment:",
            "  - API_TOKEN=${ARI_TOKEN}",
            "    synthetic-continuation",
        ]))
        self.write("notes.txt", "- password: synthetic-inline")
        findings = list(scan(self.root))
        self.assertEqual([
            "application.yml:2: literal credential value",
            "application.yml:3: multiline YAML credential value",
            "application.yml:10: multiline YAML credential value",
        ], findings)
        self.assertNotIn("synthetic", "\n".join(findings))

    def test_detects_each_literal_xml_element_and_reports_its_start_line(self):
        value = "fixture-value"
        field_one = "password"
        field_two = "accessToken"
        field_three = "apiKey"
        self.write("settings.xml", f"""<settings>
  <{field_one}>
    {value}
  </{field_one}>
  <{field_two}>${{TOKEN}}</{field_two}><{field_three}>{value}</{field_three}><{field_one}>{value}</{field_one}>
</settings>""")
        self.assertEqual([
            "settings.xml:2: literal credential value",
            "settings.xml:5: literal credential value",
            "settings.xml:5: literal credential value",
        ], list(scan(self.root)))

    def test_detects_tokens_inside_source_code(self):
        value = "gh" + "p_" + ("a" * 36)
        self.write("Example.java", f'String value = "{value}";\n')
        self.assertIn("token pattern", list(scan(self.root))[0])

    def test_rejects_credentials_embedded_in_a_url(self):
        url = "jdbc:postgresql://" + "user:" + "sample-value" + "@example.invalid"
        self.write("settings.xml", f"<url>{url}</url>")
        self.assertIn("URL credentials", list(scan(self.root))[0])

    def test_rejects_a_secret_fallback_in_an_environment_reference(self):
        self.write("application.yml", "pass" + "word: ${DB_PASSWORD:literal-fallback}\n")
        self.assertIn("literal credential", list(scan(self.root))[0])

    def test_detects_credential_in_compact_json(self):
        body = '{"password":' + '"sample-value"}'
        self.write("settings.json", body)
        self.assertIn("literal credential", list(scan(self.root))[0])

    def test_allows_compose_secret_file_and_flags_literal_list_items(self):
        self.write("compose.yaml", "POSTGRES_PASSWORD_FILE: /run/secrets/postgres_password\n")
        self.assertEqual([], list(scan(self.root)))
        self.write("compose.yaml", "  - POSTGRES_PASSWORD=fixture-value\n")
        self.assertIn("literal credential", list(scan(self.root))[0])

    def test_allows_reading_a_secret_from_an_external_file(self):
        body = 'PGPASSWORD' + '=' + '$(cat "$POSTGRES_PASSWORD_FILE")'
        self.write("ops.sh", body)
        self.assertEqual([], list(scan(self.root)))

    def test_distinguishes_literal_source_credentials_from_computed_values(self):
        self.write("config.py", "password = read_from_environment()\n")
        self.assertEqual([], list(scan(self.root)))
        self.write("config.py", "password " + '= "fixture-value"\n')
        self.assertIn("literal credential", list(scan(self.root))[0])

    def test_detects_python_source_credentials_without_flagging_computed_values(self):
        field = "pass" + "word"
        source = [
            f'{field} = r"synthetic-value"',
            f'{field} = """synthetic-value"""',
            f'{field}: str = ("synthetic-value")',
            f'{field} = 123456',
            f"settings = {{'{field}': 'synthetic-value'}}",
            f'{field} = ""; api_' + 'key = "synthetic-value"',
            f'{field} = "${{ARI_TOKEN}}"; api_' + 'key = "synthetic-value"',
            f'{field} = "synthetic-" + "value"',
            f'{field} = read_from_environment()',
            f"settings = {{'{field}': read_from_environment()}}",
            f'{field} = "prefix-" + read_from_environment()',
            f'# {field} = "synthetic-comment"',
        ]
        self.write("config.py", "\n".join(source))
        findings = list(scan(self.root))
        self.assertEqual([f"config.py:{line}: literal credential value" for line in [*range(1, 9), 12]], findings)
        self.assertNotIn("synthetic-value", "\n".join(findings))

    def test_python_38_keyword_locations_fall_back_to_the_value_line(self):
        field = "pass" + "word"
        source = f'connect(timeout=1, {field}="synthetic-value")\n'
        tree = ast.parse(source)
        for node in ast.walk(tree):
            if isinstance(node, ast.keyword) and hasattr(node, "lineno"):
                del node.lineno
        self.write("config.py", source)
        with patch.object(ast, "parse", return_value=tree):
            self.assertEqual(["config.py:1: literal credential value"], list(scan(self.root)))

    def test_scans_literal_python_defaults_and_allows_computed_defaults(self):
        field = "pass" + "word"
        source = "\n".join([
            "def connect(",
            "    timeout,",
            f'    {field}="synthetic-positional",',
            "    /,",
            "    access_" + "token=read_from_environment(),",
            "    *,",
            "    api_" + 'key="synthetic-keyword",',
            "    auth_" + "token=None,",
            "):",
            "    pass",
        ])
        self.write("config.py", source)
        self.assertEqual([
            "config.py:3: literal credential value",
            "config.py:7: literal credential value",
        ], list(scan(self.root)))

    def test_scans_credentials_inside_embedded_python_scripts(self):
        field = "PG" + "PASSWORD"
        script = "\n".join(['script = """', f'{field}="synthetic-value"', '"""'])
        self.write("wrapper.py", script)
        self.assertEqual(["wrapper.py:1: literal credential value"], list(scan(self.root)))

    def test_scans_complete_source_concatenations_after_empty_prefixes(self):
        field = "pass" + "word"
        self.write("Config.java", f'String {field} = ("") + "synthetic-java";')
        self.write("config.js", f'const {field} = "" +\n  ("synthetic-js");')
        self.write("config.ts", f'const {field}: string = "" + "synthetic-ts";')
        prefix = "$" + "{ARI_"
        self.write("safe.ts", f'const {field}: string = "{prefix}" + "TOKEN}}";')
        self.assertEqual([
            "Config.java:1: literal credential value",
            "config.js:1: literal credential value",
            "config.ts:1: literal credential value",
        ], list(scan(self.root)))

    def test_scans_unquoted_credentials_in_embedded_python_strings(self):
        field = "pass" + "word"
        shell_field = "PG" + "PASSWORD"
        reference = "$" + "POSTGRES_PASSWORD_FILE"
        env = "$" + "{ARI_TOKEN}"
        file_field = "POSTGRES_" + "PASSWORD_FILE"
        source = [
            'script = """',
            f"{shell_field}=synthetic-shell",
            '"""',
            'settings = """',
            f"{field}: synthetic-config",
            '"""',
            'safe_script = """',
            f'{shell_field}=$(cat "{reference}")',
            f'{shell_field}="$(cat "{reference}")"',
            '"""',
            'safe_settings = """',
            f"{field}: {env}",
            f'{file_field}: "/run/secrets/postgres_password"',
            '"""',
        ]
        self.write("wrapper.py", "\n".join(source))
        self.assertEqual([
            "wrapper.py:1: literal credential value",
            "wrapper.py:4: literal credential value",
        ], list(scan(self.root)))

    def test_detects_literals_in_other_source_and_text_formats(self):
        field = "pass" + "word"
        self.write("config.js", f'const settings = {{ {field}: "synthetic-value" }};')
        self.write("config.ts", f'let {field}: string = "synthetic-value";')
        self.write("Config.java", f'String {field} = ""; String api' + 'Key = "synthetic-value";')
        self.write("Config.kt", f'val {field} = 123456')
        self.write("settings.txt", f"{field}=synthetic-value")
        self.write("local-script", f"#!/usr/bin/env bash\n{field}=synthetic-value\n")
        self.write("safe.js", f"const {field} = process.env.ARI_TOKEN;")
        self.assertEqual([
            "Config.java:1: literal credential value",
            "Config.kt:1: literal credential value",
            "config.js:1: literal credential value",
            "config.ts:1: literal credential value",
            "local-script:2: literal credential value",
            "settings.txt:1: literal credential value",
        ], list(scan(self.root)))

    def test_shell_secret_file_exemption_requires_expansion_of_the_variable(self):
        field = "PG" + "PASSWORD"
        reference = "$" + "POSTGRES_PASSWORD_FILE"
        expanded = f'$(cat "{reference}")'
        unquoted = f"$(cat {reference})"
        fixed_file_name = f"$(cat '{reference}')"
        self.write("ops.sh", "\n".join([
            f"{field}={expanded}",
            f"{field}={unquoted}",
            f"{field}={fixed_file_name}",
            f"{field}='{expanded}'",
            f"{field}='$" + "{ARI_TOKEN}'",
        ]))
        self.assertEqual([
            "ops.sh:3: literal credential value",
            "ops.sh:4: literal credential value",
            "ops.sh:5: literal credential value",
        ], list(scan(self.root)))

    def test_rejects_private_keys_and_local_configuration_files(self):
        self.write("notes.txt", "-----BEGIN " + "OPENSSH PRIVATE KEY-----\n")
        self.write("fixtures/.env", "MODE=local\n")
        self.write(".aws/config", "[profile local]\n")
        self.assertEqual(3, len(list(scan(self.root))))

    def test_flags_local_configuration_directory_names_on_symlinks(self):
        (self.root / "staged-target").mkdir()
        for name in (".aws", ".ssh"):
            (self.root / name).symlink_to("staged-target")
        self.assertEqual([
            ".aws: local configuration or key file",
            ".ssh: local configuration or key file",
        ], list(scan(self.root)))

    def test_properties_reports_patterns_once_at_the_start_of_the_logical_entry(self):
        slash = chr(92)
        token = "gh" + "p_" + ("t" * 36)
        prefix = "https:" + "/" * 2
        endpoint = prefix + "fixture-user:" + "fixture-value" + "@example.invalid"
        self.write("settings.properties", "\r\n".join([
            "# Fixture token " + token,
            "remote=https:" + slash + "u002f" + slash + "u002f" + "fixture-user:" + slash,
            "  fixture-value@example.invalid",
            "serial=" + slash,
            "  " + token,
            "encoding=" + slash + "u0067" + token[1:12] + slash,
            "  " + token[12:],
            "label=" + endpoint,
            "encoded=" + slash + "u0067" + token[1:],
        ]))
        findings = list(scan(self.root))
        self.assertEqual([
            "settings.properties:1: token pattern",
            "settings.properties:2: URL credentials",
            "settings.properties:4: token pattern",
            "settings.properties:6: token pattern",
            "settings.properties:8: URL credentials",
            "settings.properties:9: token pattern",
        ], findings)
        self.assertNotIn(token, "\n".join(findings))
        self.assertNotIn(endpoint, "\n".join(findings))

    def test_checks_unicode_xml_using_bom_and_markup_signatures(self):
        field = "password"
        sample = "fixture-value"
        cases = (
            ("utf-16-le", codecs.BOM_UTF16_LE, "UTF-16"),
            ("utf-16-be", codecs.BOM_UTF16_BE, "UTF-16"),
            ("utf-16-le", b"", "UTF-16LE"),
            ("utf-16-be", b"", "UTF-16BE"),
            ("utf-32-le", codecs.BOM_UTF32_LE, "UTF-32"),
            ("utf-32-be", b"", "UTF-32BE"),
        )
        for codec, bom, encoding in cases:
            with self.subTest(codec=codec, bom=bool(bom)):
                xml = (f'<?xml version="1.0" encoding="{encoding}"?>\r\n'
                       f"<settings>\r\n  <{field}>{sample}</{field}>\r\n</settings>")
                # Maven's alternate settings path does not require the XML suffix.
                for filename in ("settings.config", "settings.properties"):
                    (self.root / filename).write_bytes(bom + xml.encode(codec))
                self.assertEqual([
                    "settings.config:3: literal credential value",
                    "settings.properties:3: literal credential value",
                ], list(scan(self.root)))

    def test_maven_environment_references_are_allowed_only_as_complete_xml_values(self):
        field = "password"
        reference = "$" + "{env.ARI_TEST_VALUE}"
        self.write("settings.xml", f"""<settings>
  <{field}>{reference}</{field}>
  <{field} ><![CDATA[{reference}]]></{field}>
  <{field}>{reference}-fixture</{field}>
</settings>""")
        self.write("application.properties", f"{field}={reference}")
        self.assertEqual([
            "application.properties:1: literal credential value",
            "settings.xml:4: literal credential value",
        ], list(scan(self.root)))

    def test_maven_environment_references_preserve_original_variable_case(self):
        field = "password"
        reference = "$" + "{env.ari_MixedCase}"
        self.write("settings.xml", f"<settings><{field}>{reference}</{field}></settings>")
        self.assertEqual([], list(scan(self.root)))

    def test_xml_preserves_quotes_in_credential_values(self):
        field = "password"
        reference = "$" + "{env.ARI_TOKEN}"
        self.write("settings.xml", f"""<settings>
  <{field}>""</{field}>
  <{field}> &quot;{reference}&quot; </{field}>
</settings>""")
        self.assertEqual([
            "settings.xml:2: literal credential value",
            "settings.xml:3: literal credential value",
        ], list(scan(self.root)))

    def test_xml_reads_credentials_as_an_xml_reader_does(self):
        field = "password"
        xml = "\n".join([
            "<!-- Maven settings with an alternate filename -->",
            "<settings>",
            f"  <{field} ><![CDATA[fixture&sample]]></{field}>",
            f"  <{field}>{chr(36)}{{REFERENCE}}</{field}>",
            f"  <{field}>&#x66;ixture-value</{field}>",
            "</settings>",
        ])
        self.write("settings.config", xml)
        self.assertEqual([
            "settings.config:3: literal credential value",
            "settings.config:5: literal credential value",
        ], list(scan(self.root)))

    def test_xml_detects_credential_patterns_after_decoding_entities(self):
        token = "gh" + "p_" + ("t" * 36)
        hidden_token = "&#x67;" + token[1:]
        authority = "fixture-user&#58;fixture-value&#64;example.invalid"
        self.write("settings.xml", "\n".join([
            "<settings>",
            "  <url>https://" + authority + "</url>",
            f'  <entry label="{hidden_token}"/>',
            f"  <metadata>{token}</metadata>",
            "</settings>",
        ]))
        findings = list(scan(self.root))
        self.assertEqual(3, len(findings))
        self.assertCountEqual([
            "settings.xml:2: URL credentials",
            "settings.xml:3: token pattern",
            "settings.xml:4: token pattern",
        ], findings)

    def test_xml_preserves_raw_findings_in_comments_and_text(self):
        field = "password"
        value = "fixture-value"
        self.write("settings.xml", f"""<settings>
  <!-- <{field}>{value}</{field}> -->
  <description><![CDATA[<{field}>{value}</{field}>]]></description>
  <{field}>{value}</{field}>
</settings>""")
        self.assertEqual([
            "settings.xml:2: literal credential value",
            "settings.xml:3: literal credential value",
            "settings.xml:4: literal credential value",
        ], list(scan(self.root)))

    def test_xml_honors_an_ascii_compatible_declared_encoding(self):
        field = "password"
        xml = f'<?xml version="1.0" encoding="ISO-8859-1"?>\n<settings><{field}>é</{field}></settings>'
        for filename in ("settings.xml", "maven-settings"):
            (self.root / filename).write_bytes(xml.encode("iso-8859-1"))
        self.assertEqual([
            "maven-settings:2: literal credential value",
            "settings.xml:2: literal credential value",
        ], list(scan(self.root)))

    def test_xml_reports_document_types_without_expanding_entities(self):
        xml = "<!DOCTYPE settings [<!ENTITY fixture 'fixture-value'>]>\n<settings/>"
        self.write("settings.config", xml)
        self.assertEqual(["settings.config:1: XML document type declaration"], list(scan(self.root)))

    def test_blocks_malformed_recognized_unicode_without_showing_content(self):
        fixtures = (
            codecs.BOM_UTF16_BE + b"\x00<\x00",
            codecs.BOM_UTF8 + b"<\xff",
            b'<?xml version="1.0" encoding="UTF-16LE"?><settings/>',
        )
        for data in fixtures:
            with self.subTest(prefix=data[:4]):
                (self.root / "settings.xml").write_bytes(data)
                self.assertEqual(["settings.xml:1: malformed Unicode text"], list(scan(self.root)))

    def test_properties_supports_whitespace_separators(self):
        key = "spring.datasource.password"
        self.write("application.properties", f"{key} \t fixture-value\n{key} \t ${{DB_PASSWORD}}\r{key}\ffixture-value\r\n")
        self.write("application.yml", f"{key} \t fixture-value\n")
        self.assertEqual([
            "application.properties:1: literal credential value",
            "application.properties:3: literal credential value",
        ], list(scan(self.root)))

    def test_json_reports_multiline_values_at_the_key_line_and_single_line_once(self):
        field = "apiToken"
        other_field = "password"
        reference_field = "auth_token"
        value = "fixture-value"
        self.write("settings.json", f"""{{
  "{field}":
    "{value}",
  "{other_field}": "{value}",
  "{reference_field}":
    "${{AUTH_TOKEN}}"
}}""")
        self.assertEqual([
            "settings.json:2: literal credential value",
            "settings.json:4: literal credential value",
        ], list(scan(self.root)))

    def test_json_detects_numeric_and_escaped_credential_keys(self):
        pin_field = "password"
        escaped_key = r"api\u005ftoken"
        empty_field = "auth_token"
        quoted_field = "api-key"
        quote_only = json.dumps('""')
        self.write("settings.json", f"""{{
  "{pin_field}": 123456,
  "{escaped_key}": "fixture-value",
  "{empty_field}": null,
  "{quoted_field}": {quote_only}
}}""")
        self.assertEqual([
            "settings.json:2: literal credential value",
            "settings.json:3: literal credential value",
            "settings.json:5: literal credential value",
        ], list(scan(self.root)))

    def test_treats_shell_like_text_in_a_json_credential_as_literal(self):
        field = "password"
        value = '$(cat "$POSTGRES_PASSWORD_FILE")'
        self.write("settings.json", json.dumps({field: value}))
        self.assertEqual(["settings.json:1: literal credential value"], list(scan(self.root)))

    def test_large_json_integers_are_scanned_without_numeric_conversion(self):
        digits = "7" * 5000
        self.write("settings.json", '{"identifier":' + digits + ',\n"pass' + 'word":' + digits + '}')
        loads = json.loads

        def limited_int(value):
            if len(value) > 4300:
                raise ValueError("fixture exceeds the integer conversion limit")
            return int(value)

        def limited_loads(value, **kwargs):
            kwargs.setdefault("parse_int", limited_int)
            return loads(value, **kwargs)

        with patch.object(json, "loads", side_effect=limited_loads):
            self.assertEqual(["settings.json:2: literal credential value"], list(scan(self.root)))

    def test_rejects_maven_and_postgres_local_credential_paths(self):
        for name in (".m2/settings.xml", "maven/settings-security.xml", ".pgpass", "db/pgpass.conf"):
            self.write(name, "")
        self.write(".mvn/public-settings.xml", "<settings/>")
        (self.root / "db" / ".M2").symlink_to("../.mvn")
        self.assertEqual([
            ".m2/settings.xml: local configuration or key file",
            ".pgpass: local configuration or key file",
            "db/.M2: local configuration or key file",
            "db/pgpass.conf: local configuration or key file",
            "maven/settings-security.xml: local configuration or key file",
        ], list(scan(self.root)))

    def test_properties_joins_continuations_and_decodes_keys_and_values(self):
        slash = chr(92)
        key = "spring.datasource.pass"
        self.write("application.properties", "\r\n".join([
            "# Fixture comment " + slash,
            key + slash,
            "    word=synthetic-fixture",
            key + slash + "u0077ord \t " + slash + "u0024{DB_" + slash,
            "    PASSWORD}",
            key + slash + "word = " + slash + '"quoted literal' + slash + '"',
            key + "word = " + slash + "u0061",
        ]))
        self.assertEqual([
            "application.properties:2: literal credential value",
            "application.properties:6: literal credential value",
            "application.properties:7: literal credential value",
        ], list(scan(self.root)))

    def test_properties_even_backslashes_do_not_continue_and_comments_are_literal_when_continued(self):
        slash = chr(92)
        key = "db.pass" + "word"
        self.write("application.properties", "\n".join([
            "other=" + slash * 2,
            key + " = " + slash,
            "    #literal-fixture",
            key + " = " + slash * 2,
        ]))
        self.assertEqual([
            "application.properties:2: literal credential value",
            "application.properties:4: literal credential value",
        ], list(scan(self.root)))

    def test_properties_preserves_escaped_whitespace_in_credential_values(self):
        field = "db.pass" + "word"
        self.write("application.properties", field + "=" + chr(92) + "u0020")
        self.assertEqual(["application.properties:1: literal credential value"], list(scan(self.root)))

    def test_properties_ignores_blank_or_comment_lines_without_a_pending_field(self):
        slash = chr(92)
        lines = [slash, "# comment", slash, "! comment", slash, "", "field=value"]
        fields = [(number, field) for number, field, _ in property_records(lines) if field is not None]
        self.assertEqual([(7, "field=value")], fields)

    def test_properties_preserves_non_utf8_credential_bytes(self):
        field = b"db.pass" + b"word"
        (self.root / "application.properties").write_bytes(field + b"=" + bytes([0xE9]))
        self.assertEqual(["application.properties:1: literal credential value"], list(scan(self.root)))

    def test_properties_reports_malformed_unicode_without_echoing_content(self):
        key = "db.pass" + "word"
        self.write("application.properties", key + " = " + chr(92) + "u12zz" + "\n")
        self.assertEqual(["application.properties:1: malformed Java properties escape"], list(scan(self.root)))

    def test_checks_a_safe_file_alias_using_its_configuration_format(self):
        field = "db.pass" + "word"
        self.write("shared-config", field + "=" + chr(92) + "\n    fixture-value\n")
        (self.root / "application.properties").symlink_to("shared-config")
        self.assertIn("application.properties:1: literal credential value", list(scan(self.root)))

    def test_compose_support_preserves_decoded_camel_case_credential_keys(self):
        field = "database" + "Password"
        value = "fixture-value"
        self.write("settings.properties", f"{field}={value}")
        self.write("settings.json", json.dumps({field: value}))
        self.assertEqual([
            "settings.json:1: literal credential value",
            "settings.properties:1: literal credential value",
        ], list(scan(self.root)))

    def test_compose_support_preserves_environment_examples_and_extensionless_config(self):
        field = "API_" + "TOKEN"
        for name in (".ENV.EXAMPLE", "staged-config"):
            self.write(name, f"{field}=fixture-value")
        self.assertEqual([
            ".ENV.EXAMPLE:1: literal credential value",
            "staged-config:1: literal credential value",
        ], list(scan(self.root)))

    def test_code_scanner_keeps_camel_case_credential_keys(self):
        field = "database" + "Password"
        value = "fixture-value"
        self.write("settings.py", f'{field} = "{value}"')
        self.assertEqual(["settings.py:1: literal credential value"], list(scan(self.root)))

    def test_shell_command_reference_inside_single_quotes_is_literal(self):
        field = "PG" + "PASSWORD"
        value = '$(cat "$POSTGRES_PASSWORD_FILE")'
        self.write("ops.sh", f"{field}='{value}'")
        self.assertEqual(["ops.sh:1: literal credential value"], list(scan(self.root)))

    def test_does_not_read_an_external_symlink_target(self):
        directory = tempfile.TemporaryDirectory()
        self.addCleanup(directory.cleanup)
        external = Path(directory.name) / "external"
        external.write_text("db.pass" + "word=fixture-value")
        (self.root / "application.properties").symlink_to(external)
        self.assertEqual([], list(scan(self.root)))


if __name__ == "__main__":
    unittest.main()
