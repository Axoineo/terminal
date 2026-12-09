# Implementation status

Verified release build: **Terminal 0.1.2**, version code **3**, application source
**`cfa57eaef16fe7ac32f6a6c46b2be2f9bf22747a`**, 29 November 2026.
[Source workflow 46263322033](https://github.com/Axoineo/terminal/actions/runs/46263322033)
passed all three jobs. The separate exact signed-APK installation checks in
[run 46264257588](https://github.com/Axoineo/terminal/actions/runs/46264257588)
also passed on API 26 and API 35.

## Current behavior

The **0.2.0-rc.1 candidate** is in preparation on `runtime-bootstrap`: shared editor
and execution files, opted-in task evidence, recovery, explicit project backups
and a new native workspace interface. See the [candidate record](releases/0.2.0-rc.1.md).

The initial app-specific bootstrap and real Android 12 APT/Python execution route
passed [run 46372199402](https://github.com/Axoineo/terminal/actions/runs/46372199402)
at source `7d79daa`. Its seven-day artifacts expired; that result does not verify
the expanded catalog or new UI. Fresh debug/release package builds completed across
[run 48118796469](https://github.com/Axoineo/terminal/actions/runs/48118796469) and
the [x86_64 release retry](https://github.com/Axoineo/terminal/actions/runs/48135445334).
The source at `90a1002` passed all 21 package-enabled instrumented tests on every
API 28–37 in [run 48214728995](https://github.com/Axoineo/terminal/actions/runs/48214728995),
with zero skips. Two later screenshot steps needed capture-tool corrections.
The signed 392 MB candidate passed exact install/runtime/repair checks on APIs
28/31/35/37 in [48219958304](https://github.com/Axoineo/terminal/actions/runs/48219958304).
It remains a private draft pending phone acceptance and a publication decision.
See the [current evidence](security/evidence/2026-12-09-v0.2.0-rc.1/README.md).
Local builds use one
worker and a 768 MiB heap; device tests run in CI after local emulators exhausted
host memory. The tables below describe the published 0.1.2 artifact only.

The new workspace UI/source route at `3932313` passed fresh checks on API 26 and
API 35 in [run 48124395334](https://github.com/Axoineo/terminal/actions/runs/48124395334).
The [candidate evidence](security/evidence/2026-12-08-v0.2.0-candidate/README.md)
includes actual captures and the explicit bundled-runtime skip. It does not
replace the outstanding expanded-runtime/signed-APK qualification.

| Area | Implemented behavior | Boundary |
| --- | --- | --- |
| Product identity | Launcher/header/notices say Terminal; release app ID `io.github.axoineo.terminal` | Separate from earlier prototypes; their history and host pins are not migrated |
| Release packaging | Non-debuggable release variant with explicit retained signing key and pinned certificate | Current artifact passed exact-APK checks on two emulators; physical/OEM acceptance remains separate |
| Development builds | `.debug` app ID suffix | Cannot replace the installed release app |
| Local terminal | Real PTY, Android `/system/bin/sh -i`, private HOME/cwd, device-provided commands | App UID/permissions; no root, Termux packages or Linux distribution; local output is not recorded |
| SSH | JSch 2.28.8 password-authenticated PTY with input, resize and disconnect | No imported keys/MFA, forwarding, SFTP or Mosh |
| Host trust | Explicit SHA-256 approval before authentication, private atomic pins, changed-key/type and damaged-store rejection | Verify first fingerprints independently; no automatic key replacement or crypto downgrade |
| Phone UI | Separate Local shell/SSH destinations, explicit Keyboard action, dark readable dialogs, scrollable keys and retained terminal | Physical IME/display/OEM combinations still need acceptance |
| Errors | Fixed safe categories for DNS, reachability/refusal, timeout, trust/storage, crypto/provider and authentication | Unsupported servers/auth methods still fail explicitly |
| SSH history | Capture starts off; first 256 KiB received per session, latest 20 records, truncation and deletion | Server echo can contain secrets; no typed-input recorder or inferred command results |
| Recovery | Reopen saved SSH output; previously live records become interrupted | Unflushed output can be lost; periodic saving is not a durability bound; no automatic reconnect/replay |

Local HOME is not isolation from the app’s other private files. Stopping the local
shell closes its PTY and terminates its original process group; independently
grouped/background/daemonized work may remain. The app’s Paste… action previews
text before sending; an IME may commit clipboard text as ordinary input without
that preview. See [SECURITY.md](../SECURITY.md).

## Current verification

| Check | State | Coverage / limit |
| --- | --- | --- |
| Source build/lint/JVM checks | Passed | 40 JVM tests: 20 domain and 20 data/SSH |
| Python contracts | Passed | Five audit and four release-signing guard tests |
| API 26 functional suites | Passed | Nine data plus six app tests; zero failures/skips |
| API 35 functional suites | Passed | Nine data plus six app tests; zero failures/skips |
| Debug runtime inventory / OSV | Passed | 100 external artifacts; zero mapped findings |
| Release runtime inventory / OSV | Passed | 99 external artifacts; zero mapped findings |
| Release build/lint | Passed | Non-debuggable release variant built and release lint completed |
| Signed APK identity/signature | Passed | SDK `apksigner` verified pinned signer and expected Terminal/package/version identity |
| Exact release APK installation | Passed | API 26/API 35 fresh install beside legacy, launch and same-key reinstall; non-debuggable and not test-only |
| Reinstall identity preservation | Passed | Release and legacy `firstInstallTime` unchanged; legacy package remains installed; not a private-data durability/migration test |
| ZIP alignment/native inventory | Passed | 16 KiB ZIP alignment; 12 native files |
| Native ELF and retained binaries | Passed | All 12 LOAD alignments at least 16 KiB and stacks non-executable; four reused terminal `.so` files match earlier inspected bytes |
| Notices and private signing data | Passed | All 16 assets match source and 14 text hashes match; no private keystore packaged |

The [0.1.2 verification record](security/evidence/2026-11-29-v0.1.2/README.md)
preserves these results. The source workflow exercises development/test APKs;
a separate workflow installed the exact signed release candidate. A successful
debug route alone would not establish the distributed APK’s installation behavior.
No current physical-phone result is claimed.

The public [release certificate pin](security/release-certificate.sha256) is:

```text
65396c6ad5a71b663481226cd60b661b7f9741a18cf67e52fef9d7c2f96235c3
```

This identifies the expected signer, not a guarantee of independent publisher
identity or reproducible source-to-binary correspondence. The adapted helper’s
[source provenance](../core/data/src/main/cpp/local/UPSTREAM.md),
[dependency review](security/dependency-review.md) and
[notices inventory](security/THIRD_PARTY_NOTICES.md) record further boundaries.

## Download and installation

The [0.1.2 prerelease](https://github.com/Axoineo/terminal/releases/tag/v0.1.2)
provides [terminal-0.1.2.apk](https://github.com/Axoineo/terminal/releases/download/v0.1.2/terminal-0.1.2.apk)
and [SHA256SUMS](https://github.com/Axoineo/terminal/releases/download/v0.1.2/SHA256SUMS)
for download verification. The accepted build is **15,698,297 bytes**, SHA-256:

```text
950739c7420dca363572416e6c27ef4a6fdd4f474af28883266c24911ed63496
```

Download both files together and run `sha256sum -c SHA256SUMS` to compare the
published APK with the accepted signed artifact. Actual release screenshots and
installation JSON are preserved in the evidence record.

The new identity installs independently of earlier prototypes; no earlier app is
removed or replaced. Existing SSH output and trusted pins stay in that older app
and are not migrated. Verify host fingerprints again in Terminal. Future updates
must retain the release app ID and signing key. Follow the
[installation notes](development.md#install-and-build).

The phone report supplied only a generic installation failure, without a package
manager code. The packaging changes address debug/update-signing risks; the exact
cause on that physical phone is not established by source changes or emulator tests.

## Historical results

The [0.1.1-dev record](security/evidence/2026-11-29/README.md), source
`d19aac2f5208830070bd261bc979acb61fcb6499`, preserves **40 JVM tests**, **15 instrumented
tests on each API 26/API 35 emulator with zero skipped cases**, **100** scanned
runtime artifacts with zero mapped OSV findings, and that debug APK’s native and
notice checks. Its APK SHA-256 is
`640b65b3a657b7d310063b9907840b872b153ca2f09f53e083b773efca1087bd`.
Those results apply to its own artifact, not the renamed signed candidate.

The [26 November SSH baseline](security/evidence/2026-11-26/README.md), source
`1ed783d`, had 30 JVM tests, seven API 26 tests and 99 scanned artifacts. Both older
records remain available as dated evidence.

## Remaining acceptance work

Test the user’s actual phone, server, IME and network route. API 37 LAN permission,
TalkBack/braille, OEM background killing, other executing ABIs, broader malformed
terminal streams, long-session performance and physical 16 KiB-page devices need
separate acceptance. Key authentication is the next SSH interoperability feature;
do not weaken server policy or client crypto to fit the password-only route.

Reproducible source-to-binary correspondence, final license/resource reconciliation
and independent publisher identity remain separate review work. The Node-20-era CI
action warnings and retired setup-java v4 are build-tool maintenance work, not
established APK vulnerabilities. Switching demand remains unvalidated.
