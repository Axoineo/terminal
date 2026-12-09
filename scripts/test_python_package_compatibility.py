"""Regress the install failure without a native rebuild or an Android emulator."""

from pathlib import Path
import subprocess
import tempfile
import unittest

from runtime.patch_python_package import patch_deb, repair_script
from runtime.prepare_bootstrap import Package, archive


FIXTURE = Path(__file__).resolve().parents[1] / "core/data/src/test/resources/python-maintenance/python_1_x86_64.deb"


class PythonMaintenanceTest(unittest.TestCase):
    def test_the_original_script_hides_failures_and_the_repaired_script_propagates_them(self):
        original = '#!/bin/sh\nLD_PRELOAD=\'\' "/missing/bin/py3compile" -p python\nexit 0\n'
        fixed, count = repair_script(original)
        self.assertEqual(1, count)
        self.assertNotIn("LD_PRELOAD=''", fixed)
        self.assertEqual(0, subprocess.run(["sh"], input=original, text=True, capture_output=True).returncode)
        self.assertNotEqual(0, subprocess.run(["sh"], input=fixed, text=True, capture_output=True).returncode)

    def test_repaired_package_keeps_the_native_data_archive_and_corrects_both_maintenance_hooks(self):
        with tempfile.TemporaryDirectory() as directory:
            output = Path(directory) / "fixed.deb"
            result = patch_deb(FIXTURE, output)
            self.assertEqual("1+terminal1", result["version"])
            self.assertEqual("1+terminal1", Package.read(output).metadata["Version"])
            self.assertEqual(subprocess.check_output(["ar", "p", str(FIXTURE), "data.tar.xz"]),
                             subprocess.check_output(["ar", "p", str(output), "data.tar.xz"]))
            with archive(output, "control") as control:
                for entry in control:
                    if entry.name in ("postinst", "prerm"):
                        script = control.extractfile(entry).read().decode()
                        self.assertNotIn("LD_PRELOAD=''", script)
                        self.assertIn("|| exit $?", script)

    def test_repacking_is_deterministic_and_does_not_patch_an_already_fixed_version_again(self):
        with tempfile.TemporaryDirectory() as directory:
            first, second, third = (Path(directory) / name for name in ("first.deb", "second.deb", "third.deb"))
            patch_deb(FIXTURE, first)
            patch_deb(FIXTURE, second)
            result = patch_deb(first, third)
            self.assertEqual(0, result["repairs"])
            self.assertEqual(first.read_bytes(), second.read_bytes())
            self.assertEqual(first.read_bytes(), third.read_bytes())


if __name__ == "__main__":
    unittest.main()
