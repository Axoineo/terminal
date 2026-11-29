"""Security guards for the release helper; no real keys or Android builds are made."""

from contextlib import redirect_stdout
import importlib.util
import io
import os
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("terminal_release", Path(__file__).with_name("release.py"))
release = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(release)


class ReleaseSigningGuardsTest(unittest.TestCase):
    def test_existing_signing_key_is_not_overwritten(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            key = root / "terminal-release.jks"
            key.write_bytes(b"existing-key-sentinel")
            with patch.object(release, "CERTIFICATE_PIN", root / "unused-public-pin"), \
                    patch.object(release.subprocess, "run") as command:
                with self.assertRaisesRegex(RuntimeError, "will not be replaced"):
                    release.init_signing(root / "signing.properties")
            command.assert_not_called()
            self.assertEqual(b"existing-key-sentinel", key.read_bytes())
            self.assertFalse((root / "signing.properties").exists())

    def test_password_is_not_a_command_argument_or_log_and_files_are_private(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            properties = root / "signing.properties"
            password = "release-secret-sentinel"
            captured = {}

            def fake_keytool(arguments, **kwargs):
                captured.update(arguments=arguments, environment=kwargs["env"])
                (root / "terminal-release.jks").write_bytes(b"fake-test-key")
                return subprocess.CompletedProcess(arguments, 0, "", "")

            output = io.StringIO()
            with patch.object(release, "CERTIFICATE_PIN", root / "unused-public-pin"), \
                    patch.object(release, "java_tool", return_value="keytool"), \
                    patch.object(release.secrets, "token_hex", return_value=password), \
                    patch.object(release.subprocess, "run", side_effect=fake_keytool), redirect_stdout(output):
                release.init_signing(properties)
            self.assertNotIn(password, " ".join(captured["arguments"]))
            self.assertEqual(password, captured["environment"]["TERMINAL_KEYTOOL_PASSWORD"])
            self.assertNotIn(password, output.getvalue())
            self.assertIn(f"storePassword={password}", properties.read_text())
            if os.name != "nt":
                self.assertEqual(0o700, root.stat().st_mode & 0o777)
                self.assertEqual(0o600, properties.stat().st_mode & 0o777)
                self.assertEqual(0o600, (root / "terminal-release.jks").stat().st_mode & 0o777)

    def test_missing_signing_configuration_cannot_start_a_release_build(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            with patch.object(release.subprocess, "run") as command:
                with self.assertRaisesRegex(RuntimeError, "configuration is missing"):
                    release.build(root / "missing.properties", root / "output")
            command.assert_not_called()

    def test_published_certificate_blocks_key_regeneration_and_mismatched_signers(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            pin = root / "public-certificate.sha256"
            pin.write_text("a" * 64 + "\n")
            with patch.object(release, "CERTIFICATE_PIN", pin), \
                    patch.object(release.subprocess, "run") as command:
                with self.assertRaisesRegex(RuntimeError, "Restore its private signing material"):
                    release.init_signing(root / "signing.properties")
                with self.assertRaisesRegex(RuntimeError, "differs from the pinned"):
                    release.check_pinned_signer("Signer #1 certificate SHA-256 digest: " + "b" * 64)
                release.check_pinned_signer("Signer #1 certificate SHA-256 digest: " + "a" * 64)
            command.assert_not_called()
            self.assertFalse((root / "terminal-release.jks").exists())


if __name__ == "__main__":
    unittest.main()
