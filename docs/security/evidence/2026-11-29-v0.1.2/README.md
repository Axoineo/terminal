# Terminal 0.1.2 verification

Application source: **`cfa57eaef16fe7ac32f6a6c46b2be2f9bf22747a`**.
Source workflow: [run 46263322033](https://github.com/Axoineo/terminal/actions/runs/46263322033).

The source workflow’s three jobs passed, including both functional-device suites.
The signed release build/lint, signature/identity, native and notice checks also
passed. The exact signed APK passed fresh installation, launch and same-key
reinstall on both tested emulators. This record makes no physical-phone claim.

## Signed release identity

| Field | Signed APK identity |
| --- | --- |
| Product / launcher label | Terminal |
| Version / version code | 0.1.2 / 3 |
| Application ID | `io.github.axoineo.terminal` |
| Android minimum | API 26 / Android 8.0 |
| Build | Release; debugging disabled; not test-only; no debug signing fallback |
| Development application ID | `io.github.axoineo.terminal.debug` |
| Signer | Dedicated retained RSA-4096 release key |
| Pinned certificate SHA-256 | `65396c6ad5a71b663481226cd60b661b7f9741a18cf67e52fef9d7c2f96235c3` |

The certificate fingerprint is public and pinned in
[release-certificate.sha256](../../release-certificate.sha256). SDK `apksigner`
verification matched this expected signer; the artifact checksum below identifies
the accepted bytes. Private signing material is not part of the source or assets.

## Verification record

| Check | State | Recorded evidence |
| --- | --- | --- |
| Source build, lint and JVM tests | Passed | 40 JVM tests: 20 domain and 20 data/SSH |
| Python contracts | Passed | Five audit and four release-signing guard tests |
| API 26 functional suites | Passed | Nine data and six app tests; zero failures/skips |
| API 35 functional suites | Passed | Nine data and six app tests; zero failures/skips |
| Debug runtime inventory / OSV | Passed | 100 resolved external artifacts; zero mapped findings |
| Release runtime inventory / OSV | Passed | 99 resolved external artifacts; zero mapped findings |
| Local release build/lint | Passed | `assembleRelease` and release lint completed |
| Exact signed APK signature and identity | Passed | SDK `apksigner` matched the pinned signer; Terminal / 0.1.2 / code 3 / release app ID, debugging disabled |
| Exact APK API 26 installation | Passed | [Install report](api26/install-report.json): fresh install beside legacy, launch and same-key reinstall |
| Exact APK API 35 installation | Passed | [Install report](api35/install-report.json): same route on the newer emulator |
| Reinstall identity preservation | Passed | Both APIs retain the release and legacy apps’ original `firstInstallTime`; the legacy package remains installed |
| APK ZIP alignment/native inventory | Passed | 16 KiB ZIP alignment; 12 native files |
| Native ELF alignment/stack | Passed | All 12 native files: LOAD alignment at least 16 KiB and RW/non-executable stack |
| Reused terminal binary comparison | Passed | Four packaged termlib `.so` files match the earlier inspected binaries |
| Packaged notices | Passed | All 16 assets match source; all 14 recorded text fingerprints match |
| Permissions/private signing data | Passed | App-scoped permission names use the release ID; no private keystore packaged |

The signed candidate was tested separately from the source workflow’s debug/test
APKs, using the exact SHA-256 below. Install reports confirm `debuggable=false` and
`test_only=false`. Preserved installation timestamps show that the tested route
did not uninstall either app; they do not prove private-data durability or
migration. Emulator checks do not establish every physical/OEM installer behavior.

## Preserved reports and interface

- Functional suites: API 26 [app](api26/android-app-tests/index.html) and
  [data](api26/android-data-tests/index.html); API 35 [app](api35/android-app-tests/index.html)
  and [data](api35/android-data-tests/index.html).
- JVM suites: [domain](jvm-domain-tests/index.html) and [data/SSH](jvm-data-tests/index.html).
- Debug [inventory](runtime-artifacts.tsv), [graph](runtime-dependencies.txt) and
  [OSV query](runtime-osv-report.json); release [inventory](release-runtime-artifacts.tsv),
  [graph](release-runtime-dependencies.txt) and [OSV query](release-runtime-osv-report.json).
- Signed APK [identity](apk-badging.txt), [permissions](apk-permissions.txt),
  [signature verification](apksigner-verification.txt), [ZIP alignment](apk-alignment.txt),
  [native inventory](apk-native-files.txt) and [ELF checks](apk-native-elf-checks.txt).

| Signed release emulator | Local shell | Keyboard and controls | Notices |
| --- | --- | --- | --- |
| API 26 | [Capture](api26/screenshots/local-terminal.png) | [Capture](api26/screenshots/terminal-keyboard.png) | [Capture](api26/screenshots/notices.png) |
| API 35 | [Capture](api35/screenshots/local-terminal.png) | [Capture](api35/screenshots/terminal-keyboard.png) | [Capture](api35/screenshots/notices.png) |

These are actual signed-release captures. They show the Terminal name, shortcuts
above the keyboard and readable notices.

## Artifact

Filename: `terminal-0.1.2.apk`, **15,698,297 bytes**. Exact APK SHA-256:

```text
950739c7420dca363572416e6c27ef4a6fdd4f474af28883266c24911ed63496
```

Signed candidate installation workflow:
[run 46264257588](https://github.com/Axoineo/terminal/actions/runs/46264257588),
**both jobs passed**. Each job checked the downloaded APK hash before installation.

After publication, download the release APK and [SHA256SUMS](SHA256SUMS) together
and run `sha256sum -c SHA256SUMS` to compare the public download with these accepted
bytes. Release-upload and public-download checks use the same expected fingerprint.

The [0.1.1-dev evidence](../2026-11-29/README.md) remains a historical record for a
different, debug-signed APK. It does not establish the results above.

## Identity and remaining limits

The new application ID installs independently of earlier prototypes. No old app
is uninstalled or replaced, and its private SSH output and host-key pins are not
migrated. Verify server fingerprints again before approving pins in Terminal.

Local commands still run Android’s system shell with the app UID and permissions;
there is no root, Termux package environment or Linux distribution. SSH supports
password authentication with the documented strict key-exchange/host-key policy.
Physical-device/server/IME behavior, API 37 LAN permission, accessibility,
background killing, other executing ABIs and reproducible source-to-binary
provenance remain separate checks. See [implementation status](../../../implementation-status.md)
and the [dependency/security review](../../dependency-review.md).
