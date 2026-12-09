# Development setup

Development APKs use `io.github.axoineo.terminal.debug`; the signed prerelease uses
`io.github.axoineo.terminal`. This keeps temporary debug signing keys from
conflicting with installed releases.

The 0.2.0 preview combines app-specific Bash/APT tools, local projects/editing/tasks, project backup and runtime recovery with a JSch password-authenticated SSH terminal. Compose/termlib provide the interface and real PTY. [Implementation status](implementation-status.md) and the [release record](releases/0.2.0.md) identify verification scope. Synchronization and a full Linux distribution are not included.

## Choose the preview source

[PR #2](https://github.com/Axoineo/terminal/pull/2) merged the local-shell and phone
workflow repair into `main` at `ab5273b`. The preview source is on `runtime-bootstrap` until its release merge:

```sh
git clone https://github.com/Axoineo/terminal.git
cd terminal
git switch runtime-bootstrap
```

The [0.2.0 public preview](https://github.com/Axoineo/terminal/releases/tag/v0.2.0)
provides separate signed ARM64/x86_64 APKs, checksums, source/build materials and
provenance. Match evidence to the actual version and commit; historical
system-shell builds do not establish package-runtime behavior.

## Toolchain

Use the [Gradle Wrapper configuration](../gradle/wrapper/gradle-wrapper.properties) and [version catalog](../gradle/libs.versions.toml). These are deliberate pins, not a claim that each version is the newest available.

| Tool or component | Repository setting |
| --- | --- |
| Java | JDK 17 |
| Repository checks | Python 3.11+, standard library only |
| Gradle / Android Gradle Plugin | 9.5.0 / 9.3.3 |
| Kotlin JVM / Compose compiler plugin | 2.4.21 |
| Android SDK | Compile API 37.1; target 37; minimum 26 |
| SDK Build Tools | 36.0.0 |
| Native local helper | NDK 28.2.13676358 / CMake 3.22.1 |
| Compose BOM | 2026.11.01 |
| Room / KSP | 2.8.5 / 2.3.14 |
| Terminal / SSH | ConnectBot termlib 0.3.15 / mwiede JSch 2.28.8 |
| Loopback test server | Apache MINA SSHD 2.20.1, test scope only |

AGP 9 uses built-in Kotlin for Android modules; do not also apply `org.jetbrains.kotlin.android`. Plain JVM modules use `org.jetbrains.kotlin.jvm`. Keep the Kotlin/Compose compiler pins compatible when updating them. See [AGP compatibility](https://developer.android.com/build/releases/agp-9-3-0-release-notes), [built-in Kotlin](https://developer.android.com/build/migrate-to-built-in-kotlin), and [Kotlin compatibility](https://kotlinlang.org/docs/gradle-configure-project.html).

## Install and build

1. Install an Android Studio version compatible with the pinned AGP, or JDK 17 and Google's SDK command-line tools. Configure `JAVA_HOME` for that JDK.
2. Install `platforms;android-37.1`, `build-tools;36.0.0`, `platform-tools`, `ndk;28.2.13676358` and `cmake;3.22.1` with SDK Manager, and accept the applicable SDK terms there.
3. Configure SDK discovery through `ANDROID_HOME` or an untracked `local.properties` file containing `sdk.dir=/absolute/path/to/sdk`.
4. Open the repository root in Android Studio, or run the checks below. Initial dependency resolution needs access to Google Maven, Maven Central, Gradle plugins and the Gradle distribution.

The compile SDK is configured with `compileSdk { version = release(37) { minorApiLevel = 1 } }`; target and minimum API levels remain separate. CI provisions command-line tools build `15859902` and SDK packages explicitly through the pinned setup action. See the actual [CI workflow](../.github/workflows/ci.yml) for runner setup.

```sh
python3 scripts/validate_repository.py
python3 -m unittest discover -s scripts -p 'test_*.py'
./gradlew :core:domain:test :core:data:testDebugUnitTest \
  :app:assembleDebug :app:lintDebug \
  :app:assembleDebugAndroidTest :core:data:assembleDebugAndroidTest --console=plain
```

Use `./gradlew.bat` on Windows. The wrapper pins the distribution checksum; do not substitute an arbitrary global Gradle installation. Run Gradle invocations sequentially in a shared checkout. The repository defaults to one worker, a 768 MiB Gradle heap and in-process Kotlin compilation. Use `--no-daemon` on a constrained desktop so the build JVM exits after the checks. Run an emulator separately from compilation: overlapping these workloads exhausted the local 8 GiB machine's RAM and swap.

The APK is `app/build/outputs/apk/debug/app-debug.apk`. Install it through Android Studio or:

```sh
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Debug builds from different machines or CI runs may use different signing keys, so Android can reject an update with a signature mismatch. Check the installed build and signer first. Do not automatically uninstall to bypass it: uninstall removes private saved history and trusted host pins, and project export covers saved files, not SSH pins/history or the installed runtime. Retain anything you need before deliberately replacing an installation.

## Build a signed distribution APK

Terminal uses application ID **`io.github.axoineo.terminal`** and a persistent
private release key. It installs separately from the earlier `dev.terminalworkspace`
prototype, leaving that prototype's history and host pins untouched. Data is not
automatically migrated; verify SSH fingerprints again in Terminal. The Kotlin
namespace remains an internal source detail and does not control the launcher name.

Configure `JAVA_HOME` for JDK 17 and `ANDROID_HOME` for the SDK above, then:

```sh
# Once only, if no release key exists. Never regenerate an existing published key.
python3 scripts/release/release.py init-signing
python3 scripts/release/release.py build --abi arm64-v8a
```

The helper creates a private `.secrets/terminal-release.jks` and
`.secrets/signing.properties`, with directory/file permissions `700`/`600`. It uses
JDK `keytool`, a random password and an RSA-4096 signing key; secrets are not printed
or supplied as command-line password arguments. Back up both private files securely
outside the checkout. Losing this key prevents signing compatible future updates.
Never commit them or include them in CI artifacts, logs or a GitHub Release.
The public certificate digest is recorded in `docs/security/release-certificate.sha256`.
Once that pin exists, initialization refuses to generate another key: restore the
original private files instead. Builds compare the verified APK signer with the
pin and reject a different certificate. The pin contains a single 64-character
SHA-256 hex digest of the signing certificate, not the APK or private key.

To use an existing signing configuration, set `TERMINAL_SIGNING_PROPERTIES` to a
private Java properties file containing `storeFile`, `storePassword`, `keyAlias`
and `keyPassword`. `storeFile` resolves relative to that properties file. Release
tasks fail if configuration is missing instead of silently producing an unsigned
APK. Debug builds remain available without release credentials.

The helper runs `assembleRelease` and `lintRelease` with one worker and a 768 MiB
Gradle heap, verifies the APK with SDK `apksigner`, and writes `dist/terminal-0.2.0-arm64-v8a.apk`,
`SHA256SUMS` and public signature-verification output. Release builds are
non-debuggable and currently skip minification to preserve reviewed JNI behavior.
This signing setup makes future updates consistent; it does not establish arbitrary
phone/OEM compatibility or independent publisher identity. See Android's
[app-signing guidance](https://developer.android.com/studio/publish/app-signing).

With valid bootstrap assets, local mode starts app-specific Bash through the pinned PTY helper. Without assets a development build falls back to Android’s system shell and cannot claim package support. HOME is `files/local-home`, with a compatibility `files/home` symlink; projects are separate from `files/usr`. Commands share the app UID and network permissions. There is no root or full Linux distro. Local terminal output is not captured. `HISTFILE=/dev/null` does not prevent commands from creating logs.

Use a compatible disposable SSH host and verify its fingerprint independently before approving it. This v1 supports password authentication, strict key exchange and ECDSA/RSA-SHA2 host signatures; it does not implement key/MFA authentication, SFTP, Mosh or forwarding. Do not weaken a production server or the client policy to make a test connect. The app requests internet access and the target's local-network permission for LAN hosts; grant/denial/revocation behavior needs its own device checks. Read [SECURITY.md](../SECURITY.md) before collecting or sharing diagnostic output.

## App-owned command environment (development)

The 0.2.0 preview prepares an APK-bundled command environment before starting the
PTY. Each release ABI uses `.tools/runtime-assets/release/ABI/`; the lightweight
bootstrap keeps basic tools offline and loads optional tools from the signed r4
snapshot. A development build without assets uses the system shell and does not
claim package/Python support. The historical 0.1.2 APK used only the system shell.

[The runtime build workflow](../.github/workflows/runtime.yml) builds ARM64 and
x86_64 packages on separate CI runners, assembles a development APK, and checks
native execution plus `pkg update`, `pkg install python`, Python imports and a
Python child process. Its default device is Android 12/API 31; manual runs can
select APIs 28, 29, 35 or 37. These are test targets, not passing results.

The package recipes and builder image are pinned in
[upstream.json](../scripts/runtime/upstream.json). Packages are compiled for the
actual app ID; debug and release prefixes cannot share an archive. Python's
optional Tkinter GUI package is excluded. Containers use one compiler worker,
a 2 GiB memory limit and no additional swap. A local build is available when
resources permit. The Linux builder needs `/dev/fuse` and loads the pinned
upstream restricted AppArmor profile when AppArmor is enabled:

```sh
python3 scripts/runtime/build_bootstrap.py --variant debug --arch aarch64
./gradlew :app:assembleDebug --no-daemon --console=plain
```

Generated assets live in `.tools/runtime-assets/debug/runtime`; the release
variant uses its own `release/runtime` directory. `TERMINAL_RUNTIME_ASSETS` can
select a different parent directory. The installer verifies the archive digest,
app identity and process architecture, rejects escaping paths, and stages a new
prefix before activation. It preserves existing installed packages and keeps
`files/local-home` outside the replaceable `files/usr` prefix.

The initial APT repository is bundled with the verified environment and contains
the packages built in that job. Its `trusted=yes` setting applies only to that
local file repository. No official Termux mirror is configured for this app.
Package licenses remain in the prefix's `share/doc` directories. A public runtime
release needs its own artifact, source/license and device verification record;
the old Maven-only dependency scan does not cover these native packages.

## Tests and reports

| Command / task | Scope and limitation |
| --- | --- |
| `python3 scripts/validate_repository.py` | Repository structure, local Markdown links/anchors, 33 issue IDs, XML/TOML and repository contracts; no Android compilation or live vulnerability scan |
| `python3 -m unittest discover -s scripts -p 'test_*.py'` | Offline tests of repository scripts, including audit input/pagination/failure handling |
| `:core:domain:test` | JVM task/path/sync policies and bounded received-output capture |
| `:core:data:testDebugUnitTest` | Real loopback SSH trust/authentication/cancellation tests and host-input validation on the JVM; no Android crypto-provider proof |
| `:app:assembleDebug` / `:app:lintDebug` | APK compilation/packaging and static Android checks |
| `:app:assembleDebugAndroidTest` / `:core:data:assembleDebugAndroidTest` | Instrumentation APK compilation, not execution |
| `:core:data:connectedDebugAndroidTest` | Room persistence plus real local PTY input, resize, exit/cancellation and startup-failure behavior on an attached device/emulator |
| `:app:connectedDebugAndroidTest` | Activity/native smoke tests, actual local input/output, keyboard open/hide/reopen and controls above the unobscured frame before/after rotation, plus notices/form interaction |

Run both connected suites with an API 26+ emulator/device available to `adb`:

```sh
adb devices
./gradlew :core:data:connectedDebugAndroidTest :app:connectedDebugAndroidTest --console=plain
```

The opt-in `SshAndroidInteropTest` needs the test-only [MINA host fixture](../scripts/testing/SshLoopbackFixture.java) running on the host’s loopback ports **22222** (SSH) and **22223** (counters). The emulator accesses that host through `10.0.2.2`. Its source documents the exact pinned test JAR classpath and public fixture-only credentials. It echoes bytes and never executes OS commands; it is not packaged into the app. With that fixture ready, opt in with:

```sh
./gradlew :app:connectedDebugAndroidTest -Pandroid.testInstrumentationRunnerArguments.sshFixture=true --console=plain
```

Without the fixture flag those interop cases are skipped, not counted as passes. CI’s workflow and recorded result must show whether the fixture route actually ran. JVM-only MINA tests cannot prove Android SSH provider behavior.

The current verified application source is `d19aac2f5208830070bd261bc979acb61fcb6499`, linked from [implementation status](implementation-status.md). It passed 40 JVM tests and 15 instrumented cases on each API 26/API 35 x86_64 emulator, with no skipped device cases. Each API ran nine data and six app tests; the controlled Android SSH fixture was enabled. Keyboard tests check actual IME opening/hide/reopen and control bounds above the unobscured frame on both APIs. These checks do not establish every physical-phone/server/IME route, TalkBack/braille support, other executing ABIs or API 37 LAN-permission behavior. Record exact commits and coverage for new results; the 26 November evidence remains historical.

JVM reports are under `core/domain/build/reports/tests/test/` and `core/data/build/reports/tests/testDebugUnitTest/`. Lint reports are under `app/build/reports/`; connected-test reports are under each Android module's `build/reports/androidTests/`. CI artifacts expire; preserve important sanitized results with their provenance.

## Runtime inventory and security checks

For a dependency change, export the resolved debug binaries and the effective text graph, then query the inventory:

```sh
./gradlew :app:exportRuntimeArtifacts --console=plain
./gradlew :app:dependencies --configuration debugRuntimeClasspath --console=plain > app/build/reports/runtime-dependencies.txt
python3 scripts/audit_runtime_dependencies.py app/build/reports/runtime-artifacts.tsv --output app/build/reports/runtime-osv-report.json
```

The TSV contains resolved public Maven coordinates, artifact filenames and SHA-256 hashes. The Python wrapper sends only coordinates/versions to OSV. Exit codes are `0` for no mapped findings, `1` for findings, and `2` for invalid input, API failure or an incomplete scan. Neither a clean report nor a local artifact hash verifies publisher identity, vendored native code or package-unmapped advisories. Review the [dependency/security record](security/dependency-review.md) and [notices manifest](security/THIRD_PARTY_NOTICES.md) alongside the report. MINA is a JVM test peer and must remain absent from the app runtime.

With `ANDROID_HOME` configured, inspect the built APK as CI does:

```sh
"$ANDROID_HOME/build-tools/36.0.0/aapt2" dump permissions app/build/outputs/apk/debug/app-debug.apk
"$ANDROID_HOME/build-tools/36.0.0/zipalign" -c -P 16 -v 4 app/build/outputs/apk/debug/app-debug.apk
```

The CI workflow also checks packaged notice bytes against source assets. ZIP alignment is separate from ELF alignment and running on a physical 16 KiB-page device. The local helper is built from adapted source rather than a Maven artifact, so the runtime TSV/OSV query does not enumerate it. Review its [source provenance and changes](../core/data/src/main/cpp/local/UPSTREAM.md), include its attribution and inspect `libterminal_local.so` in each packaged ABI. Repeat the appropriate native, ABI and notice checks after changing terminal/native dependencies; keep the result's coverage explicit.

## Module and data contracts

- `core:model`: immutable workspace/task/session values.
- `core:domain`: deterministic policies, bounded output capture and repository contracts.
- `core:data`: Room storage, JSch/host-key adapter and native Android local-shell PTY.
- `app`: Compose screens, terminal adapter, connection ownership and dependency composition.

Each `SshClient` or `LocalShellClient` owns one attempt. Collect its bounded output once and bind it to that attempt's immutable history identity; stop/join the old producer before resetting the terminal. Keep blocking SSH/socket/local-process work off the main thread, and retire native terminal resources only after their UI generation detaches. A PTY is a byte stream, not verified per-command exit evidence.

The app shares one retained terminal owner while switching destinations, stops the previous transport before attaching a new session identity, and never forwards queued input to a different attempt. Local sessions do not create SSH history records.

The application-scoped Room repositories reconcile previously live records when reopened. Received-output capture is opt-in and bounded; it must not become a keystroke/password recorder. The 0.2.0 candidate connects the local editor and task runner to a shared project root. SAF import copies files rather than implementing provider synchronization. See the [candidate record](releases/0.2.0-rc.1.md) for qualification and runtime-asset preparation before a signed release build.

The current Room schema is version 2, with an explicit v1→v2 migration. Commit generated schema JSON in `core/data/schemas/`. For a schema change, add a migration and exercise it with nonempty existing data through connected tests; never replace that work with destructive fallback. Preserve old schema files and evidence needed to verify the upgrade.

For dependency updates, change pins intentionally, inspect transitive/native components and current advisories, retain exact license texts, and update the relevant evidence. Keep secrets, personal SDK paths, signing material and caches out of version control. The project-wide license remains undecided; component notices do not choose it.

If stale generated resources cause a missing-resource error after a rename, rebuild the affected module with `./gradlew :app:clean :app:assembleDebug --no-build-cache`. Use this for that failure, rather than routinely discarding caches before every check. Broader fault/device acceptance criteria live in the [validation plan](quality/validation-plan.md).
