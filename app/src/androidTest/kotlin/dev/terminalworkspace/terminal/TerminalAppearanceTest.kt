package dev.terminalworkspace.terminal

import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.terminalworkspace.theme.TerminalWorkspaceTheme
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Checks actual JNI-rendered cells, not merely the Compose surface behind them. */
@RunWith(AndroidJUnit4::class)
class TerminalAppearanceTest {
    @get:Rule val compose = createComposeRule()

    @Test fun nativeCellsUseWhiteGreenAndDistinctErrorsAfterSessionReplacement() {
        lateinit var state: TerminalSessionState
        compose.runOnUiThread { state = TerminalSessionState({}, { _, _, _, _ -> }) }
        try {
            compose.setContent {
                TerminalWorkspaceTheme(terminal = true) {
                    TerminalPane(state, Modifier.size(300.dp, 200.dp).testTag("appearance_terminal"),
                        keyboardEnabled = false, showSoftKeyboard = false)
                }
            }
            compose.waitForIdle()
            showAndCheck(state)
            // No producer is attached in this renderer test, so replacement is safe.
            runBlocking { state.reset() }
            compose.waitForIdle()
            showAndCheck(state)
        } finally {
            compose.runOnUiThread { state.close() }
        }
    }

    private fun showAndCheck(state: TerminalSessionState) {
        runBlocking {
            state.writeReceived("Forest green output\r\n\u001b[31mError output\u001b[0m\r\n".toByteArray())
        }
        compose.waitUntil(15_000) {
            val pixels = compose.onNodeWithTag("appearance_terminal").captureToImage().toPixelMap()
            var white = 0; var green = 0; var red = 0
            for (y in 0 until pixels.height) for (x in 0 until pixels.width) {
                val c = pixels[x, y]
                if (c.red > .97f && c.green > .97f && c.blue > .97f) white++
                if (c.green > .18f && c.green > c.red * 1.5f && c.green > c.blue * 1.3f) green++
                if (c.red > .4f && c.red > c.green * 1.5f && c.red > c.blue * 1.5f) red++
            }
            white > pixels.width * pixels.height * .9f && green > 20 && red > 20
        }
    }
}
