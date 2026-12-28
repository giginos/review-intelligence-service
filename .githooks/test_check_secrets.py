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

    def test_reads_symlink_target_as_text_without_following_it(self):
        link = self.root / "settings-link"
        os.symlink("/outside/example", link)
        self.assertEqual([], list(scan(self.root)))


if __name__ == "__main__":
    unittest.main()
