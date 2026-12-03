package dev.sectile.sdk.bundled.config.yaml

import dev.sectile.kernel.config.ConfigSection

class SectionToYamlConverter(private val indentSpaces: Int) {
    private val builder = StringBuilder()
    private var indentLevel = 0

    fun toYaml(section: ConfigSection): String {
        builder.setLength(0)
        indentLevel = 0
        appendMap(section.data)
        return builder.toString()
    }

    private fun appendMap(map: Map<String, Any?>) {
        if (map.isEmpty()) {
            builder.append("{}")
            return
        }
        var index = 0
        val lastIndex = map.size - 1
        for ((key, value) in map) {
            appendIndent()
            builder.append(key).append(": ")

            appendObject(value)

            if (index < lastIndex) builder.append('\n')
            index++
        }
    }

    private fun appendObject(value: Any?) {
        when (value) {
            null -> builder.append("null")

            is Boolean -> builder.append(value)

            is Number -> {
                val invalid = (value is Double && (value.isNaN() || value.isInfinite())) ||
                    (value is Float && (value.isNaN() || value.isInfinite()))
                builder.append(if (invalid) "null" else value.toString())
            }

            is ConfigSection -> {
                if (value.data.isEmpty()) {
                    builder.append("{}")
                } else {
                    builder.append('\n')
                    indentLevel++
                    appendMap(value.data)
                    indentLevel--
                }
            }

            is Map<*, *> -> {
                if (value.isEmpty()) {
                    builder.append("{}")
                } else {
                    builder.append('\n')
                    indentLevel++
                    @Suppress("UNCHECKED_CAST")
                    appendMap(value as Map<String, Any?>)
                    indentLevel--
                }
            }

            is Collection<*> -> appendCollection(value)

            is Array<*> -> appendCollection(value.asList())

            else -> appendString(value.toString())
        }
    }

    private fun appendCollection(collection: Collection<*>) {
        if (collection.isEmpty()) {
            builder.append("[]")
            return
        }
        builder.append('\n')
        var index = 0
        val lastIndex = collection.size - 1
        for (item in collection) {
            appendIndent()
            builder.append("- ")
            indentLevel++
            appendObject(item)
            indentLevel--
            if (index < lastIndex) builder.append('\n')
            index++
        }
    }

    private fun appendString(value: String) {
        builder.append('"')
        for (c in value) {
            when (c) {
                '"' -> builder.append("\\\"")
                '\\' -> builder.append("\\\\")
                '\n' -> builder.append("\\n")
                '\r' -> builder.append("\\r")
                '\t' -> builder.append("\\t")
                '\b' -> builder.append("\\b")
                '\u000C' -> builder.append("\\f")
                else -> if (c < ' ') {
                    builder.append("\\u").append(c.code.toString(16).padStart(4, '0'))
                } else {
                    builder.append(c)
                }
            }
        }
        builder.append('"')
    }

    private fun appendIndent() {
        val spaces = indentLevel * indentSpaces
        for (i in 0 until spaces) {
            builder.append(' ')
        }
    }
}
