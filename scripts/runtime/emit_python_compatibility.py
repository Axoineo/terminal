#!/usr/bin/env python3
"""Ship tiny, pinned control/index replacements for legacy offline runtime repair."""

import argparse
import gzip
import hashlib
from pathlib import Path
import re
import shutil
import tempfile
import zipfile

if __package__:
    from .patch_python_package import patch_deb
    from .prepare_bootstrap import fields, archive as deb_archive
else:
    from patch_python_package import patch_deb
    from prepare_bootstrap import fields, archive as deb_archive


def digest(path):
    h = hashlib.sha256()
    with path.open("rb") as stream:
        for block in iter(lambda: stream.read(65536), b""):
            h.update(block)
    return h.hexdigest()


def emit(source: Path, assets: Path, abi: str, test_assets: Path | None = None):
    original = dict(line.split("=", 1) for line in (source / "bootstrap.properties").read_text().splitlines() if line and not line.startswith("#"))
    archive = source / f"bootstrap-{abi}.zip"
    if digest(archive) != original[f"sha256.{abi}"]:
        raise ValueError("Original bootstrap digest mismatch")
    output = assets / "runtime_compat"
    output.mkdir(parents=True, exist_ok=True)
    plan = {"format": "1", "applicationId": original["applicationId"], "abi": abi}
    with zipfile.ZipFile(archive) as package, tempfile.TemporaryDirectory() as temporary:
        raw_index = package.read("share/terminal/repository/Packages")
        legacy_fixture = test_assets / "legacy-python" / abi if test_assets else None
        if legacy_fixture:
            legacy_fixture.mkdir(parents=True, exist_ok=True)
            (legacy_fixture / "Packages").write_bytes(raw_index)
        records = []
        for stanza in raw_index.decode().strip().split("\n\n"):
            metadata = fields(stanza)
            name = metadata["Package"]
            if name in ("python", "python-pip"):
                filename = Path(metadata["Filename"]).name
                raw = Path(temporary) / filename
                with package.open("share/terminal/repository/pool/" + filename) as entry, raw.open("wb") as destination:
                    shutil.copyfileobj(entry, destination, 65536)
                if digest(raw) != metadata["SHA256"]:
                    raise ValueError("Original package index mismatch")
                if legacy_fixture:
                    shutil.copyfile(raw, legacy_fixture / filename)
                    with deb_archive(raw, "control") as control_archive:
                        for item in control_archive:
                            if item.name.removeprefix("./") in ("postinst", "prerm"):
                                (legacy_fixture / (name + "." + item.name.removeprefix("./"))).write_bytes(control_archive.extractfile(item).read())
                fixed = Path(temporary) / (filename + ".fixed")
                result = patch_deb(raw, fixed)
                # AAPT transparently expands assets ending in .gz and drops the suffix.
                # Keep these digest-pinned compressed bytes opaque to the APK packager.
                control = output / f"{abi}-{name}-control.bin"
                (output / f"{abi}-{name}-control.tar.gz").unlink(missing_ok=True)
                control.write_bytes(result["control"])
                plan.update({f"{name}.file": filename, f"{name}.sourceSha256": metadata["SHA256"],
                             f"{name}.sha256": digest(fixed), f"{name}.bytes": str(fixed.stat().st_size),
                             f"{name}.control": "runtime_compat/" + control.name,
                             f"{name}.controlSha256": digest(control)})
                for field, value in (("Version", result["version"]), ("Size", str(fixed.stat().st_size)), ("SHA256", digest(fixed))):
                    stanza = re.sub(r"(?m)^" + field + r": [^\r\n]*$", field + ": " + value, stanza)
            records.append(stanza)
        if any(f"{name}.file" not in plan for name in ("python", "python-pip")):
            raise ValueError("Both Python packages are required for legacy compatibility")
        index = "\n\n".join(records).encode() + b"\n\n"
        compressed = output / f"{abi}-Packages.bin"
        (output / f"{abi}-Packages.gz").unlink(missing_ok=True)
        compressed.write_bytes(gzip.compress(index, mtime=0))
        plan.update({"index.asset": "runtime_compat/" + compressed.name,
                     "index.sourceSha256": hashlib.sha256(raw_index).hexdigest(),
                     "index.sha256": hashlib.sha256(index).hexdigest(), "index.gzipSha256": digest(compressed)})
    descriptor = output / f"{abi}.properties"
    descriptor.write_text("".join(f"{k}={v}\n" for k, v in sorted(plan.items())))
    manifest = assets / "runtime/bootstrap.properties"
    values = dict(line.split("=", 1) for line in manifest.read_text().splitlines() if line and not line.startswith("#"))
    if values["applicationId"] != original["applicationId"]:
        raise ValueError("Compatibility assets belong to another application")
    values[f"compat.python.{abi}"] = "runtime_compat/" + descriptor.name
    manifest.write_text("".join(f"{k}={v}\n" for k, v in sorted(values.items())))
    print(f"Pinned legacy Python maintenance assets prepared for {original['applicationId']}/{abi}")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--source", type=Path, required=True)
    parser.add_argument("--assets", type=Path, required=True)
    parser.add_argument("--test-assets", type=Path)
    args = parser.parse_args()
    values = dict(line.split("=", 1) for line in (args.source / "bootstrap.properties").read_text().splitlines() if line and not line.startswith("#"))
    for abi in ("arm64-v8a", "x86_64"):
        if f"sha256.{abi}" in values and (args.assets / "runtime" / f"bootstrap-{abi}.zip").exists():
            emit(args.source, args.assets, abi, args.test_assets)
