<h1 align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/brand/terminal-dark.svg">
    <img src="docs/brand/terminal-light.svg" alt="Terminal" width="520">
  </picture>
</h1>

<p align="center">
  <strong>Your files, tools and progress in one Android workspace.</strong><br>
  Edit a project, run its commands, keep the output you choose, and recover your tools.
</p>

<p align="center">
  <a href="docs/releases/0.2.1-design.1.md"><img src="https://img.shields.io/badge/status-public_preview-176B45" alt="Status: public preview"></a>
  <a href="#get-terminal"><img src="https://img.shields.io/badge/Android-9%E2%80%9317-34A853?logo=android&amp;logoColor=white" alt="Android 9–17 preview range"></a>
  <a href="gradle/libs.versions.toml"><img src="https://img.shields.io/badge/Kotlin-2.4.21-7F52FF?logo=kotlin&amp;logoColor=white" alt="Kotlin 2.4.21"></a>
  <a href="https://github.com/Axoineo/terminal/actions/runs/48270590241"><img src="https://img.shields.io/badge/source_checks-passed-176B45?logo=github" alt="0.2.1 design source checks passed on Android 12 and 17 emulators"></a>
</p>

<p align="center">
  <a href="https://github.com/Axoineo/terminal/releases/download/v0.2.1-design.1/terminal-0.2.1-design.1-arm64-v8a.apk"><img src="https://img.shields.io/badge/Download_APK-0.2.1--design.1-176B45?style=for-the-badge&amp;logo=android&amp;logoColor=white" alt="Download Terminal 0.2.1-design.1 ARM64 APK — 38.45 MB"></a>
  <br>
  ARM64 · 38.45 MB<br>
  <a href="https://github.com/Axoineo/terminal/releases/tag/v0.2.1-design.1">Release notes</a> ·
  <a href="https://github.com/Axoineo/terminal/releases/download/v0.2.1-design.1/SHA256SUMS">SHA-256 checksums</a> ·
  <a href="https://github.com/Axoineo/terminal/releases/download/v0.2.0/terminal-0.2.0-x86_64.apk">Previous x86_64 APK</a>
</p>

<p align="center">
  <a href="#try-the-terminal">Quick start</a> ·
  <a href="#build-sources-and-testing">Build</a> ·
  <a href="docs/product/roadmap.md">Roadmap</a> ·
  <a href="docs/README.md">Docs</a> ·
  <a href="CONTRIBUTING.md">Contributing</a> ·
  <a href="SECURITY.md">Security</a>
</p>

---

## Get Terminal

| Device | APK |
| --- | --- |
| Most current Android phones and tablets, ARM64 | [Download 0.2.1-design.1 ARM64 APK](https://github.com/Axoineo/terminal/releases/download/v0.2.1-design.1/terminal-0.2.1-design.1-arm64-v8a.apk) |
| Intel/AMD Android devices and x86_64 emulators, previous 0.2.0 interface | [Download 0.2.0 x86_64 APK](https://github.com/Axoineo/terminal/releases/download/v0.2.0/terminal-0.2.0-x86_64.apk) |

The installers are about **38.4 MB each**. Bash, basic commands and APT work
offline. Python/pip, Git, curl, OpenSSH, nano, tmux and make download when you
request them. Downloaded tools use additional device storage.

This preview targets **Android 9–17 on ARM64 or x86_64**. There is no 32-bit APK.
Physical phone/OEM testing is still limited; emulator results are recorded in the
[release record](docs/releases/0.2.1-design.1.md). The new design is distributed for
ARM64 and source-tested on Android 12/17 emulators; the unchanged 0.2.0 runtime
baseline passed the Android 9–17 matrix. The APK minimum is API 26, but Android 8
is outside this preview's command-runtime test matrix.

Download from the [GitHub release](https://github.com/Axoineo/terminal/releases/tag/v0.2.1-design.1).
Open the APK and allow installation from your browser/file manager when Android
asks. Install over an existing signed Terminal release to retain its data.
**Uninstalling removes app-private projects and history.** The app ID is
`io.github.axoineo.terminal`; development builds use a separate `.debug` ID.

The release includes [SHA256SUMS](https://github.com/Axoineo/terminal/releases/download/v0.2.1-design.1/SHA256SUMS).
The retained signer is [pinned here](docs/security/release-certificate.sha256).
Package feeds and the app must both be available for a fresh optional-tool install.

## One working copy

Terminal brings the project, editor, command environment and selected task results
together. Its forest-green workspace has automatic light/dark themes; the
terminal uses white with dark green text in both modes. It has five destinations:

| Destination | What you can do |
| --- | --- |
| **Home** | Continue a selected project and reach your tools. |
| **Projects** | Create/import a private working copy, browse and edit UTF-8 text, open a terminal in the project folder, or run an explicit task. |
| **Terminal** | Use a real local PTY or connect over SSH, with keyboard shortcuts and reviewed paste. |
| **Activity** | Reopen task results and SSH output you explicitly chose to save. |
| **Tools** | Repair the bundled environment, restore the retained tools, and restore project backups. |

Imports copy files into the app; they do not synchronize back to the original
folder. Text editing is limited to 256 KiB per file. Imports/backups are bounded
to 2,000 entries, 50 MiB and depth 32. Conflicting edits preserve a draft rather
than silently replacing a newer saved file.

## Phone preview

Actual Android 12 captures of the final preview source:

<p>
  <img src="docs/design/white-green/api31/workspace-home.png" alt="Terminal project workspace in light mode" width="240">
  <img src="docs/design/white-green/api31/terminal-theme-preview.png" alt="White terminal with green command output and Android keyboard" width="240">
</p>

## Try the terminal

Open **Terminal → Local shell**, tap **Keyboard**, and run:

```sh
pwd
ls
pkg update
pkg install python python-pip git curl
python --version
```

Use `pkg list-all` to see the selected 92-package snapshot, including libraries.
Use `pkg search NAME` or `pkg show NAME` to inspect it. `pkt` is not a command.
These tools are built for Terminal's private paths; official Termux repositories
and APKs use different paths and must not be substituted.

Updating from an earlier preview repairs the known Python maintenance hooks and
legacy offline catalog. Stop an old shell and open a new one after updating.
If tools need recovery, stop local sessions and tasks, then use **Tools → Repair
tools**. Repair restores the bundled base and retains the previous environment
for rollback. Project files and editor drafts live separately.

## Keep useful evidence

Project tasks run in the same working folder as the editor. **Save task and
output** starts off; enabling it saves the command, actual exit result and first
256 KiB of output, retaining up to 100 tasks. It does not infer command results
from an interactive terminal or silently replay work.

For SSH, enter a host, port, username and password. Compare its SHA-256 host-key
fingerprint through a trusted channel before approving a first connection.
Changed host keys are blocked. **Save output** starts off and retains the first
256 KiB received per session, up to 20 sessions. Passwords are not persisted.
The app supports password login with ECDSA/RSA-SHA2 host keys; imported keys, MFA,
SFTP and Mosh are not included. Android 17 may require local-network permission
for a LAN or VPN host.

A saved result is a bounded record. It does not keep a remote process alive or
guarantee that Android will retain the app in the background. Local terminal
output is not recorded by the app. Commands share the app's permissions and can
access its private files; HOME is not an additional sandbox.

## Back up projects

Use a project's **Export backup** action and choose a destination outside the app.
Restore verifies paths and checksums in a separate folder and creates a new
project. Exports contain saved project files, not the installed package environment,
SSH passwords, host pins or task/SSH history. Project files may contain secrets.
A backup kept only inside the app cannot protect against uninstall or storage loss.

## Build, sources and testing

The [development guide](docs/development.md) describes JDK 17, the pinned Android
SDK/NDK, Gradle and the separate app-specific runtime build. Local builds use one
worker and a 768 MiB Gradle heap; native compilation and emulator testing run in
isolated CI jobs.

```sh
python3 scripts/validate_repository.py
python3 -m unittest discover -s scripts -p 'test_*.py'
python3 -m unittest discover -s scripts/release -p 'test_*.py'
./gradlew :core:domain:test :core:data:testDebugUnitTest --no-daemon
```

The app reuses [ConnectBot termlib](https://github.com/connectbot/termlib),
[mwiede JSch](https://github.com/mwiede/jsch), a separately attributed
[PTY helper](core/data/src/main/cpp/local/UPSTREAM.md), and app-specific builds
from pinned Termux package recipes. Full notices are available from
**Terminal → More options → Notices**. Native package licenses remain in
`$PREFIX/share/doc` and `$PREFIX/share/LICENSES`.

[Source access and build provenance](docs/releases/0.2.1-design.1.md#source-and-existing-limits) accompany
the release. The [implementation status](docs/implementation-status.md) and release
record distinguish passing checks from remaining device limitations. Report bugs
with the app/Android version, ABI, failing command and sanitized error text.
Report vulnerabilities [privately](https://github.com/Axoineo/terminal/security/advisories/new).

[Roadmap](docs/product/roadmap.md) · [Documentation](docs/README.md) ·
[Contributing](CONTRIBUTING.md) · [Security policy](SECURITY.md)
