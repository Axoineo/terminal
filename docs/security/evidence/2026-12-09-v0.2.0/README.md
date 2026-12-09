# Terminal 0.2.0 preview qualification

Application source `1a37b0a3373c9912a410d61854bb808bb5bf8392`, version code 7,
application ID `io.github.axoineo.terminal`. Source/build materials are bundled
from `57b0948`, which adds only release docs/tooling to the unchanged app code.

The final source [48257902720](https://github.com/Axoineo/terminal/actions/runs/48257902720)
passed build/lint/unit/dependency checks, 22 instrumented cases per API28/31/37
with zero failures/errors/skips, and light/dark/larger-text captures. The
[source summary](source-test-summary.json) and `source-api*` XML/captures preserve it.
Local contracts passed 59 JVM and 34 Python cases. Package/data archive bytes are
unchanged from the qualified producer except the documented Python control-only
transform. Native sources/patches and source input directions accompany release
assets, separate from APK size.

The exact signed x86_64 APK matrix
[48259441718](https://github.com/Axoineo/terminal/actions/runs/48259441718) passed
normal install/replacement, all four runtime cases and captures on **every API
28–37**. The [exact summary](exact-test-summary.json) and `exact-release-api*`
reports bind the correct APK hash to each result. Runtime checks exercise real
APT install, pip reinstall/removal/install, Python invoking private Bash, TLS
roots, selected tools, legacy archive/helper repair and project preservation.

The `public-feeds` directories preserve metadata fetched anonymously from the
real GitHub HTTPS endpoints and its successful `gpgv` verification. The
[public feed state](public-feed-state.json) identifies both supporting releases
and their 92 packages plus metadata/source assets. These feeds are now public.

Final actual-public-feed [48261936501](https://github.com/Axoineo/terminal/actions/runs/48261936501)
passed installation/replacement, all four runtime cases and hash-verified captures
on API28/31/35/37, without a private mirror or test CA. The `public-api*` reports
preserve the exact APK identity and runtime results. The earlier
[48260655582](https://github.com/Axoineo/terminal/actions/runs/48260655582) passed all
runtime cases but API28 timed out redundantly reinstalling the same APK for
capture. The [excerpt](public-capture-timeout.txt) records it. Harness `ddd36c8`
verifies installed bytes and avoids reinstalling; APK bytes remained unchanged.

[Checksums](SHA256SUMS) and [build provenance](build-provenance.json) identify the
production APKs, source materials and verification scope. The temporary signed
instrumentation APK is removed before publication; it is not a production asset.

ARM64 is compiled/signed/packaged and its public metadata verified, but emulator
execution is x86_64. Physical Android 12/OEM acceptance is pending; this release is
explicitly a public preview. The APKs are not 32-bit builds, a full Linux distro,
root access, or an Android background-survival guarantee.
