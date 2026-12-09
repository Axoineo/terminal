package dev.terminalworkspace

import android.os.Build
import android.os.Process
import android.util.Base64
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.terminalworkspace.core.data.local.LocalShellClient
import dev.terminalworkspace.core.data.local.LocalShellState
import dev.terminalworkspace.core.data.local.ShellEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import java.util.Properties
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RuntimeExecutionTest {
    @Test fun legacyOfflinePythonPackagesAndInstalledHooksAreRepairedWithoutReplacingProjects() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runtimeFixture") == "true")
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val app = instrumentation.targetContext.applicationContext as TerminalWorkspaceApplication
        val environment = app.container.prepareLocalEnvironment()
        val prefix = File(requireNotNull(environment.variables["PREFIX"]))
        val manifest = Properties().apply { app.assets.open("runtime/bootstrap.properties").use(::load) }
        val abi = android.os.Build.SUPPORTED_64_BIT_ABIS.first { manifest.getProperty("sha256.$it") != null }
        val plan = Properties().apply { app.assets.open(requireNotNull(manifest.getProperty("compat.python.$abi"))).use(::load) }
        val repository = File(prefix, "share/terminal/repository")
        val existed = repository.exists()
        val project = File(app.container.localHome, "projects/python-migration-probe/keep.txt").apply { parentFile!!.mkdirs(); writeText("keep my project") }
        fun copyFixture(name: String, destination: File) {
            destination.parentFile!!.mkdirs()
            instrumentation.context.assets.open("legacy-python/$abi/$name").use { input ->
                destination.outputStream().use { output -> input.copyTo(output) }
            }
        }
        fun digest(file: File): String {
            val hash = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buffer = ByteArray(65536)
                while (true) { val count = input.read(buffer); if (count < 0) break; hash.update(buffer, 0, count) }
            }
            return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
        }
        try {
            File(prefix, ".terminal-python-maintenance").delete()
            for (name in listOf("python", "python-pip")) {
                val filename = plan.getProperty("$name.file")
                copyFixture(filename, File(repository, "pool/$filename"))
                for (hook in listOf("postinst", "prerm")) copyFixture("$name.$hook", File(prefix, "var/lib/dpkg/info/$name.$hook"))
            }
            copyFixture("Packages", File(repository, "Packages"))
            app.container.prepareLocalEnvironment()
            for (name in listOf("python", "python-pip")) {
                assertEquals(plan.getProperty("$name.sha256"), digest(File(repository, "pool/${plan.getProperty("$name.file")}")))
                for (hook in listOf("postinst", "prerm")) {
                    val text = File(prefix, "var/lib/dpkg/info/$name.$hook").readText()
                    assertFalse(text.contains("LD_PRELOAD=''"))
                    assertTrue(text.contains("|| exit \$?"))
                }
            }
            assertEquals(plan.getProperty("index.sha256"), digest(File(repository, "Packages")))
            assertTrue(File(prefix, "etc/apt/preferences.d").isDirectory)
            assertEquals("keep my project", project.readText())
        } finally {
            project.parentFile!!.deleteRecursively()
            if (!existed) { repository.deleteRecursively(); File(prefix, ".terminal-python-maintenance").delete() }
        }
    }

    @Test fun bundledRepairAndRollbackPreserveProjectsAndInstalledTools() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runtimeFixture") == "true")
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as TerminalWorkspaceApplication
        val container = app.container
        val environment = container.prepareLocalEnvironment()
        val prefix = File(requireNotNull(environment.variables["PREFIX"]))
        val token = UUID.randomUUID().toString()
        val installed = File(prefix, "share/repair-probe-$token").apply { writeText("installed tool state") }
        val project = File(container.localHome, "projects/repair-$token/keep.txt").apply { parentFile!!.mkdirs(); writeText("project state") }
        var restored = false
        try {
            assertTrue(container.runtimeAction("repair").contains("Tools are ready"))
            assertFalse(installed.exists())
            assertEquals("installed tool state", File(app.filesDir, "usr.previous/share/${installed.name}").readText())
            assertEquals("project state", project.readText())
            assertTrue(container.runtimeAction("restore").contains("Tools are ready"))
            restored = true
            assertEquals("installed tool state", installed.readText())
            assertEquals("project state", project.readText())
        } finally {
            if (restored) container.runtimeAction("discard")
            installed.delete(); project.parentFile!!.deleteRecursively()
        }
    }

    /** Executes private ELF files as the actual target-37 application, never through adb's UID. */
    @Test fun privateShellAndNativeChildExecuteThroughTheLocalPty() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertEquals(37, context.applicationInfo.targetSdkVersion)
        assertTrue(Process.myUid() >= 10_000)
        val home = File(context.filesDir, "runtime-probe-${UUID.randomUUID()}").apply { mkdirs() }
        try {
            val shell = File(home, "sh")
            val toybox = File(home, "toybox")
            File("/system/bin/sh").copyTo(shell)
            File("/system/bin/toybox").copyTo(toybox)
            assertTrue(shell.setExecutable(true, true))
            assertTrue(toybox.setExecutable(true, true))
            val loader = if (Process.is64Bit()) "/system/bin/linker64" else "/system/bin/linker"
            val arguments = if (Build.VERSION.SDK_INT >= 29) listOf(loader, shell.path, "-i") else listOf(shell.path, "-i")
            val client = LocalShellClient(home, ShellEnvironment(arguments, mapOf("TERMINAL_PROBE" to "native")))
            val bytes = ByteArrayOutputStream()
            val reader = launch(Dispatchers.IO) { client.output.collect { synchronized(bytes) { bytes.write(it) } } }
            try {
                client.start()
                val child = if (Build.VERSION.SDK_INT >= 29) "$loader ${toybox.path}" else toybox.path
                client.send(("printf '\\137\\137SHELL:%s\\n' \"\$TERMINAL_PROBE\"; " +
                    "$child printf '\\137\\137CHILD:%s\\n' executed\r").toByteArray())
                withTimeout(20_000) {
                    while (true) {
                        val text = synchronized(bytes) { bytes.toString(Charsets.UTF_8.name()) }
                        if (text.contains("\r\n__SHELL:native\r\n") && text.contains("\r\n__CHILD:executed\r\n")) break
                        delay(20)
                    }
                }
                assertEquals(LocalShellState.Running, client.state.value)
            } finally {
                client.disconnect()
                reader.cancelAndJoin()
            }
        } finally { home.deleteRecursively() }
    }

    /** Opt in only when the APK includes a real app-specific bootstrap and package repository. */
    @Test fun bundledAptInstallsAndRunsPython() = runBlocking {
        assumeTrue(InstrumentationRegistry.getArguments().getString("runtimeFixture") == "true")
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        assertTrue("runtimeFixture requires bundled assets", context.assets.list("runtime")?.contains("bootstrap.properties") == true)
        val container = (context.applicationContext as TerminalWorkspaceApplication).container
        val environment = container.prepareLocalEnvironment()
        val fixture = InstrumentationRegistry.getArguments().getString("repositoryFixture")
        val prefix = File(requireNotNull(environment.variables["PREFIX"]))
        val sources = File(prefix, "etc/apt/sources.list")
        val originalSources = sources.readText()
        val fixtureConfiguration = File(prefix, "etc/apt/apt.conf.d/98test-fixture")
        val fixtureCa = File(context.cacheDir, "package-fixture-ca.pem")
        if (fixture != null) {
            // Test APK only: the private draft is exercised through a disposable CI
            // HTTPS mirror. The production signed-by key and metadata stay intact.
            require(fixture == "https://10.0.2.2:22224/")
            assertFalse("Optional packages must not be bundled", File(prefix, "share/terminal/repository/pool").exists())
            assertTrue(originalSources.contains("signed-by="))
            assertFalse(originalSources.contains("trusted=yes"))
            fixtureCa.writeBytes(Base64.decode(requireNotNull(InstrumentationRegistry.getArguments().getString("repositoryCa")), Base64.DEFAULT))
            fixtureConfiguration.writeText("Acquire::https::CaInfo \"${fixtureCa.path}\";\n")
            sources.writeText(originalSources.replace(Regex("https://\\S+"), fixture))
        }
        assertEquals("Local command environment", environment.displayName)
        val home = container.localHome.apply { mkdirs() }
        assertEquals(home.canonicalFile, File(context.filesDir, "home").canonicalFile)
        val client = LocalShellClient(home, environment)
        val bytes = ByteArrayOutputStream()
        val reader = launch(Dispatchers.IO) { client.output.collect { synchronized(bytes) { bytes.write(it) } } }
        try {
            client.start()
            client.send(((if (fixture == null) "pkg update && " else "") + "pkg install -y python python-pip git curl openssh nano tmux make && " +
                "pkg reinstall -y python-pip && pkg uninstall -y python-pip && pkg install -y python-pip && " +
                "pip --version && git --version && curl --version >/dev/null && ssh -V && " +
                "nano --version >/dev/null && tmux -V && make --version >/dev/null && " +
                "python -c \"import os, json, sqlite3, ssl, subprocess; " +
                "assert ssl.create_default_context().cert_store_stats()['x509_ca'] > 0, 'Missing default CA certificates'; " +
                "assert subprocess.check_output([os.environ['PREFIX'] + '/bin/bash', '-c', 'printf PRIVATE_BASH_OK'], text=True) == 'PRIVATE_BASH_OK'; " +
                "print('__PYTHON:' + str(2 + 2)); " +
                "print('__CHILD:' + subprocess.check_output(['uname', '-s'], text=True).strip())\" && " +
                "printf '__TOOLS:%s\\n' ready; printf '__INSTALL_EXIT:%s\\n' \"\$?\"\r").toByteArray())
            withTimeout(240_000) {
                while (true) {
                    val text = synchronized(bytes) { bytes.toString(Charsets.UTF_8.name()) }
                    val result = Regex("\\r\\n__INSTALL_EXIT:([0-9]+)\\r\\n").find(text)
                    if (result != null && result.groupValues[1] != "0") error("Package check failed: $text")
                    if (text.contains("\r\n__PYTHON:4\r\n") && text.contains("\r\n__CHILD:Linux\r\n") && text.contains("\r\n__TOOLS:ready\r\n")) break
                    if (client.state.value !is LocalShellState.Running) error("Runtime exited: $text")
                    delay(100)
                }
            }
            val transcript = synchronized(bytes) { bytes.toString(Charsets.UTF_8.name()) }
            assertFalse("Python installation emitted a hidden maintenance failure:\n" + transcript.takeLast(32_768),
                transcript.contains("Traceback (most recent call last):"))
        } catch (error: Exception) {
            throw AssertionError("Runtime output:\n${synchronized(bytes) { bytes.toString(Charsets.UTF_8.name()).takeLast(32_768) }}", error)
        } finally {
            client.disconnect()
            reader.cancelAndJoin()
            if (fixture != null) {
                sources.writeText(originalSources)
                fixtureConfiguration.delete()
                fixtureCa.delete()
            }
        }
    }
}
