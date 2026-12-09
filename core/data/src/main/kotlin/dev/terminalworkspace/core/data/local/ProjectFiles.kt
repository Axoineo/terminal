package dev.terminalworkspace.core.data.local

import dev.terminalworkspace.core.domain.RelativeWorkspacePath
import dev.terminalworkspace.core.model.WorkspaceId
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.charset.CodingErrorAction
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.UUID

data class ProjectEntry(val path: String, val directory: Boolean, val bytes: Long)
data class TextDocument(val path: String, val text: String, val digest: String)
class FileChangedException : IOException("This file changed outside the editor. Your draft is kept; reload it or save a copy.")

/** Editor and shell share this working copy. These path checks are not a sandbox for shell code. */
class ProjectFiles(val projectsDirectory: File, private val recoveryDirectory: File) {
    fun root(id: WorkspaceId): File {
        projectsDirectory.mkdirs()
        val result = File(projectsDirectory, id.value)
        rejectLinks(projectsDirectory, result)
        return result
    }

    fun create(id: WorkspaceId): File = root(id).also {
        check(!it.exists() && it.mkdir()) { "Cannot create this project" }
    }

    fun list(id: WorkspaceId, directory: String = ""): List<ProjectEntry> {
        val base = resolve(id, directory, allowRoot = true)
        check(base.isDirectory) { "This project folder is unavailable" }
        return base.listFiles().orEmpty().filter { !Files.isSymbolicLink(it.toPath()) }
            .sortedWith(compareBy<File> { !it.isDirectory }.thenBy { it.name.lowercase() })
            .map { ProjectEntry(if (directory.isEmpty()) it.name else "$directory/${it.name}", it.isDirectory, it.length()) }
    }

    fun read(id: WorkspaceId, path: String): TextDocument {
        val file = resolve(id, path)
        check(file.isFile && file.length() <= MAX_TEXT_BYTES) { "Open a UTF-8 text file up to 256 KiB" }
        val bytes = file.inputStream().use { it.readBounded(MAX_TEXT_BYTES) }
        check(bytes.size <= MAX_TEXT_BYTES && 0.toByte() !in bytes) { "This file is too large or contains binary data" }
        val text = Charsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString()
        return TextDocument(path, text, sha256(bytes))
    }

    @Synchronized
    fun save(id: WorkspaceId, path: String, text: String, expectedDigest: String?): TextDocument {
        val bytes = text.toByteArray(Charsets.UTF_8)
        check(bytes.size <= MAX_TEXT_BYTES) { "Text files are limited to 256 KiB" }
        val file = resolve(id, path)
        check(file.parentFile!!.isDirectory) { "Create the parent folder first" }
        val exists = Files.exists(file.toPath(), NOFOLLOW_LINKS)
        if (expectedDigest == null && exists || expectedDigest != null && (!file.isFile ||
                file.length() > MAX_TEXT_BYTES || sha256(file.inputStream().use { it.readBounded(MAX_TEXT_BYTES) }) != expectedDigest)) throw FileChangedException()
        val temporary = File(file.parentFile, ".terminal-save-${UUID.randomUUID()}")
        try {
            FileOutputStream(temporary).use { it.write(bytes); it.fd.sync() }
            // Keep the previous file outside the project. A shell writer is not required to take our
            // lock, so this is a conflict check plus recovery copy, not a filesystem compare-and-swap.
            if (exists) {
                val previous = recovery(id)
                FileOutputStream(File(previous, "${UUID.randomUUID()}.previous")).use { output ->
                    output.write(file.inputStream().use { it.readBounded(MAX_TEXT_BYTES) }); output.fd.sync()
                }
                if (sha256(file.inputStream().use { it.readBounded(MAX_TEXT_BYTES) }) != expectedDigest) throw FileChangedException()
            }
            Files.move(temporary.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally { temporary.delete() }
        return TextDocument(path, text, sha256(bytes))
    }

    fun makeDirectory(id: WorkspaceId, path: String) {
        check(resolve(id, path).mkdir()) { "Cannot create this folder; check its name and parent" }
    }

    fun resolve(id: WorkspaceId, path: String, allowRoot: Boolean = false): File {
        val base = root(id)
        if (allowRoot && path.isEmpty()) return base
        RelativeWorkspacePath.parse(path)
        val result = File(base, path)
        rejectLinks(base, result)
        check(result.canonicalFile.toPath().startsWith(base.canonicalFile.toPath())) { "Path leaves the project" }
        return result
    }

    fun recovery(id: WorkspaceId): File = File(recoveryDirectory, id.value).also { folder ->
        folder.mkdirs()
        // Bound previous versions to 20 (at most 5 MiB) per project.
        folder.listFiles().orEmpty().sortedByDescending { it.lastModified() }.drop(19).forEach { it.delete() }
    }

    companion object {
        const val MAX_TEXT_BYTES = 256 * 1024
        fun sha256(bytes: ByteArray): String = MessageDigest.getInstance("SHA-256").digest(bytes)
            .joinToString("") { "%02x".format(it.toInt() and 255) }

        fun rejectLinks(root: File, file: File) {
            check(!Files.isSymbolicLink(root.toPath())) { "Symbolic links cannot be edited or backed up" }
            var current = root.toPath()
            for (part in root.toPath().relativize(file.toPath())) {
                current = current.resolve(part)
                check(!Files.isSymbolicLink(current)) { "Symbolic links cannot be edited or backed up" }
            }
        }
    }
}
