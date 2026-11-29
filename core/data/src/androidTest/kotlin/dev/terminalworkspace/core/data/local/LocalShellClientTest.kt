package dev.terminalworkspace.core.data.local

import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.junit.runner.RunWith

/** Device tests: a pipe-backed ProcessBuilder or a fake echo console cannot pass these checks. */
@RunWith(AndroidJUnit4::class)
class LocalShellClientTest {
    @Test
    fun interactivePtyHasPrivateCwdResizesAndReportsShellExit() = runBlocking {
        val session = Fixture(this)
        try {
            session.client.start(columns = 80, rows = 24)
            assertEquals(LocalShellState.Running, session.client.state.value)
            assertArrayEquals(intArrayOf(24, 80, 0, 0), session.client.queryWindowSize())
            session.command("test -t 0 && test -t 1 && test -t 2 && printf '\\137\\137PTY_OK\\n'")
            session.await("\r\n__PTY_OK\r\n")
            session.command("printf '\\137\\137HOME:%s\\n' \"\$HOME\"")
            session.await("__HOME:${session.home.canonicalPath}\r\n")
            session.command("printf '\\137\\137CWD:%s\\n' \"\$PWD\"")
            session.await("__CWD:${session.home.canonicalPath}\r\n")
            session.client.resize(columns = 91, rows = 37, widthPixels = 910, heightPixels = 740)
            // Read the actual kernel PTY state instead of assuming an Android stty applet exists.
            assertArrayEquals(intArrayOf(37, 91, 910, 740), session.client.queryWindowSize())
            session.command("printf '\\137\\137AFTER_RESIZE\\n'")
            session.await("\r\n__AFTER_RESIZE\r\n")
            session.command("exit 7")
            val exited = withTimeout(8_000) { session.client.state.first { it is LocalShellState.Exited } }
            assertEquals(LocalShellState.Exited(7), exited)
            withTimeout(3_000) { session.collector.join() }
            assertFalse(File(session.home, ".sh_history").exists())
        } finally {
            session.close()
        }
    }

    @Test
    fun ctrlCInterruptsForegroundCommandAndKeepsInteractiveShellUsable() = runBlocking {
        val session = Fixture(this)
        try {
            session.client.start()
            session.command("printf '\\137\\137SLEEPING\\n'; /system/bin/sleep 30")
            session.await("\r\n__SLEEPING\r\n")
            delay(200) // Let the shell put sleep in its foreground process group.
            session.client.send(byteArrayOf(3))
            session.command("printf '\\137\\137AFTER_INTERRUPT\\n'")
            session.await("\r\n__AFTER_INTERRUPT\r\n")
            assertEquals(LocalShellState.Running, session.client.state.value)
        } finally {
            session.close()
        }
    }

    @Test
    fun cancellingBlockedInputTerminatesAndReapsTheShell() = runBlocking {
        val session = Fixture(this)
        try {
            session.client.start()
            // Do not depend on stty, which is not part of every Android system image. A real cat
            // echoes complete short lines; pausing output consumption fills the bounded output
            // channel and the PTY buffers, eventually back-pressuring input in canonical mode.
            session.command("printf '\\137\\137PID:%s\\n' \"\$\$\"; /system/bin/cat")
            session.await("__PID:")
            val pid = withTimeout(8_000) {
                var found: Int? = null
                while (found == null) {
                    found = Regex("__PID:(\\d+)\\r?\\n").find(session.text())?.groupValues?.get(1)?.toInt()
                    if (found == null) delay(20)
                }
                found
            }
            assertTrue(pid > 0)
            session.collector.cancelAndJoin()
            val started = CompletableDeferred<Unit>()
            val send = async(Dispatchers.IO) {
                val lines = ByteArray(64 * 1024) { if (it % 64 == 63) 10 else 120 }
                started.complete(Unit)
                // More data than the bounded output channel plus PTY queues can retain. Newlines
                // prevent canonical-mode line overflow from simply discarding overlong input.
                repeat(64) { session.client.send(lines) }
            }
            withTimeout(2_000) { started.await() }
            delay(300)
            assertFalse("The PTY input should be back-pressured; state=${session.client.state.value}", send.isCompleted)
            send.cancelAndJoin()
            withTimeout(5_000) { session.client.disconnect() }
            assertEquals(LocalShellState.Disconnected, session.client.state.value)
            try {
                Os.kill(pid, 0)
                fail("Shell process was not reaped after cancellation")
            } catch (error: ErrnoException) {
                assertEquals(OsConstants.ESRCH, error.errno)
            }
        } finally {
            session.close()
        }
    }

    @Test
    fun nativeStartupFailureIsReportedBeforeSuccessAndDoesNotPublishAPid() {
        val home = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "missing-${UUID.randomUUID()}")
        val processId = IntArray(1)
        try {
            NativePty.createSubprocess(
                home.path,
                arrayOf("/system/bin/sh", "-i"),
                arrayOf("PATH=/system/bin", "TERM=xterm-256color"),
                processId,
                24,
                80,
            )
            fail("Missing cwd must fail through the native startup pipe")
        } catch (expected: IOException) {
            assertTrue(expected.message.orEmpty().contains("Cannot enter local shell home"))
            assertEquals(0, processId[0])
        }
    }

    private class Fixture(scope: CoroutineScope) {
        val home = File(InstrumentationRegistry.getInstrumentation().targetContext.filesDir, "local-test-${UUID.randomUUID()}")
        val client = LocalShellClient(home)
        private val bytes = ByteArrayOutputStream()
        val collector: Job = scope.launch(Dispatchers.IO) {
            client.output.collect { chunk -> synchronized(bytes) { bytes.write(chunk) } }
        }

        fun text(): String = synchronized(bytes) { bytes.toString(Charsets.UTF_8.name()) }
        suspend fun command(value: String) = client.send((value + "\r").toByteArray())
        suspend fun await(value: String) {
            try {
                withTimeout(8_000) {
                    while (!text().contains(value)) delay(20)
                }
            } catch (error: TimeoutCancellationException) {
                val expected = value.replace("\r", "\\r").replace("\n", "\\n")
                val captured = text().takeLast(16_384).replace("\u001b", "\\u001b")
                throw AssertionError("Timed out waiting for '$expected'; state=${client.state.value}.\n" +
                    "Captured PTY output (last 16 KiB):\n$captured", error)
            }
        }

        suspend fun close() {
            client.disconnect()
            collector.cancelAndJoin()
            home.deleteRecursively()
        }
    }
}
