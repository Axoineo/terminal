#!/usr/bin/env python3
"""Reuse an attested bootstrap as a small offline base and a signed online APT snapshot.

No native compilation is performed. Optional packages remain byte-identical to
the original artifacts. The private repository signing key stays on the publisher's
machine; CI receives only public metadata and original package files.
"""

import argparse
from datetime import datetime, timezone
import gzip
import hashlib
import json
from pathlib import Path
import re
import shutil
import subprocess
import zipfile

if __package__:
    from .prepare_bootstrap import Package, dependencies, fields
    from .patch_python_package import patch_deb
    from .emit_python_compatibility import emit
else:
    from prepare_bootstrap import Package, dependencies, fields
    from patch_python_package import patch_deb
    from emit_python_compatibility import emit


TRIM = ("share/terminal/repository/", "share/man/", "share/info/", "libexec/installed-tests/")
ROOTS = ["apt", "bash", "coreutils", "termux-exec", "termux-core", "python", "python-pip", "git", "curl", "openssh", "nano", "tmux", "make"]


def select_index(index):
    stanzas = index.strip().split("\n\n")
    packages = {fields(s)["Package"]: Package(Path(fields(s)["Filename"]), s, fields(s)) for s in stanzas}
    selected = {p.metadata["Package"] for p in dependencies(packages, ROOTS)}
    return "\n\n".join(s for s in stanzas if fields(s)["Package"] in selected) + "\n\n"


def sign_index(repository, package_index, keyring, signing_home):
    (repository / "Packages").write_text(package_index)
    (repository / "Packages.gz").write_bytes(gzip.compress(package_index.encode(), mtime=0))
    release = ("Origin: Terminal\nLabel: Terminal packages\nSuite: terminal\n"
               f"Date: {datetime.now(timezone.utc).strftime('%a, %d %b %Y %H:%M:%S +0000')}\n"
               "Description: Immutable app-specific Terminal package snapshot\nSHA256:\n")
    for name in ("Packages", "Packages.gz"):
        path = repository / name
        release += f" {fingerprint(path)} {path.stat().st_size} {name}\n"
    (repository / "Release").write_text(release)
    subprocess.run(["gpg", "--homedir", str(signing_home.resolve()), "--batch", "--yes", "--digest-algo", "SHA256",
                    "--pinentry-mode", "loopback", "--passphrase-fd", "0", "--clearsign", "--output",
                    str(repository / "InRelease"), str(repository / "Release")],
                   input=signing_home.with_suffix(".passphrase").read_bytes(), check=True, capture_output=True)
    subprocess.run(["gpgv", "--keyring", str(keyring.resolve()), str(repository / "InRelease")], check=True, capture_output=True)


def fingerprint(path):
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    return digest.hexdigest()


def trimmed(name):
    return any(name == prefix[:-1] or name.startswith(prefix) for prefix in TRIM)


def convert(source, output, abi, base_url, keyring, signing_home):
    if not re.fullmatch(r"https://github.com/Axoineo/terminal/releases/download/[A-Za-z0-9._-]+/", base_url):
        raise ValueError("Use the versioned Terminal package snapshot URL")
    properties = dict(line.split("=", 1) for line in (source / "bootstrap.properties").read_text().splitlines() if line and not line.startswith("#"))
    original = source / f"bootstrap-{abi}.zip"
    if fingerprint(original) != properties[f"sha256.{abi}"]:
        raise ValueError("Original runtime digest mismatch")
    if output.exists():
        raise ValueError("Use a new output directory")
    assets = output / "assets/runtime"
    repository = output / "repository"
    assets.mkdir(parents=True)
    repository.mkdir()
    prefix = properties["prefix"]
    with zipfile.ZipFile(original) as archive:
        package_index = select_index(archive.read("share/terminal/repository/Packages").decode())
        # GitHub release assets form a flat directory, so the index uses basenames.
        package_index = re.sub(r"(?m)^Filename: \./pool/", "Filename: ", package_index)
        packages = []
        for stanza in package_index.strip().split("\n\n"):
            fields = dict(line.split(": ", 1) for line in stanza.splitlines() if ": " in line and not line.startswith(" "))
            name, digest = fields["Filename"], fields["SHA256"]
            if not re.fullmatch(r"[A-Za-z0-9.+_~%:-]+\.deb", name) or not re.fullmatch(r"[0-9a-f]{64}", digest):
                raise ValueError("Invalid package index entry")
            original_name = name
            name = name.replace(":", "_")
            package_index = package_index.replace(f"Filename: {original_name}\n", f"Filename: {name}\n")
            target = repository / name
            with archive.open("share/terminal/repository/pool/" + original_name) as entry, target.open("wb") as destination:
                shutil.copyfileobj(entry, destination, 65536)
            if target.stat().st_size != int(fields["Size"]) or fingerprint(target) != digest:
                raise ValueError("Original package identity mismatch")
            record = {"name": name, "sourceName": original_name, "sha256": digest, "bytes": target.stat().st_size}
            if fields["Package"] in ("python", "python-pip"):
                fixed = repository / (name + ".fixed")
                result = patch_deb(target, fixed)
                new_name = f'{fields["Package"]}_{result["version"].replace(":", "_")}_{fields["Architecture"]}.deb'
                updated_stanza = stanza.replace(f"Filename: {original_name}\n", f"Filename: {new_name}\n")
                for field, value in (("Version", result["version"]), ("Size", str(fixed.stat().st_size)), ("SHA256", fingerprint(fixed))):
                    updated_stanza = re.sub(r"(?m)^" + field + r": [^\r\n]*$", field + ": " + value, updated_stanza)
                package_index = package_index.replace(stanza.replace(f"Filename: {original_name}\n", f"Filename: {name}\n"), updated_stanza)
                target.unlink()
                target = repository / new_name
                fixed.rename(target)
                record.update({"name": new_name, "sourceSha256": digest, "sha256": fingerprint(target),
                               "bytes": target.stat().st_size, "transform": "python-maintenance-v1"})
            packages.append(record)
        sign_index(repository, package_index, keyring, signing_home)
        replacements = {
            "etc/apt/sources.list": f"deb [signed-by={prefix}/etc/apt/trusted.gpg.d/terminal-snapshot.gpg] {base_url} ./\n".encode(),
            "etc/apt/trusted.gpg.d/terminal-snapshot.gpg": keyring.read_bytes(),
        }
        # The pkg helper initializes the catalog before the first installation.
        pkg = archive.read("bin/pkg").decode()
        pkg = pkg.replace('    install|add) exec apt install "$@" ;;',
            '    install|add)\n        if ! ls "$PREFIX"/var/lib/apt/lists/*_Packages* >/dev/null 2>&1; then apt update; fi\n        exec apt install "$@" ;;')
        replacements["bin/pkg"] = pkg.encode()
        light = assets / original.name
        with zipfile.ZipFile(light, "w", compression=zipfile.ZIP_DEFLATED, compresslevel=6) as target:
            for item in archive.infolist():
                if trimmed(item.filename) or item.filename in replacements:
                    continue
                if item.filename in (".terminal-executables", ".terminal-symlinks"):
                    lines = archive.read(item).decode().splitlines()
                    data = "".join(line + "\n" for line in lines if not trimmed(line.split("\t", 1)[0])).encode()
                    target.writestr(item, data)
                else:
                    with archive.open(item) as entry, target.open(item, "w") as destination:
                        shutil.copyfileobj(entry, destination, 65536)
            for name, contents in replacements.items():
                target.writestr(name, contents)
    manifest = {k: v for k, v in properties.items() if not k.startswith("sha256.")}
    manifest.update({"revision": "bcb22f9b5b8f.4-python-maintenance", f"sha256.{abi}": fingerprint(light)})
    (assets / "bootstrap.properties").write_text("".join(f"{k}={v}\n" for k, v in sorted(manifest.items())))
    inventory = {"format": 1, "abi": abi, "baseUrl": base_url, "sourceSha256": properties[f"sha256.{abi}"],
                 "bootstrapSha256": fingerprint(light), "bootstrapBytes": light.stat().st_size,
                 "packages": packages, "metadata": {name: fingerprint(repository / name) for name in ("Packages", "Packages.gz", "Release", "InRelease")}}
    (output / "inventory.json").write_text(json.dumps(inventory, indent=2) + "\n")
    emit(source, output / "assets", abi)
    print(json.dumps({"abi": abi, "bootstrapBytes": light.stat().st_size, "packages": len(packages)}))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--abi", choices=("arm64-v8a", "x86_64"), required=True)
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--keyring", type=Path, required=True)
    parser.add_argument("--signing-home", type=Path, required=True)
    args = parser.parse_args()
    convert(args.source, args.output, args.abi, args.base_url, args.keyring, args.signing_home)
