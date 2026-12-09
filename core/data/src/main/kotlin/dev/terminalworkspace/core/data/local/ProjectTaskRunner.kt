package dev.terminalworkspace.core.data.local

import dev.terminalworkspace.core.data.RoomJournalRepository
import dev.terminalworkspace.core.domain.TaskEvent
import dev.terminalworkspace.core.model.JournalTask
import dev.terminalworkspace.core.model.TaskId
import dev.terminalworkspace.core.model.WorkspaceId
import dev.terminalworkspace.core.model.ExecutionStatus
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

data class TaskRun(val id: TaskId, val workspaceId: WorkspaceId, val command: String, val running: Boolean, val message: String, val output: String = "")

/** App-scoped single task. Restart reconciliation marks interrupted saved work unknown; never replays. */
class ProjectTaskRunner(
    private val journal: RoomJournalRepository,
    private val projects: ProjectFiles,
    private val home: File,
    private val outputs: File,
    private val prepare: suspend () -> ShellEnvironment,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutable = MutableStateFlow<TaskRun?>(null)
    val state = mutable.asStateFlow()
    private var job: Job? = null

    @Synchronized fun start(workspace: WorkspaceId, command: String, save: Boolean) {
        check(job?.isActive != true) { "Stop the current task first" }
        require(command.isNotBlank() && command.length <= 8192 && '\u0000' !in command)
        val id = TaskId(UUID.randomUUID().toString())
        mutable.value = TaskRun(id, workspace, command, true, "Preparing…")
        job = scope.launch {
            var started = false
            var client: LocalShellClient? = null
            var reader: Job? = null
            var saved: FileOutputStream? = null
            val capture = java.io.ByteArrayOutputStream()
            var lastPublish = 0L
            var truncated = false
            try {
                if (save) {
                    prune()
                    val createdAt = now()
                    journal.createDraft(JournalTask(id, workspace, command, ExecutionStatus.DRAFT, createdAt, createdAt))
                    outputs.mkdirs()
                    saved = FileOutputStream(File(outputs, id.value))
                }
                val environment = prepare()
                val once = environment.copy(arguments = environment.arguments.dropLast(1) + listOf("-c", command))
                val shell = LocalShellClient(home, once, projects.root(workspace))
                client = shell
                if (save) journal.applyEvent(id, TaskEvent.Started, now())
                started = true
                mutable.value = TaskRun(id, workspace, command, true, "Running")
                reader = launch {
                    shell.output.collect { bytes ->
                        val count = minOf(bytes.size, MAX_OUTPUT - capture.size())
                        if (count < bytes.size) truncated = true
                        if (count > 0) { capture.write(bytes, 0, count); saved?.write(bytes, 0, count) }
                        if (now() - lastPublish >= 500) {
                            saved?.fd?.sync()
                            mutable.value = mutable.value?.copy(output = display(capture.toByteArray()))
                            lastPublish = now()
                        }
                    }
                }
                shell.start()
                val result = shell.state.first { it is LocalShellState.Exited || it is LocalShellState.Failed }
                if (withTimeoutOrNull(3_000) { reader.join(); true } != true) reader.cancelAndJoin()
                saved?.fd?.sync()
                check(result is LocalShellState.Exited) { "Task outcome is unknown" }
                if (save) journal.applyEvent(id, TaskEvent.Completed(result.exitCode), now())
                mutable.value = TaskRun(id, workspace, command, false, "Exited ${result.exitCode}" + if (truncated) " · first 256 KiB shown" else "", display(capture.toByteArray()))
                if (save) try { prune() } catch (cleanup: Exception) {
                    // Completion is already confirmed and saved. Retention failure cannot erase it.
                    if (cleanup !is CancellationException) mutable.update { current ->
                        if (current?.id == id) current.copy(message = current.message + " · history cleanup pending") else current
                    }
                }
            } catch (error: Exception) {
                withContext(NonCancellable) {
                    client?.disconnect()
                    reader?.cancelAndJoin()
                    runCatching { saved?.fd?.sync() }
                    if (save && started) runCatching { journal.applyEvent(id, TaskEvent.ConnectionLost, now()) }
                    mutable.value = TaskRun(id, workspace, command, false,
                        if (started) "Completion unknown · check the project before running again"
                        else "Task did not start: ${error.message ?: "environment unavailable"}", display(capture.toByteArray()))
                }
                if (error is CancellationException) throw error
            } finally { saved?.close(); client?.close() }
        }
    }

    @Synchronized fun stop() { job?.cancel() }
    suspend fun read(id: TaskId): String = withContext(Dispatchers.IO) {
        val file = File(outputs, id.value)
        if (!file.isFile) "No saved output is available." else display(file.inputStream().use { it.readBounded(MAX_OUTPUT) })
    }
    suspend fun delete(id: TaskId) = withContext(Dispatchers.IO) {
        check(mutable.value?.let { it.id != id || !it.running } != false) { "Stop this task before deleting it" }
        journal.delete(id)
        val file = File(outputs, id.value)
        check(!file.exists() || file.delete()) { "Saved output could not be removed" }
        mutable.update { if (it?.id == id && !it.running) null else it }
        Unit
    }
    private suspend fun prune() {
        journal.expiredIds().forEach { raw -> journal.delete(TaskId(raw)); File(outputs, raw).delete() }
    }
    private fun now() = System.currentTimeMillis().coerceAtLeast(0)
    companion object {
        const val MAX_OUTPUT = 256 * 1024
        // Saved output is selectable text, not executable terminal control sequences.
        fun display(bytes: ByteArray) = bytes.toString(Charsets.UTF_8)
            .replace(Regex("\u001B\\[[0-?]*[ -/]*[@-~]"), "")
            .filter { it == '\n' || it == '\t' || it >= ' ' && it != '\u007f' }
    }
}
