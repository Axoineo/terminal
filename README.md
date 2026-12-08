<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/terminal-dark.svg">
    <img src="docs/brand/terminal-light.svg" alt="Terminal" width="520">
  </picture>
</h1>

<p align="center">
  <strong>An Android terminal for your device and your SSH servers.</strong><br>
  Run Android shell commands locally, or connect to your server and keep the output you choose.
</p>

<p align="center">
  <a href="#project-status"><img src="https://img.shields.io/badge/status-early_preview-0F766E" alt="Status: early preview"></a>
  <a href="#what-you-need"><img src="https://img.shields.io/badge/Android-8.0%2B-34A853?logo=android&amp;logoColor=white" alt="Android 8.0 or newer"></a>
  <a href="gradle/libs.versions.toml"><img src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&amp;logoColor=white" alt="Kotlin 2.4.21"></a>
  <a href="https://github.com/Axoineo/terminal/actions/runs/46263322033"><img src="https://img.shields.io/badge/source_checks-cfa57ea-0F766E?logo=github" alt="Terminal 0.1.2 source checks passed"></a>
</p>

<p align="center">
  <a href="https://github.com/Axoineo/terminal/releases/download/v0.1.2/terminal-0.1.2.apk"><img src="https://img.shields.io/badge/Download_APK-0.1.2-0F766E?style=for-the-badge&amp;logo=android&amp;logoColor=white" alt="Download Android APK — 0.1.2 preview"></a>
  <br>
  <a href="https://github.com/Axoineo/terminal/releases/tag/v0.1.2">Release notes</a> ·
  <a href="https://github.com/Axoineo/terminal/releases/download/v0.1.2/SHA256SUMS">SHA-256 checksums</a>
</p>

<p align="center">
  <a href="#quick-start">Quick start</a> ·
  <a href="#build-from-source">Build</a> ·
  <a href="docs/product/roadmap.md">Roadmap</a> ·
  <a href="docs/README.md">Docs</a> ·
  <a href="CONTRIBUTING.md">Contributing</a> ·
  <a href="SECURITY.md">Security</a>
</p>

---

## About

**0.2.0 candidate in preparation:** `runtime-bootstrap` resumes the workspace
purpose: an app-specific package environment, shared project editing/execution,
optional task evidence, project backups and runtime recovery. Its native Home,
Projects, Terminal, Activity and Tools interface follows the owner's Apple-inspired
design direction. See [candidate scope and qualification](docs/releases/0.2.0-rc.1.md).
Downloads and verified evidence below still describe the published **0.1.2** APK.

Terminal separates two destinations: **Local shell** runs Android’s
built-in shell under the app’s permissions; **SSH** connects to a
server you can access. You can choose optional saved received output for SSH.
Local mode does not need a server or a network connection.

The app reuses [ConnectBot termlib](https://github.com/connectbot/termlib) for terminal
emulation and rendering, and [mwiede JSch](https://github.com/mwiede/jsch) for SSH.
A small [Termux-derived PTY helper](core/data/src/main/cpp/local/UPSTREAM.md) connects
the local Android shell to that terminal. Kotlin, Jetpack Compose and Room provide
the interface and optional SSH history.

| Available in the preview | What it does |
| --- | --- |
| **Local Android terminal** | Run available commands such as `pwd`, `ls`, `echo` and `toybox` without SSH. No root or Termux package environment. |
| **Interactive SSH terminal** | Password login, keyboard input, resize, Ctrl-C and Tab. |
| **Explicit server trust** | Show a SHA-256 host-key fingerprint before authentication; pin approved keys and block changed keys. |
| **Optional saved SSH output** | Keep the first 256 KiB received per session, up to 20 sessions. Reopen or delete saved output. |
| **Phone controls** | Explicit Keyboard action, scrollable terminal keys, dark readable forms and notices. |
| **Deliberate paste and reconnect** | The app's Paste… action previews clipboard text. Connect explicitly; commands are never replayed automatically. |

## Project status

> [!NOTE]
> **Early preview — `0.1.2`.** The app is named Terminal and uses a signed,
> non-debuggable release package. The exact APK passed installation, launch and
> same-key reinstall checks on Android 8 and Android 15 emulators. Physical-phone
> and broader server compatibility remain separate acceptance work.

[App source `cfa57ea`](https://github.com/Axoineo/terminal/actions/runs/46263322033)
passed **40 JVM tests**, **nine Python contracts**, and **15 instrumented tests on
each Android 8/API 26 and Android 15/API 35 emulator**, with no skipped device cases.
Separate OSV queries covered **100 debug** and **99 release** runtime artifacts
with zero mapped findings. The signed release APK passed build/lint, signature,
identity, native alignment and notice checks.

The [exact signed-APK installation workflow](https://github.com/Axoineo/terminal/actions/runs/46264257588)
also passed on both APIs: fresh install alongside the legacy app, launch and
same-key reinstall, with both apps’ original installation times retained.
The [0.1.2 verification record](docs/security/evidence/2026-11-29-v0.1.2/README.md)
keeps the results distinct from the [earlier debug baseline](docs/security/evidence/2026-11-29/README.md).
These are emulator/controlled-server checks, not a physical-phone guarantee or a
security certification. See [implementation status](docs/implementation-status.md)
for the exact artifact and remaining limits.

## Phone preview

Actual API 26 emulator captures of the signed Terminal 0.1.2 release:

<p align="center">
  <img src="docs/security/evidence/2026-11-29-v0.1.2/api26/screenshots/terminal-keyboard.png" alt="Terminal local shell with shortcuts above the software keyboard" width="240">
  <img src="docs/security/evidence/2026-11-29-v0.1.2/api26/screenshots/notices.png" alt="Readable Terminal third-party notices" width="240">
</p>

**Next:** physical-phone and server testing, then key authentication. Mosh, SFTP,
project editing, synchronization and a managed Linux distribution remain later work in the
[roadmap](docs/product/roadmap.md).

## What you need

- **Android 8.0 / API 26 or newer.** Local mode uses the device’s existing Android
  shell and commands. SSH additionally needs network access; LAN hosts may require
  local-network permission on Android 17 / API 37 or newer.
- **For SSH, a server you control or are allowed to use.** This preview supports password
  authentication, strict key exchange, and an ECDSA or RSA-SHA2 host key.
- **For SSH, the server's fingerprint from a trusted source.** Compare it before approving the
  first connection.

Key authentication, keyboard-interactive MFA and Ed25519-only host configurations
are outside the current supported route. Use a compatible test host; keep your
server's existing security policy intact.

## Quick start

### Get the APK

1. Download [**Terminal 0.1.2 APK**](https://github.com/Axoineo/terminal/releases/download/v0.1.2/terminal-0.1.2.apk).
2. Open the downloaded APK on an Android 8.0+ device and approve installation from
   your browser or file manager when Android asks.
3. Open **Terminal** and follow the local-shell or SSH steps below.

This is a **prerelease**. Read the [release notes](https://github.com/Axoineo/terminal/releases/tag/v0.1.2)
and download [SHA256SUMS](https://github.com/Axoineo/terminal/releases/download/v0.1.2/SHA256SUMS)
to verify the APK with `sha256sum -c SHA256SUMS`. The
[verification record](docs/security/evidence/2026-11-29/README.md) identifies the
historical baseline. The [current release record](docs/security/evidence/2026-11-29-v0.1.2/README.md)
identifies the accepted signed APK and its recorded checks.

The app ID is **`io.github.axoineo.terminal`**. This non-debuggable preview uses a
dedicated release signing key and installs alongside earlier debug builds. Saved
SSH output and trusted host pins from the earlier app are **not migrated**; they
remain in that app. See the [installation notes](docs/development.md#install-and-build).

For newer development snapshots, use the [CI artifacts](https://github.com/Axoineo/terminal/actions/workflows/ci.yml)
(GitHub sign-in required; seven-day retention), or [build from source](#build-from-source).

### Run commands on this device

1. Open **Local shell**. The app starts a local shell, or offers **Start local terminal**.
2. Tap **Keyboard** if the keyboard is hidden. Try `pwd`, `ls`, or `echo hello`.
3. Use the terminal key row for Ctrl-C, Tab, arrows and Enter. **More options →
   Local shell help** explains the supported scope.

This is Android’s system shell, not a Linux distribution. Commands vary by device;
Termux packages, `apt`/`pkg`, root and unrestricted shared-storage access are not
provided. Commands have the app’s UID and permissions and can access its private
files. Local sessions are not recorded by the app.

### Connect over SSH

1. Select **SSH**. Switching from a running local shell asks you to
   end that session. Enter the hostname, port, username and password. Choose **Save
   output** if you want SSH history; recording starts **off**.
2. Tap **Connect**. Compare the host-key fingerprint with your trusted source, then
   approve it to continue. An existing pin that changes is blocked.
3. Work in the terminal. Use **Paste…** to review clipboard text, and **More options → Saved SSH output**
   to reopen saved output. Use **Stop** when you finish.

Saved history is read-only received output, not a complete command log or a resumed
server session. Output not yet flushed may be lost if Android stops the app. Saving
normally runs about once per second; scheduling delays or storage failures can widen
that gap.

## Privacy and security

Passwords are not persisted, and typed input is not recorded separately. A remote
program can still echo secrets into opted-in SSH output. The local shell runs with
the same UID as the app: its private HOME is not a separate security sandbox, and
commands can read or change app-private history and host pins. Saved history and host-key pins live in
app-private storage; there is no separate application-level encryption. Backups are
disabled, and uninstalling the app removes its private data.

Remote OSC 52 clipboard writes and inline images are disabled. Remote output never
opens links automatically. The app's **Paste…** action requires review and send.
An IME can insert clipboard text as ordinary input without that preview.

Read [SECURITY.md](SECURITY.md) for reporting instructions and trust boundaries, and
the [dependency review](docs/security/dependency-review.md) for exact versions,
upstream fixes, artifact hashes and remaining verification work.

## Build from source

Install **JDK 17**, **Python 3.11+**, and the Android SDK packages in the
[development guide](docs/development.md): API **37.1**, Build Tools **36.0.0**, and
Platform Tools, **NDK 28.2.13676358** and **CMake 3.22.1**. Configure `JAVA_HOME` and `ANDROID_HOME` or an untracked
`local.properties` file.

```bash
git clone https://github.com/Axoineo/terminal.git
cd terminal
./gradlew :app:assembleDebug
```

The APK is written to `app/build/outputs/apk/debug/app-debug.apk`. To install it on a
connected development device:

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Development builds use `io.github.axoineo.terminal.debug` and do not replace the
installed release. See the [release build instructions](docs/development.md) to
build a signed, non-debuggable APK with the retained release key.

Run the lightweight repository check with `python3 scripts/validate_repository.py`.
The [contribution guide](CONTRIBUTING.md#run-checks-that-match-the-change) gives the check commands
for code, persistence, terminal and dependency changes. Use the checked-in Gradle
Wrapper; a global Gradle installation is unnecessary.

## Documentation

| Read this | To learn |
| --- | --- |
| [Implementation status](docs/implementation-status.md) | What exists, what passed and what remains unverified. |
| [Roadmap](docs/product/roadmap.md) | The small SSH v1 and the gates for later features. |
| [Development guide](docs/development.md) | Toolchain, build, test and dependency-audit commands. |
| [Architecture](docs/architecture/system-design.md) | Session lifetime, host trust, storage and recovery boundaries. |
| [Competitive research](docs/research/competitive-audit.md) | The app audit, with a [33-issue catalog](docs/research/issue-catalog.md) of product gaps and constraints. |
| [All documentation](docs/README.md) | Product requirements, decisions, estimates and validation plans. |

## Contributing

Bug reports, device-testing results and focused pull requests are welcome. Start with
[CONTRIBUTING.md](CONTRIBUTING.md) for setup, scope and validation expectations.
Report suspected vulnerabilities using [SECURITY.md](SECURITY.md), keeping sensitive
details out of public issues.

## License

A project-wide license has not been selected yet. Third-party components retain
their own licenses; see the [notices inventory](docs/security/THIRD_PARTY_NOTICES.md)
and the texts packaged in the app's **Notices** screen.
