package dev.sectile.microkernel.plugin.manifest

import java.io.InputStream

/**
 * Parses `key=value` lines from [inputStream] using the reusable [buffer].
 * Blank lines and `#` / `!` comments are ignored; LF and CRLF endings are supported.
 */
internal fun parseProperties(inputStream: InputStream, buffer: ByteArray): Map<String, String> {
    var length = 0
    while (length < buffer.size) {
        val read = inputStream.read(buffer, length, buffer.size - length)
        if (read < 0) break
        length += read
    }

    require(!(length == buffer.size && inputStream.read() != -1)) {
        "File size exceeds the maximum allowed size of ${buffer.size} bytes"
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

    require(separator < end) {
        "Missing '=' in line: ${String(bytes, start, end - start, Charsets.UTF_8)}"
    }

    val keyEnd = trimEnd(bytes, start, separator)
    if (keyEnd == start) return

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
