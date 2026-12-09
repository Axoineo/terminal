# White and forest-green design preview

Design build **0.2.1-design.1**, version code 8, branch `ui-white-green`.
The approved review APK is published as the [0.2.1 design public preview](../releases/0.2.1-design.1.md).
Its application bytes are unchanged from the review build.

## Direction

The owner's reference is a white terminal with green text and a cleaner main
interface/logo. The terminal uses **white `#FFFFFF`** and **forest green
`#155D3B`**, which has **7.89:1** sRGB contrast against white. The green action
accent `#176B45` has 6.51:1 against white. These are calculated color ratios, not
an assertion of full accessibility acceptance.

Ordinary terminal output stays green. A light ANSI palette keeps errors,
warnings and links distinct; the sixteen indexed foreground colors each have at
least 4.5:1 contrast against white. Program-supplied RGB colors remain controlled
by the program. Selection uses green with white text. The starting monospace
size increases from 11 to 12 sp; the existing terminal zoom limits are unchanged.

The terminal and its navigation/status controls stay light when the system is in
dark mode. Other workspace screens retain automatic dark mode, now with a forest
palette. Captures cover both modes and larger system text.

## Interface and identity

- A compact Home header uses the new mark and a clear local-device badge.
- The shorter heading, current-project card and compact Terminal/Activity actions
  bring useful actions closer to the first screen. No sample projects are added.
- White cards have quiet borders; selected navigation is green and inactive
  navigation is muted. Forms and project controls share the same palette.
- Tools reads the real `BuildConfig.VERSION_NAME`, replacing the old hard-coded
  `0.2.0-rc.1` label.
- The mark combines two workspace cards and a cut-out terminal prompt. It connects
  the app's file workspace with its command environment. The launcher, in-app
  header and documentation use the same geometry. Its foreground also supports
  Android's monochrome launcher tint.

## Assets

- [Standalone mark](../brand/terminal-mark.svg)
- [Light wordmark](../brand/terminal-light.svg)
- [Dark wordmark](../brand/terminal-dark.svg)
- [In-app vector](../../app/src/main/res/drawable/ic_brand_mark.xml)
- [Adaptive foreground](../../app/src/main/res/drawable/ic_launcher_foreground.xml)

All shipped marks are vectors; no image library, bitmap collection or new font
is added to the APK. Projects, package feeds, SSH behavior and runtime binaries
are unchanged.

## Renderer correction

The first functional matrix [48267133844](https://github.com/Axoineo/terminal/actions/runs/48267133844)
passed, but screenshot review showed the native cells still black/white. The
[baseline image](white-green/baseline/native-defaults-before-fix.png) preserves
that discrepancy. Setting only factory/Compose defaults and indexed colors did
not apply native default colors. The corrected constructor applies the complete
native scheme, including foreground and background, on every session generation.
A regression checks actual rendered white/green/error pixels before and after a
session replacement. The optional design capture uses a short real `echo Ready`
command. A longer synthetic key-event burst exceeded the existing bounded input
queue, so it is not used as a design preview. Input transport is unchanged.

## Validation

The ARM64 design APK builds/lints and verifies with the retained signer. It is
**38,452,281 bytes** (38.45 MB), only 1,065 bytes larger than the published 0.2.0
ARM64 APK. Its [checksum](white-green/SHA256SUMS) and
[signature verification](white-green/apksigner-verification.txt) are retained.

The corrected native renderer, real input/project/SSH flows and rendered-pixel
regression **passed** in
[48270590241](https://github.com/Axoineo/terminal/actions/runs/48270590241) on Android
12/API31 and Android 17/API37: **23 instrumented cases per API**, with zero
failures, errors or skips. This reuses the existing native runtime producer.
The source for the signed APK is `2ab9f49ba09ee1e21ce8f51743fac62533356ca1`;
later capture-script changes do not change the app. See the
[test summary](white-green/test-summary.json) and XML reports in the API folders.
These are emulator/source checks; physical-phone and assistive-technology
acceptance remain separate.

The final short-command capture run
[48274061335](https://github.com/Axoineo/terminal/actions/runs/48274061335) also
passed on API31. Visual review confirms `echo Ready` renders correctly in green
on white, including system dark mode with larger system text.

## Captured interface

These are actual emulator captures, not mockups.

| View | Android 12 | Android 17 |
| --- | --- | --- |
| Home | [Light](white-green/api31/workspace-home.png) | [Light](white-green/api37/workspace-home.png) |
| Home, larger system text | [Dark](white-green/api31/workspace-home-dark-large-type.png) | [Dark](white-green/api37/workspace-home-dark-large-type.png) |
| Native terminal | [White/green](white-green/api31/local-terminal.png) | [White/green](white-green/api37/local-terminal.png) |
| Terminal keyboard | [Keyboard](white-green/api31/terminal-keyboard.png) | [Keyboard](white-green/api37/terminal-keyboard.png) |
| Project browser | [Projects](white-green/api31/workspace-projects.png) | [Projects](white-green/api37/workspace-projects.png) |
| Tools | [Tools](white-green/api31/workspace-tools.png) | [Tools](white-green/api37/workspace-tools.png) |

Final Android 12 sample: [Running a command](white-green/api31/terminal-theme-preview.png)
and [terminal in system dark mode with larger text](white-green/api31/terminal-system-dark-large-type.png).
