#!/usr/bin/env python3
"""Reassemble unchanged signed APK bytes using already-built runtime archives.

This transfers an existing binary over a slow connection; it does not build or
sign an application. Both every segment and the final APK must match their pins.
"""

import argparse
import hashlib
import json
from pathlib import Path
import zipfile
import zlib


def fingerprint(path):
    result = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b""):
            result.update(block)
    return result.hexdigest()


def restore(bundle_path, runtime_root, output, expected):
    with zipfile.ZipFile(bundle_path) as bundle:
        manifest = json.loads(bundle.read("manifest.json"))
        if manifest["format"] != 1 or manifest["apkSha256"] != expected:
            raise ValueError("Unexpected transfer manifest")
        if not 0 < manifest["bytes"] <= 512 * 1024 * 1024:
            raise ValueError("Unexpected APK size")
        segments = manifest["segments"]
        if [s["kind"] for s in segments] != ["base", "runtime", "base", "runtime", "base"]:
            raise ValueError("Unexpected segment layout")
        with output.open("xb") as destination:
            for segment in segments:
                digest = hashlib.sha256()
                size = 0

                def write(block):
                    nonlocal size
                    size += len(block)
                    if size > segment["length"]:
                        raise ValueError("Segment exceeded its pinned size")
                    destination.write(block)
                    digest.update(block)

                if segment["kind"] == "base":
                    if segment["name"] not in ("base-0.bin", "base-1.bin", "base-2.bin"):
                        raise ValueError("Unexpected base segment")
                    with bundle.open(segment["name"]) as source:
                        for block in iter(lambda: source.read(1024 * 1024), b""):
                            write(block)
                else:
                    if segment["name"] not in ("bootstrap-arm64-v8a.zip", "bootstrap-x86_64.zip"):
                        raise ValueError("Unexpected runtime archive")
                    matches = list(runtime_root.rglob(segment["name"]))
                    if len(matches) != 1 or fingerprint(matches[0]) != segment["inputSha256"]:
                        raise ValueError("Runtime input hash mismatch")
                    compressor = zlib.compressobj(6, zlib.DEFLATED, -15)
                    with matches[0].open("rb") as source:
                        for block in iter(lambda: source.read(1024 * 1024), b""):
                            write(compressor.compress(block))
                    write(compressor.flush())
                if size != segment["length"] or digest.hexdigest() != segment["sha256"]:
                    raise ValueError("Segment identity mismatch")
    if output.stat().st_size != manifest["bytes"] or fingerprint(output) != expected:
        raise ValueError("Final signed APK identity mismatch")
    print("Restored the identical signed APK:", expected)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--bundle", type=Path, required=True)
    parser.add_argument("--runtimes", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--sha256", required=True)
    arguments = parser.parse_args()
    restore(arguments.bundle, arguments.runtimes, arguments.output, arguments.sha256)
