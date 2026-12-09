# Security

This project is an Android project workspace and local/SSH terminal preview. This policy describes how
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

Best-effort maintenance targets the current 0.2.0 public preview and development
source. [The release record](docs/releases/0.2.0.md) identifies the artifact, source
and actual verification scope. Earlier versions do not have a separate backport
or response-time commitment.

The application ID is `io.github.axoineo.terminal`; the distributed APK is
non-debuggable and retains the original release signer. It updates earlier signed
Terminal releases. Development builds use `io.github.axoineo.terminal.debug` and
cannot replace it. Older `dev.terminalworkspace` prototypes remain separate;
their saved output and host pins are not imported.

The retained certificate is [pinned publicly](docs/security/release-certificate.sha256):

```text
65396c6ad5a71b663481226cd60b661b7f9741a18cf67e52fef9d7c2f96235c3
```

The pin identifies the expected certificate, not an independently verified
publisher. Keep private signing/repository keys and passwords out of Git, release
assets and logs. A distributable build rejects missing/wrong signing material.

The APK bundles an app-specific Bash/basic-tools/APT environment. Installation
checks the bundled digest, app identity, architecture and path containment before
activation. Optional packages use the selected signed HTTPS snapshot: APT verifies
its pinned repository signature, metadata and package hashes. The explicit
`trusted=yes` setting in known legacy catalogs applies only to their APK-provided
local file repository, never an arbitrary network source. Official Termux
packages use different compiled paths and are not interchangeable.

The runtime installer preserves existing packages and separates projects/HOME
from the replaceable tools prefix. Explicit repair retains the previous tools for
rollback. Startup only repairs the known Python maintenance pattern and pinned
legacy package catalogs; unknown modified catalogs/packages are preserved. Package
installation and maintainer scripts execute with the app's permissions.

The app provides private project import/editing, explicit tasks, project backups,
SSH password authentication and optional saved output. It does not provide root,
a full Linux distribution, file synchronization, imported SSH keys, MFA or a
production-hardening guarantee. Native packages have separate licenses/source
records and are outside the Maven-only advisory inventory.

## Trust and privacy boundaries

**Local commands have the app’s permissions.** The local shell runs as the app UID,
not as root, but its private HOME/cwd is not a second sandbox. Commands can access
other app-private files, including saved SSH output and trusted host pins, and can
use the app’s network permissions. Run commands and scripts only when you trust
them. The command environment is built specifically for this app and does not install
a full Linux distribution or grant extra Android permissions.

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

## Projects, tasks and backups

Imported trees become private working copies; the source provider is not modified.
Edits use expected-base checks and contained paths. Project task capture starts
off. When enabled it retains the actual exit result, command and first 256 KiB of
output, up to 100 tasks. Commands, filenames and output can contain secrets; review
records before sharing. Interactive local output is not automatically journaled.

Project backup ZIPs contain saved project files and checksums, not installed
packages, SSH passwords/pins or task/SSH history. They are not encrypted. Restore
checks paths, limits and hashes in a separate folder, then creates a new project.
Choose an export destination outside app-private storage. Uninstalling or clearing
app data removes projects, drafts, history, pins and the installed environment.

## Verification and remaining limits

The [0.2.0 record](docs/releases/0.2.0.md) identifies the final preview's checks.
The [rc.3 evidence](docs/security/evidence/2026-12-09-v0.2.0-rc.3/README.md) preserves
the reproduced Python maintenance failure, its correction and the earlier
controlled-emulator qualification. These do not substitute for testing the final
signed APK or its actual public package endpoints.

The source workflow checks resolved JVM/Android dependencies against OSV and runs
build/lint/unit and Android functional checks. Native command packages are not
covered by a Maven-only scan. The exact-APK workflow verifies artifact hashes and
signer, normal installation/replacement and runtime behavior under the release
app UID. Public-feed testing additionally uses the real configured HTTPS URLs;
a private mirror alone does not establish public availability.

Emulator checks do not establish arbitrary physical phone/OEM, IME, assistive
technology, server or lifecycle behavior. Physical Android 12 acceptance is still
pending. Scanner results do not cover every advisory, vendored component or app
integration flaw. Byte-for-byte reproducibility and independent publisher identity
are not claimed. See the [historical 0.1.2 record](docs/security/evidence/2026-11-29-v0.1.2/README.md)
for results applying only to that old artifact.

Third-party notices are available from the app's Notices screen and the
[notices inventory](docs/security/THIRD_PARTY_NOTICES.md). Native package source
and build directions accompany the [release](docs/releases/0.2.0.md#source-access).
