# Python maintenance correction: 0.2.0-rc.3

The [release record](../../../releases/0.2.0-rc.3.md) explains the failure and the
bounded legacy migration. Source `a463f84`, 9 December 2026.

The original rc.2 APK **fails** the stricter regression on Android 12 in
[48240856520](https://github.com/Axoineo/terminal/actions/runs/48240856520): Python
post-installation emitted the same private-bash `PermissionError` as the phone,
even though APT exited successfully. The
[baseline excerpt](baseline-failure-excerpt.txt) records it. This corrects the
scope of the earlier version-only qualification.

59 JVM and 34 Python checks passed. The APK [checksums](SHA256SUMS) and signer
verification for [ARM64](apksigner-verification-arm64-v8a.txt) and
[x86_64](apksigner-verification-x86_64.txt) identify the corrected binaries.
The native/data members of the Python/pip archives remain byte-identical to their
original producer packages; only control metadata and maintenance hooks change.

The superseded private build `4eb71ab` exposed a second hook reset inside
`debpython/files.py` in [48247375210](https://github.com/Axoineo/terminal/actions/runs/48247375210).
The [second excerpt](second-failure-excerpt.txt) preserves the resulting dpkg
listing error. The final package hooks and startup migration repair that known
helper line as well.

The new test rejects installer tracebacks, calls the app-private bash explicitly
from Python and seeds the real original Python/pip archives into a legacy
catalog. It checks the repaired archives against the APK-pinned hashes, verifies
the installed hooks and preferences directory, and preserves a project sentinel.
The legacy fixtures are in the private test APK only.

Exact-APK [48249647121](https://github.com/Axoineo/terminal/actions/runs/48249647121)
and source [48248998485](https://github.com/Axoineo/terminal/actions/runs/48248998485)
passed. Source instrumentation passed 22 cases per API 28/31/37 with zero failures,
errors or skips. Exact-APK tests passed four runtime cases plus installation,
replacement and capture on each API 28/31/35/37. Attempt 1 stopped before APK
download because a draft edit reset the candidate tag; attempt 2 passed after
restoring the tag, with unchanged APK bytes.

| API | Source cases | Exact-APK runtime cases | Preserved release evidence |
| --- | --- | --- | --- |
| 28 | 22 | 4 | [Installation](exact-release-api28/install-report.json), [runtime](exact-release-api28/runtime-tests.txt) |
| 31 | 22 | 4 | [Installation](exact-release-api31/install-report.json), [runtime](exact-release-api31/runtime-tests.txt) |
| 35 | — | 4 | [Installation](exact-release-api35/install-report.json), [runtime](exact-release-api35/runtime-tests.txt) |
| 37 | 22 | 4 | [Installation](exact-release-api37/install-report.json), [runtime](exact-release-api37/runtime-tests.txt) |

The `source-api*` directories retain the instrumentation XML. Each release API
directory includes its local-terminal capture.

Fresh optional-package HTTPS tests use a controlled mirror of
the signed r4 snapshot. The corrected candidates and feeds remain private;
physical ARM64/OEM and public-endpoint acceptance are not claimed.
