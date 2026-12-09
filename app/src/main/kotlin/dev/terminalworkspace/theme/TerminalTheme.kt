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
    val Background = Color(0xFF0B1017)
    val Terminal = Color(0xFF0B1017)
    val Panel = Color(0xFF141D28)
    val Outline = Color(0xFF344354)
    val Foreground = Color(0xFFE3EBF4)
    val Muted = Color(0xFFA3B3C4)
    val Accent = Color(0xFF80B5FF)
}

private val ConsoleColors = darkColorScheme(
    primary = TerminalPalette.Accent,
    onPrimary = Color(0xFF003064),
    primaryContainer = Color(0xFF173A63),
    onPrimaryContainer = Color(0xFFD6E6FF),
    secondary = Color(0xFFAAC8E7),
    onSecondary = Color(0xFF12334D),
    secondaryContainer = Color(0xFF203A55),
    onSecondaryContainer = Color(0xFFD6E6FF),
    background = TerminalPalette.Background,
    onBackground = TerminalPalette.Foreground,
    surface = TerminalPalette.Panel,
    onSurface = TerminalPalette.Foreground,
    surfaceVariant = Color(0xFF23303E),
    onSurfaceVariant = TerminalPalette.Muted,
    outline = TerminalPalette.Outline,
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
)

@Composable
fun TerminalWorkspaceTheme(terminal: Boolean = false, content: @Composable () -> Unit) {
    val workspaceColors = if (isSystemInDarkTheme()) darkColorScheme(
        primary = Color(0xFF80B5FF), onPrimary = Color(0xFF003064),
        primaryContainer = Color(0xFF173A63), onPrimaryContainer = Color(0xFFD6E6FF),
        secondaryContainer = Color(0xFF203A55), onSecondaryContainer = Color(0xFFD6E6FF),
        background = Color(0xFF101114), surface = Color(0xFF1C1D21),
        surfaceContainer = Color(0xFF24252A), onBackground = Color(0xFFF5F5F7), onSurface = Color(0xFFF5F5F7),
    ) else lightColorScheme(
        primary = Color(0xFF0066CC), onPrimary = Color.White, primaryContainer = Color(0xFFEAF2FF),
        onPrimaryContainer = Color(0xFF003064), secondaryContainer = Color(0xFFEAF2FF),
        onSecondaryContainer = Color(0xFF003064),
        background = Color(0xFFF5F5F7), onBackground = Color(0xFF1D1D1F),
        surface = Color.White, onSurface = Color(0xFF1D1D1F),
        surfaceContainer = Color(0xFFEEEEF2), onSurfaceVariant = Color(0xFF626268), outline = Color(0xFF86868B),
    )
    MaterialTheme(colorScheme = if (terminal) ConsoleColors else workspaceColors,
        shapes = Shapes(medium = RoundedCornerShape(16.dp), large = RoundedCornerShape(24.dp), extraLarge = RoundedCornerShape(30.dp)), content = content)
}
