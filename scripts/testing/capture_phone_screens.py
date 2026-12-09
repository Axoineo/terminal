#!/usr/bin/env python3
"""Capture the actual disposable emulator UI after the instrumented tests finish."""

import argparse
import hashlib
from pathlib import Path
import re
import shlex
import subprocess
import time
import xml.etree.ElementTree as ET


def adb(*args):
    # Source CI can still use a large offline debug fixture, unlike the small
    # distributed APK. Give package installation enough time on older images.
    timeout = 120 if args and args[0] == "install" else 30
    return subprocess.run(["adb", *args], check=True, capture_output=True, timeout=timeout).stdout


def hierarchy():
    # Shell-owned temporary storage avoids emulated-storage availability/permission transitions.
    path = "/data/local/tmp/terminal-ui.xml"
    adb("shell", "uiautomator", "dump", "--compressed", path)
    return ET.fromstring(adb("shell", "cat", path))


def find(attribute, value):
    # Runtime startup and accessibility publication can be slow on older CI images.
    deadline = time.monotonic() + 90
    last_error = None
    while time.monotonic() < deadline:
        try:
            nodes = hierarchy()
        except (subprocess.CalledProcessError, subprocess.TimeoutExpired, ET.ParseError) as error:
            last_error = error
            time.sleep(1)
            continue
        for node in nodes.iter("node"):
            if node.get(attribute) == value:
                return node
        time.sleep(1)
    raise RuntimeError(f"UI did not expose {attribute}={value!r}") from last_error


def tap(attribute, value):
    node = find(attribute, value)
    values = re.fullmatch(r"\[(\d+),(\d+)\]\[(\d+),(\d+)\]", node.get("bounds", ""))
    if not values:
        raise RuntimeError("UI node has no usable bounds")
    left, top, right, bottom = map(int, values.groups())
    adb("shell", "input", "tap", str((left + right) // 2), str((top + bottom) // 2))


def terminal_theme_preview(output, name):
    # Disposable emulator only: real shell output demonstrates the default ink
    # and the indexed warning/error colors, without touching project files.
    find("text", "Local command environment")
    tap("text", "Keyboard")
    time.sleep(1)
    command = "printf '\\033[2J\\033[HTerminal\\n\\nYour work, in focus.\\n\\n\\033[31mErrors stay distinct.\\033[0m\\n\\033[33mWarnings stay readable.\\033[0m\\n'"
    # Android's `input text` injects per-character key events. Pace the demo so
    # its artificial burst cannot fill the app's bounded transport-input queue.
    for offset in range(0, len(command), 8):
        chunk = command[offset:offset + 8]
        adb("shell", "input", "text", shlex.quote(chunk.replace(" ", "%s")))
        time.sleep(.15)
    adb("shell", "input", "keyevent", "66")
    time.sleep(2)
    (output / name).write_bytes(adb("exec-out", "screencap", "-p"))


def capture_workspace_variants(output, package, design_preview=False):
    """Capture the shipped colors and larger type on the disposable device."""
    try:
        adb("shell", "settings", "put", "system", "font_scale", "1.3")
        for mode in ("no", "yes"):
            adb("shell", "cmd", "uimode", "night", mode)
            adb("shell", "am", "force-stop", package)
            adb("shell", "am", "start", "-W", "-n", package + "/dev.terminalworkspace.MainActivity")
            find("text", "ON DEVICE")
            time.sleep(1)
            name = "dark" if mode == "yes" else "light"
            (output / f"workspace-home-{name}-large-type.png").write_bytes(adb("exec-out", "screencap", "-p"))
            if design_preview and mode == "yes":
                # Home's brand name also reads Terminal; use the navigation
                # from Tools, where that label unambiguously names the tab.
                tap("text", "Tools")
                tap("text", "Terminal")
                find("text", "Keyboard")
                terminal_theme_preview(output, "terminal-system-dark-large-type.png")
    finally:
        adb("shell", "settings", "put", "system", "font_scale", "1.0")
        adb("shell", "cmd", "uimode", "night", "no")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--output", type=Path, required=True)
    parser.add_argument("--apk", type=Path, default=Path("app/build/outputs/apk/debug/app-debug.apk"))
    parser.add_argument("--package", default="io.github.axoineo.terminal.debug")
    parser.add_argument("--already-installed", action="store_true", help="Verify the installed APK hash and capture without reinstalling it")
    parser.add_argument("--design-preview", action="store_true", help="Capture real sample output and terminal colors in system dark mode")
    args = parser.parse_args()
    if not re.fullmatch(r"[A-Za-z0-9_.]+", args.package):
        parser.error("Invalid Android package name")
    args.output.mkdir(parents=True, exist_ok=True)
    if args.already_installed:
        paths = adb("shell", "pm", "path", args.package).decode().strip().splitlines()
        if len(paths) != 1 or not paths[0].startswith("package:/data/app/") or not paths[0].endswith("/base.apk"):
            raise RuntimeError("Expected one normally installed APK before capture")
        installed = adb("shell", "sha256sum", paths[0].removeprefix("package:")).decode().split()[0]
        with args.apk.open("rb") as source:
            expected = hashlib.file_digest(source, "sha256").hexdigest()
        if installed != expected:
            raise RuntimeError("Installed APK differs from the qualified artifact")
    else:
        adb("install", "-r", str(args.apk))
    adb("shell", "am", "force-stop", args.package)
    adb("shell", "am", "start", "-W", "-n", args.package + "/dev.terminalworkspace.MainActivity")
    find("text", "ON DEVICE")
    time.sleep(1)
    (args.output / "workspace-home.png").write_bytes(adb("exec-out", "screencap", "-p"))
    for title in ("Projects", "Activity", "Tools"):
        tap("text", title)
        time.sleep(1)
        (args.output / ("workspace-" + title.lower() + ".png")).write_bytes(adb("exec-out", "screencap", "-p"))
    tap("text", "Terminal")
    if int(adb("shell", "getprop", "ro.build.version.sdk").strip()) <= 29:
        # Older CLI UiAutomator waits for a quiet accessibility window. The live
        # terminal/IME can prevent that and leave its preceding Tools XML behind.
        # Capture the actual display here; instrumentation already checks terminal
        # input, keyboard actions and Notices on these same device images.
        time.sleep(3)
        (args.output / "local-terminal.png").write_bytes(adb("exec-out", "screencap", "-p"))
        if int(adb("shell", "getprop", "ro.build.version.sdk").strip()) >= 28:
            capture_workspace_variants(args.output, args.package, args.design_preview)
        return
    find("text", "Keyboard")
    time.sleep(1)
    (args.output / "local-terminal.png").write_bytes(adb("exec-out", "screencap", "-p"))
    tap("content-desc", "More options")
    tap("text", "Notices")
    find("text", "Third-party notices")
    time.sleep(1)
    (args.output / "notices.png").write_bytes(adb("exec-out", "screencap", "-p"))
    tap("text", "Close")
    tap("text", "Keyboard")
    time.sleep(2)
    (args.output / "terminal-keyboard.png").write_bytes(adb("exec-out", "screencap", "-p"))
    if args.design_preview:
        terminal_theme_preview(args.output, "terminal-theme-preview.png")
    capture_workspace_variants(args.output, args.package, args.design_preview)


if __name__ == "__main__":
    try:
        main()
    except Exception:
        # Preserve the actual screen on failure instead of just the missing label.
        output = argparse.ArgumentParser(add_help=False)
        output.add_argument("--output", type=Path, required=True)
        args, _ = output.parse_known_args()
        args.output.mkdir(parents=True, exist_ok=True)
        for name, command in (
            ("capture-failure.png", ("exec-out", "screencap", "-p")),
            ("capture-failure.xml", ("shell", "cat", "/data/local/tmp/terminal-ui.xml")),
            ("capture-failure-logcat.txt", ("logcat", "-d", "-t", "400")),
        ):
            try:
                (args.output / name).write_bytes(adb(*command))
            except (OSError, subprocess.SubprocessError):
                pass
        raise
