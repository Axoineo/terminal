package dev.terminalworkspace.core.data.local

import java.io.File
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LocalShellCancellationTest {
    @Test(timeout = 5_000)
    fun cancellationBeforeIoDispatchClosesTheOutputWithoutStartingNativeCode() = runBlocking {
        // The cancelled dispatch never enters IO or uses Android/JNI, so this regression runs on
        // the JVM. Previously attempted=true kept output open despite there being no watcher.
        val client = LocalShellClient(File("unused-cancelled-shell-home"))
        val output = launch { client.output.collect { } }
        try {
            val start = launch(start = CoroutineStart.UNDISPATCHED) {
                currentCoroutineContext().cancel()
                client.start()
            }
            start.join()
            assertTrue(start.isCancelled)
            withTimeout(1_000) { output.join() }
            assertEquals(LocalShellState.Disconnected, client.state.value)
        } finally {
            client.close()
            output.cancel()
        }
    }
}
