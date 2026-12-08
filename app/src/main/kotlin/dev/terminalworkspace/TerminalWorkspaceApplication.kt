package dev.terminalworkspace

import android.app.Application
import dev.terminalworkspace.core.data.RoomJournalRepository
import dev.terminalworkspace.core.data.RoomWorkspaceRepository
import dev.terminalworkspace.core.data.RoomSessionHistoryRepository
import dev.terminalworkspace.core.data.WorkspaceDatabase
import dev.terminalworkspace.core.data.local.BootstrapInstaller
import dev.terminalworkspace.core.data.local.ShellEnvironment
import dev.terminalworkspace.core.data.local.ProjectFiles
import dev.terminalworkspace.core.data.local.ProjectTaskRunner
import dev.terminalworkspace.core.model.Workspace
import dev.terminalworkspace.core.model.WorkspaceId
import dev.terminalworkspace.core.model.BackendKind
import android.net.Uri
import android.provider.DocumentsContract
import java.io.File
import java.util.UUID
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import dev.terminalworkspace.core.data.local.LocalShellClient
import dev.terminalworkspace.core.data.local.LocalShellState

class TerminalWorkspaceApplication : Application() {
    val container by lazy { AppContainer(this) }
}

class AppContainer(private val application: Application) {
    private val database = WorkspaceDatabase.open(application)
    val workspaces = RoomWorkspaceRepository(database)
    val journal = RoomJournalRepository(database)
    val sessionHistory = RoomSessionHistoryRepository(database)
    val knownHostsFile = application.filesDir.resolve("ssh/known_hosts")
    val localHome = application.filesDir.resolve("local-home")
    val projects = ProjectFiles(localHome.resolve("projects"), application.filesDir.resolve("editor-recovery"))
    val taskRunner = ProjectTaskRunner(journal, projects, localHome, application.filesDir.resolve("task-output"), ::prepareLocalEnvironment)
    private val runtimeLock = Mutex()

    private fun installer(): BootstrapInstaller {
        val abis = if (android.os.Process.is64Bit()) android.os.Build.SUPPORTED_64_BIT_ABIS else android.os.Build.SUPPORTED_32_BIT_ABIS
        return BootstrapInstaller(application.filesDir, application.packageName, abis.toList(), application.assets::open)
    }

    suspend fun prepareLocalEnvironment(): ShellEnvironment = withContext(Dispatchers.IO) {
        runtimeLock.withLock { if (application.assets.list("runtime")?.contains("bootstrap.properties") != true) {
            ShellEnvironment.Android
        } else {
            val installation = installer().prepare()
            ShellEnvironment.managed(installation.prefix)
        } }
    }

    suspend fun runtimeAction(action: String): String = withContext(Dispatchers.IO) {
        var verified: String? = null
        runtimeLock.withLock {
            when (action) {
                "repair" -> installer().repair { verified = checkRuntime(ShellEnvironment.managed(it.prefix)) }
                "restore" -> installer().restorePrevious { verified = checkRuntime(ShellEnvironment.managed(it.prefix)) }
                "discard" -> installer().removePrevious()
            }
        }
        if (action == "discard") "Previous runtime removed. Projects are kept." else verified ?: checkRuntime(prepareLocalEnvironment())
    }

    /** Bounded real native execution; called on IO, never from the Compose thread. */
    private fun checkRuntime(environment: ShellEnvironment): String = runBlocking {
        check(environment.variables.containsKey("PREFIX")) { "This development build has no bundled packages" }
        val shell = LocalShellClient(localHome, environment.copy(arguments = environment.arguments.dropLast(1) + listOf("-c",
            "bash --version >/dev/null && apt --version && dpkg --version && printf 'RUNTIME_OK\\n'")))
        val output = java.io.ByteArrayOutputStream()
        val reader = launch {
            shell.output.collect { bytes -> output.write(bytes, 0, minOf(bytes.size, 4096 - output.size())) }
        }
        try {
            withTimeout(20_000) {
                shell.start()
                val result = shell.state.first { it is LocalShellState.Exited || it is LocalShellState.Failed }
                reader.join()
                val text = output.toString("UTF-8")
                check(result is LocalShellState.Exited && result.exitCode == 0 && "RUNTIME_OK" in text) { "The runtime could not execute bash, apt and dpkg" }
                "Tools are ready\n" + text.replace("RUNTIME_OK", "").trim()
            }
        } catch (_: kotlinx.coroutines.TimeoutCancellationException) {
            throw java.io.IOException("Tool health check timed out")
        } finally { withContext(NonCancellable) { shell.disconnect(); reader.cancelAndJoin() } }
    }

    suspend fun importTree(uri: Uri): Workspace = withContext(Dispatchers.IO) {
        val id = WorkspaceId(UUID.randomUUID().toString())
        val staging = File(application.filesDir, ".project-import-${id.value}")
        check(staging.mkdir()) { "Cannot stage this project" }
        var count = 0
        var total = 0L
        val resolver = application.contentResolver
        val seen = mutableSetOf<String>()
        fun copy(documentId: String, target: File, depth: Int) {
            check(depth <= 32) { "The project is too deeply nested" }
            val children = DocumentsContract.buildChildDocumentsUriUsingTree(uri, documentId)
            resolver.query(children, arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME, DocumentsContract.Document.COLUMN_MIME_TYPE), null, null, null)?.use { cursor ->
                while (cursor.moveToNext()) {
                    check(++count <= 2000) { "Import is limited to 2,000 entries" }
                    val childId = cursor.getString(0)
                    val name = cursor.getString(1)
                    check(name.isNotBlank() && '/' !in name && '\\' !in name && name != "." && name != "..") { "The provider returned an invalid file name" }
                    val destination = File(target, name)
                    val path = destination.relativeTo(staging).invariantSeparatorsPath
                    dev.terminalworkspace.core.domain.RelativeWorkspacePath.parse(path)
                    check(seen.add(path)) { "The provider returned duplicate files" }
                    if (cursor.getString(2) == DocumentsContract.Document.MIME_TYPE_DIR) {
                        check(destination.mkdir()); copy(childId, destination, depth + 1)
                    } else {
                        resolver.openInputStream(DocumentsContract.buildDocumentUriUsingTree(uri, childId))!!.use { input ->
                            java.io.FileOutputStream(destination).use { output ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val length = input.read(buffer); if (length < 0) break
                                    total += length; check(total <= 50L * 1024 * 1024) { "Import is limited to 50 MiB" }
                                    output.write(buffer, 0, length)
                                }
                                output.fd.sync()
                            }
                        }
                    }
                }
            } ?: error("The provider could not read this folder")
        }
        try {
            val rootId = DocumentsContract.getTreeDocumentId(uri)
            copy(rootId, staging, 0)
            val rootUri = DocumentsContract.buildDocumentUriUsingTree(uri, rootId)
            val name = resolver.query(rootUri, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
                if (it.moveToFirst()) it.getString(0) else null
            }?.take(120)?.takeIf { it.isNotBlank() } ?: "Imported project"
            val project = Workspace(id, name, BackendKind.LOCAL_MANAGED)
            check(staging.renameTo(projects.root(id))) { "Cannot activate this project" }
            try { workspaces.create(project) } catch (error: Exception) { projects.root(id).deleteRecursively(); throw error }
            project
        } finally { staging.deleteRecursively() }
    }
}
