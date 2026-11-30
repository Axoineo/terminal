# Local PTY source provenance

The PTY creation implementation is adapted from
[Termux `terminal-emulator/src/main/jni/termux.c`](https://github.com/termux/termux-app/blob/8629e632fcb95da272221be327db653fb24befe9/terminal-emulator/src/main/jni/termux.c),
pinned to commit `8629e632fcb95da272221be327db653fb24befe9`.
The original downloaded file's SHA-256 is
`a60a2654ee85de607748135997ebd50ec00c52343ba06612dc7487e93cb239da`.
The JNI bridge follows the same library's
[`JNI.java`](https://github.com/termux/termux-app/blob/8629e632fcb95da272221be327db653fb24befe9/terminal-emulator/src/main/java/com/termux/terminal/JNI.java).

The repository's default GPL license has an explicit Apache-2.0 exception for
the `terminal-emulator` and `terminal-view` libraries in the pinned
[`LICENSE.md`](https://github.com/termux/termux-app/blob/8629e632fcb95da272221be327db653fb24befe9/LICENSE.md).
[The maintainer confirmed this exception](https://github.com/termux/termux-app/discussions/4642)
on July 7, 2025. Only the helper from `terminal-emulator` is reused; no Termux app,
`termux-shared`, package bootstrap, or package manager is included in this helper. The upstream
C and JNI Java files contain no per-file copyright statement. Attribution is
retained here and in the adapted source; the complete Apache license is adjacent.
The original terminal library derives from Android Open Source Project / Jack
Palevich's Android Terminal Emulator, with subsequent Termux contributions.

## Local changes

- Rename JNI entry points/library; execute an explicitly supplied absolute
  `argv[0]`, with caller-owned argv, cwd, dimensions and environment. System mode
  supplies `/system/bin/sh`; managed mode supplies its shell directly on older
  Android or the system linker on Android 10+.
- Set a compact explicit `PS1`/`PS2` and `ENV=/dev/null` so the device's mkshrc
  does not replace the prompt with a long app-private path during initial resize.
- Close native descriptors and JNI allocations on every checked failure path;
  reject invalid array counts and dimensions.
- Report fork/exec/cwd failures to the parent using a close-on-exec error pipe
  with a three-second startup deadline, instead of returning a dead shell as a
  successful start. Child failures use `_exit`.
- Keep the child path to async-signal-safe operations. Close inherited app
  descriptors with a loop bounded by the descriptor limit captured before fork;
  no child-side allocator/directory traversal. Reset inherited ignored
  terminal/process signals before executing the shell. Do not probe `close_range`:
  [Android 8's seccomp policy](https://github.com/aosp-mirror/platform_bionic/blob/android-8.0.0_r1/libc/seccomp/x86_64_policy.cpp)
  rejects that newer syscall with `SIGSYS`, rather than returning an errno for
  a kernel-feature fallback. The same descriptor loop is used on every API.
- Retry interrupted waits, polling, and ioctls. Use a nonblocking PTY master,
  Android public fd/poll APIs, bounded output, and a write deadline.
- Read kernel dimensions with `TIOCGWINSZ` under the same descriptor lock as
  resize/close. Instrumented resize verification therefore checks real rows,
  columns and pixel dimensions without depending on a system `stty` applet.
- Inspect child exit without reaping first, terminate the remaining process
  group, then reap. Explicit termination and reaping share a Kotlin lock, so
  termination cannot target a PID after it has been reaped/recycled.

## Security and capability boundaries

Reviewed against the pinned source and upstream published advisory page on
2026-11-29. [No published upstream app advisories were listed](https://github.com/termux/termux-app/security/advisories);
this is a limited public-source check, not a clean-bill-of-health certification.
The adaptation is local maintained code: compare upstream before updating the pin
and run PTY instrumentation tests on the supported Android/ABI matrix.

The shell runs as this app's UID with this app's permissions. Its home directory
does **not** isolate it from the app's other private files or protect those files
from commands the user executes. There is no root, Linux distro, or promise of
background survival. System-mode commands vary by device/Android version.
Android's [app-home native execution restriction](https://developer.android.com/about/versions/10/behavior-changes-10#execute-permission)
still applies. Optional managed builds use a separately pinned APK bootstrap and
the Termux execution library's system-linker path on Android 10+; see the
[runtime build configuration](../../../../../../scripts/runtime/upstream.json).
Terminal output may itself contain secrets. `HISTFILE=/dev/null` avoids a separate
on-disk shell input history, but interactive echo can appear in received output.

Closing terminates the shell's original process group and closes its PTY. Shell
job control can put commands into other process groups; foreground jobs normally
receive terminal hangup, while separately grouped background jobs or daemonized
commands may remain. This is lifecycle cleanup, not a process containment boundary.
Android can terminate the app and its descendants independently.
