package dev.terminalworkspace.core.data.local

import android.os.Build
import java.io.File

/** The executable and environment belonging to one local session. No shell command is synthesized. */
data class ShellEnvironment(
    val arguments: List<String>,
    val variables: Map<String, String> = emptyMap(),
    val displayName: String = "Local Android shell",
) {
    init {
        require(arguments.isNotEmpty() && arguments.size <= 64)
        require(arguments.first().startsWith('/')) { "The shell executable must have an absolute path" }
        require(arguments.none { '\u0000' in it })
        require(variables.keys.all { it.matches(Regex("[A-Za-z_][A-Za-z0-9_]*")) })
        require(variables.values.none { '\u0000' in it })
    }

    companion object {
        val Android = ShellEnvironment(listOf("/system/bin/sh", "-i"))

        /** Packages must be built for this exact prefix, independently of the app's display name. */
        fun managed(prefix: File): ShellEnvironment {
            val shell = File(prefix, "bin/bash").absolutePath
            val arguments = if (Build.VERSION.SDK_INT >= 29) {
                listOf(if (android.os.Process.is64Bit()) "/system/bin/linker64" else "/system/bin/linker", shell, "--noprofile", "--norc", "-i")
            } else listOf(shell, "--noprofile", "--norc", "-i")
            return ShellEnvironment(arguments, mapOf(
                "PREFIX" to prefix.path,
                "TERMUX__PREFIX" to prefix.path,
                "TERMUX__ROOTFS" to prefix.parent,
                "TERMUX_APP__DATA_DIR" to prefix.parentFile.parent,
                "ANDROID__BUILD_VERSION_SDK" to Build.VERSION.SDK_INT.toString(),
                "TERMUX_APP_PACKAGE_MANAGER" to "apt",
                "TERMUX_MAIN_PACKAGE_FORMAT" to "debian",
                "PATH" to "${prefix.path}/bin:/system/bin",
                "LD_PRELOAD" to File(prefix, "lib/libtermux-exec-ld-preload.so").path,
                "TERMUX_EXEC__SYSTEM_LINKER_EXEC__MODE" to "enable",
            ), "Local command environment")
        }
    }
}
