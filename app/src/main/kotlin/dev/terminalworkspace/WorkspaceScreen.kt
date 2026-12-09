package dev.terminalworkspace

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.LocalActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.Lifecycle
import androidx.core.view.WindowCompat
import dev.terminalworkspace.core.model.BackendKind
import dev.terminalworkspace.core.model.ExecutionStatus
import dev.terminalworkspace.core.model.JournalTask
import dev.terminalworkspace.core.model.Workspace
import dev.terminalworkspace.theme.TerminalWorkspaceTheme
import java.io.File
import java.text.DateFormat
import java.util.Date

private enum class WorkspaceTab(val title: String) { HOME("Home"), PROJECTS("Projects"), TERMINAL("Terminal"), ACTIVITY("Activity"), TOOLS("Tools") }

@Composable
internal fun WorkspaceScreen(model: WorkspaceViewModel, console: SshConsoleViewModel, container: AppContainer) {
    var tab by rememberSaveable { mutableStateOf(WorkspaceTab.HOME) }
    var prompt by remember { mutableStateOf<String?>(null) }
    var projectShell by remember { mutableStateOf<File?>(null) }
    var startShell by remember { mutableStateOf<File?>(null) }
    val projects by model.projects.collectAsStateWithLifecycle()
    val tasks by model.tasks.collectAsStateWithLifecycle()
    val task by model.task.collectAsStateWithLifecycle()
    val savedSessions by console.savedSessions.collectAsStateWithLifecycle()
    val context = LocalContext.current
    fun hasLocalNetworkPermission() = android.os.Build.VERSION.SDK_INT < 37 || context.checkSelfPermission(
        android.Manifest.permission.ACCESS_LOCAL_NETWORK) == android.content.pm.PackageManager.PERMISSION_GRANTED
    var localNetworkGranted by remember { mutableStateOf(hasLocalNetworkPermission()) }
    val localNetworkPermission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { localNetworkGranted = it }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { localNetworkGranted = hasLocalNetworkPermission() }
    val import = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { it?.let(model::importTree) }
    val restore = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { it?.let(model::restore) }
    val export = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { it?.let(model::export) }
    val imeVisible = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    val activity = LocalActivity.current
    val onTerminal = tab == WorkspaceTab.TERMINAL
    val darkBars = isSystemInDarkTheme() && !onTerminal
    val barSurface = if (onTerminal) dev.terminalworkspace.theme.TerminalPalette.Background else MaterialTheme.colorScheme.surface
    val barAccent = if (onTerminal) dev.terminalworkspace.theme.TerminalPalette.Accent else MaterialTheme.colorScheme.primary
    val barMuted = if (onTerminal) dev.terminalworkspace.theme.TerminalPalette.Muted else MaterialTheme.colorScheme.onSurfaceVariant
    val barSelection = if (onTerminal) dev.terminalworkspace.theme.TerminalPalette.Selection else MaterialTheme.colorScheme.primaryContainer
    val barOutline = if (onTerminal) dev.terminalworkspace.theme.TerminalPalette.Outline else MaterialTheme.colorScheme.outlineVariant
    SideEffect {
        activity?.window?.let { window -> WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !darkBars
            isAppearanceLightNavigationBars = !darkBars
        } }
    }
    val requestShell: () -> Unit = {
        model.project?.let { selected ->
            val root = container.projects.root(selected.id)
            if (console.busy || console.connected) projectShell = root
            else startShell = root
        }
    }
    LaunchedEffect(startShell, console.busy, console.destination) {
        val directory = startShell
        if (directory != null && console.destination != ConsoleDestination.LOCAL) {
            console.selectDestination(ConsoleDestination.LOCAL)
            // Selection may start asynchronous teardown even after a failed connection.
            // Keep the pending project until the selected local destination is ready.
            return@LaunchedEffect
        }
        if (directory != null && !console.busy) {
            console.startLocal(directory); startShell = null; tab = WorkspaceTab.TERMINAL
        }
    }
    Scaffold(containerColor = if (tab == WorkspaceTab.TERMINAL) dev.terminalworkspace.theme.TerminalPalette.Background else MaterialTheme.colorScheme.background,
        bottomBar = {
            if (!imeVisible) Surface(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 8.dp),
                shape = RoundedCornerShape(28.dp), color = barSurface, border = BorderStroke(1.dp, barOutline),
                tonalElevation = 0.dp, shadowElevation = 2.dp) {
                Row(Modifier.fillMaxWidth().padding(4.dp)) {
                    WorkspaceTab.entries.forEach { item ->
                        NavigationBarItem(selected = tab == item, onClick = { tab = item },
                            icon = { WorkspaceIcon(item.ordinal, if (tab == item) barAccent else barMuted) },
                            label = { Text(item.title, maxLines = 1, fontSize = 10.sp,
                                fontWeight = if (tab == item) FontWeight.SemiBold else FontWeight.Normal) },
                            colors = NavigationBarItemDefaults.colors(indicatorColor = barSelection,
                                selectedIconColor = barAccent, selectedTextColor = barAccent,
                                unselectedIconColor = barMuted, unselectedTextColor = barMuted),
                            modifier = Modifier.testTag("tab_${item.name.lowercase()}"))
                    }
                }
            }
        }) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            model.message?.let { message ->
                Surface(color = MaterialTheme.colorScheme.primaryContainer) {
                    Row(Modifier.fillMaxWidth().padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(message, Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = model::dismissMessage) { Text("Dismiss") }
                    }
                }
            }
            if (model.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            when (tab) {
                WorkspaceTab.HOME -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(22.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    item {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Image(painterResource(R.drawable.ic_brand_mark), contentDescription = null, modifier = Modifier.size(38.dp))
                            Text("Terminal", fontSize = 19.sp, fontWeight = FontWeight.SemiBold,
                                letterSpacing = (-0.5).sp, modifier = Modifier.weight(1f).padding(start = 10.dp))
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                                Text("ON DEVICE", Modifier.padding(horizontal = 11.dp, vertical = 8.dp), fontSize = 9.sp,
                                    letterSpacing = 0.7.sp, color = MaterialTheme.colorScheme.primary)
                            }
                        }
                    }
                    item { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Your workspace.", fontSize = 32.sp, lineHeight = 38.sp, fontWeight = FontWeight.SemiBold,
                            letterSpacing = (-1.1).sp, modifier = Modifier.semantics { heading() })
                        Text("Files, tools and progress. Together.", color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 15.sp, lineHeight = 22.sp)
                    } }
                    item { WorkspaceCard {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            IconTile(1)
                            Column(Modifier.padding(start = 14.dp).weight(1f)) {
                                Text(if (model.project == null) "START HERE" else "PICK UP WHERE YOU LEFT OFF",
                                    color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                                Text(model.project?.name ?: "Make it yours", fontSize = 22.sp,
                                    fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 5.dp))
                            }
                        }
                        Text("Edit and run in the same folder.", fontSize = 14.sp,
                            lineHeight = 21.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { tab = WorkspaceTab.PROJECTS }, Modifier.fillMaxWidth()) { Text(if (model.project == null) "Open projects" else "Continue project") }
                    } }
                    item { Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        QuickCard("Terminal", "Commands & SSH", 2, Modifier.weight(1f)) { tab = WorkspaceTab.TERMINAL }
                        QuickCard("Activity", "Saved output", 3, Modifier.weight(1f)) { tab = WorkspaceTab.ACTIVITY }
                    } }
                    item { SectionTitle("Your projects", "${projects.count { it.backend == BackendKind.LOCAL_MANAGED }} on this device") }
                    items(projects.filter { it.backend == BackendKind.LOCAL_MANAGED }.take(3), key = { it.id.value }) { project ->
                        ProjectRow(project, model.busy) { model.select(project); tab = WorkspaceTab.PROJECTS }
                    }
                    if (projects.none { it.backend == BackendKind.LOCAL_MANAGED }) item { Text("Start a project or import a folder in Projects.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    item { Text("PRIVATE BY DEFAULT", color = MaterialTheme.colorScheme.onSurfaceVariant, letterSpacing = 2.sp, fontSize = 10.sp) }
                }
                WorkspaceTab.PROJECTS -> {
                    if (model.project == null) LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                        item { PageTitle("Projects", "Your files. One working copy.") }
                        item { WorkspaceCard {
                            Text("Make room for your ideas", style = MaterialTheme.typography.titleLarge)
                            Text("Create a private project, or copy a folder from your device. Imported source files stay untouched.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Button(onClick = { prompt = "Create project" }, enabled = !model.busy, modifier = Modifier.fillMaxWidth().testTag("create_project")) { Text("New project") }
                            OutlinedButton(onClick = { import.launch(null) }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Text("Import folder") }
                            TextButton(onClick = { restore.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = !model.busy) { Text("Restore a project backup") }
                        } }
                        items(projects, key = { it.id.value }) { ProjectRow(it, model.busy) { model.select(it) } }
                    } else ProjectDetail(model, projects, { prompt = it }, requestShell,
                        { export.launch("${model.project!!.name.replace(Regex("[^A-Za-z0-9_-]"), "-")}.terminal.zip") }, { import.launch(null) })
                }
                WorkspaceTab.TERMINAL -> TerminalWorkspaceTheme(terminal = true) { ConsoleScreen(console) }
                WorkspaceTab.ACTIVITY -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    item { PageTitle("Activity", "Know what ran. Keep what matters.") }
                    task?.let { current -> item { WorkspaceCard {
                        Text(if (current.running) "Current task" else "Latest task", style = MaterialTheme.typography.titleMedium)
                        Text(projects.find { it.id == current.workspaceId }?.name ?: "Project", color = MaterialTheme.colorScheme.primary)
                        SelectionContainer { Text(current.command, fontFamily = FontFamily.Monospace) }
                        Text(current.message, color = MaterialTheme.colorScheme.primary)
                        if (current.running) TextButton(onClick = model::stopTask) { Text("Stop task") }
                        if (current.output.isNotEmpty()) OutputText(current.output, "Current task output")
                    } } }
                    item { SectionTitle("Saved tasks", "Latest 100 · first 256 KiB each") }
                    if (tasks.isEmpty()) item { Text("Choose Save task and output before running a project task. Recording starts off.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(tasks, key = { it.id.value }) { saved -> TaskCard(saved, projects.find { it.id == saved.workspaceId }?.name ?: "Project", model) }
                    item { SectionTitle("SSH output", "Received text · command outcomes unknown") }
                    if (savedSessions.isEmpty()) item { Text("Enable Save output before connecting to SSH to keep a session here.", color = MaterialTheme.colorScheme.onSurfaceVariant) }
                    items(savedSessions, key = { it.id }) { session -> WorkspaceCard {
                        Text("${session.username}@${session.host}", fontWeight = FontWeight.SemiBold)
                        Text("${session.state} · ${session.outputBytes} bytes${if (session.truncated) " · truncated" else ""}", style = MaterialTheme.typography.bodySmall)
                        Row {
                            TextButton(onClick = { console.openHistory(session.id) }) { Text("View") }
                            TextButton(onClick = { console.deleteHistory(session.id) }) { Text("Delete") }
                        }
                    } }
                }
                WorkspaceTab.TOOLS -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(24.dp), verticalArrangement = Arrangement.spacedBy(20.dp)) {
                    item { PageTitle("Tools & recovery", "A fresh environment. Your work kept safe.") }
                    item { WorkspaceCard {
                        IconTile(4)
                        Text("Your command environment", style = MaterialTheme.typography.titleLarge)
                        Text("Bash and basic commands work offline. Run pkg update, then pkg install python git curl. Extra tools download when requested and need internet.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        SelectionContainer { Text(model.runtimeReport, fontFamily = FontFamily.Monospace, fontSize = 13.sp) }
                        Button(onClick = { model.runtime("check") }, enabled = !model.busy, modifier = Modifier.fillMaxWidth()) { Text("Check tools") }
                    } }
                    if (android.os.Build.VERSION.SDK_INT >= 37) item { WorkspaceCard {
                        Text("Local network", style = MaterialTheme.typography.titleLarge)
                        Text("Allow your command tools and SSH to reach devices on your Wi-Fi or VPN.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(if (localNetworkGranted) "Local network access is allowed" else "Local network access is off")
                        if (!localNetworkGranted) Button(onClick = { localNetworkPermission.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK) },
                            modifier = Modifier.fillMaxWidth()) { Text("Allow local network access") }
                        TextButton(onClick = {
                            context.startActivity(android.content.Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.fromParts("package", context.packageName, null)))
                        }) { Text("App permission settings") }
                    } }
                    item { WorkspaceCard {
                        Text("Repair without losing projects", style = MaterialTheme.typography.titleLarge)
                        Text("Stop terminal sessions and tasks first. Repair restores the bundled tools and retains the previous runtime, including installed packages, for rollback. Project files and editor drafts stay separate.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        val allowed = !console.busy && !console.connected && task?.running != true && !model.busy
                        if (!allowed) Text("Stop the terminal and any running task to use recovery.", style = MaterialTheme.typography.bodySmall)
                        OutlinedButton(onClick = { prompt = "Repair tools" }, enabled = allowed, modifier = Modifier.fillMaxWidth()) { Text("Repair tools") }
                        TextButton(onClick = { prompt = "Restore previous tools" }, enabled = allowed) { Text("Restore previous tools") }
                        TextButton(onClick = { prompt = "Remove previous tools" }, enabled = allowed) { Text("Remove previous tools") }
                    } }
                    item { WorkspaceCard {
                        Text("A backup you control", style = MaterialTheme.typography.titleLarge)
                        Text("Project backups contain saved project files and checksums. Restore verifies them in a separate folder and creates a new project. Files may contain secrets; choose where to save the archive.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton(onClick = { restore.launch(arrayOf("application/zip", "application/octet-stream")) }, enabled = !model.busy) { Text("Restore project backup") }
                        Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.labelSmall)
                    } }
                }
            }
        }
    }
    when (val title = prompt) {
        "Create project", "New file", "New folder", "Save a copy" -> NameDialog(title, { prompt = null }) { value ->
            when (title) {
                "Create project" -> model.create(value)
                "New file" -> model.newEntry(value, false)
                "New folder" -> model.newEntry(value, true)
                else -> model.save(value)
            }; prompt = null
        }
        "Repair tools", "Restore previous tools", "Remove previous tools" -> AlertDialog(onDismissRequest = { prompt = null },
            title = { Text(title) }, text = { Text(if (title == "Remove previous tools") "This deletes the retained runtime and its installed packages. Current tools and project files stay in place."
                else "This switches installed tools. Your project files and drafts stay in place. Do not run commands until it finishes.") },
            confirmButton = { TextButton(onClick = { model.runtime(when (title) { "Repair tools" -> "repair"; "Restore previous tools" -> "restore"; else -> "discard" }); prompt = null }) { Text("Continue") } },
            dismissButton = { TextButton(onClick = { prompt = null }) { Text("Cancel") } })
        else -> Unit
    }
    projectShell?.let { directory -> AlertDialog(onDismissRequest = { projectShell = null }, title = { Text("Open this project in Terminal?") },
        text = { Text("The current terminal session will end. The new local shell starts in this project's working folder.") },
        confirmButton = { TextButton(onClick = { projectShell = null; console.disconnect(); startShell = directory }) { Text("Open terminal") } },
        dismissButton = { TextButton(onClick = { projectShell = null }) { Text("Cancel") } }) }
    model.savedOutput?.let { value -> AlertDialog(onDismissRequest = model::closeOutput, title = { Text("Saved task output") },
        text = { OutputText(value, "Saved task output", 420) }, confirmButton = { TextButton(onClick = model::closeOutput) { Text("Close") } }) }
    if (tab != WorkspaceTab.TERMINAL) console.selectedHistory?.let { HistoryViewer(it, console::closeHistory) }
}

@Composable
private fun ProjectDetail(model: WorkspaceViewModel, projects: List<Workspace>, prompt: (String) -> Unit, terminal: () -> Unit, export: () -> Unit, import: () -> Unit) {
    val task by model.task.collectAsStateWithLifecycle()
    val command = model.taskCommand
    val saveOutput = model.saveTaskOutput
    var showProjects by remember { mutableStateOf(false) }
    var showDrafts by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("PROJECT", color = MaterialTheme.colorScheme.primary, fontSize = 10.sp, letterSpacing = 2.sp)
                Text(model.project!!.name, fontSize = 26.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.testTag("project_title").semantics { heading() })
            }
            TextButton(onClick = { showProjects = true }, enabled = !model.busy) { Text("Switch") }
        }
        if (model.document != null) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(model.document!!.path + if (model.dirty) " •" else "", Modifier.weight(1f), fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                TextButton(onClick = model::closeEditor, enabled = !model.busy) { Text("Files") }
                Button(onClick = { model.save() }, enabled = !model.busy, modifier = Modifier.testTag("save_file")) { Text("Save") }
            }
            Text("Drafts save on this device while you type.", Modifier.padding(horizontal = 24.dp, vertical = 8.dp), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
            OutlinedTextField(model.editorText, model::edit, enabled = !model.busy,
                modifier = Modifier.fillMaxWidth().weight(1f).padding(horizontal = 16.dp).testTag("project_editor"),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false),
                label = { Text("UTF-8 text") })
            Row(Modifier.padding(horizontal = 16.dp)) {
                TextButton(onClick = model::reload, enabled = !model.busy) { Text("Reload file") }
                TextButton(onClick = { prompt("Save a copy") }, enabled = !model.busy) { Text("Save a copy…") }
            }
        } else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            item { Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = terminal, enabled = !model.busy, modifier = Modifier.testTag("project_terminal")) { Text("Open terminal") }
                OutlinedButton(onClick = export, enabled = !model.busy) { Text("Back up") }
            } }
            item { WorkspaceCard {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (model.folder.isEmpty()) "Project files" else model.folder, Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                    TextButton(onClick = { model.browse(model.folder) }, enabled = !model.busy) { Text("Refresh") }
                }
                if (model.folder.isNotEmpty()) TextButton(onClick = { model.browse(model.folder.substringBeforeLast('/', "")) }, enabled = !model.busy) { Text("Up one folder") }
                Row {
                    TextButton(onClick = { prompt("New file") }, enabled = !model.busy, modifier = Modifier.testTag("new_file")) { Text("New file") }
                    TextButton(onClick = { prompt("New folder") }, enabled = !model.busy) { Text("New folder") }
                }
                if (model.draftPaths.isNotEmpty()) TextButton(onClick = { showDrafts = true }, enabled = !model.busy) { Text("Recovered drafts (${model.draftPaths.size})") }
                if (model.entries.isEmpty()) Text("An empty folder, full of possibilities.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 360.dp)) { items(model.entries, key = { it.path }) { entry ->
                    Row(Modifier.fillMaxWidth().clickable(enabled = !model.busy) { if (entry.directory) model.browse(entry.path) else model.open(entry.path) }
                        .heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        WorkspaceIcon(if (entry.directory) 1 else 5, MaterialTheme.colorScheme.primary)
                        Text(entry.path.substringAfterLast('/'), Modifier.weight(1f).padding(horizontal = 12.dp))
                        Text(if (entry.directory) "Open" else "${entry.bytes} B", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 11.sp)
                    }
                } }
            } }
            item { WorkspaceCard {
                Text("Run a project task", style = MaterialTheme.typography.titleMedium)
                Text("Runs in this project folder. Save the intent and output when you need a record. Interactive tools belong in Terminal.", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
                OutlinedTextField(command, { if (it.length <= 8192) model.taskCommand = it }, label = { Text("Command") },
                    modifier = Modifier.fillMaxWidth().testTag("task_command"), enabled = !model.busy && task?.running != true,
                    keyboardOptions = KeyboardOptions(autoCorrectEnabled = false), textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace))
                Row(Modifier.fillMaxWidth().toggleable(value = saveOutput, enabled = task?.running != true, role = Role.Checkbox,
                    onValueChange = { model.saveTaskOutput = it }), verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(saveOutput, onCheckedChange = null, enabled = task?.running != true)
                    Text("Save task and output")
                }
                if (saveOutput) Text("Commands and output may contain secrets. Latest 100 tasks; first 256 KiB each. Nothing runs again automatically.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Button(onClick = { model.run(model.taskCommand, model.saveTaskOutput) }, enabled = command.isNotBlank() && !model.busy && task?.running != true,
                    modifier = Modifier.fillMaxWidth().testTag("run_task")) { Text("Run task") }
                if (task?.running == true && task?.workspaceId != model.project?.id)
                    Text("A task is running in another project. Open Activity to inspect or stop it.", style = MaterialTheme.typography.bodySmall)
                task?.takeIf { it.workspaceId == model.project?.id }?.let { current ->
                    Text(current.message, color = MaterialTheme.colorScheme.primary)
                    if (current.running) TextButton(onClick = model::stopTask) { Text("Stop task") }
                    if (current.output.isNotEmpty()) OutputText(current.output, "Task output", 180)
                }
            } }
        }
    }
    if (showProjects) AlertDialog(onDismissRequest = { showProjects = false }, title = { Text("Switch project") },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            projects.forEach { project -> TextButton(onClick = { model.select(project); showProjects = false }) { Text(project.name) } }
            TextButton(onClick = { showProjects = false; prompt("Create project") }) { Text("New project") }
            TextButton(onClick = { showProjects = false; import() }) { Text("Import folder") }
        } }, confirmButton = { TextButton(onClick = { showProjects = false }) { Text("Close") } })
    if (showDrafts) AlertDialog(onDismissRequest = { showDrafts = false }, title = { Text("Unsaved drafts") },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState())) {
            model.draftPaths.forEach { path -> TextButton(onClick = { model.open(path); showDrafts = false }) { Text(path) } }
        } }, confirmButton = { TextButton(onClick = { showDrafts = false }) { Text("Close") } })
}

@Composable
private fun TaskCard(task: JournalTask, project: String, model: WorkspaceViewModel) {
    WorkspaceCard {
        Text(project, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(task.commandPreview, fontFamily = FontFamily.Monospace, maxLines = 3)
        val status = when (task.status) {
            ExecutionStatus.DRAFT -> "Did not start"
            ExecutionStatus.RUNNING -> "Running"
            ExecutionStatus.COMPLETION_UNKNOWN -> "Completion unknown · inspect before retrying"
            ExecutionStatus.SUCCEEDED -> "Succeeded · exit 0"
            ExecutionStatus.FAILED -> "Failed · exit ${task.exitCode}"
        }
        Text(status, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Medium)
        Text(DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(task.updatedAtMillis)), fontSize = 11.sp)
        Row {
            TextButton(onClick = { model.output(task.id) }, enabled = !model.busy) { Text("Read output") }
            TextButton(onClick = { model.deleteTask(task.id) }, enabled = !model.busy && task.status != ExecutionStatus.RUNNING) { Text("Delete") }
        }
    }
}

@Composable private fun WorkspaceCard(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}
@Composable private fun PageTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 32.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp, modifier = Modifier.semantics { heading() })
        Text(subtitle, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable private fun SectionTitle(title: String, subtitle: String) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, modifier = Modifier.semantics { heading() })
        Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}
@Composable private fun IconTile(kind: Int) {
    Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
        Box(Modifier.size(48.dp), contentAlignment = Alignment.Center) { WorkspaceIcon(kind, MaterialTheme.colorScheme.primary) }
    }
}
@Composable private fun ProjectRow(project: Workspace, busy: Boolean, onClick: () -> Unit) {
    Surface(onClick = onClick, enabled = !busy, shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface) {
        Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            IconTile(1)
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(project.name, fontWeight = FontWeight.Medium)
                Text(if (project.backend == BackendKind.LOCAL_MANAGED) "Local project" else "SSH workspace", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text("›", fontSize = 24.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
@Composable private fun QuickCard(title: String, subtitle: String, kind: Int, modifier: Modifier, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(22.dp), color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            WorkspaceIcon(kind, MaterialTheme.colorScheme.primary)
            Text(title, fontWeight = FontWeight.SemiBold)
            Text(subtitle, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
@Composable private fun NameDialog(title: String, dismiss: () -> Unit, confirm: (String) -> Unit) {
    var name by remember { mutableStateOf("") }
    AlertDialog(onDismissRequest = dismiss, title = { Text(title) },
        text = { OutlinedTextField(name, { if (it.length <= 120) name = it }, label = { Text(if (title == "Create project") "Project name" else "Relative path") }, singleLine = true, modifier = Modifier.testTag("name_field")) },
        confirmButton = { TextButton(onClick = { confirm(name) }, enabled = name.isNotBlank(), modifier = Modifier.testTag("confirm_name")) { Text("Continue") } },
        dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } })
}
@Composable private fun OutputText(text: String, description: String, maxHeight: Int = 240) {
    var query by remember(text) { mutableStateOf("") }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(query, { query = it }, label = { Text("Find in output") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        val shown = if (query.isEmpty()) text else text.lineSequence().filter { it.contains(query, ignoreCase = true) }.joinToString("\n").ifEmpty { "No matching lines" }
        SelectionContainer(Modifier.fillMaxWidth().heightIn(max = maxHeight.dp).verticalScroll(rememberScrollState())) {
            Text(shown.ifEmpty { "No output received" }, fontSize = 12.sp, fontFamily = FontFamily.Monospace,
                modifier = Modifier.semantics { this.contentDescription = description })
        }
    }
}
@Composable private fun WorkspaceIcon(kind: Int, color: Color) {
    Canvas(Modifier.size(24.dp)) {
        val scale = size.width / 24
        fun line(a: Float, b: Float, c: Float, d: Float) = drawLine(color, Offset(a * scale, b * scale), Offset(c * scale, d * scale), 1.7f * scale)
        when (kind) {
            0 -> { val path = Path().apply { moveTo(3*scale, 11*scale); lineTo(12*scale, 3*scale); lineTo(21*scale, 11*scale); moveTo(6*scale, 9*scale); lineTo(6*scale, 21*scale); lineTo(18*scale, 21*scale); lineTo(18*scale, 9*scale) }; drawPath(path, color, style = Stroke(1.7f*scale)) }
            1 -> { val path = Path().apply { moveTo(3*scale, 6*scale); lineTo(10*scale, 6*scale); lineTo(12*scale, 9*scale); lineTo(21*scale, 9*scale); lineTo(21*scale, 20*scale); lineTo(3*scale, 20*scale); close() }; drawPath(path, color, style = Stroke(1.7f*scale)) }
            2 -> { line(4f, 6f, 10f, 12f); line(10f, 12f, 4f, 18f); line(13f, 18f, 21f, 18f) }
            3 -> { drawCircle(color, 8.5f*scale, style = Stroke(1.7f*scale)); line(12f, 6f, 12f, 12f); line(12f, 12f, 16f, 14f) }
            4 -> { drawCircle(color, 8.5f*scale, style = Stroke(1.7f*scale)); line(7f, 12f, 10f, 15f); line(10f, 15f, 17f, 8f) }
            else -> { line(5f, 3f, 5f, 21f); line(5f, 21f, 19f, 21f); line(19f, 21f, 19f, 3f); line(19f, 3f, 5f, 3f); line(9f, 9f, 15f, 9f); line(9f, 14f, 15f, 14f) }
        }
    }
}
