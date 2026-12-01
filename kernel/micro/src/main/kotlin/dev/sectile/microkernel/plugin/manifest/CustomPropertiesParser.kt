package dev.sectile.microkernel.plugin.manifest

import java.io.InputStream

object CustomPropertiesParser {

    /**
     * Parses the `key=value` lines of a plugin manifest.
     *
     * Blank lines and comments starting with `#` or `!` are ignored. Keys and values are
     * trimmed, and both LF and CRLF line endings are accepted.
     */
    fun parse(inputStream: InputStream, buffer: ByteArray): Map<String, String> {
        var length = 0
        while (length < buffer.size) {
            val read = inputStream.read(buffer, length, buffer.size - length)
            if (read < 0) break
            length += read
        }

        if (length == buffer.size && inputStream.read() != -1) {
            throw IllegalArgumentException(
                "File size exceeds the maximum allowed size of ${buffer.size} bytes"
            )
        }

        val properties = LinkedHashMap<String, String>()

        var lineStart = 0
        while (lineStart < length) {
            var lineEnd = lineStart
            while (lineEnd < length && buffer[lineEnd].toInt() != '\n'.code) lineEnd++

            parseLine(buffer, lineStart, lineEnd, properties)
            lineStart = lineEnd + 1
        }

        return properties
    }

    private fun parseLine(
        bytes: ByteArray,
        from: Int,
        to: Int,
        out: MutableMap<String, String>,
    ) {
        val start = trimStart(bytes, from, to)
        val end = trimEnd(bytes, start, to)
        if (start >= end) return

        val first = bytes[start].toInt()
        if (first == '#'.code || first == '!'.code) return

        var separator = start
        while (separator < end && bytes[separator].toInt() != '='.code) separator++
        if (separator == end) {
            throw IllegalArgumentException(
                "Missing '=' in line: ${String(bytes, start, end - start, Charsets.UTF_8)}"
            )
        }

        val keyEnd = trimEnd(bytes, start, separator)
        if (keyEnd == start) return // Empty key

        val valueStart = trimStart(bytes, separator + 1, end)
        out[String(bytes, start, keyEnd - start, Charsets.UTF_8)] =
            String(bytes, valueStart, end - valueStart, Charsets.UTF_8)
    }

    private fun isWhitespace(b: Byte): Boolean = b.toInt() in 0..0x20

    private fun trimStart(bytes: ByteArray, from: Int, to: Int): Int {
        var i = from
        while (i < to && isWhitespace(bytes[i])) i++
        return i
    }

    private fun trimEnd(bytes: ByteArray, from: Int, to: Int): Int {
        var i = to
        while (i > from && isWhitespace(bytes[i - 1])) i--
        return i
    }
}
