package dev.terminalworkspace.core.data.local

import java.io.File
import java.nio.file.Files
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class PythonPackageCompatibilityTest {
    @get:Rule val temporary = TemporaryFolder()
    private val compiled = File("/data/data/test.terminal/files/usr")
    private fun asset(name: String) = requireNotNull(javaClass.getResourceAsStream("/python-maintenance/$name"))
    private fun repair(prefix: File, plan: Boolean = true) = PythonPackageCompatibility.repair(
        prefix, compiled, "test.terminal", "x86_64", if (plan) "plan.properties" else null, ::asset)

    private fun legacy(): File {
        val prefix = temporary.newFolder()
        val repo = File(prefix, "share/terminal/repository").apply { mkdirs() }
        val pool = File(repo, "pool").apply { mkdir() }
        for (name in listOf("python", "python-pip")) {
            asset("${name}_1_x86_64.deb").use { input -> File(pool, "${name}_1_x86_64.deb").outputStream().use(input::copyTo) }
        }
        asset("Packages").use { input -> File(repo, "Packages").outputStream().use(input::copyTo) }
        File(prefix, "bin/pkg").apply { parentFile!!.mkdirs(); writeText("    install|add) exec apt install \"\$@\" ;;\n"); setExecutable(true) }
        return prefix
    }

    @Test fun existingOfflinePackagesAreRepairedToIndependentlyGeneratedArchiveBytes() {
        val prefix = legacy()
        val project = File(prefix.parentFile, "project.txt").apply { writeText("keep my project") }
        repair(prefix)
        for (name in listOf("python", "python-pip")) {
            assertArrayEquals(asset("${name}_1_x86_64.deb.fixed").use { it.readBytes() },
                File(prefix, "share/terminal/repository/pool/${name}_1_x86_64.deb").readBytes())
        }
        assertArrayEquals(asset("Packages.fixed").use { it.readBytes() }, File(prefix, "share/terminal/repository/Packages").readBytes())
        assertTrue(File(prefix, "etc/apt/preferences.d").isDirectory)
        assertTrue(File(prefix, "bin/pkg").readText().contains("apt update;"))
        assertEquals("keep my project", project.readText())
        repair(prefix) // Stable and resumable after completion.
    }

    @Test fun migrationResumesWhenOneArchiveWasAlreadyReplacedBeforeAnInterruption() {
        val prefix = legacy()
        asset("python_1_x86_64.deb.fixed").use { input ->
            File(prefix, "share/terminal/repository/pool/python_1_x86_64.deb").outputStream().use(input::copyTo)
        }
        repair(prefix)
        assertArrayEquals(asset("python-pip_1_x86_64.deb.fixed").use { it.readBytes() },
            File(prefix, "share/terminal/repository/pool/python-pip_1_x86_64.deb").readBytes())
    }

    @Test fun modifiedPackageArchivesArePreserved() {
        val prefix = legacy()
        val changed = File(prefix, "share/terminal/repository/pool/python_1_x86_64.deb")
        changed.writeText("custom package archive")
        val index = File(prefix, "share/terminal/repository/Packages").readBytes()
        repair(prefix)
        assertEquals("custom package archive", changed.readText())
        assertArrayEquals(index, File(prefix, "share/terminal/repository/Packages").readBytes())
    }

    @Test fun installedScriptsPreserveTheHookAndPropagateErrorsWithoutTouchingUserFiles() {
        val prefix = temporary.newFolder()
        val helper = File(prefix, "lib/python3.14/debpython/files.py").apply {
            parentFile!!.mkdirs()
            writeText("env = environ.copy()\n    env[\"LD_PRELOAD\"] = \"\"\n# custom text\n")
        }
        val script = File(prefix, "var/lib/dpkg/info/python.postinst").apply {
            parentFile!!.mkdirs()
            writeText("#!/bin/sh\nLD_PRELOAD='' \"${compiled.path}/bin/py3compile\" -p python\nexit 0\n")
            setExecutable(true)
        }
        repair(prefix, false)
        assertFalse(script.readText().contains("LD_PRELOAD=''"))
        assertTrue(script.readText().contains("|| exit \$?"))
        assertTrue(script.canExecute())
        assertEquals("env = environ.copy()\n# custom text\n", helper.readText())
        val project = File(prefix.parentFile, "outside-script").apply { writeText("my script") }
        val link = File(script.parentFile, "python-pip.postinst")
        Files.createSymbolicLink(link.toPath(), project.toPath())
        repair(prefix, false)
        assertEquals("my script", project.readText())
    }
}
