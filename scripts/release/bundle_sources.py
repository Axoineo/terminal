#!/usr/bin/env python3
"""Bundle tracked app sources, pinned native recipes/patches and source directions."""

import argparse
import io
import json
from pathlib import Path
import re
import subprocess
import tarfile
import tempfile

ROOT = Path(__file__).resolve().parents[2]


def git(*args):
    return subprocess.check_output(["git", *map(str, args)], text=True).strip()


def bundle(recipes, application_commit, repository_commit, output):
    pin = json.loads((ROOT / "scripts/runtime/upstream.json").read_text())
    application_commit = git("rev-parse", application_commit + "^{commit}")
    repository_commit = git("rev-parse", repository_commit + "^{commit}")
    version_match = re.search(r'versionName\s*=\s*"([A-Za-z0-9.+-]+)"',
                              git("show", application_commit + ":app/build.gradle.kts"))
    if not version_match:
        raise ValueError("Could not identify the application source version")
    version = version_match[1]
    # The bundle may include newer release documentation but must match the APK's
    # application, library, build and asset bytes.
    changed = git("diff", "--name-only", application_commit, repository_commit,
                  "--", "app", "core", "gradle", "build.gradle.kts", "settings.gradle.kts")
    if changed:
        raise ValueError("The source bundle's application bytes differ from the APK source")
    if git("-C", recipes, "rev-parse", "HEAD") != pin["commit"]:
        raise ValueError("Native recipes do not match the producer pin")
    tracked = git("-C", recipes, "ls-tree", "-r", "--name-only", pin["commit"]).splitlines()
    direct = {p.split("/")[1]: p for p in tracked if p.startswith("packages/") and p.count("/") == 2 and p.endswith("/build.sh")}
    subpackages = {Path(p).name.removesuffix(".subpackage.sh"): p.split("/")[1]
                  for p in tracked if p.startswith("packages/") and p.count("/") == 2 and p.endswith(".subpackage.sh")}
    catalogs = {}
    for abi in ("arm64-v8a", "x86_64"):
        index = ROOT / "runtime/repositories/bcb22f9b5b8f-r4" / abi / "Packages"
        records = []
        for stanza in index.read_text().strip().split("\n\n"):
            fields = dict(line.split(": ", 1) for line in stanza.splitlines() if ": " in line and not line.startswith(" "))
            name = fields["Package"]
            parent = fields.get("Source", "").split(" ")[0] or (name if name in direct else subpackages.get(name))
            if parent not in direct:
                raise ValueError("Missing original source recipe for " + name)
            recipe = direct[parent]
            records.append({"package": name, "version": fields["Version"], "binarySha256": fields["SHA256"],
                            "sourcePackage": parent, "recipe": "termux-packages/" + recipe,
                            "sourceDirections": "Original source URLs and checksums are TERMUX_PKG_SRCURL/TERMUX_PKG_SHA256 in this recipe; all recipe patches are included.",
                            "recipeUrl": pin["repository"].removesuffix(".git") + "/blob/" + pin["commit"] + "/" + recipe})
        if len(records) != 92:
            raise ValueError("Unexpected public snapshot package count")
        catalogs[abi] = records
    manifest = {"format": 1, "version": version, "applicationSourceCommit": application_commit,
                "bundleRepositoryCommit": repository_commit, "nativeProducer": pin, "packages": catalogs,
                "nativeConfiguration": "terminal/scripts/runtime/build_bootstrap.py configure_sources: app prefix, Python GUI exclusion and checksum-preserving source-host relocation",
                "packageTransform": "terminal/scripts/runtime/patch_python_package.py: Python/pip control metadata only; original native/data members unchanged",
                "externalInputs": "Original source archives and pinned compiler image are separate downloads at the locations recorded in the included recipes/upstream.json."}
    directions = f"""Terminal {version} source and build materials

terminal/ contains the application, native PTY helper, build/runtime scripts,
public inventories and release documentation. termux-packages/ contains the exact
producer recipe revision, all package patches, build scripts and licenses.
SOURCE-PROVENANCE.json maps every distributed package/subpackage to its original
source recipe, upstream source directions and exact binary digest for both ABIs.

Original package source archives are available at TERMUX_PKG_SRCURL with
TERMUX_PKG_SHA256 in each mapped recipe. Download them using the included builder;
the native recipes apply their included patches. These external source inputs
and the compiler image are not embedded in this source/build-materials archive.

For the native build use terminal/scripts/runtime/build_bootstrap.py with the
pinned image in upstream.json, the release app ID, and all advertised --add tools.
It applies configure_sources before building. Then make_light_runtime.py creates
the small base and signed snapshot; patch_python_package.py applies the recorded
Python compatibility transform. Signing requires your own keys: private APK and
repository signing material is intentionally absent. This archive does not claim
bit-for-bit reproducibility or grant a license over separately owned components.
Preserve each component's own source notices and license terms.

See terminal/docs/development.md and terminal/docs/releases/{version}.md for commands,
limits, source directions and verification scope. GNU runtime licenses and
package-specific copyright files also ship in the binary packages' share/doc and
share/LICENSES directories, and common GNU texts are in the app Notices screen.
"""
    output.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory() as temporary, tarfile.open(output, "w:gz", compresslevel=6) as target:
        for repository, commit, prefix in ((ROOT, repository_commit, "terminal/"), (recipes, pin["commit"], "termux-packages/")):
            raw = Path(temporary) / (prefix.removesuffix("/") + ".tar")
            with raw.open("wb") as stream:
                subprocess.run(["git", "-C", str(repository), "archive", "--format=tar", "--prefix=" + prefix, commit], stdout=stream, check=True)
            with tarfile.open(raw) as source:
                for member in source:
                    if member.isfile():
                        target.addfile(member, source.extractfile(member))
                    else:
                        target.addfile(member)
        for name, contents in (("SOURCE-PROVENANCE.json", json.dumps(manifest, indent=2) + "\n"), ("SOURCE-README.txt", directions)):
            data = contents.encode()
            member = tarfile.TarInfo(name); member.size = len(data); member.mode = 0o644
            target.addfile(member, io.BytesIO(data))
    print(f"Source/build bundle: {output}; 92 mapped packages per ABI")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--recipes", type=Path, required=True)
    parser.add_argument("--application-commit", required=True)
    parser.add_argument("--repository-commit", default="HEAD")
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    bundle(args.recipes, args.application_commit, args.repository_commit, args.output)
