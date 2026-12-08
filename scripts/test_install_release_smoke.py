"""Version and debug guards for exact signed-candidate install checks."""

import importlib.util
from pathlib import Path
import unittest
from unittest.mock import patch

SPEC = importlib.util.spec_from_file_location("release_install", Path(__file__).parent / "testing/install_release_smoke.py")
install = importlib.util.module_from_spec(SPEC)
SPEC.loader.exec_module(install)


class CandidateIdentityTest(unittest.TestCase):
    def badging(self, version="0.2.0-rc.1", code=4):
        return (f"package: name='io.github.axoineo.terminal' versionCode='{code}' versionName='{version}'\n"
                "application-label:'Terminal'\n")

    def test_expected_candidate_is_accepted(self):
        with patch.object(install, "execute", return_value=self.badging()):
            install.inspect_apk(Path("candidate.apk"), "aapt2", "0.2.0-rc.1", 4)

    def test_previous_version_is_rejected(self):
        with patch.object(install, "execute", return_value=self.badging("0.1.2", 3)):
            with self.assertRaises(install.CheckFailure):
                install.inspect_apk(Path("candidate.apk"), "aapt2", "0.2.0-rc.1", 4)

    def test_debuggable_apk_is_rejected(self):
        with patch.object(install, "execute", return_value=self.badging() + "application-debuggable\n"):
            with self.assertRaises(install.CheckFailure):
                install.inspect_apk(Path("candidate.apk"), "aapt2", "0.2.0-rc.1", 4)


if __name__ == "__main__":
    unittest.main()
