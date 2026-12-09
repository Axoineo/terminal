#!/usr/bin/env python3
"""Build an app-specific bootstrap using pinned Termux recipes in an isolated container."""

from __future__ import annotations

import argparse
import hashlib
import json
import os
from pathlib import Path
import shutil
import subprocess
import sys
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[2]
PIN = json.loads(Path(__file__).with_name("upstream.json").read_text())
DIALOG_SOURCE = "https://invisible-island.net/archives/dialog/dialog-1.3-20260721.tgz"
DIALOG_SHA256 = "62bdf59057d4f760a1cc2217827f07887b4a3eebf694c25eacd4803d2171cdc6"


def run(*arguments: str | Path, **kwargs: object) -> None:
    subprocess.run([str(argument) for argument in arguments], check=True, **kwargs)


def configure_sources(sources: Path, application_id: str) -> None:
    properties = sources / "scripts/properties.sh"
    content = subprocess.check_output(["git", "-C", str(sources), "show", "HEAD:scripts/properties.sh"], text=True)
    old = 'TERMUX_APP__PACKAGE_NAME="com.termux"'
    if content.count(old) != 1:
        raise SystemExit("Upstream app-package configuration changed; review the pin")
    properties.write_text(content.replace(old, f'TERMUX_APP__PACKAGE_NAME="{application_id}"'))
    # Preserve the global package catalog while excluding GUI dependencies from this build.
    python_recipe = sources / "packages/python/build.sh"
    content = subprocess.check_output(["git", "-C", str(sources), "show", "HEAD:packages/python/build.sh"], text=True)
    content = content.replace('TERMUX_PKG_BUILD_DEPENDS="tk"',
        'TERMUX_PKG_BUILD_DEPENDS=""\nTERMUX_PKG_ANTI_BUILD_DEPENDS="tcl, tk"')
    python_recipe.write_text(content.replace("_ssl _tkinter zlib", "_ssl zlib"))
    tkinter = sources / "packages/python/python-tkinter.subpackage.sh"
    tkinter.write_text(subprocess.check_output(["git", "-C", str(sources), "show", "HEAD:packages/python/python-tkinter.subpackage.sh"], text=True))
    # The mirror timed out in CI. The official host serves the identical pinned archive.
    dialog = sources / "packages/dialog/build.sh"
    content = subprocess.check_output(["git", "-C", str(sources), "show", "HEAD:packages/dialog/build.sh"], text=True)
    if DIALOG_SHA256 not in content or 'TERMUX_PKG_VERSION="1.3-20260721"' not in content:
        raise SystemExit("Review the dialog source pin before changing its download host")
    dialog.write_text(content.replace("https://invisible-mirror.net/archives/dialog/", "https://invisible-island.net/archives/dialog/"))


def fetch_verified(url: str, digest: str, destination: Path, maximum: int = 8 * 1024 * 1024) -> None:
    if destination.is_file() and destination.stat().st_size <= maximum:
        with destination.open("rb") as stream:
            if hashlib.file_digest(stream, "sha256").hexdigest() == digest:
                return
    destination.parent.mkdir(parents=True, exist_ok=True)
    pending = destination.with_suffix(destination.suffix + ".pending")
    fingerprint = hashlib.sha256()
    deadline = time.monotonic() + 60
    try:
        with urllib.request.urlopen(url, timeout=15) as response, pending.open("wb") as output:
            total = 0
            while True:
                data = response.read(64 * 1024)
                if not data:
                    break
                total += len(data)
                if total > maximum or time.monotonic() > deadline:
                    raise RuntimeError("Pinned source download exceeded its size/time limit")
                fingerprint.update(data)
                output.write(data)
        if fingerprint.hexdigest() != digest:
            raise RuntimeError("Pinned source download failed SHA-256 verification")
        pending.replace(destination)
    finally:
        pending.unlink(missing_ok=True)


def cache_identity(sources: Path, application_id: str, arch: str) -> str:
    import re
    # Download-host relocation cannot change a checksum-pinned source. Native flags,
    # source digests, app prefix, architecture, recipe pin and builder image MUST match.
    def normalized(text: str) -> str:
        return re.sub(r"https?://[^\s'\"<>]+", "<source-url>", text)
    changes = subprocess.check_output(["git", "-C", str(sources), "diff", "--name-only", "HEAD"], text=True).splitlines()
    overrides = {}
    for name in sorted(changes):
        before = normalized(subprocess.check_output(["git", "-C", str(sources), "show", f"HEAD:{name}"], text=True))
        after = normalized((sources / name).read_text())
        if before != after:
            overrides[name] = hashlib.sha256(after.encode()).hexdigest()
    identity = {"format": 1, "pin": PIN, "applicationId": application_id, "arch": arch, "overrides": overrides}
    return "terminal-native-v1-" + hashlib.sha256(json.dumps(identity, sort_keys=True).encode()).hexdigest()


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--variant", choices=("debug", "release"), required=True)
    parser.add_argument("--arch", choices=("aarch64", "arm", "x86_64", "i686"), required=True)
    parser.add_argument("--jobs", type=int, default=1, choices=range(1, 3))
    parser.add_argument("--prepare-only", action="store_true", help="Prepare pinned sources and emit a safe CI cache identity without building")
    parser.add_argument("--prefetch-only", action="store_true", help="Verify the problematic source download before any native compilation")
    parser.add_argument("--add", action="append", choices=("curl", "git", "python-pip", "openssh", "nano", "tmux", "make"), default=[])
    args = parser.parse_args()
    application_id = "io.github.axoineo.terminal" + (".debug" if args.variant == "debug" else "")
    work = ROOT / ".tools/runtime-build" / args.variant / args.arch
    sources = work / "sources"
    work.mkdir(parents=True, exist_ok=True)
    if not (sources / ".git").exists():
        cached = ROOT / ".tools/termux-packages"
        if not (sources.exists() and any(sources.iterdir())) and (cached / ".git").exists() and subprocess.run(
            ["git", "-C", str(cached), "cat-file", "-e", PIN["commit"] + "^{commit}"],
            stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL,
        ).returncode == 0:
            run("git", "clone", "--shared", "--dissociate", "--no-checkout", cached, sources)
        else:
            run("git", "init", sources)
            run("git", "-C", sources, "remote", "add", "origin", PIN["repository"])
            run("git", "-C", sources, "fetch", "--depth=1", "origin", PIN["commit"])
        run("git", "-C", sources, "checkout", "--detach", PIN["commit"])
    if subprocess.check_output(["git", "-C", str(sources), "rev-parse", "HEAD"], text=True).strip() != PIN["commit"]:
        raise SystemExit("The runtime recipes do not match their pinned revision")
    configure_sources(sources, application_id)
    for directory in ("cache", "data", "home"):
        (work / directory).mkdir(exist_ok=True)
    key = cache_identity(sources, application_id, args.arch)
    if os.environ.get("GITHUB_OUTPUT"):
        with open(os.environ["GITHUB_OUTPUT"], "a") as output:
            output.write(f"cache_key={key}\n")
    if args.prepare_only:
        print(f"Prepared pinned sources: {key}")
        return
    fetch_verified(DIALOG_SOURCE, DIALOG_SHA256, work / "cache/dialog/cache/dialog-1.3-20260721.tgz")
    if args.prefetch_only:
        print("Pinned dialog source verified; native compilation was not started")
        return
    if not Path("/dev/fuse").exists():
        raise SystemExit("The native builder needs /dev/fuse. Use the isolated runtime CI workflow.")
    container_name = f"terminal-runtime-{args.variant}-{args.arch}"
    security = ["--cap-add", "SYS_ADMIN", "--device", "/dev/fuse",
        "--security-opt", f"seccomp={sources / 'scripts/profile.json'}"]
    apparmor = Path("/sys/module/apparmor/parameters/enabled")
    if apparmor.exists() and apparmor.read_text().strip() == "Y":
        parser = shutil.which("apparmor_parser")
        if not parser:
            raise SystemExit("The native builder needs apparmor_parser to load its restricted mount profile")
        profile = (sources / "scripts/profile-restricted.apparmor").read_text().replace("{{CONTAINER_NAME}}", container_name)
        run("sudo", "-n", parser, "-r", input=profile, text=True)
        security += ["--security-opt", f"apparmor=_custom-termux-package-builder-{container_name}"]
    run("docker", "run", "--rm", "--name", container_name, *security,
        "--cpus", "2", "--memory", "2g", "--memory-swap", "2g", "--pids-limit", "256",
        "--user", f"{os.getuid()}:{os.getgid()}",
        "--env", "HOME=/home/terminal-builder",
        "--env", "NDK=/home/builder/lib/android-ndk-r30",
        "--env", "ANDROID_HOME=/home/builder/lib/android-sdk-9123335",
        "--env", "TERMUX_TOPDIR=/home/builder/.termux-build",
        "--mount", f"type=bind,source={sources},target=/home/builder/termux-packages",
        "--mount", f"type=bind,source={work / 'cache'},target=/home/builder/.termux-build",
        "--mount", f"type=bind,source={work / 'data'},target=/data",
        "--mount", f"type=bind,source={work / 'home'},target=/home/terminal-builder",
        "--workdir", "/home/builder/termux-packages", PIN["builder_image"],
        "./build-package.sh", "-a", args.arch, "-j", str(args.jobs),
        "apt", "bash", "coreutils", "termux-exec", "python",
        *["libcurl" if name == "curl" else name for name in args.add])
    staging = work / "prefix"
    # A completed prefix is preserved as a build artifact; choose a fresh directory for a rebuild.
    if staging.exists():
        raise SystemExit(f"Packages built. Move the previous staging prefix before assembling again: {staging}")
    run(sys.executable, Path(__file__).with_name("prepare_bootstrap.py"),
        "--debs", sources / "output", "--staging", staging,
        "--application-id", application_id, "--arch", args.arch,
        "--revision", PIN["commit"][:12] + ".2",
        "--output", ROOT / ".tools/runtime-assets" / args.variant / "runtime")


if __name__ == "__main__":
    main()
