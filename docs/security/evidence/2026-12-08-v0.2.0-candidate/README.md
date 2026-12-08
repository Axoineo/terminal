# 0.2.0 workspace candidate: source/UI evidence

Source: `3932313bbb6547e02749baff3d37085b9ce36d04`, branch `runtime-bootstrap`.
[Workflow 48124395334](https://github.com/Axoineo/terminal/actions/runs/48124395334)
passed its verify, API 26 and API 35 jobs on 8 December 2026.

This is the **unbundled debug route**, not an exact signed-release or expanded
package-environment result. Local and fresh CI compilation/lint passed, with
53 JVM cases (20 domain, 33 data) and 18 Python cases (14 root, four release).
Fresh debug/release dependency queries and APK inspection also passed in CI.

Both emulator jobs ran the data suite and app suite, including the shared
editor-file/shell-task route and terminal keyboard/rotation checks. The old API 35
snapshot-observer test failure did not recur with the v2 Compose test dispatcher.
The bundled APT/Python case was explicitly skipped because this route does not
include runtime assets. The [log extract](device-log-extract.txt) preserves the
runner's displayed counts and skip rather than treating that case as a pass.
The runner logs display a starting/finished app-count discrepancy; exact per-case
XML was absent from the configured artifact paths. Later runs collect the full
reports/output-results directories as well.

These [Home](api35/screenshots/workspace-home.png),
[Projects](api35/screenshots/workspace-projects.png),
[Tools](api35/screenshots/workspace-tools.png) and
[terminal keyboard](api35/screenshots/terminal-keyboard.png) images are actual
API 35 emulator captures from this run after a fresh install, not mockups.
They verify the rendered design, not execution of every displayed action.

Follow-up acceptance cases add saved task output/exit/deletion, real bundled
repair/rollback and the full advertised tool catalog. Their source compilation
and their device execution must be recorded separately. The expanded native
build and API 28–37 runtime qualification remain pending in the
[candidate record](../../../releases/0.2.0-rc.1.md).
