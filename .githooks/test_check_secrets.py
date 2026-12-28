import json
import os
from pathlib import Path
import tempfile
import unittest

from check_secrets import scan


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
        self.write("application.yml", "password: ${DB_PASSWORD:literal-fallback}\n")
        self.assertIn("literal credential", list(scan(self.root))[0])

    def test_detects_credential_in_compact_json(self):
        body = '{"password":' + '"sample-value"}'
        self.write("settings.json", body)
        self.assertIn("literal credential", list(scan(self.root))[0])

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

    def test_reads_symlink_target_as_text_without_following_it(self):
        link = self.root / "settings-link"
        os.symlink("/outside/example", link)
        self.assertEqual([], list(scan(self.root)))


if __name__ == "__main__":
    unittest.main()
