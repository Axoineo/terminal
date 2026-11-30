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

    fun prepare(): Installation = synchronized(installationLock) {
        filesDirectory.mkdirs()
        FileOutputStream(File(filesDirectory, ".runtime-install.lock"), true).channel.use { channel ->
            channel.lock().use { install() }
        }
    }

    private fun install(): Installation {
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
        val marker = File(prefix, MARKER)
        if (prefix.exists()) {
            if (!marker.isFile) throw IOException("An existing command directory needs repair; its files were preserved")
            val installed = Properties().apply { marker.inputStream().use(::load) }
            requireProperty(installed, "applicationId", applicationId)
            requireProperty(installed, "abi", abi)
            checkCommands(prefix)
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
        removeStaging(staging)
        if (!staging.mkdir()) throw IOException("Cannot create the runtime installation directory")
        try {
            extract(asset, staging, prefix)
            checkCommands(staging)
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
            if (!staging.renameTo(prefix)) throw IOException("Cannot activate the command environment")
            return Installation(prefix, revision, abi)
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
