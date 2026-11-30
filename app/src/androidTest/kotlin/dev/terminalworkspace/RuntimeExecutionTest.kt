package dev.terminalworkspace

import android.os.Build
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.terminalworkspace.core.data.local.LocalShellClient
import dev.terminalworkspace.core.data.local.LocalShellState
import dev.terminalworkspace.core.data.local.ShellEnvironment
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RuntimeExecutionTest {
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
        val environment = AppContainer(context.applicationContext as android.app.Application).prepareLocalEnvironment()
        assertEquals("Local command environment", environment.displayName)
        val home = File(context.filesDir, "runtime-python-test").apply { mkdirs() }
        val client = LocalShellClient(home, environment)
        val bytes = ByteArrayOutputStream()
        val reader = launch(Dispatchers.IO) { client.output.collect { synchronized(bytes) { bytes.write(it) } } }
        try {
            client.start()
            client.send(("pkg update && pkg install -y python && " +
                "python -c \"import json, sqlite3, ssl, subprocess; print('__PYTHON:' + str(2 + 2)); " +
                "print('__CHILD:' + subprocess.check_output(['uname', '-s'], text=True).strip())\"\r").toByteArray())
            withTimeout(180_000) {
                while (true) {
                    val text = synchronized(bytes) { bytes.toString(Charsets.UTF_8.name()) }
                    if (text.contains("\r\n__PYTHON:4\r\n") && text.contains("\r\n__CHILD:Linux\r\n")) break
                    if (client.state.value !is LocalShellState.Running) error("Runtime exited: $text")
                    delay(100)
                }
            }
        } catch (error: Exception) {
            throw AssertionError("Runtime output:\n${synchronized(bytes) { bytes.toString(Charsets.UTF_8.name()).takeLast(32_768) }}", error)
        } finally {
            client.disconnect()
            reader.cancelAndJoin()
        }
    }
}
