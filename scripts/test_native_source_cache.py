"""Source integrity and prefix/ABI isolation for resumable native CI builds."""

import hashlib
import io
from pathlib import Path
import subprocess
import tempfile
import unittest
from unittest.mock import patch

from runtime.build_bootstrap import cache_identity, fetch_verified


class NativeSourceCacheTest(unittest.TestCase):
    def test_verified_source_is_activated_and_an_existing_valid_cache_needs_no_network(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "source.tgz"
            data = b"pinned source fixture"
            digest = hashlib.sha256(data).hexdigest()
            with patch("runtime.build_bootstrap.urllib.request.urlopen", return_value=io.BytesIO(data)):
                fetch_verified("https://source.invalid/source.tgz", digest, target)
            self.assertEqual(data, target.read_bytes())
            with patch("runtime.build_bootstrap.urllib.request.urlopen") as network:
                fetch_verified("https://source.invalid/source.tgz", digest, target)
                network.assert_not_called()

    def test_bad_digest_preserves_the_previous_cache_and_removes_partial_downloads(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "source.tgz"
            target.write_bytes(b"previous cache")
            with patch("runtime.build_bootstrap.urllib.request.urlopen", return_value=io.BytesIO(b"wrong bytes")):
                with self.assertRaisesRegex(RuntimeError, "SHA-256"):
                    fetch_verified("https://source.invalid/source.tgz", hashlib.sha256(b"expected").hexdigest(), target)
            self.assertEqual(b"previous cache", target.read_bytes())
            self.assertFalse(target.with_suffix(".tgz.pending").exists())

    def test_source_quota_is_checked_before_activation(self):
        with tempfile.TemporaryDirectory() as directory:
            target = Path(directory) / "source.tgz"
            with patch("runtime.build_bootstrap.urllib.request.urlopen", return_value=io.BytesIO(b"12345")):
                with self.assertRaisesRegex(RuntimeError, "size/time"):
                    fetch_verified("https://source.invalid/source.tgz", hashlib.sha256(b"12345").hexdigest(), target, maximum=4)
            self.assertFalse(target.exists())

    def source_repository(self, directory):
        root = Path(directory)
        recipe = root / "build.sh"
        recipe.write_text("TERMUX_PKG_SRCURL=https://mirror.invalid/source.tgz\nTERMUX_PKG_SHA256=pinned-digest\n")
        for args in (["init", "-q"], ["add", "build.sh"],
                     ["-c", "user.name=Fixture", "-c", "user.email=fixture@example.invalid", "commit", "-qm", "fixture"]):
            subprocess.run(["git", "-C", str(root), *args], check=True, stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
        return root, recipe

    def test_mirror_relocation_keeps_cache_but_native_configuration_changes_invalidate_it(self):
        with tempfile.TemporaryDirectory() as directory:
            root, recipe = self.source_repository(directory)
            original = cache_identity(root, "test.terminal", "x86_64")
            recipe.write_text(recipe.read_text().replace("mirror.invalid", "official.invalid"))
            self.assertEqual(original, cache_identity(root, "test.terminal", "x86_64"))
            recipe.write_text(recipe.read_text() + "CFLAGS=-DCHANGED_NATIVE_CONFIGURATION\n")
            self.assertNotEqual(original, cache_identity(root, "test.terminal", "x86_64"))

    def test_app_identity_and_architecture_cannot_share_installed_native_state(self):
        with tempfile.TemporaryDirectory() as directory:
            root, _ = self.source_repository(directory)
            keys = {cache_identity(root, app, arch) for app in ("test.terminal", "test.terminal.debug")
                    for arch in ("aarch64", "x86_64")}
            self.assertEqual(4, len(keys))


if __name__ == "__main__":
    unittest.main()
