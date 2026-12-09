package dev.terminalworkspace.core.data.local

import android.os.ParcelFileDescriptor
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.Closeable
import java.io.File
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

sealed interface LocalShellState {
    data object Disconnected : LocalShellState
    data object Starting : LocalShellState
    data object Running : LocalShellState
    /** Nonnegative shell exit status, or the negated terminating signal. Not a per-command result. */
    data class Exited(val exitCode: Int) : LocalShellState
    data class Failed(val message: String) : LocalShellState
}

/**
 * Real local PTY for the system shell or an explicitly prepared app-owned environment. Commands run
 * with the application's UID and permissions, including access to its private files. HOME/cwd are
 * conveniences, not a second sandbox. No root, command parser, automatic replay, or input recording.
 * Collect [output] once before [start], then fan out at the caller.
 */
class LocalShellClient(
    private val privateHome: File,
    private val environment: ShellEnvironment = ShellEnvironment.Android,
    private val workingDirectory: File = privateHome,
) : Closeable {
    private val lifetime = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val attempted = AtomicBoolean(false)
    private val stopped = AtomicBoolean(false)
    private val active = AtomicReference<ProcessHandle?>()
    private val failure = AtomicReference<String?>()
    private val writes = Mutex()
    private val stateLock = ReentrantLock()
    private val received = Channel<ByteArray>(32)
    private val mutableState = MutableStateFlow<LocalShellState>(LocalShellState.Disconnected)
    @Volatile private var watcher: Job? = null

    val state: StateFlow<LocalShellState> = mutableState.asStateFlow()
    /** Bounded and back-pressured. The single consumer owns each returned byte array. */
    val output: Flow<ByteArray> = received.receiveAsFlow()

    suspend fun start(columns: Int = 80, rows: Int = 24) {
        validateSize(columns, rows, 0, 0)
        stateLock.withLock {
            check(!stopped.get()) { "This local shell is closed" }
            check(attempted.compareAndSet(false, true)) { "Create a new client for each local shell" }
            mutableState.value = LocalShellState.Starting
        }
        try {
            withContext(Dispatchers.IO) {
                currentCoroutineContext().ensureActive()
                val home = privateHome.canonicalFile
                if ((!home.isDirectory && !home.mkdirs()) || !home.isDirectory) {
                    throw IOException("Cannot create the local shell home directory")
                }
                val temporary = File(home, ".tmp")
                if ((!temporary.isDirectory && !temporary.mkdirs()) || !temporary.isDirectory) {
                    throw IOException("Cannot create the local shell temporary directory")
                }
                val processId = IntArray(1)
                val fd = NativePty.createSubprocess(
                    workingDirectory.canonicalFile.also { check(it.isDirectory) { "The project folder is unavailable" } }.path,
                    environment.arguments.toTypedArray(),
                    (linkedMapOf(
                        "HOME" to home.path,
                        "TERMUX__HOME" to home.path,
                        "TMPDIR" to temporary.path,
                        "PATH" to "/system/bin:/system/xbin",
                        "TERM" to "xterm-256color",
                        "LANG" to "C.UTF-8",
                        "ANDROID_ROOT" to "/system",
                        "ANDROID_DATA" to "/data",
                        // The system mkshrc can replace PS1 with a full app-private HOME path.
                        // A compact prompt stays readable when the initial 80-column PTY narrows.
                        "ENV" to "/dev/null",
                        "PS1" to "\$ ",
                        "PS2" to "> ",
                        // Keep an in-memory shell history; no input/credential history file is written.
                        "HISTFILE" to "/dev/null",
                    ) + environment.variables).map { (key, value) -> "$key=$value" }.toTypedArray(),
                    processId,
                    rows,
                    columns,
                )
                var adopted: ParcelFileDescriptor? = null
                val handle = try {
                    val descriptor = ParcelFileDescriptor.adoptFd(fd)
                    adopted = descriptor
                    ProcessHandle(descriptor, processId[0])
                } catch (error: Throwable) {
                    // Adoption normally cannot fail, but never leave a child/master unowned.
                    val descriptor = adopted
                    if (descriptor != null) {
                        runCatching { descriptor.close() }
                        runCatching { NativePty.abandon(processId[0], -1) }
                    } else {
                        runCatching { NativePty.abandon(processId[0], fd) }
                    }
                    throw error
                }
                active.set(handle)
                if (stopped.get()) terminate(handle)
                val reader = lifetime.launch { read(handle) }
                watcher = lifetime.launch { watch(handle, reader) }
                stateLock.withLock {
                    if (!stopped.get()) mutableState.value = LocalShellState.Running
                }
                currentCoroutineContext().ensureActive()
            }
        } catch (cancelled: CancellationException) {
            close()
            // Cancellation can prevent the IO block from running at all. In that case no watcher
            // exists to close output; complete it here after withContext has stopped publishing.
            closeResourcesAfterStartFailure()
            throw cancelled
        } catch (error: Throwable) {
            failure.compareAndSet(null, "Could not start the Android system shell")
            stateLock.withLock {
                if (!stopped.get()) mutableState.value = LocalShellState.Failed(failure.get()!!)
            }
            closeResourcesAfterStartFailure()
            throw error
        }
    }

    suspend fun send(bytes: ByteArray) {
        require(bytes.size <= MAX_INPUT_BYTES) { "Input chunk is too large" }
        if (bytes.isEmpty()) return
        val handle = active.get() ?: throw IOException("The local shell is not running")
        val owned = bytes.copyOf()
        try {
            withContext(Dispatchers.IO) {
                writes.withLock {
                    var offset = 0
                    val deadline = System.nanoTime() + WRITE_TIMEOUT_NANOS
                    while (offset < owned.size) {
                        currentCoroutineContext().ensureActive()
                        if (stopped.get() || active.get() !== handle) throw IOException("The local shell is closed")
                        if (System.nanoTime() >= deadline) throw IOException("The local shell did not accept input in time")
                        val count = handle.io.withLock {
                            if (handle.closed || stopped.get()) throw IOException("The local shell is closed")
                            val poll = poll(handle, OsConstants.POLLOUT)
                            if (poll == 0) 0 else try {
                                Os.write(handle.descriptor.fileDescriptor, owned, offset, owned.size - offset)
                            } catch (error: ErrnoException) {
                                if (error.errno == OsConstants.EAGAIN || error.errno == OsConstants.EINTR) 0 else throw error
                            }
                        }
                        offset += count
                    }
                }
            }
        } catch (cancelled: CancellationException) {
            close()
            throw cancelled
        } catch (error: Exception) {
            fail("Could not write to the local shell")
            throw error
        } finally {
            owned.fill(0)
        }
    }

    suspend fun resize(columns: Int, rows: Int, widthPixels: Int = 0, heightPixels: Int = 0) {
        validateSize(columns, rows, widthPixels, heightPixels)
        withContext(Dispatchers.IO) {
            val handle = active.get() ?: return@withContext
            handle.io.withLock {
                if (!handle.closed && !stopped.get()) {
                    NativePty.resize(handle.descriptor.fd, rows, columns, widthPixels, heightPixels)
                }
            }
        }
    }

    /** Read the kernel's PTY dimensions; independent of the values last requested by [resize]. */
    internal suspend fun queryWindowSize(): IntArray = withContext(Dispatchers.IO) {
        val handle = active.get() ?: throw IOException("The local shell is not running")
        handle.io.withLock {
            if (handle.closed || stopped.get()) throw IOException("The local shell is closed")
            NativePty.getWindowSize(handle.descriptor.fd)
        }
    }

    suspend fun disconnect() {
        close()
        // The OS can retain an uninterruptible process; do not block an app shutdown indefinitely.
        withContext(NonCancellable) { withTimeoutOrNull(4_000) { watcher?.join() } }
    }

    /** Non-blocking cleanup request. [disconnect] additionally waits for normal cleanup/reaping. */
    override fun close() {
        stateLock.withLock {
            if (!stopped.compareAndSet(false, true)) return
            if (failure.get() == null) mutableState.value = LocalShellState.Disconnected
        }
        active.get()?.let(::terminate)
        if (!attempted.get()) {
            received.close()
            lifetime.cancel()
        }
    }

    private suspend fun read(handle: ProcessHandle) {
        val buffer = ByteArray(8192)
        try {
            while (!stopped.get()) {
                currentCoroutineContext().ensureActive()
                val count = handle.io.withLock {
                    if (handle.closed || stopped.get()) return@withLock -1
                    if (poll(handle, OsConstants.POLLIN) == 0) return@withLock 0
                    try {
                        Os.read(handle.descriptor.fileDescriptor, buffer, 0, buffer.size).let { if (it == 0) -1 else it }
                    } catch (error: ErrnoException) {
                        when (error.errno) {
                            OsConstants.EIO -> -1 // Linux PTYs report EIO after the slave closes.
                            OsConstants.EAGAIN, OsConstants.EINTR -> 0
                            else -> throw error
                        }
                    }
                }
                if (count < 0) return
                if (count > 0) received.send(buffer.copyOf(count))
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            if (!stopped.get()) fail("Could not read output from the local shell")
        } finally {
            buffer.fill(0)
        }
    }

    private suspend fun watch(handle: ProcessHandle, reader: Job) {
        try {
            var exit = STILL_RUNNING
            while (exit == STILL_RUNNING) {
                exit = handle.process.withLock {
                    NativePty.pollExit(handle.pid).also { if (it != STILL_RUNNING) handle.reaped = true }
                }
                if (exit == STILL_RUNNING) delay(50)
            }
            // Once the shell exits, the native helper terminates its remaining process group before
            // reaping the leader. Allow already-produced PTY bytes to drain before closing the fd.
            withTimeoutOrNull(2_000) { reader.join() }
            reader.cancel()
            reader.join()
            stateLock.withLock {
                if (!stopped.get() && failure.get() == null) mutableState.value = LocalShellState.Exited(exit)
            }
        } catch (_: Exception) {
            if (!stopped.get()) fail("Could not determine the local shell exit status")
        } finally {
            withContext(NonCancellable) {
                reader.cancel()
                reader.join()
                handle.io.withLock {
                    handle.closed = true
                    runCatching { handle.descriptor.close() }
                }
                active.compareAndSet(handle, null)
                received.close()
                lifetime.cancel()
            }
        }
    }

    private fun poll(handle: ProcessHandle, events: Int): Int {
        val descriptor = StructPollfd().apply {
            fd = handle.descriptor.fileDescriptor
            this.events = events.toShort()
        }
        return try {
            Os.poll(arrayOf(descriptor), 100)
        } catch (error: ErrnoException) {
            if (error.errno == OsConstants.EINTR) 0 else throw error
        }
    }

    private fun terminate(handle: ProcessHandle) = handle.process.withLock {
        // pollExit and termination share this lock, preventing a signal to a recycled/reaped PID.
        if (!handle.reaped) runCatching { NativePty.terminate(handle.pid) }
    }

    private fun fail(message: String) {
        failure.compareAndSet(null, message)
        stateLock.withLock {
            if (!stopped.get()) mutableState.value = LocalShellState.Failed(failure.get()!!)
        }
        close()
    }

    private fun closeResourcesAfterStartFailure() {
        active.get()?.let(::terminate)
        if (active.get() == null) {
            received.close()
            lifetime.cancel()
        }
    }

    private class ProcessHandle(val descriptor: ParcelFileDescriptor, val pid: Int) {
        val io = ReentrantLock(true)
        val process = ReentrantLock()
        var closed = false
        var reaped = false
    }

    private fun validateSize(columns: Int, rows: Int, width: Int, height: Int) {
        require(columns in 1..1000 && rows in 1..1000) { "Terminal dimensions must be between 1 and 1000" }
        require(width in 0..65535 && height in 0..65535) { "Terminal pixel dimensions must fit an unsigned short" }
    }

    private companion object {
        const val STILL_RUNNING = Int.MIN_VALUE
        const val MAX_INPUT_BYTES = 64 * 1024
        const val WRITE_TIMEOUT_NANOS = 5_000_000_000L
    }
}
