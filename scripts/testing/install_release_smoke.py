#!/usr/bin/env python3
"""Install/reinstall a release beside the old preview on a DISPOSABLE Android emulator.

This fixture removes only the new package, to make its first install a clean one.
It refuses non-emulator targets and never uninstalls the legacy app. It does not
read app-private data or establish data durability across an update.
"""

import argparse
import hashlib
import json
import os
from pathlib import Path
import re
import shutil
import subprocess
import sys


PACKAGE = "io.github.axoineo.terminal"
LEGACY_PACKAGE = "dev.terminalworkspace"
ACTIVITY = "dev.terminalworkspace.MainActivity"
LEGACY_SHA256 = "640b65b3a657b7d310063b9907840b872b153ca2f09f53e083b773efca1087bd"
MAX_ERROR = 4096


class CheckFailure(Exception):
    pass


def execute(command, operation, timeout=90):
    try:
        result = subprocess.run(command, capture_output=True, text=True,
                                encoding="utf-8", errors="replace", timeout=timeout)
    except subprocess.TimeoutExpired as error:
        raise CheckFailure(f"{operation} timed out after {timeout}s; inspect the disposable emulator.") from error
    output = (result.stdout + result.stderr).strip()
    if result.returncode:
        raise CheckFailure(f"{operation} failed (exit {result.returncode}): {output[:MAX_ERROR]}")
    return output


def fingerprint(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def aapt2_path(explicit):
    if explicit:
        return explicit
    available = shutil.which("aapt2")
    if available:
        return available
    for name in ("ANDROID_HOME", "ANDROID_SDK_ROOT"):
        sdk = os.environ.get(name)
        if sdk:
            candidate = Path(sdk) / "build-tools/36.0.0/aapt2"
            if candidate.is_file():
                return str(candidate)
    raise CheckFailure("aapt2 is required; pass --aapt2 or configure ANDROID_HOME with Build Tools 36.0.0.")


def inspect_apk(path, aapt2, version_name, version_code):
    badging = execute([aapt2, "dump", "badging", str(path)], "Read release APK metadata")
    package = re.search(r"^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'", badging, re.M)
    if not package or package.groups() != (PACKAGE, str(version_code), version_name):
        raise CheckFailure(f"Expected release package {PACKAGE}, version {version_name}/code {version_code}.")
    if not re.search(r"^application-label:'Terminal'$", badging, re.M):
        raise CheckFailure("The compiled application label must be Terminal.")
    if re.search(r"^application-debuggable\b", badging, re.M):
        raise CheckFailure("Refusing a debuggable APK; pass the signed release candidate.")


class Emulator:
    def __init__(self, serial):
        selection = ["adb"] + (["-s", serial] if serial else [])
        # Pin subsequent commands to this exact target instead of reselecting a device.
        actual = execute([*selection, "get-serialno"], "Resolve adb target", timeout=30)
        if not actual or actual == "unknown" or "\n" in actual:
            raise CheckFailure("Select exactly one disposable emulator using --serial.")
        self.serial = actual
        self.prefix = ["adb", "-s", actual]
        self.require_disposable_emulator()

    def adb(self, *args, timeout=90):
        return execute([*self.prefix, *args], "adb " + " ".join(args[:3]), timeout)

    def require_disposable_emulator(self):
        if self.adb("shell", "getprop", "ro.kernel.qemu", timeout=30) != "1":
            raise CheckFailure("REFUSED: ro.kernel.qemu is not 1. This destructive test fixture is for DISPOSABLE emulators only.")

    def installed(self, package):
        return "package:" + package in self.adb("shell", "pm", "list", "packages", package).splitlines()

    def install(self, path, replace=False):
        self.require_disposable_emulator()
        # No -t, downgrade, verification bypass or installer-policy bypass flags.
        args = ["install"] + (["-r"] if replace else []) + [str(path)]
        output = self.adb(*args)
        if not re.search(r"^Success\s*$", output, re.M):
            raise CheckFailure("Package installation was rejected; inspect the package-manager reason: " + output[:MAX_ERROR])

    def remove_new_fixture(self):
        self.require_disposable_emulator()
        if self.installed(PACKAGE):
            output = self.adb("uninstall", PACKAGE)
            if output.strip() != "Success":
                raise CheckFailure("Could not remove the new package's emulator test fixture: " + output[:MAX_ERROR])

    def first_install_time(self, package):
        dump = self.adb("shell", "dumpsys", "package", package)
        found = re.search(r"^\s*firstInstallTime=(.+)$", dump, re.M)
        if not found:
            raise CheckFailure(f"Package metadata has no firstInstallTime for {package}.")
        return found.group(1).strip(), dump


def check(args):
    apk = args.apk.resolve(strict=True)
    legacy = args.legacy_apk.resolve(strict=True)
    if fingerprint(legacy) != LEGACY_SHA256:
        raise CheckFailure("The legacy fixture must be the unchanged published v0.1.1-dev APK (SHA-256 640b65b3…1087bd).")
    inspect_apk(apk, aapt2_path(args.aapt2), args.version_name, args.version_code)
    emulator = Emulator(args.serial)
    report = {
        "schema_version": 1,
        "status": "passed",
        "emulator_serial": emulator.serial,
        "android_api": emulator.adb("shell", "getprop", "ro.build.version.sdk"),
        "device_abi": emulator.adb("shell", "getprop", "ro.product.cpu.abi"),
        "apk_sha256": fingerprint(apk),
        "legacy_apk_sha256": LEGACY_SHA256,
        "package": PACKAGE,
        "label": "Terminal",
        "version_name": args.version_name,
        "version_code": args.version_code,
    }
    emulator.install(legacy, replace=True)
    legacy_time, _ = emulator.first_install_time(LEGACY_PACKAGE)
    emulator.remove_new_fixture()
    emulator.install(apk)
    if not emulator.installed(PACKAGE) or not emulator.installed(LEGACY_PACKAGE):
        raise CheckFailure("Fresh release and legacy preview must both remain installed.")
    first_time, dump = emulator.first_install_time(PACKAGE)
    if re.search(r"\b(DEBUGGABLE|TEST_ONLY)\b", dump):
        raise CheckFailure("Installed release unexpectedly has DEBUGGABLE or TEST_ONLY flags.")
    if not re.search(r"\bversionCode=" + str(args.version_code) + r"\b", dump) or not re.search(r"\bversionName=" + re.escape(args.version_name) + r"\s*$", dump, re.M):
        raise CheckFailure("Installed release version does not match the expected candidate.")
    emulator.require_disposable_emulator()
    launch = emulator.adb("shell", "am", "start", "-W", "-n", PACKAGE + "/" + ACTIVITY)
    if not re.search(r"^Status:\s*ok\s*$", launch, re.M) or re.search(r"^Error", launch, re.M):
        raise CheckFailure("Release activity did not launch successfully: " + launch[:MAX_ERROR])
    emulator.install(apk, replace=True)
    replacement_time, _ = emulator.first_install_time(PACKAGE)
    preserved_legacy_time, _ = emulator.first_install_time(LEGACY_PACKAGE)
    if first_time != replacement_time:
        raise CheckFailure("Replacing the release changed firstInstallTime; an in-place reinstall was not established.")
    if legacy_time != preserved_legacy_time or not emulator.installed(LEGACY_PACKAGE):
        raise CheckFailure("The legacy preview's installation was not preserved.")
    report.update({
        "fresh_install": "passed",
        "activity_launch": "passed",
        "debuggable": False,
        "test_only": False,
        "same_key_reinstall": "passed",
        "first_install_time": first_time,
        "first_install_time_unchanged": True,
        "legacy_first_install_time_unchanged": True,
        "legacy_package_still_installed": True,
        "scope": "Disposable emulator installation and same-APK replacement; no private-data durability or physical-device claim.",
    })
    return report


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--apk", required=True, type=Path)
    parser.add_argument("--version-name", required=True)
    parser.add_argument("--version-code", required=True, type=int)
    parser.add_argument("--legacy-apk", required=True, type=Path)
    parser.add_argument("--serial", help="Exact disposable emulator adb serial")
    parser.add_argument("--aapt2", help="Path to Android SDK aapt2 (defaults to PATH or SDK Build Tools 36.0.0)")
    parser.add_argument("--output", type=Path, help="Also save the JSON report at this path")
    args = parser.parse_args()
    try:
        report = check(args)
    except (CheckFailure, OSError) as error:
        report = {"schema_version": 1, "status": "failed", "error": str(error)[:MAX_ERROR]}
    encoded = json.dumps(report, indent=2) + "\n"
    if args.output:
        args.output.parent.mkdir(parents=True, exist_ok=True)
        args.output.write_text(encoded, encoding="utf-8")
    sys.stdout.write(encoded)
    return 0 if report["status"] == "passed" else 1


if __name__ == "__main__":
    raise SystemExit(main())
