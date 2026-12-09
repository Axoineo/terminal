package dev.terminalworkspace.core.data.local

import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.FileVisitResult
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.ZipInputStream

/** Installs an APK-bundled, digest-pinned environment. User files live outside the prefix. */
class BootstrapInstaller(
    private val filesDirectory: File,
    private val applicationId: String,
    private val supportedAbis: List<String>,
    private val openAsset: (String) -> InputStream,
) {
    data class Installation(val prefix: File, val revision: String, val abi: String)

    fun prepare(): Installation = locked { install() }

    /** Explicit repair: stage the APK baseline first and retain installed packages for rollback. */
    fun repair(verify: (Installation) -> Unit): Installation = locked {
        check(!File(filesDirectory, "usr.previous").exists()) { "A previous runtime is retained. Restore or remove it before repairing again." }
        install(replace = true, verify = verify)
    }

    fun restorePrevious(verify: (Installation) -> Unit): Installation = locked {
        val prefix = File(filesDirectory, "usr")
        val previous = File(filesDirectory, "usr.previous")
        val swap = File(filesDirectory, ".runtime-swap")
        check(previous.isDirectory && !swap.exists()) { "No previous runtime is available" }
        check(prefix.renameTo(swap)) { "Cannot move the current runtime" }
        try {
            check(previous.renameTo(prefix)) { "Cannot restore the previous runtime" }
            val restored = install().also(verify)
            check(swap.renameTo(previous)) { "Cannot retain the replaced runtime" }
            restored
        } catch (error: Exception) {
            if (prefix.exists()) prefix.renameTo(previous)
            swap.renameTo(prefix)
            throw error
        }
    }

    fun removePrevious() = locked { removeStaging(File(filesDirectory, "usr.previous")) }

    private fun <T> locked(action: () -> T): T = synchronized(installationLock) {
        filesDirectory.mkdirs()
        FileOutputStream(File(filesDirectory, ".runtime-install.lock"), true).channel.use { channel ->
            channel.lock().use {
                // Recover an interrupted rollback before exposing a runtime to callers.
                val swap = File(filesDirectory, ".runtime-swap")
                if (swap.exists()) {
                    val prefix = File(filesDirectory, "usr")
                    val previous = File(filesDirectory, "usr.previous")
                    if (prefix.exists()) check(!previous.exists() && prefix.renameTo(previous)) { "Runtime recovery needs attention; all directories were preserved" }
                    check(swap.renameTo(prefix)) { "Cannot recover the interrupted runtime switch" }
                }
                action()
            }
        }
    }

    private fun install(replace: Boolean = false, verify: (Installation) -> Unit = {}): Installation {
        val manifest = Properties().apply { openAsset("runtime/bootstrap.properties").use(::load) }
        requireProperty(manifest, "format", "1")
        requireProperty(manifest, "applicationId", applicationId)
        val prefix = File(manifest.getProperty("prefix") ?: throw IOException("Missing runtime prefix"))
        if (!prefix.isAbsolute || prefix.canonicalFile != File(filesDirectory, "usr").canonicalFile) {
            throw IOException("This command environment was built for a different app directory")
        }
        val abi = supportedAbis.firstOrNull { manifest.getProperty("sha256.$it") != null }
            ?: throw IOException("No command environment is bundled for this device architecture")
        val digest = manifest.getProperty("sha256.$abi")
        if (!digest.matches(Regex("[a-f0-9]{64}"))) throw IOException("Invalid bootstrap digest")
        val revision = manifest.getProperty("revision")?.takeIf { it.matches(Regex("[A-Za-z0-9._+-]{1,128}")) }
            ?: throw IOException("Invalid bootstrap revision")
        // Some native tools (including termux-auth/OpenSSH) compile in files/home.
        // Keep that path compatible with our existing HOME without moving user files.
        val toolHome = File(filesDirectory, "home")
        if (!Files.exists(toolHome.toPath(), NOFOLLOW_LINKS)) {
            val localHome = File(filesDirectory, "local-home")
            if (!localHome.isDirectory && !localHome.mkdirs()) throw IOException("Cannot prepare the local home directory")
            Files.createSymbolicLink(toolHome.toPath(), java.nio.file.Paths.get("local-home"))
        }
        val marker = File(prefix, MARKER)
        if (prefix.exists() && !replace) {
            if (!marker.isFile) throw IOException("An existing command directory needs repair; its files were preserved")
            val installed = Properties().apply { marker.inputStream().use(::load) }
            requireProperty(installed, "applicationId", applicationId)
            requireProperty(installed, "abi", abi)
            checkCommands(prefix)
            PythonPackageCompatibility.repair(prefix, prefix, applicationId, abi, manifest.getProperty("compat.python.$abi"), openAsset)
            // An APK update must never replace packages installed or changed by the user.
            return Installation(prefix, installed.getProperty("revision", "unknown"), abi)
        }

        val asset = "runtime/bootstrap-$abi.zip"
        val hash = MessageDigest.getInstance("SHA-256")
        openAsset(asset).use { input ->
            val buffer = ByteArray(64 * 1024)
            var total = 0L
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total > MAX_ARCHIVE_BYTES) throw IOException("Bootstrap archive exceeds its size limit")
                hash.update(buffer, 0, count)
            }
        }
        if (hash.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) } != digest) {
            throw IOException("The bundled command environment failed verification")
        }

        val staging = File(filesDirectory, ".runtime-staging")
        if (filesDirectory.usableSpace < 128L * 1024 * 1024) throw IOException("Free at least 128 MiB before installing tools")
        removeStaging(staging)
        if (!staging.mkdir()) throw IOException("Cannot create the runtime installation directory")
        try {
            extract(asset, staging, prefix)
            checkCommands(staging)
            PythonPackageCompatibility.repair(staging, prefix, applicationId, abi, manifest.getProperty("compat.python.$abi"), openAsset)
            Properties().apply {
                setProperty("format", "1")
                setProperty("applicationId", applicationId)
                setProperty("abi", abi)
                setProperty("revision", revision)
                setProperty("sha256", digest)
            }.let { properties -> FileOutputStream(File(staging, MARKER)).use { output ->
                properties.store(output, "Installed Terminal command environment")
                output.fd.sync()
            } }
            val previous = File(filesDirectory, "usr.previous")
            val retained = replace && prefix.exists()
            if (retained && !prefix.renameTo(previous)) throw IOException("Cannot retain the previous runtime")
            try {
                if (!staging.renameTo(prefix)) throw IOException("Cannot activate the command environment")
                return Installation(prefix, revision, abi).also(verify)
            } catch (error: Exception) {
                removeStaging(prefix)
                if (retained && !previous.renameTo(prefix)) throw IOException("Repair failed; the previous runtime remains in usr.previous", error)
                throw error
            }
        } finally {
            removeStaging(staging)
        }
    }

    private fun extract(asset: String, staging: File, prefix: File) {
        var executables: List<String>? = null
        var symlinks: List<String>? = null
        val seen = mutableSetOf<String>()
        var total = 0L
        val buffer = ByteArray(64 * 1024)
        ZipInputStream(openAsset(asset)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val name = entry.name.removeSuffix("/")
                val destination = contained(staging, name)
                if (!seen.add(name) || seen.size > MAX_ENTRIES || name == MARKER) {
                    throw IOException("Duplicate or invalid bootstrap entry")
                }
                if (entry.isDirectory) {
                    if (!destination.mkdirs() && !destination.isDirectory) throw IOException("Cannot create runtime directory")
                } else {
                    destination.parentFile!!.mkdirs()
                    FileOutputStream(destination).use { output ->
                        while (true) {
                            val count = zip.read(buffer)
                            if (count < 0) break
                            total += count
                            if (total > MAX_EXTRACTED_BYTES) throw IOException("Bootstrap expands beyond its size limit")
                            output.write(buffer, 0, count)
                        }
                    }
                    if (name == EXECUTABLES || name == SYMLINKS) {
                        if (destination.length() > MAX_METADATA_BYTES) throw IOException("Bootstrap metadata exceeds its size limit")
                        val lines = destination.readLines().filter { it.isNotEmpty() }
                        if (name == EXECUTABLES) executables = lines else symlinks = lines
                        destination.delete()
                    }
                }
                zip.closeEntry()
            }
        }
        for (name in executables ?: throw IOException("Missing bootstrap executable metadata")) {
            val file = contained(staging, name)
            if (!file.isFile || !file.setExecutable(true, true)) throw IOException("Cannot prepare a runtime executable")
        }
        for (line in symlinks ?: throw IOException("Missing bootstrap symlink metadata")) {
            val pair = line.split('\t')
            if (pair.size != 2) throw IOException("Invalid bootstrap symlink")
            val link = contained(staging, pair[0])
            if (Files.exists(link.toPath(), NOFOLLOW_LINKS)) throw IOException("A bootstrap symlink would replace an existing file")
            val target = pair[1]
            if ('\u0000' in target || '\\' in target || target.isEmpty()) throw IOException("Invalid bootstrap symlink target")
            val resolved = if (target.startsWith('/')) File(target).toPath().normalize()
                else link.parentFile!!.toPath().resolve(target).normalize()
            val allowed = if (target.startsWith('/')) resolved.startsWith(prefix.toPath()) || resolved.startsWith("/system")
                else resolved.startsWith(staging.toPath())
            if (!allowed) throw IOException("Bootstrap symlink escapes the command environment")
            link.parentFile!!.mkdirs()
            Files.createSymbolicLink(link.toPath(), java.nio.file.Paths.get(target))
        }
    }

    private fun checkCommands(prefix: File) {
        for (name in listOf("bin/bash", "bin/apt", "bin/dpkg", "bin/pkg", "lib/libtermux-exec-ld-preload.so")) {
            if (!File(prefix, name).isFile) throw IOException("The command environment is incomplete: $name")
        }
    }

    private fun contained(root: File, name: String): File {
        if (name.isEmpty() || name.startsWith('/') || '\\' in name || '\u0000' in name ||
            name.split('/').any { it.isEmpty() || it == "." || it == ".." }) {
            throw IOException("Invalid bootstrap path")
        }
        val file = File(root, name)
        if (!file.canonicalFile.toPath().startsWith(root.canonicalFile.toPath())) throw IOException("Bootstrap path escapes its directory")
        return file
    }

    private fun removeStaging(directory: File) {
        // Do not follow symlinks left by an interrupted extraction.
        if (!Files.exists(directory.toPath(), NOFOLLOW_LINKS)) return
        Files.walkFileTree(directory.toPath(), object : SimpleFileVisitor<Path>() {
            override fun visitFile(file: Path, attributes: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return FileVisitResult.CONTINUE
            }
            override fun postVisitDirectory(path: Path, error: IOException?): FileVisitResult {
                if (error != null) throw error
                Files.delete(path)
                return FileVisitResult.CONTINUE
            }
        })
    }

    private fun requireProperty(properties: Properties, key: String, expected: String) {
        if (properties.getProperty(key) != expected) throw IOException("Incompatible command environment: $key")
    }

    companion object {
        private val installationLock = Any()
        private const val MARKER = ".terminal-runtime"
        private const val EXECUTABLES = ".terminal-executables"
        private const val SYMLINKS = ".terminal-symlinks"
        private const val MAX_ENTRIES = 100_000
        private const val MAX_ARCHIVE_BYTES = 256L * 1024 * 1024
        private const val MAX_EXTRACTED_BYTES = 768L * 1024 * 1024
        private const val MAX_METADATA_BYTES = 4L * 1024 * 1024
    }
}
