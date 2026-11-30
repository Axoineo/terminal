# Security

This project is an early Android local/SSH terminal prototype. This policy describes how
to report a vulnerability and the security boundaries of the current app.

## Reporting a vulnerability

Please [report a vulnerability privately through GitHub](https://github.com/Axoineo/terminal/security/advisories/new).
You can also open the repository's Security tab and choose **Report a vulnerability**.
Private vulnerability reporting was enabled and verified on 26 November 2026.
Keep exploit details, affected server addresses, session output, credentials and
other sensitive material out of public issues and pull requests.

In the private report, include:

- The app version or commit, Android version and device or emulator architecture.
- Reproduction steps using a server or test environment you are authorized to use.
- What happened, what you expected, and the likely security impact.
- A small sanitized example, relevant logs or a proposed fix, if available.

Review terminal output and logs for passwords, tokens, private hostnames and personal
data before sharing them. Do not send real credentials or private keys. Response
times depend on maintainer availability; this project has no published response or
fix deadline.

Ordinary bugs and feature requests belong in
[public issues](https://github.com/Axoineo/terminal/issues).

## Supported scope

Best-effort security maintenance targets the current development source on `main`,
including the local-shell and phone-UI repair merged in
[PR #2](https://github.com/Axoineo/terminal/pull/2). Version `0.1.2` is a prerelease for testing.
Its release notes identify the build, signer and verification scope.

Terminal 0.1.2 uses application ID `io.github.axoineo.terminal` and a dedicated
release signing key, with debugging disabled in the distributed APK. This is a
separate Android app identity from earlier prototypes. It can install alongside
them; previous saved output and host-key pins are not migrated. Verify host
fingerprints again in Terminal before approving new pins.

Development builds use `io.github.axoineo.terminal.debug` and cannot update the
release package. A distributable release requires explicit private signing
configuration; missing signing material is a build failure. The retained release
certificate is [pinned publicly](docs/security/release-certificate.sha256):

```text
65396c6ad5a71b663481226cd60b661b7f9741a18cf67e52fef9d7c2f96235c3
```

The pin identifies the expected signing certificate, not an independently verified
publisher identity. Keep the private key and passwords out of Git, release assets,
logs and issue attachments. Future updates must retain the release app ID and
signing key to update its existing private data.

Historical commits and CI APKs do not have a separate maintenance, backport or
response-time commitment. Include the exact branch, commit and APK source in a report.

The app’s SSH route uses password authentication. The new local route invokes the
OS-provided Android shell through a PTY. A managed Linux distribution, Termux
packages, file synchronization, imported-key storage and a production release are
outside the current scope. Proposed features
in design documents do not establish a security guarantee for the app.

Unreleased development builds can also include an app-specific command bootstrap.
It is verified against APK-bundled digest metadata and installed through a staging
directory. Existing packages and the separate user HOME are preserved. The initial
APT repository is a local collection inside that verified environment; its explicit
trust setting must not be applied to arbitrary network repositories. Native runtime
packages have separate source/license and device-review requirements and are not
covered by the historical Maven-only vulnerability inventory.

## Trust and privacy boundaries

**Local commands have the app’s permissions.** The local shell runs as the app UID,
not as root, but its private HOME/cwd is not a second sandbox. Commands can access
other app-private files, including saved SSH output and trusted host pins, and can
use the app’s network permissions. Run commands and scripts only when you trust
them. The app does not install a Linux distribution or Termux packages.

The local shell uses `HISTFILE=/dev/null`, and the app does not record local output.
This does not prevent commands from writing files or producing their own logs.
Stopping a local shell closes its PTY and terminates its original process group;
job control, separately grouped background work or daemonized commands may outlive
that group. This is cleanup, not process containment or guaranteed background survival.
The [pinned helper provenance](core/data/src/main/cpp/local/UPSTREAM.md) records its
origin, modifications and limitations.

**Verify the server on first connection.** The app asks before trusting a new host
key and stores the accepted key for that host and port. Compare the displayed
SHA-256 fingerprint through an independent trusted channel. Trust on first use
cannot detect an attacker already present during that first connection. A changed
key fails closed; investigate it with the server administrator before changing
local trust data.

**Authentication has a narrow compatibility policy.** The current backend requires
strict key exchange and an ECDSA or RSA-SHA2 host key. It does not silently enable
older algorithms to connect to an incompatible server. Host certificates,
keyboard-interactive authentication and imported private keys are not supported in
this version.

**Passwords are transient, and server output can still contain secrets.** The app
does not persist passwords or separately record typed input. This does not promise
perfect erasure of managed memory, or prevent a remote program from echoing a
password or token into terminal output.

**Recording is optional local storage.** Received-output capture is off by default.
When enabled for an SSH connection, it retains the first 256 KiB of received bytes and
keeps at most 20 sessions in app-private Room storage. Saved sessions can be deleted.
Host-key pins and saved output rely on Android's app sandbox; there is no separate
app-level database encryption or forensic secure-erasure guarantee. The manifest
disables backup and its extraction rules exclude app data from cloud backup and
device transfer. This does not protect data on a compromised or unlocked device.

**Terminal output is untrusted input.** The app uses existing SSH and terminal
libraries, including native code. Remote clipboard writes through OSC 52 have no
clipboard callback, inline images are off, and remote output does not automatically
open links. These controls do not make parsing arbitrary output risk-free. Clipboard
input through the app's **Paste…** control requires review and an explicit send.
An IME may commit clipboard text directly as ordinary input without that preview.
Pasted newlines may execute commands on the server.

**A network connection is not a process-survival guarantee.** Android can terminate
the app or its connection. Saved received output is a bounded record, not a complete
command audit, proof of remote execution, or a way to resume a remote process.

## Verification and remaining limits

The [0.1.2 verification record](docs/security/evidence/2026-11-29-v0.1.2/README.md)
tracks app source `cfa57eaef16fe7ac32f6a6c46b2be2f9bf22747a`. Its source build job
passed 40 JVM tests and nine Python contracts; separate debug/release OSV queries
covered 100/99 resolved external artifacts with zero mapped findings. The release
build/lint completed, and the exact APK’s signature matched the pinned signer,
with the expected name/package/version, debugging disabled and 16 KiB ZIP alignment.
The source workflow also passed 15 instrumented tests on each API 26/API 35
emulator, with zero skipped device cases. A separate workflow installed the exact
signed APK beside the legacy app on both APIs, launched it and reinstalled it with
the same key. The release and legacy installation timestamps remained unchanged;
the legacy app stayed installed. These metadata checks are not private-data
durability or migration tests. All 12 native files passed ELF alignment/stack
checks; all 16 notice assets and 14 text hashes
match source. The release excludes private signing material.

The signed-candidate workflow verifies the APK hash before installation and checks
that the installed package is non-debuggable and not test-only. Source functional
tests exercise the debug/test variants separately. These checks distinguish source
behavior from the downloadable release APK’s installation path.

The [earlier 29 November baseline](docs/security/evidence/2026-11-29/README.md)
records 40 JVM tests, 15 instrumented tests on each API 26/API 35 emulator with no
skipped cases, and a 100-artifact OSV query with zero mapped findings, for source
`d19aac2`. It also records the earlier APK’s native/notices checks. Those results
remain historical; the [dependency review](docs/security/dependency-review.md)
separates them from the new release checks.

These checks do not establish arbitrary physical-phone/server/IME behavior, API 37
local-network permission handling, TalkBack, other running ABIs or OEM lifecycle
behavior. Scanner results do not cover every advisory, vendored component or app
integration flaw. Independently trusted publisher identity and reproducible source-to-binary
correspondence are not established. This remains an early prototype, not a security
certification or completed production audit.

Third-party license texts and attributions are available from the app's Notices
screen and the [notices inventory](docs/security/THIRD_PARTY_NOTICES.md).
