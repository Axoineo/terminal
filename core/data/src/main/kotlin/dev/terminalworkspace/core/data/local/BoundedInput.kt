package dev.terminalworkspace.core.data.local

import java.io.ByteArrayOutputStream
import java.io.InputStream

/** Android 8-compatible bounded read. Never trusts a provider's reported file length. */
internal fun InputStream.readBounded(limit: Int): ByteArray {
    val output = ByteArrayOutputStream(minOf(limit, 8192))
    val buffer = ByteArray(8192)
    while (true) {
        val count = read(buffer, 0, minOf(buffer.size, limit - output.size() + 1))
        if (count < 0) return output.toByteArray()
        check(output.size() + count <= limit) { "File exceeds its size limit" }
        output.write(buffer, 0, count)
    }
}
