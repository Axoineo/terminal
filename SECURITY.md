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

Best-effort security maintenance targets the current development source, with app
version `0.1.1-dev` on the phone-fix branch. The initial SSH preview is merged into `main`; local-shell and
phone-UI repair is developed on
[fix/phone-terminal-workflows](https://github.com/Axoineo/terminal/tree/fix/phone-terminal-workflows).
Historical commits and CI APKs do not have a separate maintenance, backport or
response-time commitment. Include the exact branch, commit and APK source in a report.

The app’s SSH route uses password authentication. The new local route invokes the
OS-provided Android shell through a PTY. A managed Linux distribution, Termux
packages, file synchronization, imported-key storage and a production release are
outside the current scope. Proposed features
in design documents do not establish a security guarantee for the app.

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

The [dependency and trust-boundary review](docs/security/dependency-review.md) and
[preserved 29 November evidence](docs/security/evidence/2026-11-29/README.md) record
functional checks for app source `d19aac2f5208830070bd261bc979acb61fcb6499`: 40 JVM tests, 15 instrumented tests on
each API 26 and API 35 x86_64 emulator, and 100 resolved runtime artifacts queried
through OSV with zero mapped findings. Device cases were not skipped. The Android
SSH tests use a controlled host and verify approval before authentication, real
byte exchange, wrong-password failure and rejected trust. Local tests exercise a
real PTY and actual input/commands, not a fake echo screen. On both tested APIs the
UI test opens, hides and reopens the software keyboard and checks that the Keyboard
control remains inside the unobscured window before/after rotation.

The APK's permissions, 16 KiB ZIP alignment and all 16 notice assets were checked;
14 recorded license/attribution text fingerprints match. A 12-file native library inventory covers three libraries across four ABIs.
The evidence record keeps exact runtime/native inspection results and emulator
captures separate from broad security or physical-device claims.

These checks do not establish arbitrary physical-phone/server/IME behavior, API 37
local-network permission handling, TalkBack, other running ABIs or OEM lifecycle
behavior. Scanner results do not cover every advisory, vendored component or app
integration flaw. Publisher-signature verification and reproducible source-to-binary
correspondence are not established. This remains a debug prototype, not a security
certification or completed production audit.

Third-party license texts and attributions are available from the app's Notices
screen and the [notices inventory](docs/security/THIRD_PARTY_NOTICES.md).
