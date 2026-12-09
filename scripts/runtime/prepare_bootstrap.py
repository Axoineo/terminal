#!/usr/bin/env python3
"""Assemble built Android debs into a minimal prefix and an APK-bundled APT repository."""

from __future__ import annotations

import argparse
from dataclasses import dataclass
import gzip
import hashlib
import io
from pathlib import Path, PurePosixPath
import re
import shutil
import subprocess
import tarfile

if __package__:
    from .pack_bootstrap import ABIS, pack, validate_link, validate_path
    from .patch_python_package import patch_deb
else:
    from pack_bootstrap import ABIS, pack, validate_link, validate_path
    from patch_python_package import patch_deb


def fields(control: str) -> dict[str, str]:
    result: dict[str, str] = {}
    key = ""
    for line in control.splitlines():
        if line.startswith((" ", "\t")) and key:
            result[key] += " " + line.strip()
        elif ":" in line:
            key, value = line.split(":", 1)
            result[key] = value.strip()
    return result


def archive(deb: Path, kind: str) -> tarfile.TarFile:
    names = subprocess.check_output(["ar", "t", str(deb)], text=True).splitlines()
    member = next((name for name in names if name.startswith(kind + ".tar")), None)
    if member is None:
        raise ValueError(f"Missing {kind} archive in {deb.name}")
    return tarfile.open(fileobj=io.BytesIO(subprocess.check_output(["ar", "p", str(deb), member])), mode="r:*")


@dataclass
class Package:
    path: Path
    control: str
    metadata: dict[str, str]

    @classmethod
    def read(cls, path: Path) -> Package:
        with archive(path, "control") as control:
            entry = next(item for item in control if item.name.removeprefix("./") == "control")
            stream = control.extractfile(entry)
            if stream is None:
                raise ValueError(f"Missing package control: {path}")
            text = stream.read().decode()
        metadata = fields(text)
        for key in ("Package", "Version", "Architecture"):
            if not metadata.get(key):
                raise ValueError(f"Missing {key}: {path}")
        return cls(path, text, metadata)


def dependencies(packages: dict[str, Package], roots: list[str]) -> list[Package]:
    installed: dict[str, Package] = {}

    def visit(name: str) -> None:
        if name in installed:
            return
        if name not in packages:
            raise ValueError(f"No app-specific package was built for dependency {name}")
        package = packages[name]
        installed[name] = package
        for field in ("Pre-Depends", "Depends"):
            for group in package.metadata.get(field, "").split(","):
                if not group.strip():
                    continue
                choices = [re.split(r"[\s:(]", choice.strip())[0] for choice in group.split("|")]
                selected = next((choice for choice in choices if choice in packages), None)
                if selected is None:
                    raise ValueError(f"Missing dependency of {name}: {group.strip()}")
                visit(selected)

    for name in roots:
        visit(name)
    return list(installed.values())


def install(package: Package, destination: Path, compiled_prefix: str) -> None:
    prefix = compiled_prefix.lstrip("/")
    installed_paths: list[str] = []
    links: list[tuple[Path, str, bool]] = []
    with archive(package.path, "data") as data:
        for item in data:
            name = item.name.removeprefix("./").rstrip("/")
            if item.isdir() and name in ("", "."):
                continue
            if name == prefix or (item.isdir() and prefix.startswith(name + "/")):
                continue
            if not name.startswith(prefix + "/"):
                raise ValueError(f"Package {package.path.name} writes outside its compiled prefix: {name}")
            relative = name[len(prefix) + 1:]
            validate_path(relative)
            path = destination / relative
            if not path.parent.resolve().is_relative_to(destination.resolve()):
                raise ValueError("Package path traverses a symlink outside the staging directory")
            installed_paths.append("/" + name)
            if item.isdir():
                path.mkdir(parents=True, exist_ok=True)
            elif item.issym() or item.islnk():
                links.append((path, item.linkname, item.islnk()))
            elif item.isfile():
                # Symlinks are restored only after extracting regular files.
                if path.is_symlink():
                    path.unlink()
                path.parent.mkdir(parents=True, exist_ok=True)
                source = data.extractfile(item)
                if source is None:
                    raise ValueError(f"Unreadable package entry: {name}")
                with path.open("wb") as output:
                    shutil.copyfileobj(source, output)
                path.chmod(0o700 if item.mode & 0o111 else 0o600)
            else:
                raise ValueError(f"Unsupported package entry: {name}")
    for path, target, hard in links:
        if path.exists() or path.is_symlink():
            path.unlink()
        path.parent.mkdir(parents=True, exist_ok=True)
        if hard:
            name = target.removeprefix("./").lstrip("/")
            if not name.startswith(prefix + "/"):
                raise ValueError("Package hardlink escapes the runtime")
            relative = name[len(prefix) + 1:]
            validate_path(relative)
            shutil.copy2(destination / relative, path)
        else:
            validate_link(path.relative_to(destination).as_posix(), target, compiled_prefix)
            path.symlink_to(target)
    info = destination / "var/lib/dpkg/info"
    info.mkdir(parents=True, exist_ok=True)
    name = package.metadata["Package"]
    (info / f"{name}.list").write_text("\n".join(installed_paths) + "\n")
    with archive(package.path, "control") as control:
        for item in control:
            filename = item.name.removeprefix("./")
            if filename in ("conffiles", "postinst", "postrm", "preinst", "prerm", "triggers", "md5sums"):
                source = control.extractfile(item)
                if source is not None:
                    path = info / f"{name}.{filename}"
                    path.write_bytes(source.read())
                    path.chmod(0o700 if filename in ("postinst", "postrm", "preinst", "prerm") else 0o600)
    with (destination / "var/lib/dpkg/status").open("a") as status:
        status.write(package.control.rstrip() + "\nStatus: install ok installed\n\n")


def prepare(debs: Path, destination: Path, application_id: str, arch: str) -> None:
    if destination.exists():
        raise ValueError("Use a new staging directory; existing prefixes are never overwritten")
    packages: dict[str, Package] = {}
    for path in sorted(debs.glob("*.deb")):
        package = Package.read(path)
        if package.metadata["Architecture"] in ("all", arch) and package.metadata["Package"] != "python-tkinter":
            name = package.metadata["Package"]
            if name in packages:
                raise ValueError(f"Multiple versions of {name}; use a clean package output directory")
            packages[name] = package
    bootstrap = dependencies(packages, ["apt", "bash", "coreutils", "termux-exec", "termux-core"])
    if "python" not in packages:
        raise ValueError("The first runtime must include an installable Python package")
    compiled_prefix = f"/data/data/{application_id}/files/usr"
    destination.mkdir(parents=True)
    for package in bootstrap:
        install(package, destination, compiled_prefix)
    for directory in ("var/lib/dpkg/updates", "var/lib/dpkg/triggers", "var/log/apt", "tmp", "etc/apt/sources.list.d", "etc/apt/apt.conf.d", "etc/apt/preferences.d"):
        (destination / directory).mkdir(parents=True, exist_ok=True)
    (destination / "var/lib/dpkg/available").touch()
    hook = destination / "lib/libtermux-exec-linker-ld-preload.so"
    if not hook.is_file():
        raise ValueError("The runtime lacks the modern Android execution library")
    shutil.copy2(hook, destination / "lib/libtermux-exec-ld-preload.so")
    pkg = destination / "bin/pkg"
    pkg.write_text(Path(__file__).with_name("pkg.in").read_text().replace("@PREFIX@", compiled_prefix))
    pkg.chmod(0o700)
    # This repository is shipped inside the same verified APK bootstrap, with no remote sources.
    repo = destination / "share/terminal/repository"
    pool = repo / "pool"
    pool.mkdir(parents=True)
    index: list[str] = []
    for package in packages.values():
        copied = pool / package.path.name
        shutil.copyfile(package.path, copied)
        if package.metadata["Package"] in ("python", "python-pip"):
            fixed = copied.with_suffix(".fixed")
            patch_deb(copied, fixed)
            fixed.replace(copied)
            package = Package.read(copied)
        with copied.open("rb") as source:
            sha = hashlib.file_digest(source, "sha256").hexdigest()
        index.append(package.control.rstrip() + f"\nFilename: ./pool/{copied.name}\nSize: {copied.stat().st_size}\nSHA256: {sha}\n\n")
    contents = "".join(index).encode()
    (repo / "Packages").write_bytes(contents)
    (repo / "Packages.gz").write_bytes(gzip.compress(contents, mtime=0))
    (destination / "etc/apt/sources.list").write_text(f"deb [trusted=yes] file:{compiled_prefix}/share/terminal/repository ./\n")
    (destination / "etc/apt/apt.conf.d/99terminal").write_text('APT::Install-Recommends "false";\nAPT::Install-Suggests "false";\nAcquire::Languages "none";\n')


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--debs", type=Path, required=True)
    parser.add_argument("--staging", type=Path, required=True)
    parser.add_argument("--application-id", required=True)
    parser.add_argument("--arch", choices=ABIS, required=True)
    parser.add_argument("--revision", required=True)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    prepare(args.debs, args.staging, args.application_id, args.arch)
    print(pack(args.staging, args.application_id, ABIS[args.arch], args.revision, args.output))


if __name__ == "__main__":
    main()
