#!/usr/bin/env python3
"""Merge independently built ABI assets without overwriting their digest manifest."""

import argparse
import hashlib
from pathlib import Path
import shutil

if __package__:
    from .pack_bootstrap import ABIS
else:
    from pack_bootstrap import ABIS


def merge(source: Path, output: Path) -> None:
    combined: dict[str, str] = {}
    archives: dict[str, Path] = {}
    for manifest in sorted(source.rglob("bootstrap.properties")):
        values = dict(line.split("=", 1) for line in manifest.read_text().splitlines() if line and not line.startswith("#"))
        for key in ("format", "applicationId", "prefix", "revision"):
            if key not in values or (key in combined and combined[key] != values[key]):
                raise ValueError("Bootstrap artifacts have incompatible identities")
            combined[key] = values[key]
        for key, digest in values.items():
            if not key.startswith("sha256."):
                continue
            abi = key.removeprefix("sha256.")
            if abi not in ABIS.values() or key in archives:
                raise ValueError("Duplicate or unsupported bootstrap architecture")
            archive = manifest.parent / f"bootstrap-{abi}.zip"
            with archive.open("rb") as stream:
                if hashlib.file_digest(stream, "sha256").hexdigest() != digest:
                    raise ValueError("Bootstrap artifact failed digest verification")
            archives[key] = archive
            combined[key] = digest
    if not archives:
        raise ValueError("No bootstrap artifacts were downloaded")
    output.mkdir(parents=True, exist_ok=True)
    for archive in archives.values():
        shutil.copyfile(archive, output / archive.name)
    (output / "bootstrap.properties").write_text("".join(f"{key}={value}\n" for key, value in sorted(combined.items())), encoding="ascii")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    merge(args.source, args.output)
