#!/usr/bin/env python3
"""Upload attested packages to an existing PRIVATE draft, without signing keys."""

import argparse
import hashlib
import json
from pathlib import Path
import re
import subprocess
import tempfile
import time
import zipfile
import sys

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
from runtime.patch_python_package import patch_deb


def materialize_package(archive, package, directory):
    path = directory / package["name"]
    original = path.with_suffix(".source")
    digest, size = hashlib.sha256(), 0
    with archive.open("share/terminal/repository/pool/" + package["sourceName"]) as stream, original.open("wb") as output:
        for block in iter(lambda: stream.read(65536), b""):
            digest.update(block); size += len(block); output.write(block)
    if digest.hexdigest() != package.get("sourceSha256", package["sha256"]):
        raise ValueError("Original package identity mismatch")
    if package.get("transform") == "python-maintenance-v1":
        patch_deb(original, path)
        original.unlink()
    elif "transform" not in package:
        original.rename(path)
    else:
        raise ValueError("Unknown package transform")
    digest = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda:stream.read(65536),b""): digest.update(block)
    if path.stat().st_size != package["bytes"] or digest.hexdigest() != package["sha256"]:
        raise ValueError("Published package identity mismatch")
    return path


def api(path):
    return json.loads(subprocess.check_output(["gh", "api", path]))


def prepare(source, snapshot, release_id, repository):
    inventory = json.loads((snapshot / "inventory.json").read_text())
    if not re.fullmatch(r"[0-9]+", release_id) or repository != "Axoineo/terminal":
        raise ValueError("Unexpected destination")
    release = api(f"repos/{repository}/releases/{release_id}")
    expected_tag = inventory["baseUrl"].rstrip("/").split("/")[-1]
    if not release["draft"] or release["tag_name"] != expected_tag:
        raise ValueError("This command only prepares the specified private snapshot draft")
    archives = list(source.rglob(f'bootstrap-{inventory["abi"]}.zip'))
    if len(archives) != 1:
        raise ValueError("Expected one producer archive")
    digest = hashlib.sha256()
    with archives[0].open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            digest.update(block)
    if digest.hexdigest() != inventory["sourceSha256"]:
        raise ValueError("Producer archive identity mismatch")
    existing = {asset["name"]: asset for asset in release["assets"]}
    with tempfile.TemporaryDirectory() as temporary, zipfile.ZipFile(archives[0]) as archive:
        pending = []
        for package in inventory["packages"]:
            name, original = package["name"], package["sourceName"]
            if not re.fullmatch(r"[A-Za-z0-9.+_~-]+\.deb", name) or Path(original).name != original:
                raise ValueError("Invalid package filename")
            path = materialize_package(archive, package, Path(temporary))
            if name in existing:
                if existing[name]["digest"] != "sha256:" + package["sha256"]:
                    raise ValueError("Draft already contains different package bytes")
            else:
                pending.append(str(path))
        for name, expected in inventory["metadata"].items():
            path = snapshot / name
            if Path(name).name != name or hashlib.sha256(path.read_bytes()).hexdigest() != expected:
                raise ValueError("Signed metadata identity mismatch")
            if name in existing:
                if existing[name]["digest"] != "sha256:" + expected:
                    raise ValueError("Draft already contains different metadata")
            else:
                pending.append(str(path))
        # Bounded batches keep command sizes and simultaneous uploads modest.
        for start in range(0, len(pending), 20):
            started = time.monotonic()
            subprocess.run(["gh", "release", "upload", expected_tag, *pending[start:start + 20], "--repo", repository], check=True)
            if start + 20 < len(pending):
                time.sleep(max(0, 32 - (time.monotonic() - started)))
        final = api(f"repos/{repository}/releases/{release_id}")
        if not final["draft"]:
            raise ValueError("Snapshot was unexpectedly published during preparation")
        assets = {a["name"]: a for a in final["assets"]}
        for package in inventory["packages"]:
            if assets.get(package["name"], {}).get("digest") != "sha256:" + package["sha256"]:
                raise ValueError("Uploaded package digest mismatch")
        print(f'Prepared private {inventory["abi"]} snapshot: {len(inventory["packages"])} verified packages')


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--snapshot", type=Path, required=True)
    parser.add_argument("--release-id", required=True)
    parser.add_argument("--repository", default="Axoineo/terminal")
    args = parser.parse_args()
    prepare(args.source, args.snapshot, args.release_id, args.repository)
