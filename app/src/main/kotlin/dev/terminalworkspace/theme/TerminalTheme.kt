package dev.terminalworkspace.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object TerminalPalette {
    val Background = Color(0xFFFFFFFF)
    val Terminal = Color(0xFFFFFFFF)
    val Panel = Color(0xFFF2F6F2)
    val Outline = Color(0xFFD9E3DA)
    val Foreground = Color(0xFF155D3B)
    val Muted = Color(0xFF52665B)
    val Accent = Color(0xFF176B45)
    val Selection = Color(0xFFE4F0E5)

    // A light-terminal palette: ordinary output stays forest green, while
    // indexed errors, links and warnings keep their distinct, readable hues.
    // Explicit application RGB colors remain under the program's control.
    fun ansiColors() = intArrayOf(
        0xFF000000.toInt(), 0xFFA52A34.toInt(), 0xFF008848.toInt(), 0xFF795C12.toInt(),
        0xFF285BA0.toInt(), 0xFF79418D.toInt(), 0xFF176B75.toInt(), 0xFF52635A.toInt(),
        0xFF5D6B62.toInt(), 0xFFB42332.toInt(), 0xFF187444.toInt(), 0xFF805E09.toInt(),
        0xFF225FAF.toInt(), 0xFF982B80.toInt(), 0xFF0F6D77.toInt(), 0xFF293F32.toInt(),
    )
}

private val ConsoleColors = lightColorScheme(
    primary = TerminalPalette.Accent,
    onPrimary = Color.White,
    primaryContainer = TerminalPalette.Selection,
    onPrimaryContainer = TerminalPalette.Foreground,
    secondary = TerminalPalette.Muted,
    onSecondary = Color.White,
    secondaryContainer = TerminalPalette.Selection,
    onSecondaryContainer = TerminalPalette.Foreground,
    background = TerminalPalette.Background,
    onBackground = TerminalPalette.Foreground,
    surface = TerminalPalette.Background,
    onSurface = TerminalPalette.Foreground,
    surfaceContainer = TerminalPalette.Panel,
    surfaceVariant = TerminalPalette.Panel,
    onSurfaceVariant = TerminalPalette.Muted,
    outline = TerminalPalette.Outline,
    outlineVariant = TerminalPalette.Outline,
    error = Color(0xFFAA2834),
    onError = Color.White,
    errorContainer = Color(0xFFFCE9EA),
    onErrorContainer = Color(0xFF7B1420),
)

@Composable
fun TerminalWorkspaceTheme(terminal: Boolean = false, content: @Composable () -> Unit) {
    val workspaceColors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFF9CD4B1), onPrimary = Color(0xFF103D28),
        primaryContainer = Color(0xFF203E2E), onPrimaryContainer = Color(0xFFD3EEDA),
        secondaryContainer = Color(0xFF243E30), onSecondaryContainer = Color(0xFFD3EEDA),
        background = Color(0xFF111813), surface = Color(0xFF1A241D),
        surfaceContainer = Color(0xFF243027), onBackground = Color(0xFFF1F5EE), onSurface = Color(0xFFF1F5EE),
        onSurfaceVariant = Color(0xFFB9C6BB), outlineVariant = Color(0xFF334538),
    ) else lightColorScheme(
        primary = Color(0xFF176B45), onPrimary = Color.White, primaryContainer = Color(0xFFE8F1E6),
        onPrimaryContainer = Color(0xFF214C32), secondaryContainer = Color(0xFFE8F1E6),
        onSecondaryContainer = Color(0xFF214C32),
        background = Color(0xFFF6F8F4), onBackground = Color(0xFF203329),
        surface = Color.White, onSurface = Color(0xFF203329),
        surfaceContainer = Color(0xFFEDF2E9), onSurfaceVariant = Color(0xFF59685E),
        outline = Color(0xFF809285), outlineVariant = Color(0xFFDFE7DD),
    )
    MaterialTheme(colorScheme = if (terminal) ConsoleColors else workspaceColors,
        shapes = Shapes(small = RoundedCornerShape(12.dp), medium = RoundedCornerShape(16.dp),
            large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(30.dp)), content = content)
}
