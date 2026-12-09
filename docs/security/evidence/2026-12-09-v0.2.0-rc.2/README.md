# Lightweight 0.2.0-rc.2 evidence

**Known qualification gap:** rc.2's Python install hook cleared `LD_PRELOAD`,
emitted a traceback, then returned success. The version probes below did not
reject that output. The [rc.3 regression](../2026-12-09-v0.2.0-rc.3/README.md)
reproduces and corrects this; the earlier results do not prove clean Python
maintenance.

Application source `76a37c6f866e9c4a1cb3636fd13547b3b1200b2f`. The
[release record](../../../releases/0.2.0-rc.2.md) describes the size reduction and
publication boundary. This candidate and both package feeds remain private drafts.

[Provenance](build-provenance.json), [checksums](SHA256SUMS), signer verification
for [ARM64](apksigner-verification-arm64-v8a.txt) and
[x86_64](apksigner-verification-x86_64.txt), and the
[585-file ELF inventory](bootstrap-elf-inventory.json) preserve the binary identity.
The ARM64 APK is 38,388,208 bytes; x86_64 is 38,214,224 bytes. Both use the retained
release certificate and passed release build/lint, the 45 MB size/ABI/package-pool
guards and 16 KiB ZIP alignment. There is no local emulator or native package build.

29 local Python checks passed. Each signed metadata file was accepted by `gpgv`
with only the exported public key; altering its Origin caused verification to
fail. All retained base ELF bytes match the earlier inspected inventory. License
texts and package documentation remain; man/info and installed-test payloads were
removed from the base.

Private snapshot preparation
[48234089973](https://github.com/Axoineo/terminal/actions/runs/48234089973) passed
both ABI jobs. Each feed contains 92 attested original packages plus four signed
metadata/index assets. The source matrix
[48234094246](https://github.com/Axoineo/terminal/actions/runs/48234094246) passed verify and 21 instrumented cases per API 28/31/37, zero skips. Its overall
result was failure because the later API 28 screenshot step timed out reinstalling
the large offline debug fixture after 30 seconds. The helper install timeout was
increased to 120 seconds; no application or test assertion changed. The exact
signed-x86_64 matrix
[48234298034](https://github.com/Axoineo/terminal/actions/runs/48234298034) passed on
all four APIs 28/31/35/37. All light release screenshots passed.
The per-API install JSON, runtime transcripts, package-request logs and screenshots
are retained in `api28`, `api31`, `api35` and `api37`. Each runtime transcript shows
three passed tests, with no skipped case. `pkg install` itself initialized the
empty index, downloaded the requested tools and dependencies, and executed them.
Exact package tests use a controlled HTTPS snapshot mirror, production archive
key and disposable fixture-only TLS CA, before any public feed publication.

Public-endpoint acceptance and the owner's physical Android 12 phone acceptance
remain pending. The x86_64 emulator route does not establish physical ARM64/OEM
behavior or private-data durability across arbitrary updates.
