# Local/SSH phone repair evidence

App **0.1.1-dev**, verified source
**`d19aac2f5208830070bd261bc979acb61fcb6499`**.
[CI run 46259233078](https://github.com/Axoineo/terminal/actions/runs/46259233078)
passed the build/security job and both Android device jobs. These reports and
captures were copied from that successful run.

## Recorded checks

- **40 JVM tests:** [20 domain tests](jvm-domain-tests/index.html) and
  [20 data/SSH tests](jvm-data-tests/index.html); plus five Python audit contracts.
- **API 26 / Android 8 x86_64:** [nine data tests](api26/android-data-tests/index.html)
  and [six app tests](api26/android-app-tests/index.html), zero failures/skips.
- **API 35 / Android 15 x86_64:** [nine data tests](api35/android-data-tests/index.html)
  and [six app tests](api35/android-app-tests/index.html), zero failures/skips.
- Local cases use a real PTY: tty/private HOME/cwd, resize/exit, Ctrl-C, blocked-input
  cancellation/reaping and checked native startup failure. UI cases commit a real
  command through Android’s InputConnection and observe executed output before/after
  rotation; they cannot pass merely from the shell echoing the command.
- On both APIs the UI test opens, hides and reopens the software keyboard, and checks
  the Keyboard control’s physical bounds inside the unobscured window. This catches
  the legacy IME-overlay problem that Compose’s display assertion alone missed.
- The opt-in Android SSH fixture ran on both APIs. It verifies approval before
  authentication, raw byte exchange, wrong-password failure and rejected trust.
  The test-only MINA host echoes bytes; it never executes OS commands.
- [100 resolved external artifacts and hashes](runtime-artifacts.tsv),
  [effective graph](runtime-dependencies.txt), and [live OSV result](runtime-osv-report.json):
  zero mapped findings. Native/vendored source and package-unmapped advisories
  need separate review; the query does not certify application security.
- [APK permissions](apk-permissions.txt), [16 KiB ZIP alignment](apk-alignment.txt),
  [12-file native inventory](apk-native-files.txt) and
  [ELF alignment/stack checks](apk-native-elf-checks.txt). All 12 files have LOAD
  alignment at least 16 KiB and RW/non-executable stacks, across four packaged ABIs.
- All **16** notice assets match source bytes, including **14** recorded
  license/attribution text hashes.

## Captured interface

| Android emulator | Local terminal | Keyboard and controls | Readable notices |
| --- | --- | --- | --- |
| API 26 | [Capture](api26/screenshots/local-terminal.png) | [Capture](api26/screenshots/terminal-keyboard.png) | [Capture](api26/screenshots/notices.png) |
| API 35 | [Capture](api35/screenshots/local-terminal.png) | [Capture](api35/screenshots/terminal-keyboard.png) | [Capture](api35/screenshots/notices.png) |

These are actual emulator images, not mockups or physical-phone results. The key
row is visible above the software keyboard, and notice text/Close are readable.
Earlier attempts exposed an API 26 overlay and a screenshot-helper flake; this
record points to the corrected source and successful captures, rather than using
those earlier results as the final pass.

## Artifact and limits

[Verified debug artifact](https://github.com/Axoineo/terminal/actions/runs/46259233078/artifacts/15309348352)
(GitHub access required; seven-day retention). APK SHA-256:
`640b65b3a657b7d310063b9907840b872b153ca2f09f53e083b773efca1087bd`.
The same bytes are published in [GitHub prerelease v0.1.1-dev](https://github.com/Axoineo/terminal/releases/tag/v0.1.1-dev)
as [terminal-workspace-0.1.1-dev.apk](https://github.com/Axoineo/terminal/releases/download/v0.1.1-dev/terminal-workspace-0.1.1-dev.apk),
with [SHA256SUMS](https://github.com/Axoineo/terminal/releases/download/v0.1.1-dev/SHA256SUMS).
The APK is debuggable and uses an Android Debug certificate; publishing it does not
establish production signing or verified publisher identity.
A later debug artifact needs a separate fingerprint even when executable source is
unchanged. Generated reports retain their supporting files here.

Password SSH remains the supported authentication route; imported keys/MFA and
Ed25519-only host configurations are not supported. Local mode uses Android’s
system shell under the app UID, without root, Termux packages or a Linux distro.
Physical-phone/server/IME behavior, API 37 LAN permission, TalkBack, other executing
ABIs, OEM killing, publisher signatures and reproducible binary provenance remain
separate gates. See [implementation status](../../../implementation-status.md) and
[security review](../../dependency-review.md).
