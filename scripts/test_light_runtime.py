"""Release contracts for the small base and its dependency-complete online catalog."""

from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

from runtime.make_light_runtime import ROOTS, convert, select_index, trimmed


class LightRuntimeTest(unittest.TestCase):
    def test_catalog_keeps_advertised_tools_and_dependencies_but_excludes_build_only_outputs(self):
        names = [*ROOTS, "shared-lib", "cmake-build-only"]
        index = "\n\n".join(
            f"Package: {name}\nVersion: 1\nArchitecture: aarch64\nFilename: {name}.deb\n"
            + ("Pre-Depends: shared-lib (>= 1)\n" if name in ROOTS else "")
            for name in names
        )
        selected = select_index(index)
        for name in [*ROOTS, "shared-lib"]:
            self.assertIn(f"Package: {name}\n", selected)
        self.assertNotIn("Package: cmake-build-only\n", selected)

    def test_missing_advertised_dependency_fails_instead_of_shipping_a_broken_catalog(self):
        with patch("runtime.make_light_runtime.ROOTS", ["python"]):
            with self.assertRaisesRegex(ValueError, "Missing dependency"):
                select_index("Package: python\nVersion: 1\nArchitecture: aarch64\nFilename: python.deb\nDepends: missing-lib\n")

    def test_trimming_keeps_license_texts_and_executable_tools(self):
        for name in ("share/doc/apt/copyright", "share/LICENSES/GPL-3.0.txt", "bin/bash", "bin/gpgv", "etc/tls/cert.pem"):
            self.assertFalse(trimmed(name), name)
        for name in ("share/man/man1/bash.1.gz", "share/info/bash.info", "libexec/installed-tests/probe", "share/terminal/repository/pool/python.deb"):
            self.assertTrue(trimmed(name), name)

    def test_tampered_producer_archive_is_rejected_before_output_or_signing(self):
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            source = root / "producer"
            source.mkdir()
            (source / "bootstrap.properties").write_text("sha256.x86_64=" + "0" * 64 + "\n")
            (source / "bootstrap-x86_64.zip").write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "digest mismatch"):
                convert(source, root / "output", "x86_64", "https://github.com/Axoineo/terminal/releases/download/fixture/", root / "public.gpg", root / "private")
            self.assertFalse((root / "output").exists())


if __name__ == "__main__":
    unittest.main()
