package dev.sectile.engine.command.tokenizer

private const val NO_QUOTE = '\u0000'

/**
 * Splits a command line into tokens following Hytale's rules:
 * - Double quotes (`"..."`) wrap multi-word tokens.
 * - Single quotes (`'...'`) open a quoted token only at token start (or right after `=` in
 *   `--arg='...'`), so mid-word apostrophes like `Let's` stay literal.
 * - Backslashes escape `"`, `'`, `\` (and whitespace outside quotes).
 *
 * A leading `/` is removed.
 *
 * @throws IllegalArgumentException on unbalanced quotes or invalid escapes.
 */
internal fun tokenizeCommand(commandLine: String): List<String> {
    val trimmed = commandLine.trim()
    val raw = if (trimmed.startsWith('/')) trimmed.substring(1).trimStart() else trimmed
    if (raw.isEmpty()) return emptyList()
    return tokenize(raw, tolerant = false)
}

/**
 * Tolerant variant for tab completion of a partially typed line: never throws, keeps the leading `/`,
 * keeps an unterminated quoted token, and ends with an empty token when the line ends in whitespace
 * (the user is starting a new word).
 */
internal fun tokenizeForCompletion(beforeCursor: String): List<String> {
    val raw = beforeCursor.trimStart()
    if (raw.isEmpty()) return emptyList()
    return tokenize(raw, tolerant = true)
}

private fun tokenize(raw: String, tolerant: Boolean): List<String> {
    val tokens = ArrayList<String>()
    val current = StringBuilder()
    var inToken = false
    var quote = NO_QUOTE

    var i = 0
    while (i < raw.length) {
        val c = raw[i]

        if (quote != NO_QUOTE) {
            if (c == '\\') {
                val next = raw.getOrNull(i + 1)
                if (next == '"' || next == '\'' || next == '\\') {
                    current.append(next)
                    i += 2
                    continue
                }
                if (!tolerant) invalidEscape(next)
                current.append(c)
            } else if (c == quote) {
                quote = NO_QUOTE
            } else {
                current.append(c)
            }
            i++
            continue
        }

        when {
            c.isWhitespace() -> {
                if (inToken) {
                    tokens.add(current.toString())
                    current.setLength(0)
                    inToken = false
                }
            }

            c == '\\' -> {
                val next = raw.getOrNull(i + 1)
                if (next == '"' || next == '\'' || next == '\\' || next == ' ') {
                    inToken = true
                    current.append(next)
                    i += 2
                    continue
                }
                if (!tolerant) invalidEscape(next)
                inToken = true
                current.append(c)
            }

            c == '"' -> {
                inToken = true
                quote = '"'
            }

            c == '\'' && (!inToken || (current.isNotEmpty() && current[current.length - 1] == '=')) -> {
                inToken = true
                quote = '\''
            }

            else -> {
                inToken = true
                current.append(c)
            }
        }
        i++
    }

    if (quote != NO_QUOTE && !tolerant) {
        throw IllegalArgumentException("Unbalanced quotes in command input.")
    }
    if (inToken) {
        tokens.add(current.toString())
    } else if (tolerant) {
        tokens.add("")
    }
    return tokens
}

private fun invalidEscape(next: Char?): Nothing {
    if (next == null) throw IllegalArgumentException("Invalid trailing escape character in command.")
    throw IllegalArgumentException("Invalid escape sequence '\\$next'.")
}
