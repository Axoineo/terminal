package dev.terminalworkspace

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.terminalworkspace.core.data.remote.SshClient
import dev.terminalworkspace.core.data.remote.SshConnectionConfig
import dev.terminalworkspace.core.data.remote.SshConnectionException
import dev.terminalworkspace.core.data.remote.SshConnectionState
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.net.Socket
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt-in tests against scripts/testing/SshLoopbackFixture.java on the emulator host. */
@RunWith(AndroidJUnit4::class)
class SshAndroidInteropTest {
    @Test fun androidProviderVerifiesHostBeforeAuthenticationAndExchangesRealBytes() = runBlocking {
        requireFixture()
        control("RESET")
        val file = freshKnownHosts()
        val client = SshClient(file)
        val promptSeen = CompletableDeferred<Unit>()
        val approval = CompletableDeferred<Boolean>()
        val chunks = Channel<ByteArray>(8)
        val output = launch { client.output.collect { chunks.send(it) } }
        val connection = async(Dispatchers.IO) {
            client.connect(config("terminal-fixture-password")) {
                promptSeen.complete(Unit)
                approval.await()
            }
        }
        try {
            withTimeout(15_000) { promptSeen.await() }
            assertEquals("Authentication must wait for explicit host approval", 0, control("STATS").getInt("authAttempts"))
            approval.complete(true)
            withTimeout(15_000) { connection.await() }
            assertEquals(SshConnectionState.Connected, client.state.value)
            val expected = "android-ssh-${UUID.randomUUID()}\r\n".toByteArray()
            client.send(expected)
            val received = ByteArrayOutputStream()
            withTimeout(10_000) {
                while (received.size() < expected.size) received.write(chunks.receive())
            }
            assertArrayEquals(expected, received.toByteArray())
            assertTrue(control("STATS").getInt("acceptedAuthentications") >= 1)
        } finally {
            approval.complete(false)
            withContext(Dispatchers.IO) { client.close() }
            connection.cancelAndJoin()
            output.cancelAndJoin()
            file.delete()
        }
    }

    @Test fun wrongPasswordAndRejectedTrustHaveActionableResults() = runBlocking {
        requireFixture()
        control("RESET")
        val rejectedFile = freshKnownHosts()
        val rejected = SshClient(rejectedFile)
        try {
            var failed = false
            try { rejected.connect(config("terminal-fixture-password")) { false } }
            catch (error: SshConnectionException) { failed = error.message?.isNotBlank() == true }
            assertTrue("Rejected trust must produce an actionable failure", failed)
            assertEquals(0, control("STATS").getInt("authAttempts"))
        } finally { withContext(Dispatchers.IO) { rejected.close() }; rejectedFile.delete() }
        val wrongFile = freshKnownHosts()
        val wrong = SshClient(wrongFile)
        try {
            var failure = ""
            try { wrong.connect(config("wrong-fixture-password")) { true } }
            catch (error: SshConnectionException) { failure = error.message.orEmpty() }
            assertTrue("Password failures must be recognizable", failure.contains("authentication", ignoreCase = true))
            assertTrue(wrong.state.value is SshConnectionState.Failed)
        } finally { withContext(Dispatchers.IO) { wrong.close() }; wrongFile.delete() }
    }

    private fun requireFixture() {
        assumeTrue("Requires the controlled host fixture; pass -e sshFixture true",
            InstrumentationRegistry.getArguments().getString("sshFixture") == "true")
        if (android.os.Build.VERSION.SDK_INT >= 37) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName,
                android.Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
    }

    private fun config(password: String) = SshConnectionConfig("10.0.2.2", 22222, "fixture", password.toByteArray())

    private fun freshKnownHosts(): File =
        InstrumentationRegistry.getInstrumentation().targetContext.cacheDir.resolve("known-hosts-${UUID.randomUUID()}")

    private suspend fun control(command: String): JSONObject = withContext(Dispatchers.IO) {
        Socket().use { socket ->
            socket.connect(InetSocketAddress("10.0.2.2", 22223), 5_000)
            socket.soTimeout = 5_000
            socket.getOutputStream().write("$command\n".toByteArray(Charsets.US_ASCII))
            socket.getOutputStream().flush()
            JSONObject(socket.getInputStream().bufferedReader().readLine())
        }
    }
}
