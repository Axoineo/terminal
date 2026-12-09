package dev.terminalworkspace.core.data.local

import java.io.DataInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.Properties
import java.util.zip.GZIPInputStream

/** Repairs known Python maintenance hooks; package native/data archives remain unchanged. */
internal object PythonPackageCompatibility {
    fun repair(prefix: File, compiledPrefix: File, applicationId: String, abi: String,
               planAsset: String?, openAsset: (String) -> InputStream) {
        val preferences = File(prefix, "etc/apt/preferences.d")
        contained(prefix, preferences)
        if (!preferences.isDirectory && !preferences.mkdirs()) throw IOException("Cannot prepare APT preferences")
        val info = File(prefix, "var/lib/dpkg/info")
        val command = Regex("(?m)^([ \\t]*)LD_PRELOAD=(?:''|\"\")[ \\t]+(\"" +
            Regex.escape(compiledPrefix.path) + "/bin/py3(?:compile|clean)\"[^\\r\\n]*)$")
        for (name in listOf("python.postinst", "python.prerm", "python-pip.postinst", "python-pip.prerm")) {
            val script = File(info, name)
            if (!Files.isRegularFile(script.toPath(), NOFOLLOW_LINKS)) continue
            contained(prefix, script)
            if (script.length() > 64 * 1024) continue
            val before = script.readText()
            val after = command.replace(before) { it.groupValues[1] + it.groupValues[2] + " || exit \$?" }
            if (after != before) atomic(script, after.toByteArray(), script.canExecute())
        }
        // debpython passes an explicit environment to dpkg and clears the hook a
        // second time there. Also repair already-installed Python before any
        // package operation; package hooks apply the same correction on install.
        for (directory in File(prefix, "lib").listFiles().orEmpty()) {
            if (!directory.name.matches(Regex("python[0-9]+\\.[0-9]+"))) continue
            val helper = File(directory, "debpython/files.py")
            if (!Files.isRegularFile(helper.toPath(), NOFOLLOW_LINKS) || helper.length() > 64 * 1024) continue
            contained(prefix, helper)
            val before = helper.readText()
            val after = before.replace(Regex("(?m)^    env\\[\"LD_PRELOAD\"\\] = \"\"\\r?\\n"), "")
            if (after != before) atomic(helper, after.toByteArray(), helper.canExecute())
        }
        if (planAsset == null) return
        val planBytes = openAsset(planAsset).use { it.readBytes() }
        check(planBytes.size <= 16 * 1024) { "Invalid Python maintenance plan" }
        val plan = Properties().apply { planBytes.inputStream().use(::load) }
        check(plan.getProperty("format") == "1" && plan.getProperty("applicationId") == applicationId &&
            plan.getProperty("abi") == abi) { "Python maintenance belongs to a different runtime" }
        val pool = File(prefix, "share/terminal/repository/pool")
        if (!pool.isDirectory) return // New light installations have no offline package pool.
        contained(prefix, pool)
        val marker = File(prefix, ".terminal-python-maintenance")
        val revision = sha256(planBytes)
        if (marker.isFile && marker.readText() == revision) return
        val index = File(pool.parentFile, "Packages")
        if (!Files.isRegularFile(index.toPath(), NOFOLLOW_LINKS) || index.length() > 2 * 1024 * 1024) return
        val indexHash = digest(index)
        // Never rewrite a catalog or archive changed by the user or another publisher.
        if (indexHash !in listOf(plan.getProperty("index.sourceSha256"), plan.getProperty("index.sha256"))) return
        val packages = listOf("python", "python-pip").map { name ->
            val filename = plan.getProperty("$name.file") ?: throw IOException("Missing Python maintenance filename")
            check(filename.matches(Regex("[A-Za-z0-9._+:-]+\\.deb")))
            File(pool, filename).also { contained(prefix, it) } to name
        }
        for ((file, name) in packages) {
            if (!Files.isRegularFile(file.toPath(), NOFOLLOW_LINKS)) return
            if (digest(file) !in listOf(plan.getProperty("$name.sourceSha256"), plan.getProperty("$name.sha256"))) return
        }
        for ((file, name) in packages) {
            if (digest(file) == plan.getProperty("$name.sha256")) continue
            val control = openAsset(plan.getProperty("$name.control")).use { it.readBytes() }
            check(control.size <= 128 * 1024 && sha256(control) == plan.getProperty("$name.controlSha256"))
            val pending = File.createTempFile(".python-maintenance-", ".deb", pool)
            try {
                rewriteControl(file, pending, control)
                check(pending.length() == plan.getProperty("$name.bytes").toLong() &&
                    digest(pending) == plan.getProperty("$name.sha256")) { "Python maintenance archive verification failed" }
                check(digest(file) == plan.getProperty("$name.sourceSha256")) { "Python archive changed during repair" }
                Files.move(pending.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally { pending.delete() }
        }
        val compressed = openAsset(plan.getProperty("index.asset")).use { it.readBytes() }
        check(compressed.size <= 512 * 1024 && sha256(compressed) == plan.getProperty("index.gzipSha256"))
        val updatedIndex = GZIPInputStream(compressed.inputStream()).use { it.readBytes() }
        check(updatedIndex.size <= 2 * 1024 * 1024 && sha256(updatedIndex) == plan.getProperty("index.sha256"))
        check(digest(index) == indexHash) { "Package index changed during repair" }
        atomic(index, updatedIndex)
        atomic(File(pool.parentFile, "Packages.gz"), compressed)
        val pkg = File(prefix, "bin/pkg")
        if (Files.isRegularFile(pkg.toPath(), NOFOLLOW_LINKS) && pkg.length() < 16 * 1024 &&
            pkg.canonicalFile.toPath().startsWith(prefix.canonicalFile.toPath())) {
            val before = pkg.readText()
            val after = before.replace("    install|add) exec apt install \"\$@\" ;;",
                "    install|add) apt update; exec apt install \"\$@\" ;;")
            if (after != before) atomic(pkg, after.toByteArray(), true)
        }
        atomic(marker, revision.toByteArray())
    }

    private fun rewriteControl(source: File, destination: File, control: ByteArray) {
        DataInputStream(FileInputStream(source)).use { input -> FileOutputStream(destination).use { output ->
            val magic = ByteArray(8).also(input::readFully)
            check(String(magic, Charsets.US_ASCII) == "!<arch>\n")
            output.write(magic)
            val names = mutableListOf<String>()
            while (true) {
                val first = input.read()
                if (first < 0) break
                val header = ByteArray(60); header[0] = first.toByte(); input.readFully(header, 1, 59)
                check(header[58] == '`'.code.toByte() && header[59] == '\n'.code.toByte())
                val name = String(header, 0, 16, Charsets.US_ASCII).trim().removeSuffix("/")
                val size = String(header, 48, 10, Charsets.US_ASCII).trim().toLong()
                check(size in 0..source.length() && name.length <= 15)
                names += name
                val isControl = name.startsWith("control.tar.")
                val newName = if (isControl) "control.tar.gz" else name
                val newSize = if (isControl) control.size.toLong() else size
                val newHeader = (newName + "/").padEnd(16) + "0".padEnd(12) + "0".padEnd(6) +
                    "0".padEnd(6) + "100644".padEnd(8) + newSize.toString().padEnd(10) + "`\n"
                output.write(newHeader.toByteArray(Charsets.US_ASCII))
                var remaining = size
                val buffer = ByteArray(65536)
                while (remaining > 0) {
                    val count = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                    if (count < 0) throw IOException("Truncated package archive")
                    if (!isControl) output.write(buffer, 0, count)
                    remaining -= count
                }
                if (size % 2L != 0L) input.readByte()
                if (isControl) output.write(control)
                if (newSize % 2L != 0L) output.write('\n'.code)
            }
            check(names.size == 3 && names[0] == "debian-binary" && names[1].startsWith("control.tar.") && names[2].startsWith("data.tar."))
            output.fd.sync()
        } }
    }

    private fun contained(prefix: File, file: File) {
        check(file.canonicalFile.toPath().startsWith(prefix.canonicalFile.toPath())) { "Runtime maintenance path escaped its prefix" }
    }

    private fun atomic(file: File, bytes: ByteArray, executable: Boolean = false) {
        val pending = File.createTempFile(".python-maintenance-", ".tmp", file.parentFile)
        try {
            FileOutputStream(pending).use { it.write(bytes); it.fd.sync() }
            if (executable) check(pending.setExecutable(true, true))
            Files.move(pending.toPath(), file.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally { pending.delete() }
    }

    private fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes)
        .joinToString("") { "%02x".format(it.toInt() and 255) }
    private fun digest(file: File): String {
        val hash = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(65536)
            while (true) { val count = input.read(buffer); if (count < 0) break; hash.update(buffer, 0, count) }
        }
        return hash.digest().joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
