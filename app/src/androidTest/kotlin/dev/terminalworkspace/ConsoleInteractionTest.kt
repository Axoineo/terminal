package dev.terminalworkspace

import android.graphics.Rect
import android.util.DisplayMetrics
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Exercises the real Android input connection and local process, rather than merely launching UI. */
@RunWith(AndroidJUnit4::class)
class ConsoleInteractionTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun keyboardReopensAndLocalCommandsExecuteBeforeAndAfterRotation() {
        compose.onNodeWithTag("tab_terminal").performClick()
        val model = currentModel()
        await { model.destination == ConsoleDestination.LOCAL && model.connected }
        compose.onNodeWithTag("keyboard_button").assertIsDisplayed().performClick()
        await { findInputView(compose.activity.window.decorView)?.hasFocus() == true }
        assertKeyboardControlsAboveIme()
        onMain {
            WindowCompat.getInsetsController(compose.activity.window, compose.activity.window.decorView)
                .hide(WindowInsetsCompat.Type.ime())
        }
        await { !isImeVisible() }
        compose.onNodeWithTag("keyboard_button").performClick()
        assertKeyboardControlsAboveIme()
        executeAndObserve(model, "before-${UUID.randomUUID()}")
        compose.activityRule.scenario.recreate()
        assertSame(model, currentModel())
        await { model.connected }
        compose.onNodeWithTag("keyboard_button").assertIsDisplayed().performClick()
        assertKeyboardControlsAboveIme()
        executeAndObserve(model, "after-${UUID.randomUUID()}")
    }

    @Test fun sshFormAcceptsExactInputAndNoticesCanBeOpenedAndClosed() {
        compose.onNodeWithTag("tab_terminal").performClick()
        val model = currentModel()
        await { model.connected }
        compose.onNodeWithTag("destination_ssh").performClick()
        compose.onNodeWithTag("confirm_destination_switch").performClick()
        await { model.destination == ConsoleDestination.SSH && !model.busy }
        compose.onNodeWithTag("host_field").assertIsDisplayed().performTextInput("SERVER.example")
        compose.onNodeWithTag("username_field").performTextInput("test-user")
        compose.onNodeWithTag("port_field").performTextReplacement("2222")
        onMain {
            assertEquals("SERVER.example", model.host)
            assertEquals("test-user", model.username)
            assertEquals("2222", model.port)
        }
        compose.onNodeWithTag("connection_help").performScrollTo().performClick()
        compose.onNodeWithText("Server is on my LAN or VPN").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("overflow_button").performClick()
        compose.onNodeWithText("Notices").performClick()
        compose.onNodeWithText("Third-party notices").assertIsDisplayed()
        compose.onNodeWithText("Close").assertIsDisplayed().performClick()
        compose.onNodeWithTag("host_field").performScrollTo().assertIsDisplayed()
    }

    private fun executeAndObserve(model: SshConsoleViewModel, marker: String) {
        // The echoed command contains separate format arguments, never the completed expected URL.
        // Finding this exact URL therefore proves shell execution, not simply PTY input echo.
        val token = marker.takeLast(8)
        val expected = "https://t.invalid/$token"
        val command = "printf 'https://%s.invalid/%s\\n' t '$token'"
        onMain {
            val inputView = findInputView(compose.activity.window.decorView)
            assertNotNull("A connected terminal must provide its actual Android input view", inputView)
            assertTrue(inputView!!.requestFocus())
            val connection = inputView.onCreateInputConnection(EditorInfo())
            assertNotNull("The terminal must expose an InputConnection", connection)
            assertTrue(connection!!.commitText(command, 1))
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
            connection.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
        }
        await {
            model.terminal.engine?.emulator?.getUrls()?.any { it.url == expected } == true
        }
    }

    private fun assertKeyboardControlsAboveIme() {
        await { isImeVisible() }
        // Compose's assertIsDisplayed does not account for a different window (the IME)
        // covering a node. Compare the control's physical bounds with the unobscured frame.
        // This also exercises API 26, where an unspecified soft-input mode allowed overlap.
        compose.waitUntil(timeoutMillis = 20_000) {
            val bounds = compose.onNodeWithTag("keyboard_button").fetchSemanticsNode().boundsInWindow
            onMain {
                val decor = compose.activity.window.decorView.rootView
                val visible = Rect()
                decor.getWindowVisibleDisplayFrame(visible)
                val windowOrigin = IntArray(2)
                decor.getLocationOnScreen(windowOrigin)
                bounds.width > 0f && bounds.height > 0f &&
                    bounds.top + windowOrigin[1] >= visible.top - 1f &&
                    bounds.bottom + windowOrigin[1] <= visible.bottom + 1f &&
                    bounds.left + windowOrigin[0] >= visible.left - 1f &&
                    bounds.right + windowOrigin[0] <= visible.right + 1f
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun isImeVisible(): Boolean {
        val decor = compose.activity.window.decorView.rootView
        if (ViewCompat.getRootWindowInsets(decor)?.isVisible(WindowInsetsCompat.Type.ime()) == true) return true
        // Older devices do not always expose IME insets. In this full-screen emulator test,
        // a focused editor plus a visible-frame reduction greater than system bars is the
        // legacy fallback; physical display metrics stay unchanged when adjustResize applies.
        val visible = Rect()
        decor.getWindowVisibleDisplayFrame(visible)
        val display = DisplayMetrics()
        compose.activity.windowManager.defaultDisplay.getRealMetrics(display)
        return findInputView(decor)?.hasFocus() == true &&
            display.heightPixels - visible.bottom > 100f * display.density
    }

    private fun currentModel(): SshConsoleViewModel {
        // Activity.onCreate schedules the first composition; wait until it creates this model
        // before looking it up through the default provider (which cannot construct its arguments).
        compose.waitForIdle()
        return onMain { ViewModelProvider(compose.activity)[SshConsoleViewModel::class.java] }
    }

    private fun await(condition: () -> Boolean) {
        compose.waitUntil(timeoutMillis = 90_000) { onMain(condition) }
    }

    private fun <T> onMain(action: () -> T): T {
        val value = AtomicReference<T>()
        val failure = AtomicReference<Throwable?>()
        InstrumentationRegistry.getInstrumentation().runOnMainSync {
            try { value.set(action()) } catch (error: Throwable) { failure.set(error) }
        }
        failure.get()?.let { throw it }
        return value.get()
    }

    private fun findInputView(view: View): View? {
        if (view.javaClass.name == "org.connectbot.terminal.ImeInputView") return view
        if (view is ViewGroup) for (index in 0 until view.childCount) {
            findInputView(view.getChildAt(index))?.let { return it }
        }
        return null
    }
}
