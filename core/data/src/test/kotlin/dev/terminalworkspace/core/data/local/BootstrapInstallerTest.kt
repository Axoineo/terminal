package dev.terminalworkspace.core.data.local

import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class BootstrapInstallerTest {
    @get:Rule val temporary = TemporaryFolder()

    @Test fun verifiesInstallsAndPreservesInstalledPackagesAcrossApkUpdates() {
        val files = temporary.newFolder()
        val assets = assets(files)
        val installer = installer(files, assets)
        val result = installer.prepare()
        assertTrue(File(result.prefix, "bin/bash").canExecute())
        assertTrue(Files.isSymbolicLink(File(result.prefix, "bin/sh").toPath()))
        File(result.prefix, "bin/python").writeText("user-installed interpreter")
        assets["runtime/bootstrap.properties"] = assets.getValue("runtime/bootstrap.properties")
            .toString(Charsets.ISO_8859_1).replace("revision=one", "revision=two").toByteArray(Charsets.ISO_8859_1)
        assertEquals("one", installer.prepare().revision)
        assertEquals("user-installed interpreter", File(result.prefix, "bin/python").readText())
    }

    @Test fun aBadDigestDoesNotCreateAnActiveEnvironmentOrChangeUserFiles() {
        val files = temporary.newFolder()
        val project = File(files, "local-home/project.txt").apply { parentFile!!.mkdirs(); writeText("keep") }
        val assets = assets(files)
        assets["runtime/bootstrap-x86_64.zip"] = assets.getValue("runtime/bootstrap-x86_64.zip") + byteArrayOf(1)
        expectFailure { installer(files, assets).prepare() }
        assertFalse(File(files, "usr").exists())
        assertEquals("keep", project.readText())
    }

    @Test fun repairRetainsPackagesAndRestoringSwapsTheRuntimeWithoutChangingProjects() {
        val files = temporary.newFolder(); val installer = installer(files, assets(files))
        val current = installer.prepare().prefix
        File(current, "bin/python").writeText("my installed Python")
        val project = File(files, "local-home/projects/work.txt").apply { parentFile!!.mkdirs(); writeText("my work") }
        installer.repair { assertTrue(File(it.prefix, "bin/bash").isFile) }
        assertFalse(File(current, "bin/python").exists())
        assertTrue(File(files, "usr.previous/bin/python").isFile)
        installer.restorePrevious { }
        assertEquals("my installed Python", File(current, "bin/python").readText())
        assertEquals("my work", project.readText())
    }

    @Test fun failedRepairHealthCheckRollsBackInstalledPackages() {
        val files = temporary.newFolder(); val installer = installer(files, assets(files))
        val current = installer.prepare().prefix
        File(current, "bin/python").writeText("keep interpreter")
        expectFailure { installer.repair { throw IOException("native health check failed") } }
        assertEquals("keep interpreter", File(current, "bin/python").readText())
        assertFalse(File(files, "usr.previous").exists())
    }

    @Test fun compiledToolHomeResolvesToExistingUserHomeAndSurvivesRepair() {
        val files = temporary.newFolder()
        val userFile = File(files, "local-home/.ssh/keep").apply { parentFile!!.mkdirs(); writeText("user state") }
        val installer = installer(files, assets(files))
        installer.prepare()
        assertTrue(Files.isSymbolicLink(File(files, "home").toPath()))
        assertEquals(File(files, "local-home").canonicalFile, File(files, "home").canonicalFile)
        installer.repair { }
        assertEquals("user state", userFile.readText())
    }

    @Test fun anExistingAlternateToolHomeIsPreserved() {
        val files = temporary.newFolder()
        val existing = File(files, "home/keep").apply { parentFile!!.mkdirs(); writeText("existing home") }
        installer(files, assets(files)).prepare()
        assertFalse(Files.isSymbolicLink(File(files, "home").toPath()))
        assertEquals("existing home", existing.readText())
    }

    @Test fun rejectsTraversalAndEscapingSymlinksBeforeActivation() {
        for (extra in listOf(mapOf("../escaped" to "bad"), mapOf(".terminal-symlinks" to "bin/sh\t../../local-home/project.txt\n"))) {
            val files = temporary.newFolder()
            expectFailure { installer(files, assets(files, extra)).prepare() }
            assertFalse(File(files, "usr").exists())
            assertFalse(File(files, "escaped").exists())
            assertFalse(File(files, ".runtime-staging").exists())
        }
    }

    @Test fun staleStagingSymlinksCannotDeleteFilesOutsideTheInstallation() {
        val files = temporary.newFolder()
        val project = File(files, "local-home/project.txt").apply { parentFile!!.mkdirs(); writeText("keep") }
        val staging = File(files, ".runtime-staging").apply { mkdir() }
        Files.createSymbolicLink(File(staging, "outside").toPath(), project.parentFile!!.toPath())
        installer(files, assets(files)).prepare()
        assertEquals("keep", project.readText())
    }

    @Test fun rejectsAnotherApplicationOrPrefixAndPreservesUnknownExistingFiles() {
        val files = temporary.newFolder()
        val assets = assets(files)
        assets["runtime/bootstrap.properties"] = assets.getValue("runtime/bootstrap.properties")
            .toString(Charsets.ISO_8859_1).replace("test.terminal", "other.app").toByteArray(Charsets.ISO_8859_1)
        expectFailure { installer(files, assets).prepare() }
        val existing = File(files, "usr/work.txt").apply { parentFile!!.mkdirs(); writeText("keep") }
        expectFailure { installer(files, assets(files)).prepare() }
        assertEquals("keep", existing.readText())
    }

    private fun installer(files: File, assets: Map<String, ByteArray>) = BootstrapInstaller(files, "test.terminal", listOf("x86_64")) {
        assets[it]?.inputStream() ?: throw IOException("Missing asset: $it")
    }

    private fun assets(files: File, extra: Map<String, String> = emptyMap()): MutableMap<String, ByteArray> {
        val entries = mapOf(
            "bin/bash" to "shell", "bin/apt" to "apt", "bin/dpkg" to "dpkg", "bin/pkg" to "pkg",
            "lib/libtermux-exec-ld-preload.so" to "hook",
            ".terminal-executables" to "bin/bash\nbin/apt\nbin/dpkg\nbin/pkg\n",
            ".terminal-symlinks" to "bin/sh\tbash\n",
        ) + extra
        val bytes = ByteArrayOutputStream().also { output -> ZipOutputStream(output).use { zip ->
            for ((name, value) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(value.toByteArray())
                zip.closeEntry()
            }
        } }.toByteArray()
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        val manifest = Properties().apply {
            setProperty("format", "1")
            setProperty("applicationId", "test.terminal")
            setProperty("prefix", File(files, "usr").path)
            setProperty("revision", "one")
            setProperty("sha256.x86_64", digest)
        }
        val manifestBytes = ByteArrayOutputStream().also { manifest.store(it, null) }.toByteArray()
        return mutableMapOf("runtime/bootstrap.properties" to manifestBytes, "runtime/bootstrap-x86_64.zip" to bytes)
    }

    private fun expectFailure(action: () -> Unit) {
        try { action(); fail("Expected installation to fail") } catch (_: IOException) { }
    }
}
