"""Offline contracts for APK bootstrap metadata and app-specific package assembly."""

import hashlib
import io
from pathlib import Path
import subprocess
import tarfile
import tempfile
import unittest
import zipfile

from runtime.pack_bootstrap import REQUIRED, pack, validate_link
from runtime.prepare_bootstrap import Package, dependencies, fields
from runtime.prepare_bootstrap import install
from runtime.merge_bootstraps import merge


class RuntimeBootstrapTest(unittest.TestCase):
    def test_assets_preserve_executable_and_symlink_metadata_and_pin_archive(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            prefix = root / "prefix"
            for name in REQUIRED:
                path = prefix / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_bytes(b"test fixture")
                path.chmod(0o700)
            (prefix / "bin/sh").symlink_to("bash")
            archive = pack(prefix, "test.terminal", "arm64-v8a", "one", root / "assets")
            with zipfile.ZipFile(archive) as contents:
                self.assertIn("bin/bash\n", contents.read(".terminal-executables").decode())
                self.assertEqual("bin/sh\tbash\n", contents.read(".terminal-symlinks").decode())
                self.assertNotIn("bin/sh", contents.namelist())
            manifest = (root / "assets/bootstrap.properties").read_text()
            self.assertIn("applicationId=test.terminal\n", manifest)
            self.assertIn("sha256.arm64-v8a=" + hashlib.sha256(archive.read_bytes()).hexdigest(), manifest)
            with self.assertRaisesRegex(ValueError, "different app"):
                pack(prefix, "other.application", "x86_64", "one", root / "assets")

    def test_escaping_symlink_fails_without_publishing_an_archive(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name in REQUIRED:
                path = root / "prefix" / name
                path.parent.mkdir(parents=True, exist_ok=True)
                path.write_text("fixture")
            (root / "prefix/bin/escape").symlink_to("../../project.txt")
            with self.assertRaisesRegex(ValueError, "escapes"):
                pack(root / "prefix", "test.terminal", "x86_64", "one", root / "assets")
            self.assertFalse((root / "assets/bootstrap-x86_64.zip").exists())
            self.assertFalse((root / "assets/bootstrap.properties").exists())

    def test_links_allow_own_prefix_and_system_but_reject_other_apps(self):
        validate_link("bin/sh", "bash", "/data/data/test.terminal/files/usr")
        validate_link("bin/system-sh", "/system/bin/sh", "/data/data/test.terminal/files/usr")
        with self.assertRaises(ValueError):
            validate_link("bin/sh", "/data/data/com.termux/files/usr/bin/bash", "/data/data/test.terminal/files/usr")

    def test_merging_abis_keeps_both_digests_and_rejects_corrupt_artifacts(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for name in REQUIRED:
                file = root / "prefix" / name
                file.parent.mkdir(parents=True, exist_ok=True)
                file.write_text("fixture")
            for abi in ("arm64-v8a", "x86_64"):
                pack(root / "prefix", "test.terminal", abi, "one", root / "input" / abi)
            merge(root / "input", root / "output")
            manifest = (root / "output/bootstrap.properties").read_text()
            self.assertIn("sha256.arm64-v8a=", manifest)
            self.assertIn("sha256.x86_64=", manifest)
            (root / "input/x86_64/bootstrap-x86_64.zip").write_bytes(b"corrupt")
            with self.assertRaisesRegex(ValueError, "digest"):
                merge(root / "input", root / "bad-output")
            self.assertFalse((root / "bad-output").exists())

    def test_real_deb_root_entries_executable_modes_and_dpkg_registration(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            prefix = "/data/data/test.terminal/files/usr"
            control = b"Package: fixture\nVersion: 1\nArchitecture: x86_64\nDescription: fixture\n"
            for kind, name, contents in (("control", "control", control), ("data", prefix.lstrip("/") + "/bin/probe", b"native fixture")):
                with tarfile.open(root / f"{kind}.tar.xz", "w:xz") as archive:
                    top = tarfile.TarInfo(".")
                    top.type = tarfile.DIRTYPE
                    archive.addfile(top)
                    entry = tarfile.TarInfo(name)
                    entry.mode = 0o755
                    entry.size = len(contents)
                    archive.addfile(entry, io.BytesIO(contents))
            (root / "debian-binary").write_text("2.0\n")
            subprocess.run(["ar", "rc", "fixture.deb", "debian-binary", "control.tar.xz", "data.tar.xz"], cwd=root, check=True)
            destination = root / "prefix"
            destination.mkdir()
            install(Package.read(root / "fixture.deb"), destination, prefix)
            self.assertEqual(b"native fixture", (destination / "bin/probe").read_bytes())
            self.assertTrue((destination / "bin/probe").stat().st_mode & 0o100)
            self.assertIn("Status: install ok installed", (destination / "var/lib/dpkg/status").read_text())

    def test_dependency_closure_handles_alternatives_and_fails_on_missing_packages(self):
        def package(name, depends=""):
            control = f"Package: {name}\nVersion: 1\nArchitecture: x86_64\nDepends: {depends}\n"
            return Package(Path(name + ".deb"), control, fields(control))
        packages = {name: package(name, deps) for name, deps in (
            ("apt", "dpkg (>= 1), missing | bash"), ("dpkg", "bash"), ("bash", ""), ("python", "bash"),
        )}
        self.assertEqual({"apt", "dpkg", "bash"}, {p.metadata["Package"] for p in dependencies(packages, ["apt"])})
        del packages["bash"]
        with self.assertRaisesRegex(ValueError, "dependency"):
            dependencies(packages, ["apt"])


if __name__ == "__main__":
    unittest.main()
