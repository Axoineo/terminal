#!/usr/bin/env python3
"""Package an app-specific command prefix as digest-pinned Android assets."""

from __future__ import annotations

import argparse
import hashlib
import os
from pathlib import Path, PurePosixPath
import re
import stat
import zipfile

ABIS = {"aarch64": "arm64-v8a", "arm": "armeabi-v7a", "x86_64": "x86_64", "i686": "x86"}
REQUIRED = ("bin/bash", "bin/apt", "bin/dpkg", "bin/pkg", "lib/libtermux-exec-ld-preload.so")
RESERVED = {".terminal-runtime", ".terminal-executables", ".terminal-symlinks"}


def validate_path(name: str) -> None:
    if (not name or name.startswith("/") or "\\" in name or any(c in name for c in "\x00\r\n\t")
            or any(part in ("", ".", "..") for part in name.split("/"))):
        raise ValueError(f"Invalid bootstrap path: {name!r}")


def validate_link(name: str, target: str, compiled_prefix: str) -> None:
    if not target or "\\" in target or any(c in target for c in "\x00\r\n\t"):
        raise ValueError(f"Invalid symlink target: {name!r}")
    root = compiled_prefix if target.startswith("/") else "/staging"
    resolved = os.path.normpath(target if target.startswith("/") else f"/staging/{PurePosixPath(name).parent}/{target}")
    if not (resolved == root or resolved.startswith(root + "/")
            or (target.startswith("/") and resolved.startswith("/system/"))):
        raise ValueError(f"Symlink escapes the runtime: {name!r} -> {target!r}")


def pack(prefix_directory: Path, application_id: str, abi: str, revision: str, output: Path) -> Path:
    if not re.fullmatch(r"[A-Za-z][A-Za-z0-9_]*(?:\.[A-Za-z][A-Za-z0-9_]*)+", application_id):
        raise ValueError("Invalid application ID")
    if abi not in ABIS.values() or not re.fullmatch(r"[A-Za-z0-9._+-]{1,128}", revision):
        raise ValueError("Invalid architecture or bootstrap revision")
    prefix_directory = prefix_directory.resolve(strict=True)
    compiled_prefix = f"/data/data/{application_id}/files/usr"
    for name in REQUIRED:
        if not (prefix_directory / name).is_file():
            raise ValueError(f"Incomplete runtime: {name}")
    output.mkdir(parents=True, exist_ok=True)
    manifest_path = output / "bootstrap.properties"
    properties = {
        "format": "1", "applicationId": application_id,
        "prefix": compiled_prefix, "revision": revision,
    }
    if manifest_path.exists():
        previous = dict(line.split("=", 1) for line in manifest_path.read_text().splitlines() if line and not line.startswith("#"))
        if any(previous.get(key) != value for key, value in properties.items()):
            raise ValueError("Existing assets belong to a different app or bootstrap revision")
        properties.update(previous)
    archive = output / f"bootstrap-{abi}.zip"
    pending = archive.with_suffix(".zip.pending")
    executables: list[str] = []
    symlinks: list[str] = []
    try:
        with zipfile.ZipFile(pending, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as package:
            for directory, directories, files in os.walk(prefix_directory, followlinks=False):
                directories.sort()
                files.sort()
                base = Path(directory)
                for path in [*(base / name for name in directories), *(base / name for name in files)]:
                    name = path.relative_to(prefix_directory).as_posix()
                    validate_path(name)
                    if name in RESERVED:
                        raise ValueError(f"Reserved runtime metadata: {name}")
                    mode = path.lstat().st_mode
                    if stat.S_ISLNK(mode):
                        target = os.readlink(path)
                        validate_link(name, target, compiled_prefix)
                        symlinks.append(f"{name}\t{target}\n")
                    elif stat.S_ISDIR(mode):
                        package.writestr(name + "/", b"")
                    elif stat.S_ISREG(mode):
                        package.write(path, name)
                        if mode & 0o111:
                            executables.append(name + "\n")
                    else:
                        raise ValueError(f"Unsupported runtime file: {name}")
            package.writestr(".terminal-executables", "".join(sorted(executables)))
            package.writestr(".terminal-symlinks", "".join(sorted(symlinks)))
        with pending.open("rb") as source:
            properties[f"sha256.{abi}"] = hashlib.file_digest(source, "sha256").hexdigest()
        pending.replace(archive)
        pending_manifest = manifest_path.with_suffix(".properties.pending")
        pending_manifest.write_text("".join(f"{key}={value}\n" for key, value in sorted(properties.items())), encoding="ascii")
        pending_manifest.replace(manifest_path)
    finally:
        pending.unlink(missing_ok=True)
    return archive


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--prefix-directory", type=Path, required=True)
    parser.add_argument("--application-id", required=True)
    parser.add_argument("--abi", choices=ABIS.values(), required=True)
    parser.add_argument("--revision", required=True)
    parser.add_argument("--output", type=Path, required=True)
    arguments = parser.parse_args()
    result = pack(arguments.prefix_directory, arguments.application_id, arguments.abi, arguments.revision, arguments.output)
    print(f"Prepared {result}")


if __name__ == "__main__":
    main()
