package dev.terminalworkspace.core.data.local

import dev.terminalworkspace.core.model.WorkspaceId
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ProjectFilesTest {
    @get:Rule val temporary = TemporaryFolder()
    private val id = WorkspaceId("test-project")
    private fun files() = ProjectFiles(temporary.newFolder(), temporary.newFolder())

    @Test fun shellChangesProduceAConflictAndPreserveTheDraftAndCurrentFile() {
        val files = files(); val root = files.create(id)
        val original = files.save(id, "hello.py", "print('one')", null)
        File(root, "hello.py").writeText("print('from shell')")
        try { files.save(id, original.path, "my draft", original.digest); fail("Expected a conflict") }
        catch (_: FileChangedException) { }
        assertEquals("print('from shell')", files.read(id, original.path).text)
        assertEquals("my draft", files.save(id, "hello-copy.py", "my draft", null).text)
        try { files.save(id, "hello.py", "overwrite", null); fail("Must not overwrite on create") }
        catch (_: FileChangedException) { }
    }

    @Test fun savesRetainThePreviousTextOutsideTheWorkingCopy() {
        val files = files(); files.create(id)
        val original = files.save(id, "notes.txt", "before", null)
        files.save(id, original.path, "after", original.digest)
        assertEquals("after", files.read(id, original.path).text)
        assertTrue(files.recovery(id).listFiles()!!.any { it.readText() == "before" })
        assertEquals(listOf("notes.txt"), files.list(id).map { it.path })
    }

    @Test fun rejectsTraversalSymlinksInvalidUtf8AndBinaryFiles() {
        val files = files(); val root = files.create(id)
        val outside = temporary.newFile().apply { writeText("outside") }
        Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
        for (path in listOf("../outside", "/outside", "link")) expectFailure { files.read(id, path) }
        File(root, "binary").writeBytes(byteArrayOf(0, 1, 2))
        File(root, "invalid").writeBytes(byteArrayOf(0xc3.toByte(), 0x28))
        expectFailure { files.read(id, "binary") }; expectFailure { files.read(id, "invalid") }
        assertEquals("outside", outside.readText())
    }

    @Test fun backupsRoundTripUnicodeFilesEmptyFoldersAndChecksums() {
        val files = files(); val root = files.create(id)
        files.makeDirectory(id, "empty"); files.save(id, "héllo.txt", "hello 🌍", null)
        val output = ByteArrayOutputStream(); ProjectArchive.export(root, "My project", output)
        val staging = File(temporary.newFolder(), "staged")
        assertEquals("My project", ProjectArchive.restore(output.toByteArray().inputStream(), staging))
        assertEquals("hello 🌍", File(staging, "héllo.txt").readText())
        assertTrue(File(staging, "empty").isDirectory)
        assertFalse(File(staging, ".terminal-backup.properties").exists())
    }

    @Test fun corruptOrMaliciousRestoresAreDiscardedWithoutChangingAnActiveProject() {
        val active = temporary.newFolder(); File(active, "keep.txt").writeText("keep")
        for (entries in listOf(mapOf("../escaped" to "bad"), mapOf("file.txt" to "bad", ".terminal-backup.properties" to "format=1\nname=Bad\n"))) {
            val output = ByteArrayOutputStream()
            ZipOutputStream(output).use { zip -> entries.forEach { (name, text) ->
                zip.putNextEntry(ZipEntry(name)); zip.write(text.toByteArray()); zip.closeEntry()
            } }
            val staging = File(temporary.newFolder(), "staged")
            expectFailure { ProjectArchive.restore(output.toByteArray().inputStream(), staging) }
            assertFalse(staging.exists()); assertEquals("keep", File(active, "keep.txt").readText())
        }
    }

    @Test fun backupsRefuseSymbolicLinksInsteadOfReadingTheirTargets() {
        val root = temporary.newFolder(); val outside = temporary.newFile().apply { writeText("secret") }
        Files.createSymbolicLink(File(root, "escape").toPath(), outside.toPath())
        expectFailure { ProjectArchive.export(root, "Project", ByteArrayOutputStream()) }
    }

    private fun expectFailure(block: () -> Unit) {
        try { block(); fail("Expected validation to reject this operation") } catch (_: Exception) { }
    }
}
