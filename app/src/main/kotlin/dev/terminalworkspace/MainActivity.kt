package dev.terminalworkspace

import android.Manifest
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.terminalworkspace.core.model.SavedSessionOutput
import dev.terminalworkspace.terminal.TerminalPane
import dev.terminalworkspace.terminal.TerminalSessionState
import dev.terminalworkspace.theme.TerminalPalette
import dev.terminalworkspace.theme.TerminalWorkspaceTheme
import androidx.compose.ui.res.painterResource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.connectbot.terminal.VTermKey

private data class PasteReview(val text: String, val attemptId: Long, val destination: ConsoleDestination)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val container = (application as TerminalWorkspaceApplication).container
        setContent {
            TerminalWorkspaceTheme {
                val model: SshConsoleViewModel = viewModel(factory = viewModelFactory {
                    initializer { SshConsoleViewModel(container.sessionHistory, container.knownHostsFile, container.localHome, container::prepareLocalEnvironment) }
                })
                val workspace: WorkspaceViewModel = viewModel(factory = viewModelFactory {
                    initializer { WorkspaceViewModel(application, container) }
                })
                WorkspaceScreen(workspace, model, container)
            }
        }
    }
}

@Composable
internal fun ConsoleScreen(model: SshConsoleViewModel) {
    val context = LocalContext.current
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val sessions by model.savedSessions.collectAsStateWithLifecycle()
    var overflow by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showNotices by remember { mutableStateOf(false) }
    var showLocalHelp by remember { mutableStateOf(false) }
    var switchTo by remember { mutableStateOf<ConsoleDestination?>(null) }
    var pastePreview by remember { mutableStateOf<PasteReview?>(null) }
    var terminalVisible by rememberSaveable { mutableStateOf(model.connected) }
    var observedAttempt by rememberSaveable { mutableStateOf(model.connectionAttemptId) }
    var observedDestination by rememberSaveable { mutableStateOf(model.destination.name) }
    var inputFocusRequest by remember { mutableStateOf(0) }
    var imeVisible by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        if (model.destination == ConsoleDestination.LOCAL && model.connectionAttemptId == 0L) model.startLocal()
    }
    LaunchedEffect(model.destination, model.connectionAttemptId, model.connected) {
        if (observedAttempt != model.connectionAttemptId || observedDestination != model.destination.name) {
            terminalVisible = false
            observedAttempt = model.connectionAttemptId
            observedDestination = model.destination.name
        }
        if (model.connected) terminalVisible = true
        if (model.connectionAttemptId == 0L) terminalVisible = false
        pastePreview = null
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) model.connect() else model.permissionDenied()
    }
    val connect: () -> Unit = {
        focus.clearFocus(force = true)
        keyboard?.hide()
        val needsLocal = model.localNetwork || looksLocal(model.host)
        if (Build.VERSION.SDK_INT >= 37 && needsLocal &&
            context.checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) != PackageManager.PERMISSION_GRANTED
        ) permission.launch(Manifest.permission.ACCESS_LOCAL_NETWORK)
        else model.connect()
    }
    val requestPaste: () -> Unit = {
        if (model.connected) {
            val text = runCatching {
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                // Deliberate plain-text access only; no URI coercion or external intents.
                item?.text?.let { raw ->
                    var end = minOf(raw.length, 16_384)
                    if (end > 0 && Character.isHighSurrogate(raw[end - 1])) end--
                    raw.subSequence(0, end).toString()
                }
            }.getOrNull()
            if (text != null) pastePreview = PasteReview(text, model.connectionAttemptId, model.destination)
        }
    }
    val chooseDestination: (ConsoleDestination) -> Unit = { destination ->
        if (destination != model.destination) {
            if (model.busy || model.connected) switchTo = destination
            else { pastePreview = null; terminalVisible = false; model.selectDestination(destination) }
        }
    }
    Scaffold(Modifier.fillMaxSize().imePadding(), containerColor = TerminalPalette.Background,
        contentWindowInsets = androidx.compose.foundation.layout.WindowInsets(0, 0, 0, 0)) { insets ->
        Column(Modifier.fillMaxSize().padding(insets)) {
            Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 6.dp, top = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Image(painterResource(R.drawable.ic_brand_mark), contentDescription = null, modifier = Modifier.size(28.dp))
                androidx.compose.foundation.layout.Spacer(Modifier.width(10.dp))
                Text(stringResource(R.string.app_name), style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f).semantics { heading() })
                if (terminalVisible && (model.busy || model.connected)) {
                    TextButton(onClick = { pastePreview = null; model.disconnect() }) { Text("Stop") }
                }
                Box {
                    TextButton(onClick = { overflow = true }, modifier = Modifier.testTag("overflow_button")
                        .semantics { contentDescription = "More options" }) { Text("⋮", fontSize = 24.sp) }
                    DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                        DropdownMenuItem(text = { Text("Saved SSH output") }, onClick = { overflow = false; showHistory = true })
                        DropdownMenuItem(text = { Text("Local shell help") }, onClick = { overflow = false; showLocalHelp = true })
                        DropdownMenuItem(text = { Text("Notices") }, onClick = { overflow = false; showNotices = true })
                    }
                }
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = model.destination == ConsoleDestination.LOCAL,
                    onClick = { chooseDestination(ConsoleDestination.LOCAL) }, label = { Text("Local shell") },
                    modifier = Modifier.weight(1f).testTag("destination_local"))
                FilterChip(selected = model.destination == ConsoleDestination.SSH,
                    onClick = { chooseDestination(ConsoleDestination.SSH) }, label = { Text("SSH") },
                    modifier = Modifier.weight(1f).testTag("destination_ssh"))
            }
            Surface(color = TerminalPalette.Panel, contentColor = TerminalPalette.Foreground) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (model.busy && !model.connected) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Text(model.message, style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f).heightIn(max = 90.dp).verticalScroll(rememberScrollState())
                            .testTag("session_status").semantics { liveRegion = LiveRegionMode.Polite })
                }
            }
            Box(Modifier.fillMaxWidth().weight(1f).background(TerminalPalette.Terminal)) {
                // The ViewModel retains the engine and consumes output. Mount its Android input
                // view only when the terminal is shown: a hidden editor can steal form focus and
                // otherwise gets created while keyboard input is disabled during connection setup.
                if (terminalVisible) {
                    TerminalPane(model.terminal, Modifier.fillMaxSize().testTag("terminal_surface"),
                        keyboardEnabled = model.connected,
                        showSoftKeyboard = model.connected,
                        onPasteRequest = requestPaste, inputFocusRequest = inputFocusRequest,
                        onImeVisibilityChanged = { imeVisible = it })
                } else {
                    Surface(Modifier.fillMaxSize(), color = TerminalPalette.Background, contentColor = TerminalPalette.Foreground) {
                        if (model.destination == ConsoleDestination.SSH) SshConnectionForm(model, connect)
                        else LocalStartScreen(model.busy, { model.startLocal() }, model::disconnect) { showLocalHelp = true }
                    }
                }
            }
            if (terminalVisible) {
                Surface(color = TerminalPalette.Panel, contentColor = TerminalPalette.Foreground) {
                    Column {
                        if (!model.connected) {
                            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text("Session ended · output stays here", style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                                TextButton(onClick = {
                                    terminalVisible = false
                                    if (model.destination == ConsoleDestination.LOCAL) model.startLocal()
                                }, enabled = !model.busy) {
                                    Text(if (model.destination == ConsoleDestination.LOCAL) "New shell" else "Connection")
                                }
                            }
                        } else {
                            if (!imeVisible) Text("Tap the terminal or Keyboard to type", style = MaterialTheme.typography.labelSmall,
                                color = TerminalPalette.Muted, modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(2.dp), verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { inputFocusRequest++ }, modifier = Modifier.testTag("keyboard_button")) { Text("Keyboard") }
                                TextButton(onClick = requestPaste) { Text("Paste…") }
                                TextButton(onClick = model.terminal::sendControlC) { Text("Ctrl-C") }
                                TerminalKey("Esc", "Escape") { model.terminal.sendKey(VTermKey.ESCAPE) }
                                TerminalKey("Tab", "Tab") { model.terminal.sendTab() }
                                TerminalKey("↑", "Up arrow") { model.terminal.sendKey(VTermKey.UP) }
                                TerminalKey("↓", "Down arrow") { model.terminal.sendKey(VTermKey.DOWN) }
                                TerminalKey("←", "Left arrow") { model.terminal.sendKey(VTermKey.LEFT) }
                                TerminalKey("→", "Right arrow") { model.terminal.sendKey(VTermKey.RIGHT) }
                                TerminalKey("Enter", "Enter key", "input_key_enter") { model.terminal.sendKey(VTermKey.ENTER) }
                            }
                        }
                        Text(if (model.destination == ConsoleDestination.LOCAL) "Local session · output is not recorded" else model.recordingMessage,
                            style = MaterialTheme.typography.labelSmall, color = TerminalPalette.Muted,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
                    }
                }
            }
        }
    }
    switchTo?.let { destination ->
        AlertDialog(onDismissRequest = { switchTo = null }, title = { Text("Switch terminal?") },
            text = { Text("This ends the current ${if (model.destination == ConsoleDestination.LOCAL) "local shell" else "SSH connection"}. Existing output is not sent to the new destination.") },
            confirmButton = { TextButton(onClick = {
                switchTo = null; pastePreview = null; terminalVisible = false; model.selectDestination(destination)
            }, modifier = Modifier.testTag("confirm_destination_switch")) { Text("Switch") } },
            dismissButton = { TextButton(onClick = { switchTo = null }) { Text("Cancel") } })
    }
    model.trustPrompt?.let { prompt ->
        AlertDialog(onDismissRequest = { model.approveHost(false) }, title = { Text("Verify this server") },
            text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${prompt.host}:${prompt.port}\nKey type: ${prompt.algorithm}")
                SelectionContainer { Text(prompt.fingerprintSha256) }
                Text("Compare this fingerprint with a trusted source. Approval pins this key on this device; changed keys are blocked.")
            } }, confirmButton = { TextButton(onClick = { model.approveHost(true) }) { Text("Trust and connect") } },
            dismissButton = { TextButton(onClick = { model.approveHost(false) }) { Text("Cancel") } })
    }
    pastePreview?.takeIf { model.connected && it.attemptId == model.connectionAttemptId && it.destination == model.destination }?.let { review ->
        AlertDialog(onDismissRequest = { pastePreview = null }, title = { Text("Review paste") },
            text = { Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Newlines can execute commands. Up to 16,384 characters are shown and sent.")
                SelectionContainer { Text(review.text) }
            } }, confirmButton = { TextButton(onClick = {
                if (model.connected && review.attemptId == model.connectionAttemptId && review.destination == model.destination) model.terminal.paste(review.text)
                pastePreview = null
            }) { Text(if (review.destination == ConsoleDestination.LOCAL) "Paste to shell" else "Paste to server") } },
            dismissButton = { TextButton(onClick = { pastePreview = null }) { Text("Cancel") } })
    }
    if (showLocalHelp) AlertDialog(onDismissRequest = { showLocalHelp = false }, title = { Text("Local terminal") },
        text = { Column(Modifier.heightIn(max = 360.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (model.hasCommandEnvironment) {
                Text("Run commands on this device. Use pkg update, then pkg list-all to see packages or pkg install python to install Python.")
                Text("Bash and basic commands work offline. Optional packages download over the internet when requested. Your files stay in HOME, separate from the installed tools.")
            } else {
                Text("Run Android shell commands such as pwd, ls, echo, and toybox on this device. No SSH server is needed.")
                Text("This build uses Android’s existing tools. A package installer and Python are not included.")
            }
            Text("Commands use this app’s private files and Android permissions. Root access is not provided.")
            Text("Local sessions are not recorded. Stopping the shell or Android stopping the app ends the local process.")
        } }, confirmButton = { TextButton(onClick = { showLocalHelp = false }) { Text("Close") } })
    if (showHistory) AlertDialog(onDismissRequest = { showHistory = false }, title = { Text("Saved SSH output") },
        text = { Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (sessions.isEmpty()) Text("No saved output. Enable Save output before an SSH connection.")
            sessions.forEach { session ->
                Text("${session.username}@${session.host}:${session.port}")
                Text("${session.state} · ${session.outputBytes} bytes${if (session.truncated) " · truncated" else ""}",
                    style = MaterialTheme.typography.bodySmall, color = TerminalPalette.Muted)
                Row {
                    TextButton(onClick = { model.openHistory(session.id); showHistory = false }) { Text("View") }
                    TextButton(onClick = { model.deleteHistory(session.id) }) { Text("Delete") }
                }
            }
        } }, confirmButton = { TextButton(onClick = { showHistory = false }) { Text("Close") } })
    model.selectedHistory?.let { HistoryViewer(it, model::closeHistory) }
    if (showNotices) ThirdPartyNotices { showNotices = false }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SshConnectionForm(model: SshConsoleViewModel, connect: () -> Unit) {
    var helpExpanded by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("SSH connection", style = MaterialTheme.typography.titleLarge, modifier = Modifier.semantics { heading() })
        Text("Connect to a server you can access.", style = MaterialTheme.typography.bodySmall, color = TerminalPalette.Muted)
        OutlinedTextField(model.host, { if (it.length <= 253) model.host = it }, enabled = !model.busy,
            label = { Text("Hostname or IP address") }, singleLine = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
            modifier = Modifier.fillMaxWidth().testTag("host_field"))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(model.username, { if (it.length <= 128) model.username = it }, enabled = !model.busy,
                label = { Text("Username") }, singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
                    keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Next),
                modifier = Modifier.weight(2f).testTag("username_field"))
            OutlinedTextField(model.port, { if (it.length <= 5 && it.all { char -> char in '0'..'9' }) model.port = it },
                enabled = !model.busy, label = { Text("Port") }, singleLine = true,
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Number,
                    imeAction = ImeAction.Next), modifier = Modifier.weight(1f).testTag("port_field"))
        }
        OutlinedSecureTextField(state = model.password, enabled = !model.busy, label = { Text("Password") },
            textObfuscationMode = TextObfuscationMode.Hidden,
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
            modifier = Modifier.fillMaxWidth().testTag("password_field"))
        LabeledCheckbox("Save output", "First 256 KiB received; latest 20 SSH sessions.", model.recordOutput, !model.busy) { model.recordOutput = it }
        Button(onClick = connect, enabled = !model.busy && model.host.isNotBlank() && model.username.isNotBlank(),
            modifier = Modifier.fillMaxWidth().testTag("connect_button")) { Text(if (model.busy) "Connecting…" else "Connect") }
        if (model.busy) TextButton(onClick = model::disconnect, modifier = Modifier.fillMaxWidth()) { Text("Cancel connection") }
        TextButton(onClick = { helpExpanded = !helpExpanded }, modifier = Modifier.testTag("connection_help")) {
            Text(if (helpExpanded) "Hide connection help" else "Connection help")
        }
        if (helpExpanded) {
            LabeledCheckbox("Server is on my LAN or VPN", "Request local-network access when required.", model.localNetwork, !model.busy) { model.localNetwork = it }
            Text("Password login only. Use a server with strict key exchange and an ECDSA or RSA-SHA2 host key. Verify its fingerprint before trusting it.",
                style = MaterialTheme.typography.bodySmall, color = TerminalPalette.Muted)
            Text("Saved output can contain secrets echoed by the server. Recording starts off; passwords and typed input are not recorded separately. Backups are disabled. Output not yet saved can be lost when the app stops.",
                style = MaterialTheme.typography.bodySmall, color = TerminalPalette.Muted)
        }
    }
}

@Composable
private fun LabeledCheckbox(title: String, detail: String, checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().toggleable(value = checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChange)
        .padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(checked = checked, onCheckedChange = null, enabled = enabled)
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium)
            Text(detail, style = MaterialTheme.typography.bodySmall, color = TerminalPalette.Muted)
        }
    }
}

@Composable
private fun LocalStartScreen(busy: Boolean, start: () -> Unit, stop: () -> Unit, help: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(if (busy) "Starting local terminal…" else "Local terminal", style = MaterialTheme.typography.titleLarge)
        Text("Run commands on this device. No server needed.", color = TerminalPalette.Muted, modifier = Modifier.padding(vertical = 12.dp))
        if (busy) {
            CircularProgressIndicator(Modifier.padding(12.dp))
            TextButton(onClick = stop) { Text("Cancel") }
        } else Button(onClick = start, modifier = Modifier.testTag("local_start_button")) { Text("Start local terminal") }
        TextButton(onClick = help) { Text("What can I run?") }
    }
}

@Composable
private fun TerminalKey(label: String, description: String, tag: String = "", onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = Modifier.testTag(tag).semantics { contentDescription = description }) { Text(label) }
}

@Composable
private fun ThirdPartyNotices(onClose: () -> Unit) {
    val context = LocalContext.current
    var notices by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(context) {
        notices = withContext(Dispatchers.IO) {
            runCatching {
                val files = context.assets.list("third_party").orEmpty().filter { it.endsWith(".txt") }
                    .sortedWith(compareBy<String> { it != "THIRD_PARTY_NOTICES.txt" }.thenBy { it })
                files.joinToString("\n\n━━━━━━━━━━━━━━━━━━━━\n\n") { file ->
                    "$file\n\n" + context.assets.open("third_party/$file").bufferedReader().use { it.readText() }
                }.ifEmpty { "No notices are packaged in this build." }
            }.getOrElse { "The packaged notices could not be loaded." }
        }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = TerminalPalette.Panel, contentColor = TerminalPalette.Foreground) {
            Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Third-party notices", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onClose) { Text("Close", color = TerminalPalette.Accent) }
                SelectionContainer(Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState())) {
                    Text(notices ?: "Loading packaged notices…", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

@Composable
internal fun HistoryViewer(output: SavedSessionOutput, onClose: () -> Unit) {
    val terminal = remember(output.session.id) { TerminalSessionState({}, { _, _, _, _ -> }) }
    LaunchedEffect(terminal) { terminal.writeReceived(output.receivedBytes) }
    DisposableEffect(terminal) { onDispose { terminal.close() } }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = TerminalPalette.Panel, contentColor = TerminalPalette.Foreground) {
            Column(Modifier.fillMaxSize()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Saved received output · read only", style = MaterialTheme.typography.titleMedium)
                    Text("${output.session.username}@${output.session.host}:${output.session.port}")
                    Text("${output.session.state}. Command outcomes are not recorded.${if (output.session.truncated) " Only the first 256 KiB is available." else ""}",
                        style = MaterialTheme.typography.bodySmall, color = TerminalPalette.Muted)
                    TextButton(onClick = onClose) { Text("Close", color = TerminalPalette.Accent) }
                }
                TerminalPane(terminal, Modifier.fillMaxWidth().weight(1f), keyboardEnabled = false, showSoftKeyboard = false)
            }
        }
    }
}

/** Permission hint only; no DNS lookup or scanning. */
private fun looksLocal(host: String): Boolean {
    val value = host.lowercase().trim()
    val ipv4 = value.split('.').mapNotNull { it.toIntOrNull() }
    return !value.contains('.') && !value.contains(':') || value.endsWith(".local") ||
        value.startsWith("fc") && value.contains(':') || value.startsWith("fd") && value.contains(':') ||
        value.startsWith("fe80:") || ipv4.size == 4 && (ipv4[0] == 10 ||
        ipv4[0] == 192 && ipv4[1] == 168 || ipv4[0] == 172 && ipv4[1] in 16..31 ||
        ipv4[0] == 169 && ipv4[1] == 254)
}
