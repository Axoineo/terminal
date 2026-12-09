# 0.2.0-rc.1 package-enabled candidate

Application source `90a1002f248477e800866311d55d8f0623e6fc60`, version code 4,
package `io.github.axoineo.terminal`. Qualification record, 9 December 2026.
The signed candidate passed exact-APK qualification and remains a private draft
for the owner's phone acceptance and publication decision.

## Binary identity

`terminal-0.2.0-rc.1.apk` is 391,806,793 bytes. Its
[SHA-256](SHA256SUMS) is
`422558c337df115edcabfcbe5d222178e71c6bba917f3dbe719fac1b3b7faae6`.
[SDK verification](apksigner-verification.txt) confirms the retained certificate
`65396c6ad5a71b663481226cd60b661b7f9741a18cf67e52fef9d7c2f96235c3`.
Release build/lint and 16 KiB APK ZIP alignment passed locally, with one Gradle
worker and a 768 MiB heap. The non-debuggable universal APK contains arm64-v8a
and x86_64 runtimes; 32-bit runtimes are not included.

## Instrumented source/runtime checks

[Run 48214728995](https://github.com/Axoineo/terminal/actions/runs/48214728995)
built the application source above with bundled debug runtimes. Every API from
28 through 37 passed **12 app + 9 data tests, zero failures/errors/skips**.
The [machine-readable summary](bundled-test-summary.json) and per-API XML
preserve the actual results. The workflow's overall result was failure because
its later screenshot capture timed out on APIs 28 and 29. Instrumentation itself
passed there, including real packages and repair. Retry
[48217790013](https://github.com/Axoineo/terminal/actions/runs/48217790013)
passed API 29 completely. API 28 passed instrumentation again; its
[actual display](api28/capture-failure.png) showed the connected terminal and
keyboard while CLI UiAutomator retained the preceding
[Tools hierarchy](api28/capture-failure.xml). The old CLI dump waits for an idle
accessibility window, which the live terminal/IME can prevent. Harness `692c043`
captures the display directly after navigating to Terminal on APIs 28/29;
terminal, keyboard and Notices assertions remain in instrumentation.
The final API 28 source, instrumentation and capture retry
[48219962395](https://github.com/Axoineo/terminal/actions/runs/48219962395)
passed both jobs.

Tests execute actual PTY input, bash/native children, APT installation and version
probes for Python/pip, Git, curl, OpenSSH, nano, tmux and make. Python checks JSON,
SQLite, SSL default CA roots and subprocess execution. Repair/rollback preserves
project files and installed tools. Workspace interaction tests verify the edited
file is read by a real shell, rotation retains context, opted-in failure output
can be deleted, and a failed SSH connection can return to the project terminal.
SSH tests use a controlled local fixture and explicitly verified host identity.

Actual captures from this run include Android 12
[Home](api31/screenshots/workspace-home.png),
[Projects](api31/screenshots/workspace-projects.png),
[Tools](api31/screenshots/workspace-tools.png) and
[terminal](api31/screenshots/local-terminal.png), plus Android 17
[Home](api37/screenshots/workspace-home.png) and
[terminal](api37/screenshots/local-terminal.png).

Local checks passed 55 JVM and 23 Python cases. The source workflow also passed
build/lint, APK permission/alignment/notices checks and runtime dependency audits.
These checks and the emulator runs do not establish physical phone acceptance.

## Native provenance and scope

Recipes are pinned to Termux packages
`bcb22f9b5b8ff34c1dc3840acc7e12d1341da613`. The release ARM64 runtime is from
[run 48118796469](https://github.com/Axoineo/terminal/actions/runs/48118796469);
its x86_64 release job failed on a source mirror download. The targeted x86_64
retry [48135445334](https://github.com/Axoineo/terminal/actions/runs/48135445334)
passed after relocating the source URL with the original SHA-256 unchanged.
Both debug ABIs from the first run passed their native builds. No native package
compilation or emulator was run locally for this candidate.

The [bootstrap ELF inventory](bootstrap-elf-inventory.json) covers 603 ELF files
across both release ABIs: every LOAD alignment is at least 16 KiB, with no
executable stacks. Optional package `.deb` contents are outside that static
inventory. Emulator execution covers x86_64; ARM64/OEM/physical 16 KiB-page
devices, TalkBack/braille and long-running background behavior remain unverified.

## Exact release APK

**Passed** in [48219958304](https://github.com/Axoineo/terminal/actions/runs/48219958304):
normal fresh install, launch, legacy coexistence, same-key replacement and all
three real runtime/repair tests under the exact signed release app UID, on
APIs 28/31/35/37. The app was non-debuggable and not test-only; only the separate
instrumentation APK used the test installation flag. First-install timestamps
remained unchanged after replacement. That is an identity/reinstall check,
not a private-data durability test.

| API | Install report | Release-UID runtime tests | Actual terminal |
| --- | --- | --- | --- |
| 28 | [JSON](exact-release-api28/install-report.json) | [3 passed](exact-release-api28/runtime-tests.txt) | [Display](exact-release-api28/screenshots/local-terminal.png) |
| 31 | [JSON](exact-release-api31/install-report.json) | [3 passed](exact-release-api31/runtime-tests.txt) | [Display](exact-release-api31/screenshots/local-terminal.png) |
| 35 | [JSON](exact-release-api35/install-report.json) | [3 passed](exact-release-api35/runtime-tests.txt) | [Display](exact-release-api35/screenshots/local-terminal.png) |
| 37 | [JSON](exact-release-api37/install-report.json) | [3 passed](exact-release-api37/runtime-tests.txt) | [Display](exact-release-api37/screenshots/local-terminal.png) |

The [provenance](build-provenance.json) records artifact hashes, native producer
runs and qualification scope. Harness `692c043` changes only release tooling and
capture; application, core and Gradle source remain unchanged from `90a1002`.
CI received a separately signed test-only instrumentation APK, never the signing
key. Its temporary draft asset is removed after qualification. The exact APK was
uploaded directly and its GitHub asset digest matched the local signed artifact;
the optional reconstruction helper was checked locally but not used for delivery.
