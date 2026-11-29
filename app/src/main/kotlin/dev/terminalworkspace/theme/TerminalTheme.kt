package dev.terminalworkspace.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

object TerminalPalette {
    val Background = Color(0xFF0B1017)
    val Terminal = Color(0xFF0B1017)
    val Panel = Color(0xFF141D28)
    val Outline = Color(0xFF344354)
    val Foreground = Color(0xFFE3EBF4)
    val Muted = Color(0xFFA3B3C4)
    val Accent = Color(0xFF79DEC2)
}

private val ConsoleColors = darkColorScheme(
    primary = TerminalPalette.Accent,
    onPrimary = Color(0xFF00382C),
    primaryContainer = Color(0xFF174D40),
    onPrimaryContainer = Color(0xFFACF2DD),
    secondary = Color(0xFFAAC8E7),
    onSecondary = Color(0xFF12334D),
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
fun TerminalWorkspaceTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = ConsoleColors, content = content)
}
