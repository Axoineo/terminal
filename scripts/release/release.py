#!/usr/bin/env python3
"""Prepare a private persistent signing key or build/verify a signed Terminal APK.

No key is generated implicitly during a build, and existing signing files are never
overwritten. This script does not install, uninstall, upload, or publish anything.
"""

from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path
import re
import secrets
import shutil
import subprocess
import sys
import zipfile

ROOT = Path(__file__).resolve().parents[2]
CERTIFICATE_PIN = ROOT / "docs/security/release-certificate.sha256"
MAX_APK_BYTES = 45_000_000


def check_light_apk(path: Path, abi: str) -> None:
    if path.stat().st_size > MAX_APK_BYTES:
        raise RuntimeError("The APK exceeds the 45 MB release budget; keep optional packages outside it.")
    with zipfile.ZipFile(path) as apk:
        bootstraps = [n for n in apk.namelist() if n.startswith("assets/runtime/bootstrap-") and n.endswith(".zip")]
        if bootstraps != [f"assets/runtime/bootstrap-{abi}.zip"]:
            raise RuntimeError("The APK must contain exactly its own architecture's bootstrap.")
        native_abis = {n.split("/")[1] for n in apk.namelist() if n.startswith("lib/") and n.endswith(".so")}
        if native_abis != {abi}:
            raise RuntimeError("The APK contains native libraries for the wrong architecture.")
        with apk.open(bootstraps[0]) as stream, zipfile.ZipFile(stream) as bootstrap:
            if any(n.endswith(".deb") or n.startswith("share/terminal/repository/pool/") for n in bootstrap.namelist()):
                raise RuntimeError("Optional package archives must be downloaded on demand.")
        manifest_path = "assets/runtime/bootstrap.properties"
        if manifest_path in apk.namelist():
            manifest = dict(line.split("=", 1) for line in apk.read(manifest_path).decode().splitlines() if line and not line.startswith("#"))
            descriptor = manifest.get(f"compat.python.{abi}")
            if descriptor:
                try:
                    plan = dict(line.split("=", 1) for line in apk.read("assets/" + descriptor).decode().splitlines() if line and not line.startswith("#"))
                    for name in ("python", "python-pip", "index"):
                        path = plan[f"{name}.control"] if name != "index" else plan["index.asset"]
                        expected = plan[f"{name}.controlSha256"] if name != "index" else plan["index.gzipSha256"]
                        if hashlib.sha256(apk.read("assets/" + path)).hexdigest() != expected:
                            raise RuntimeError("Packaged Python repair asset bytes changed.")
                except KeyError as error:
                    raise RuntimeError("A Python repair asset is missing from the APK.") from error


def java_tool(name: str) -> str:
    java_root = os.environ.get("JAVA_HOME")
    candidate = Path(java_root) / "bin" / name if java_root else None
    if candidate and candidate.is_file():
        return str(candidate)
    command = shutil.which(name)
    if not command:
        raise RuntimeError(f"Set JAVA_HOME to JDK 17 so {name} is available.")
    return command


def init_signing(properties: Path) -> None:
    if CERTIFICATE_PIN.exists():
        raise RuntimeError("A release certificate is already pinned. Restore its private signing material; do not generate a replacement key.")
    if properties.is_symlink() or properties.parent.is_symlink():
        raise RuntimeError("Signing files must not use symbolic links.")
    properties = properties.absolute()
    properties.parent.mkdir(parents=True, exist_ok=True, mode=0o700)
    properties.parent.chmod(0o700)
    key_store = properties.parent / "terminal-release.jks"
    lock = properties.parent / ".signing-initialization.lock"
    try:
        descriptor = os.open(lock, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    except FileExistsError as error:
        raise RuntimeError("Signing initialization is already locked; existing material was not changed.") from error
    os.close(descriptor)
    try:
        create_signing(properties, key_store)
    finally:
        lock.unlink()


def create_signing(properties: Path, key_store: Path) -> None:
    if properties.exists() or key_store.exists():
        raise RuntimeError("Signing material already exists; it will not be replaced.")
    password = secrets.token_hex(32)
    environment = os.environ.copy()
    environment["TERMINAL_KEYTOOL_PASSWORD"] = password
    result = subprocess.run([
        java_tool("keytool"), "-genkeypair", "-noprompt", "-storetype", "JKS",
        "-keystore", str(key_store), "-alias", "terminal-release",
        "-keyalg", "RSA", "-keysize", "4096", "-sigalg", "SHA256withRSA",
        "-validity", "10950", "-dname", "CN=Terminal",
        "-storepass:env", "TERMINAL_KEYTOOL_PASSWORD",
        "-keypass:env", "TERMINAL_KEYTOOL_PASSWORD",
    ], env=environment, capture_output=True, text=True, timeout=180)
    if result.returncode:
        raise RuntimeError("Key generation failed. Inspect local JDK/tooling; no secrets were logged.")
    key_store.chmod(0o600)
    # O_EXCL refuses to overwrite credentials if another process created them meanwhile.
    descriptor = os.open(properties, os.O_WRONLY | os.O_CREAT | os.O_EXCL, 0o600)
    with os.fdopen(descriptor, "w", encoding="utf-8") as output:
        output.write(
            f"storeFile={key_store.name}\nstorePassword={password}\n"
            f"keyAlias=terminal-release\nkeyPassword={password}\n"
        )
    print("Persistent signing material created in the private signing directory.")
    print("Back up that directory securely; future updates require this same key.")


def sdk_root() -> Path:
    configured = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT")
    if configured:
        return Path(configured)
    local = ROOT / "local.properties"
    if local.is_file():
        for line in local.read_text().splitlines():
            if line.startswith("sdk.dir="):
                return Path(line.partition("=")[2])
    raise RuntimeError("Set ANDROID_HOME to the pinned Android SDK.")


def check_pinned_signer(verification: str) -> None:
    if not CERTIFICATE_PIN.exists():
        return
    expected = CERTIFICATE_PIN.read_text().strip().lower()
    if not re.fullmatch(r"[0-9a-f]{64}", expected):
        raise RuntimeError("The public release-certificate pin must contain one SHA-256 hex digest.")
    actual = re.findall(r"Signer #\d+ certificate SHA-256 digest: ([0-9a-fA-F]{64})", verification)
    if len(actual) != 1 or actual[0].lower() != expected:
        raise RuntimeError("The APK signer differs from the pinned release certificate. Restore the original signing key.")


def build(properties: Path, destination: Path, abi: str = "arm64-v8a") -> None:
    if abi not in ("arm64-v8a", "x86_64"):
        raise RuntimeError("Select an architecture with a verified command environment.")
    if not properties.is_file():
        raise RuntimeError("Private signing configuration is missing; initialize or restore it first.")
    if os.name != "nt" and properties.stat().st_mode & 0o077:
        raise RuntimeError("Signing properties must be private: chmod 600 the file.")
    environment = os.environ.copy()
    environment["TERMINAL_SIGNING_PROPERTIES"] = str(properties.resolve())
    if environment.get("JAVA_HOME"):
        # SDK launchers such as apksigner invoke java through PATH.
        environment["PATH"] = str(Path(environment["JAVA_HOME"]) / "bin") + os.pathsep + environment.get("PATH", "")
    command = str(ROOT / ("gradlew.bat" if os.name == "nt" else "gradlew"))
    subprocess.run([
        command, "--no-daemon", "--no-parallel", "--no-configuration-cache", "--max-workers=1",
        "-Dorg.gradle.jvmargs=-Xmx768m -Dfile.encoding=UTF-8",
        f"-PterminalAbi={abi}",
        ":app:assembleRelease", ":app:lintRelease", "--console=plain",
    ], cwd=ROOT, env=environment, check=True)
    source = ROOT / "app/build/outputs/apk/release/app-release.apk"
    if not source.is_file():
        raise RuntimeError("The expected signed release APK was not produced.")
    check_light_apk(source, abi)
    match = re.search(r'versionName\s*=\s*"([A-Za-z0-9.+-]+)"',
                      (ROOT / "app/build.gradle.kts").read_text())
    if not match:
        raise RuntimeError("Could not determine the app version safely.")
    apksigner = sdk_root() / "build-tools/36.0.0" / ("apksigner.bat" if os.name == "nt" else "apksigner")
    verified = subprocess.run([
        str(apksigner), "verify", "--verbose", "--print-certs", "--min-sdk-version", "26", str(source),
    ], env=environment, check=True, capture_output=True, text=True)
    if "CN=Android Debug" in verified.stdout:
        raise RuntimeError("Refusing to publish a release signed with an Android Debug certificate.")
    check_pinned_signer(verified.stdout)
    destination.mkdir(parents=True, exist_ok=True)
    target = destination / f"terminal-{match[1]}-{abi}.apk"
    shutil.copy2(source, target)
    fingerprint = hashlib.sha256()
    with target.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            fingerprint.update(block)
    digest = fingerprint.hexdigest()
    checksum = destination / "SHA256SUMS"
    lines = checksum.read_text().splitlines() if checksum.exists() else []
    lines = [line for line in lines if line.split()[-1] != target.name]
    checksum.write_text("\n".join(sorted([*lines, f"{digest}  {target.name}"])) + "\n")
    (destination / f"apksigner-verification-{abi}.txt").write_text(verified.stdout + verified.stderr)
    print(f"Verified signed APK: {target}")
    print(f"SHA-256: {digest}")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=("init-signing", "build"))
    parser.add_argument("--signing-properties", type=Path,
                        default=Path(os.environ.get("TERMINAL_SIGNING_PROPERTIES", ROOT / ".secrets/signing.properties")))
    parser.add_argument("--output", type=Path, default=ROOT / "dist")
    parser.add_argument("--abi", choices=("arm64-v8a", "x86_64"), default="arm64-v8a")
    args = parser.parse_args()
    try:
        if args.action == "init-signing":
            init_signing(args.signing_properties)
        else:
            build(args.signing_properties, args.output, args.abi)
    except (OSError, RuntimeError, subprocess.SubprocessError) as error:
        print(f"Release preparation failed: {error}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
