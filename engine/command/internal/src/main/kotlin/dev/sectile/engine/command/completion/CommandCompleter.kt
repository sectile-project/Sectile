package dev.sectile.engine.command.completion

import dev.sectile.engine.api.command.CommandSender
import dev.sectile.engine.api.command.argument.TabContext
import dev.sectile.engine.command.compiled.CompiledCommand
import dev.sectile.engine.command.parser.isLongOption
import dev.sectile.engine.command.tokenizer.tokenizeForCompletion
import dev.sectile.engine.command.withCommandClassLoader

/** Suggestions for the word under [cursorIndex]; quotes are honored like in execution. */
internal fun suggestLine(
    sender: CommandSender,
    roots: List<CompiledCommand>,
    resolver: (String) -> CompiledCommand?,
    commandLine: String,
    cursorIndex: Int = commandLine.length,
): List<String> {
    val beforeCursor = commandLine.substring(0, cursorIndex.coerceIn(0, commandLine.length))
    val tokens = tokenizeForCompletion(beforeCursor)
    if (tokens.isEmpty()) return suggestTokens(sender, roots, resolver, listOf(""), 0)
    return suggestTokens(sender, roots, resolver, tokens, tokens.lastIndex)
}

/**
 * Suggestions for `words[wordIndex]`: a root name, then subcommands / the next positional arg's
 * completer, or flag names when the word starts with `--`. Hidden (no permission) nodes are skipped.
 */
private fun suggestTokens(
    sender: CommandSender,
    roots: List<CompiledCommand>,
    resolver: (String) -> CompiledCommand?,
    words: List<String>,
    wordIndex: Int,
): List<String> {
    if (wordIndex < 0 || wordIndex >= words.size) return emptyList()

    val rawPrefix = words[wordIndex]
    if (wordIndex == 0) return suggestCommandNames(sender, roots, rawPrefix)

    var node = resolver(words[0].removePrefix("/")) ?: return emptyList()
    if (!node.isVisibleTo(sender)) return emptyList()

    var argBase = 1
    for (i in 1 until wordIndex) {
        if (isLongOption(words[i])) break
        val sub = node.findSubcommand(words[i]) ?: break
        if (!sub.isVisibleTo(sender)) break
        node = sub
        argBase = i + 1
    }

    if (isLongOption(rawPrefix)) {
        val out = ArrayList<String>(node.optionalArgs.size)
        for (option in node.optionalArgs) {
            if (option.name.startsWith(rawPrefix, ignoreCase = true)) out.add(option.name)
        }
        return out
    }

    val out = ArrayList<String>()
    val positionalIndex = countPositionalTokens(node, words, argBase, wordIndex)
    if (positionalIndex == 0) {
        for (sub in node.subcommands) {
            if (sub.isVisibleTo(sender) && sub.name.startsWith(rawPrefix, ignoreCase = true)) out.add(sub.name)
        }
    }

    val completer = node.requiredArgs.getOrNull(positionalIndex)?.completer
    if (completer != null) {
        val filter = rawPrefix.trim()
        val raw = withCommandClassLoader(node.classLoader) { TabContext(sender, rawPrefix).completer() }
        for (candidate in raw) {
            if (candidate.startsWith(filter, ignoreCase = true) && !out.contains(candidate)) out.add(candidate)
        }
    }
    return out
}

private fun suggestCommandNames(sender: CommandSender, roots: List<CompiledCommand>, rawPrefix: String): List<String> {
    val hasSlash = rawPrefix.startsWith("/")
    val prefix = if (hasSlash) rawPrefix.substring(1) else rawPrefix
    val out = ArrayList<String>()
    for (node in roots) {
        if (node.isVisibleTo(sender) && node.name.startsWith(prefix, ignoreCase = true)) {
            out.add(if (hasSlash) "/${node.name}" else node.name)
        }
    }
    return out
}

private fun countPositionalTokens(node: CompiledCommand, words: List<String>, argBase: Int, wordIndex: Int): Int {
    var count = 0
    for (i in argBase until wordIndex) {
        val token = words[i]
        if (isLongOption(token)) continue
        if (token.length > 1 && token[0] == '-' && node.findFlag(token) != null) continue
        count++
    }
    return count
}
