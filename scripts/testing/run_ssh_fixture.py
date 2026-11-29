#!/usr/bin/env python3
"""Launch the loopback-only Java SSH fixture using Gradle's pinned test dependencies."""

import os
from pathlib import Path
import shutil


def main():
    cache = Path(os.environ.get("GRADLE_USER_HOME", Path.home() / ".gradle")) / "caches/modules-2/files-2.1"
    jars = []
    for group, artifact, version in (
        ("org.apache.sshd", "sshd-core", "2.20.1"),
        ("org.apache.sshd", "sshd-common", "2.20.1"),
        ("org.slf4j", "slf4j-api", "2.0.20"),
    ):
        matches = sorted((cache / group / artifact / version).glob(f"*/{artifact}-{version}.jar"))
        if len(matches) != 1:
            raise SystemExit(f"Expected one cached {group}:{artifact}:{version}; run the project's JVM tests first.")
        jars.append(str(matches[0]))
    java = shutil.which("java")
    if not java:
        raise SystemExit("JDK 17 is required for the test fixture.")
    source = Path(__file__).with_name("SshLoopbackFixture.java").resolve()
    os.execv(java, [java, "-Xmx128m", "--class-path", os.pathsep.join(jars), str(source), "22222", "22223"])


if __name__ == "__main__":
    main()
