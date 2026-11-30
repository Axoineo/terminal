package dev.terminalworkspace

import android.app.Application
import dev.terminalworkspace.core.data.RoomJournalRepository
import dev.terminalworkspace.core.data.RoomWorkspaceRepository
import dev.terminalworkspace.core.data.RoomSessionHistoryRepository
import dev.terminalworkspace.core.data.WorkspaceDatabase
import dev.terminalworkspace.core.data.local.BootstrapInstaller
import dev.terminalworkspace.core.data.local.ShellEnvironment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class TerminalWorkspaceApplication : Application() {
    val container by lazy { AppContainer(this) }
}

class AppContainer(private val application: Application) {
    private val database = WorkspaceDatabase.open(application)
    val workspaces = RoomWorkspaceRepository(database)
    val journal = RoomJournalRepository(database)
    val sessionHistory = RoomSessionHistoryRepository(database)
    val knownHostsFile = application.filesDir.resolve("ssh/known_hosts")
    val localHome = application.filesDir.resolve("local-home")

    suspend fun prepareLocalEnvironment(): ShellEnvironment = withContext(Dispatchers.IO) {
        if (application.assets.list("runtime")?.contains("bootstrap.properties") != true) {
            ShellEnvironment.Android
        } else {
            val abis = if (android.os.Process.is64Bit()) android.os.Build.SUPPORTED_64_BIT_ABIS
                else android.os.Build.SUPPORTED_32_BIT_ABIS
            val installation = BootstrapInstaller(application.filesDir, application.packageName,
                abis.toList(), application.assets::open).prepare()
            ShellEnvironment.managed(installation.prefix)
        }
    }
}
