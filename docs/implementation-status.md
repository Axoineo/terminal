# Implementation status

Verified application source: **`d19aac2f5208830070bd261bc979acb61fcb6499`**, version
**`0.1.1-dev`**, 29 November 2026. [All three CI jobs passed](https://github.com/Axoineo/terminal/actions/runs/46259233078).
Later documentation/evidence changes do not alter this APK.

## Current behavior

| Area | Implemented behavior | Boundary |
| --- | --- | --- |
| Local terminal | Real PTY, Android `/system/bin/sh -i`, private HOME/cwd, device-provided commands | App UID/permissions; no root, Termux packages or Linux distribution; local output is not recorded |
| SSH | JSch 2.28.8 password-authenticated PTY with input, resize and disconnect | No imported keys/MFA, forwarding, SFTP or Mosh |
| Host trust | Explicit SHA-256 approval before authentication, private atomic pins, changed-key/type and damaged-store rejection | Verify the first fingerprint independently; no automatic key replacement or crypto downgrade |
| Phone UI | Separate Local shell/SSH destinations, explicit Keyboard retry, dark readable dialogs, scrollable keys, retained terminal | Physical IME/display/OEM combinations still need field testing |
| Keyboard layout | Resize behavior keeps the tested control row above the software keyboard | Verified on API 26/35 x86_64 emulators; not every phone/IME |
| Errors | Fixed safe messages distinguish DNS, reachability/refusal, timeout, trust/storage, crypto/provider and auth failures | Unsupported servers/auth methods still fail explicitly |
| SSH history | Capture starts off; first 256 KiB received per session, latest 20 records, truncation and deletion | Server echo can contain secrets; no typed-input recorder or inferred command result |
| Recovery | Reopen saved SSH output; previously live records become interrupted | Unflushed output may be lost; periodic saving is not a one-second durability bound; no automatic reconnect/replay |

Local HOME is not isolation from the app’s other private files, including SSH
pins/history. Stopping the local shell closes its PTY and terminates its original
process group; independently grouped/background/daemonized work may remain.
The app’s Paste… action previews text before sending; IMEs may commit clipboard
text as ordinary input without that preview. See [SECURITY.md](../SECURITY.md).

## Verification

All results below apply to the source revision and CI run above.

| Check | Result | Coverage / limit |
| --- | --- | --- |
| Repository and Python audit contracts | **Passed; five Python tests** | Script contracts, not vulnerability absence |
| JVM policies/SSH | **40 tests passed** | [20 domain](security/evidence/2026-11-29/jvm-domain-tests/index.html) and [20 data/SSH](security/evidence/2026-11-29/jvm-data-tests/index.html) tests |
| API 26 / Android 8 | **15 instrumented tests passed; zero failures/skips** | Nine data and six app tests, x86_64 emulator |
| API 35 / Android 15 | **15 instrumented tests passed; zero failures/skips** | Same suite and architecture, separate device run |
| Local PTY and actual commands | **Passed on both APIs** | tty/private HOME/cwd, resize/exit, Ctrl-C, cancellation/reaping and checked startup failure; actual InputConnection→executed command result before/after rotation |
| Keyboard and readable UI | **Passed on both APIs** | IME opening/hide/reopen; Keyboard control bounds inside the unobscured frame; SSH form and Notices open/close. Captures show the key row above the IME and readable notice text. |
| Android SSH | **Controlled fixture route passed on both APIs** | Approval precedes authentication; real raw-byte exchange, wrong password and rejected trust. This tests Android providers, not arbitrary server interoperability. |
| Runtime scan | **100 external artifacts; zero mapped OSV findings** | Adapted C source and package-unmapped findings require separate review |
| Build/lint/packaging | **Debug APK and test APKs built; lint passed** | Debug signing, not a production release |
| APK notices and permissions | **16 assets match source; 14 text hashes match** | Internet/local-network and AndroidX signature permissions; no broad-storage permission |
| Native files | **12 ELF files checked: 16 KiB LOAD alignment and non-executable stacks; ZIP 16 KiB alignment passed** | Three libraries across four ABIs; x86_64 execution only, not physical 16 KiB-page device validation |

[Preserved reports, hashes and screenshots](security/evidence/2026-11-29/README.md)
remain available after CI artifacts expire. The adapted helper’s
[source provenance and changes](../core/data/src/main/cpp/local/UPSTREAM.md),
[dependency review](security/dependency-review.md) and
[notices inventory](security/THIRD_PARTY_NOTICES.md) record scope and limitations.

## Download the preview

[GitHub prerelease v0.1.1-dev](https://github.com/Axoineo/terminal/releases/tag/v0.1.1-dev)
publishes the unchanged verified debug APK, with a
[direct APK download](https://github.com/Axoineo/terminal/releases/download/v0.1.1-dev/terminal-workspace-0.1.1-dev.apk)
and [SHA256SUMS](https://github.com/Axoineo/terminal/releases/download/v0.1.1-dev/SHA256SUMS).
The original [CI artifact](https://github.com/Axoineo/terminal/actions/runs/46259233078/artifacts/15309348352)
has seven-day retention. Both copies have APK SHA-256:
`640b65b3a657b7d310063b9907840b872b153ca2f09f53e083b773efca1087bd`.

Different debug signing keys can prevent updating an existing install. Follow the
[installation notes](development.md#install-and-build); uninstalling removes private
history and trusted pins. This remains a debug preview with Android Debug signing.

## Remaining acceptance work

Test the actual user’s phone, server, IME and network route. API 37 LAN permission
handling, TalkBack/braille, OEM background killing, other executing ABIs, broader
malformed-terminal streams and long-session performance remain separate checks.
Key authentication is the next SSH interoperability feature; do not weaken server
policy or client crypto to fit the password-only route.

Publisher signatures, reproducible source-to-binary correspondence, complete
release licensing/security reconciliation and release signing remain release work.
The Node-20-era CI action warnings and retired setup-java v4 are build-tool
maintenance work, not established APK vulnerabilities. Switching demand remains
unvalidated.

The earlier [26 November SSH baseline](security/evidence/2026-11-26/README.md)
(`1ed783d`) had 30 JVM tests, seven API 26 tests and 99 scanned artifacts. It is
preserved as historical evidence; the current source adds the local terminal and
stronger Android input/SSH checks described above.
