package dev.terminalworkspace.core.data.local

import dev.terminalworkspace.core.domain.RelativeWorkspacePath
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.file.Files
import java.util.Base64
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Explicit, portable project-only backup. Never exports app credentials, journals or runtime. */
object ProjectArchive {
    const val MAX_BYTES = 50L * 1024 * 1024
    const val MAX_ENTRIES = 2000
    private const val MANIFEST = ".terminal-backup.properties"

    fun export(root: File, name: String, output: OutputStream) {
        val manifest = Properties().apply { setProperty("format", "1"); setProperty("name", name) }
        var total = 0L
        var count = 0
        ZipOutputStream(output).use { zip ->
            root.walkTopDown().onEnter { folder ->
                ProjectFiles.rejectLinks(root, folder); true
            }.filter { it != root }.forEach { file ->
                ProjectFiles.rejectLinks(root, file)
                val path = file.relativeTo(root).invariantSeparatorsPath
                validate(path)
                check(++count <= MAX_ENTRIES) { "Backup is limited to 2,000 entries" }
                zip.putNextEntry(ZipEntry(path + if (file.isDirectory) "/" else ""))
                if (file.isFile) {
                    check(file.length() <= MAX_BYTES - total) { "Backup is limited to 50 MiB" }
                    val hash = java.security.MessageDigest.getInstance("SHA-256")
                    var size = 0L
                    file.inputStream().use { input ->
                        val buffer = ByteArray(8192)
                        while (true) {
                            val length = input.read(buffer); if (length < 0) break
                            total += length; size += length
                            check(total <= MAX_BYTES) { "Backup is limited to 50 MiB" }
                            zip.write(buffer, 0, length); hash.update(buffer, 0, length)
                        }
                    }
                    manifest.setProperty(key(path), "$size:" + hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) })
                } else check(file.isDirectory) { "Only regular files and directories can be backed up" }
                zip.closeEntry()
            }
            zip.putNextEntry(ZipEntry(MANIFEST)); manifest.store(zip, "Terminal project backup"); zip.closeEntry()
        }
    }

    /** Destination is a NEW staging directory. Caller activates it only after this succeeds. */
    fun restore(input: InputStream, staging: File): String {
        check(!staging.exists() && staging.mkdirs()) { "Cannot stage this restore" }
        try {
            var total = 0L
            val files = mutableMapOf<String, String>()
            val seen = mutableSetOf<String>()
            var manifest: Properties? = null
            ZipInputStream(input).use { zip ->
                while (true) {
                    val entry = zip.nextEntry ?: break
                    val path = entry.name.removeSuffix("/")
                    check(seen.add(path) && seen.size <= MAX_ENTRIES + 1) { "Duplicate or excessive backup entries" }
                    if (path == MANIFEST) {
                        check(!entry.isDirectory) { "Invalid backup manifest" }
                        val bytes = zip.readBounded(512 * 1024)
                        check(bytes.size <= 512 * 1024) { "Backup manifest is too large" }
                        manifest = Properties().apply { bytes.inputStream().use(::load) }
                    } else {
                        validate(path)
                        val file = File(staging, path)
                        check(file.canonicalFile.toPath().startsWith(staging.canonicalFile.toPath())) { "Invalid backup path" }
                        if (entry.isDirectory) check(file.mkdirs() || file.isDirectory)
                        else {
                            file.parentFile!!.mkdirs()
                            val hash = java.security.MessageDigest.getInstance("SHA-256")
                            var size = 0L
                            FileOutputStream(file).use { output ->
                                val buffer = ByteArray(8192)
                                while (true) {
                                    val count = zip.read(buffer)
                                    if (count < 0) break
                                    total += count; size += count
                                    check(total <= MAX_BYTES) { "Backup expands beyond 50 MiB" }
                                    output.write(buffer, 0, count); hash.update(buffer, 0, count)
                                }
                                output.fd.sync()
                            }
                            files[key(path)] = "$size:" + hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
                        }
                    }
                    zip.closeEntry()
                }
            }
            val metadata = checkNotNull(manifest) { "Choose a Terminal project backup" }
            check(metadata.getProperty("format") == "1") { "Unsupported backup format" }
            check(metadata.stringPropertyNames().filter { it.startsWith("file.") }.toSet() == files.keys &&
                files.all { (key, value) -> metadata.getProperty(key) == value }) { "Backup checksum verification failed" }
            return metadata.getProperty("name")?.trim()?.takeIf { it.isNotEmpty() && it.length <= 120 }
                ?: "Restored project"
        } catch (error: Exception) {
            // Extraction creates regular files only; no archive link is ever followed.
            staging.deleteRecursively()
            throw error
        }
    }

    private fun validate(path: String) {
        RelativeWorkspacePath.parse(path)
        check(path != MANIFEST && path.split('/').size <= 32) { "Invalid or deeply nested project path" }
    }
    private fun key(path: String) = "file." + Base64.getUrlEncoder().withoutPadding().encodeToString(path.toByteArray(Charsets.UTF_8))
}
