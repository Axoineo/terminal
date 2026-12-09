package dev.terminalworkspace

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import dev.terminalworkspace.core.model.ExecutionStatus
import org.junit.Rule
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WorkspaceInteractionTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun projectTerminalUsesTheProjectAfterAnSshAuthenticationFailure() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("sshFixture") == "true")
        if (android.os.Build.VERSION.SDK_INT >= 37) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            instrumentation.uiAutomation.grantRuntimePermission(instrumentation.targetContext.packageName,
                android.Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        val model = ViewModelProvider(compose.activity)[WorkspaceViewModel::class.java]
        val console = ViewModelProvider(compose.activity)[SshConsoleViewModel::class.java]
        val name = "Directory-${UUID.randomUUID().toString().take(8)}"
        val filename = "cwd-${UUID.randomUUID().toString().take(8)}.txt"
        compose.onNodeWithTag("tab_projects").performClick()
        compose.runOnIdle { model.create(name) }
        compose.waitUntil(15_000) { model.project?.name == name && !model.busy }
        compose.runOnIdle { model.newEntry(filename, false) }
        compose.waitUntil(15_000) { model.document?.path == filename && !model.busy }
        compose.runOnIdle { model.closeEditor() }
        compose.waitUntil(10_000) { model.document == null && !model.busy }
        compose.runOnIdle {
            console.selectDestination(ConsoleDestination.SSH)
            console.host = "10.0.2.2"; console.port = "22222"; console.username = "fixture"
            console.password.edit { replace(0, length, "wrong-fixture-password") }
            console.connect()
        }
        compose.waitUntil(30_000) { console.trustPrompt != null || !console.busy }
        compose.runOnIdle { if (console.trustPrompt != null) console.approveHost(true) }
        compose.waitUntil(30_000) { !console.busy && !console.connected && console.message.contains("authentication", ignoreCase = true) }
        compose.onNodeWithTag("project_terminal").performClick()
        compose.waitUntil(90_000) { console.destination == ConsoleDestination.LOCAL && console.connected }
        compose.onNodeWithTag("terminal_surface").assertIsDisplayed()
        val token = UUID.randomUUID().toString().take(8)
        val expected = "https://t.invalid/$token"
        compose.runOnIdle {
            console.terminal.paste("test -f '$filename' && printf 'https://%s.invalid/%s\\n' t '$token'")
            console.terminal.sendKey(org.connectbot.terminal.VTermKey.ENTER)
        }
        compose.waitUntil(20_000) {
            var found = false
            compose.runOnUiThread { found = console.terminal.engine?.emulator?.getUrls()?.any { it.url == expected } == true }
            found
        }
    }

    @Test fun editedProjectFileIsTheFileUsedByCommandsAndSurvivesRotation() {
        val name = "Workspace-${UUID.randomUUID().toString().take(8)}"
        compose.onNodeWithTag("tab_projects").performClick()
        compose.onNodeWithTag("create_project").performClick()
        compose.onNodeWithTag("name_field").performTextInput(name)
        compose.onNodeWithTag("confirm_name").performClick()
        val model = ViewModelProvider(compose.activity)[WorkspaceViewModel::class.java]
        compose.waitUntil(15_000) { model.project?.name == name && !model.busy }
        compose.onNodeWithTag("new_file").performClick()
        compose.onNodeWithTag("name_field").performTextInput("hello.txt")
        compose.onNodeWithTag("confirm_name").performClick()
        compose.waitUntil(15_000) { model.document?.path == "hello.txt" && !model.busy }
        compose.onNodeWithTag("project_editor").performTextInput("shared-working-copy-$name")
        compose.onNodeWithTag("save_file").performClick()
        compose.waitUntil(15_000) { !model.dirty && !model.busy }
        compose.onNodeWithText("Files").performClick()
        compose.waitUntil(10_000) { model.document == null && !model.busy }
        compose.onNodeWithTag("task_command").performScrollTo().performTextInput("cat hello.txt")
        compose.onNodeWithTag("run_task").performScrollTo().performClick()
        compose.waitUntil(90_000) { model.task.value?.let { !it.running && "shared-working-copy-$name" in it.output && "Exited 0" in it.message } == true }
        compose.activityRule.scenario.recreate()
        compose.onNodeWithTag("project_title").assertIsDisplayed()
        compose.onNodeWithTag("task_command").performScrollTo().assertTextContains("cat hello.txt")
        assertEquals(name, ViewModelProvider(compose.activity)[WorkspaceViewModel::class.java].project?.name)
    }

    @Test fun optedInTaskSavesRealFailureOutputAndCanBeDeleted() {
        val model = ViewModelProvider(compose.activity)[WorkspaceViewModel::class.java]
        val name = "Evidence-${UUID.randomUUID().toString().take(8)}"
        compose.runOnIdle { model.create(name) }
        compose.waitUntil(15_000) { model.project?.name == name && !model.busy }
        val marker = "persisted-${UUID.randomUUID()}"
        compose.runOnIdle { model.run("printf '%s\\n' '$marker'; exit 7", true) }
        compose.waitUntil(90_000) { model.task.value?.let { !it.running && it.message.startsWith("Exited 7") } == true }
        val id = model.task.value!!.id
        assertEquals(model.project!!.id, model.task.value!!.workspaceId)
        compose.waitUntil(15_000) { model.tasks.value.any { it.id == id && it.status == ExecutionStatus.FAILED && it.exitCode == 7 } }
        compose.runOnIdle { model.output(id) }
        compose.waitUntil(15_000) { model.savedOutput?.contains(marker) == true && !model.busy }
        compose.activityRule.scenario.recreate()
        assertEquals(7, ViewModelProvider(compose.activity)[WorkspaceViewModel::class.java].tasks.value.first { it.id == id }.exitCode)
        compose.runOnIdle { model.closeOutput(); model.deleteTask(id) }
        compose.waitUntil(15_000) { model.tasks.value.none { it.id == id } && !model.busy }
        val app = compose.activity.application as TerminalWorkspaceApplication
        assertFalse(app.filesDir.resolve("task-output/${id.value}").exists())
        assertNull(model.task.value)
    }
}
