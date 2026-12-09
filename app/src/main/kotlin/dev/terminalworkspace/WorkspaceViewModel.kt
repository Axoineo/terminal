package dev.terminalworkspace

import android.app.Application
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.terminalworkspace.core.data.local.ProjectArchive
import dev.terminalworkspace.core.data.local.ProjectEntry
import dev.terminalworkspace.core.data.local.TextDocument
import dev.terminalworkspace.core.model.BackendKind
import dev.terminalworkspace.core.model.Workspace
import dev.terminalworkspace.core.model.WorkspaceId
import java.io.File
import java.io.FileOutputStream
import java.util.Properties
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class WorkspaceViewModel(private val app: Application, private val container: AppContainer) : ViewModel() {
    var message by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    var project by mutableStateOf<Workspace?>(null); private set
    var folder by mutableStateOf(""); private set
    var entries by mutableStateOf(emptyList<ProjectEntry>()); private set
    var document by mutableStateOf<TextDocument?>(null); private set
    var editorText by mutableStateOf(""); private set
    var runtimeReport by mutableStateOf("Check the tools installed on this device."); private set
    var savedOutput by mutableStateOf<String?>(null); private set
    var draftPaths by mutableStateOf(emptyList<String>()); private set
    // Keep an unsubmitted command across navigation/rotation, without writing secrets to disk.
    var taskCommand by mutableStateOf("")
    var saveTaskOutput by mutableStateOf(false)
    val dirty: Boolean get() = document?.text?.let { it != editorText } == true
    private var draftJob: Job? = null
    private val draftStorageLock = Any()
    val projects = container.workspaces.observeWorkspaces().catch { message = "Projects could not be loaded" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val tasks = container.journal.observeRecentTasks().catch { message = "Activity could not be loaded" }
        .stateIn(viewModelScope, SharingStarted.Eagerly, emptyList())
    val task = container.taskRunner.state

    fun dismissMessage() { message = null }
    fun create(name: String) = perform {
        check(!dirty) { "Save or close the current draft first" }
        val value = Workspace(WorkspaceId(UUID.randomUUID().toString()), name.trim(), BackendKind.LOCAL_MANAGED)
        io { container.projects.create(value.id) }
        try { container.workspaces.create(value) }
        catch (error: Exception) { io { container.projects.root(value.id).deleteRecursively() }; throw error }
        selectNow(value)
    }
    fun select(value: Workspace) = perform { selectNow(value) }
    private suspend fun selectNow(value: Workspace) {
        check(!dirty) { "Save or close the current draft before changing projects" }
        check(value.backend == BackendKind.LOCAL_MANAGED) { "Open remote work using SSH in Terminal" }
        val listing = io { container.projects.list(value.id) }
        if (project?.id != value.id) { taskCommand = ""; saveTaskOutput = false }
        project = value; folder = ""; entries = listing; document = null; editorText = ""
        draftPaths = io { readDraftPaths(value.id) }
        val draft = draftPaths.firstOrNull()?.let { path -> io { readDraft(value.id, path) } }
        if (draft != null) {
            document = TextDocument(draft.getProperty("path"), draft.getProperty("base"), draft.getProperty("digest"))
            editorText = draft.getProperty("text")
            message = "Recovered your unsaved editor draft. Check the file before saving."
        }
    }
    fun browse(path: String) = perform {
        entries = io { container.projects.list(requireNotNull(project).id, path) }; folder = path
    }
    fun open(path: String) = perform {
        check(!dirty) { "Save your draft or close it before opening another file" }
        val draft = io { readDraft(requireNotNull(project).id, path) }
        if (draft == null) { document = io { container.projects.read(requireNotNull(project).id, path) }; editorText = document!!.text }
        else {
            document = TextDocument(path, draft.getProperty("base"), draft.getProperty("digest")); editorText = draft.getProperty("text")
            message = "Recovered this file's unsaved draft."
        }
    }
    fun edit(text: String) {
        if (text.length > 256 * 1024) return
        editorText = text
        val selected = project ?: return
        val opened = document ?: return
        draftJob?.cancel()
        draftJob = viewModelScope.launch {
            delay(400)
            try { io { writeDraft(selected.id, opened, text) } }
            catch (error: Exception) { if (error is CancellationException) throw error; message = "Draft could not be saved to storage. Keep the editor open." }
        }
    }
    fun save(copyPath: String? = null) = perform {
        val selected = requireNotNull(project); val opened = requireNotNull(document); val text = editorText
        draftJob?.cancel(); draftJob?.join()
        val result = io {
            writeDraft(selected.id, opened, text)
            container.projects.save(selected.id, copyPath ?: opened.path, text, if (copyPath == null) opened.digest else null)
        }
        document = result; editorText = result.text; io { draftFile(selected.id, opened.path).delete() }
        draftPaths = io { readDraftPaths(selected.id) }
        entries = io { container.projects.list(selected.id, folder) }; message = "Saved ${result.path}"
    }
    fun closeEditor() = perform {
        draftJob?.cancel(); draftJob?.join()
        if (dirty) io { writeDraft(requireNotNull(project).id, requireNotNull(document), editorText) }
        draftPaths = io { readDraftPaths(requireNotNull(project).id) }
        document = null; editorText = ""
    }
    fun reload() = perform {
        val selected = requireNotNull(project); val opened = requireNotNull(document)
        draftJob?.cancel(); draftJob?.join()
        if (dirty) io { writeDraft(selected.id, opened, editorText) }
        val current = io { container.projects.read(selected.id, opened.path) }; document = current; editorText = current.text
        message = "Reloaded the file. The previous draft is kept until your next successful save."
    }
    fun newEntry(path: String, directory: Boolean) = perform {
        val selected = requireNotNull(project)
        check(!dirty) { "Save or close the current draft first" }
        val relative = if (folder.isEmpty()) path else "$folder/$path"
        io { if (directory) container.projects.makeDirectory(selected.id, relative) else container.projects.save(selected.id, relative, "", null) }
        entries = io { container.projects.list(selected.id, folder) }
        if (!directory) { document = io { container.projects.read(selected.id, relative) }; editorText = "" }
    }
    fun importTree(uri: Uri) = perform { check(!dirty) { "Save or close the draft first" }; selectNow(container.importTree(uri)) }
    fun export(uri: Uri) = perform {
        val selected = requireNotNull(project)
        io { app.contentResolver.openOutputStream(uri, "wt")!!.use { ProjectArchive.export(container.projects.root(selected.id), selected.name, it) } }
        message = "Project backup exported. Unsaved drafts, tools and connection credentials are excluded."
    }
    fun restore(uri: Uri) = perform {
        check(!dirty) { "Save or close the draft first" }
        val id = WorkspaceId(UUID.randomUUID().toString()); val staging = File(app.filesDir, ".project-restore-${id.value}")
        val name = io { app.contentResolver.openInputStream(uri)!!.use { ProjectArchive.restore(it, staging) } }
        val restored = Workspace(id, "$name (restored)".take(120), BackendKind.LOCAL_MANAGED)
        try {
            io { check(staging.renameTo(container.projects.root(id))) { "Cannot activate this restore" } }
            try { container.workspaces.create(restored) }
            catch (error: Exception) { io { container.projects.root(id).deleteRecursively() }; throw error }
            selectNow(restored); message = "Backup verified and restored as a new project."
        } finally { io { staging.deleteRecursively() } }
    }
    fun runtime(action: String) = perform { runtimeReport = container.runtimeAction(action) }
    fun run(command: String, save: Boolean) {
        try { container.taskRunner.start(requireNotNull(project).id, command, save) }
        catch (error: Exception) { message = error.message ?: "Task could not start" }
    }
    fun stopTask() = container.taskRunner.stop()
    fun output(id: dev.terminalworkspace.core.model.TaskId) = perform { savedOutput = container.taskRunner.read(id) }
    fun closeOutput() { savedOutput = null }
    fun deleteTask(id: dev.terminalworkspace.core.model.TaskId) = perform { container.taskRunner.delete(id) }

    private fun draftFile(id: WorkspaceId, path: String) = File(app.filesDir,
        "editor-drafts/${id.value}/${dev.terminalworkspace.core.data.local.ProjectFiles.sha256(path.toByteArray(Charsets.UTF_8))}.properties")
    private fun writeDraft(id: WorkspaceId, opened: TextDocument, text: String) = synchronized(draftStorageLock) {
        val target = draftFile(id, opened.path); target.parentFile!!.mkdirs(); val staging = File(target.parentFile, "${target.name}.tmp")
        Properties().apply {
            setProperty("path", opened.path); setProperty("digest", opened.digest)
            setProperty("base", opened.text); setProperty("text", text)
        }.let { values -> FileOutputStream(staging).use { values.store(it, "Recovered editor draft"); it.fd.sync() } }
        check(staging.renameTo(target)) { "Draft could not be activated" }
    }
    private fun readDraft(id: WorkspaceId, path: String): Properties? = draftFile(id, path).takeIf { it.isFile }?.let { file ->
        Properties().apply { file.inputStream().use(::load) }
            .takeIf { values -> listOf("path", "digest", "base", "text").all { values.containsKey(it) } }
    }
    private fun readDraftPaths(id: WorkspaceId): List<String> = File(app.filesDir, "editor-drafts/${id.value}").listFiles().orEmpty()
        .filter { it.extension == "properties" }.sortedByDescending { it.lastModified() }
        .mapNotNull { file -> Properties().apply { file.inputStream().use(::load) }.getProperty("path") }
    private fun perform(action: suspend () -> Unit) {
        viewModelScope.launch {
            if (busy) return@launch
            busy = true
            try { action() }
            catch (error: Exception) { if (error is CancellationException) throw error; message = error.message ?: "This operation could not finish" }
            finally { busy = false }
        }
    }
    private suspend fun <T> io(action: () -> T): T = withContext(Dispatchers.IO) { action() }
}
