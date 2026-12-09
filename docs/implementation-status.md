# Implementation status

Current ARM64 preview: **Terminal 0.2.1-design.1**, version code **8**. White/green
terminal, forest workspace and new logo; [release record](releases/0.2.1-design.1.md).
The signed APK is **38,452,281 bytes**, with source build/lint checks and 23
instrumented cases per API31/37 passed, including native rendered-pixel and fresh
session checks. Physical phone acceptance remains pending. The previous x86_64
download stays at 0.2.0. Runtime/package feeds are unchanged.

## 0.2.0 runtime baseline

Previous preview: **Terminal 0.2.0**, version code **7**, application ID
`io.github.axoineo.terminal`, retained signer. Application source
`1a37b0a3373c9912a410d61854bb808bb5bf8392`; release/source documentation snapshot
`57b094858932c65abdad02d2dc7174eedd86ffd2`. The supporting package feeds are public;
all final signed-APK and actual-public-endpoint checks passed.

## Current behavior

| Area | Implemented behavior | Boundary |
| --- | --- | --- |
| Small command environment | Offline Bash/basic tools/APT; signed optional Python/pip, Git, curl, OpenSSH, nano, tmux, make | 92-package app-specific snapshot; official Termux mirrors are incompatible; no full Linux distro/root |
| Project workspace | Private create/import, browse/edit/save, terminal and explicit tasks in one working copy | UTF-8 text up to 256 KiB; imports/backups bounded to 2,000 entries, 50 MiB and depth 32; no source write-back or synchronization |
| Task evidence | Actual exit result with optional command/output retention | Starts off; latest 100 tasks, first 256 KiB output each; interactive terminal results are not inferred |
| Recovery | Staged verified runtime repair, retained previous tools and rollback; Python maintenance migration | Stop local sessions/tasks first; projects/drafts remain separate; modified unknown catalogs/packages are preserved |
| Project backups | Export saved files/checksums; verify and restore as a separate new project | Plain ZIP; no runtime, SSH pins/passwords or task/SSH history; save exports outside the app |
| SSH | Password-authenticated PTY, explicit fingerprint approval and changed-key rejection | ECDSA/RSA-SHA2 host keys; no imported keys/MFA, SFTP or Mosh |
| Saved SSH output | Optional bounded received output, reopen/delete | Starts off; first 256 KiB, latest 20 sessions; no complete command audit or process reattachment |
| Native interface | Home, Projects, Terminal, Activity and Tools; blue light/dark themes, keyboard shortcuts and reviewed paste | Physical IME, assistive-technology and OEM behavior remain separate acceptance work |

The ARM64 APK is **38,451,216 bytes**; x86_64 is **38,277,192 bytes**. Each has one
ABI/bootstrap and stays under 45 MB. Optional tools consume additional storage.
Both signed builds/lint, retained signer, version identity, 16 KiB ZIP alignment,
packaged repair hashes and notice reconciliation passed. Source/build materials
and per-package source directions accompany the release.

## Verification

| Check | Result |
| --- | --- |
| Local contracts | 59 JVM and 34 Python cases passed |
| Final source CI | [48257902720](https://github.com/Axoineo/terminal/actions/runs/48257902720): build/lint/unit/dependency checks, 22 instrumented cases per API28/31/37; zero failures/errors/skips |
| Exact signed APK | [48259441718](https://github.com/Axoineo/terminal/actions/runs/48259441718): install/replacement, all four runtime cases and captures passed on every API28–37 |
| Public feeds | Anonymous HTTPS metadata hashes and repository signatures verified for both ABIs; 92 binary packages plus four metadata and two source assets each |
| Actual public-feed APK route | [48261936501](https://github.com/Axoineo/terminal/actions/runs/48261936501): all four runtime cases, installation/replacement and hash-verified captures passed on API28/31/35/37 |
| UI capture | Final source and signed-APK light/dark/larger-type captures passed; actual phone acceptance remains pending |

The [release record](releases/0.2.0.md) and
[evidence](security/evidence/2026-12-09-v0.2.0/README.md) preserve artifact identities,
source, per-API results and scope. Emulator execution is x86_64; ARM64 is built,
signed and packaged, with real public metadata verified. Physical Android 12/OEM
acceptance has not been completed. This remains a **public preview**.

Local commands share the app UID and can access its private files. HOME is not a
second sandbox. Stopping the original local process group cannot guarantee every
independently grouped/background process exits. The app's Paste action requires
review, while an IME can commit clipboard text as ordinary input. See
[SECURITY.md](../SECURITY.md).

## Historical records

The [rc.3 correction](releases/0.2.0-rc.3.md) preserves both reproduced Python
installer failures and their repair. The [rc.2](releases/0.2.0-rc.2.md) and
[rc.1](releases/0.2.0-rc.1.md) records retain earlier light/full-offline preparations;
their passing version probes did not establish a clean Python installation.
The [0.1.2 record](security/evidence/2026-11-29-v0.1.2/README.md) applies to its old
system-shell APK, not this package-enabled preview. Earlier
[0.1.1-dev](security/evidence/2026-11-29/README.md) and
[SSH baseline](security/evidence/2026-11-26/README.md) evidence remain historical.

## Remaining acceptance

Test physical ARM64 phones, IMEs, TalkBack/braille, OEM lifecycle handling,
physical 16 KiB-page devices, longer sessions and broader supported SSH servers.
Key authentication/synchronization remain future features. Independent publisher
identity and byte-for-byte source reproducibility are not claimed. The Maven-only
advisory query does not cover all native command programs or every integration
flaw. The [public signer pin](security/release-certificate.sha256),
[helper provenance](../core/data/src/main/cpp/local/UPSTREAM.md) and
[source access](releases/0.2.0.md#source-access) identify the reviewed inputs.
