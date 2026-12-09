"""Repair Python maintainer scripts without changing native/package data payloads."""

import copy
import gzip
import io
from pathlib import Path
import re
import shutil
import subprocess
import tarfile


def repair_script(text):
    # These upstream commands clear the exec hook, then spawn private bash/Python.
    # Keep the hook and propagate compilation/cleanup failures to dpkg.
    pattern = r'''(?m)^([ \t]*)LD_PRELOAD=(?:''|"")[ \t]+("[^"\r\n]+/bin/py3(?:compile|clean)"[^\r\n]*)$'''
    def replacement(match):
        prefix = match[2].split('/bin/py3', 1)[0].removeprefix('"')
        # debpython also clears LD_PRELOAD in the explicit environment passed to
        # dpkg. Repair that known line before compilation or cleanup. This keeps
        # the package's large native/data archive unchanged.
        return (match[1] + 'for _terminal_debpython in "' + prefix + '"/lib/python*/debpython/files.py; do\n' +
                match[1] + '    [ -f "$_terminal_debpython" ] || continue\n' +
                match[1] + '    "' + prefix + '/bin/sed" -i \'/^    env\\["LD_PRELOAD"\\] = ""$/d\' "$_terminal_debpython" || exit $?\n' +
                match[1] + 'done\n' + match[1] + match[2] + ' || exit $?')
    return re.subn(pattern, replacement, text)


def ar_header(name, size):
    if len(name) > 15:
        raise ValueError("Unsupported ar member name")
    return (f"{name + '/':<16}{0:<12}{0:<6}{0:<6}{'100644':<8}{size:<10}`\n").encode("ascii")


def patch_deb(source: Path, destination: Path):
    names = subprocess.check_output(["ar", "t", str(source)], text=True).splitlines()
    if len(names) != 3 or names[0] != "debian-binary" or not names[1].startswith("control.tar.") or not names[2].startswith("data.tar."):
        raise ValueError("Unsupported package archive layout")
    control = subprocess.check_output(["ar", "p", str(source), names[1]])
    replacements = 0
    version = None
    raw = io.BytesIO()
    with tarfile.open(fileobj=io.BytesIO(control), mode="r:*") as old, tarfile.open(fileobj=raw, mode="w", format=tarfile.GNU_FORMAT) as new:
        for entry in old:
            info = copy.copy(entry)
            info.mtime = 0
            if entry.isdir():
                new.addfile(info)
                continue
            if not entry.isfile() or entry.size > 1024 * 1024:
                raise ValueError("Unsupported control entry")
            contents = old.extractfile(entry).read()
            name = entry.name.removeprefix("./")
            if name in ("postinst", "prerm"):
                contents, count = repair_script(contents.decode())
                replacements += count
                contents = contents.encode()
            elif name == "control":
                text = contents.decode()
                match = re.search(r"(?m)^Version: ([^\r\n]+)$", text)
                if not match:
                    raise ValueError("Unexpected original package version")
                version = match[1] if match[1].endswith("+terminal1") else match[1] + "+terminal1"
                contents = text[:match.start(1)].encode() + version.encode() + text[match.end(1):].encode()
            info.size = len(contents)
            new.addfile(info, io.BytesIO(contents))
    if replacements == 0 and version is not None:
        with tarfile.open(fileobj=io.BytesIO(control), mode="r:*") as existing:
            metadata = next(entry for entry in existing if entry.name.removeprefix("./") == "control")
            is_patched = b"+terminal1" in existing.extractfile(metadata).read()
        if is_patched:
            with source.open("rb") as stream, destination.open("xb") as output:
                shutil.copyfileobj(stream, output, 65536)
            return {"version": version, "control": control, "repairs": 0}
    if replacements != 2 or version is None:
        raise ValueError("Expected exactly the known compilation and cleanup commands")
    encoded = io.BytesIO()
    with gzip.GzipFile(filename="", mode="wb", fileobj=encoded, mtime=0, compresslevel=9) as stream:
        stream.write(raw.getvalue())
    compressed = encoded.getvalue()
    with destination.open("xb") as output:
        output.write(b"!<arch>\n")
        for name in names:
            if name.startswith("control.tar."):
                payload = compressed
                output.write(ar_header("control.tar.gz", len(payload)))
                output.write(payload)
                if len(payload) % 2:
                    output.write(b"\n")
            else:
                size = len(subprocess.check_output(["ar", "p", str(source), name])) if name == "debian-binary" else None
                # All native/data bytes are copied unchanged with bounded buffers.
                if size is None:
                    with source.open("rb") as stream:
                        stream.read(8)
                        while header := stream.read(60):
                            length = int(header[48:58])
                            if header[:16].decode().strip().removesuffix("/") == name:
                                size = length
                                break
                            stream.seek(length + length % 2, 1)
                output.write(ar_header(name, size))
                with subprocess.Popen(["ar", "p", str(source), name], stdout=subprocess.PIPE) as process:
                    shutil.copyfileobj(process.stdout, output, 65536)
                    if process.wait() != 0:
                        raise ValueError("Cannot copy package member")
                if size % 2:
                    output.write(b"\n")
    return {"version": version, "control": compressed, "repairs": replacements}
