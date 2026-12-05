package dev.sectile.engine.command.parser

import dev.sectile.engine.api.command.CommandFailure
import dev.sectile.engine.api.command.CommandSender
import dev.sectile.engine.api.command.argument.Arguments
import dev.sectile.engine.api.command.argument.CommandFlag
import dev.sectile.engine.command.compiled.CompiledCommand
import java.util.Locale

/**
 * Receives a failure together with the commands walked so far, root first
 * (`[root, sub, subsub]`), so the caller can route it from the deepest command upwards.
 */
internal typealias FailureSink = (failure: CommandFailure.OfCommand, chain: List<CompiledCommand>) -> Unit

private val LONG_FLAG_REGEX = Regex("^--([\\w-]+|\\?)(?:=(.*))?$", RegexOption.DOT_MATCHES_ALL)

internal fun isLongOption(token: String): Boolean = token.startsWith("--")

/**
 * Runs `[label, sub..., args/flags...]` against [root] in three stages, so a profiler can tell
 * parsing from user code:
 * ```
 * resolvePath (subcommands + permissions) ─► parseInvocation (flags/positionals) ─► invoke (executor)
 * ```
 * Nothing is written to [sender]: every problem is reported to [onFailure].
 *
 * @return `true` only if the executor ran and returned normally.
 */
internal fun parseAndExecute(
    sender: CommandSender,
    root: CompiledCommand,
    tokens: List<String>,
    onFailure: FailureSink,
): Boolean {
    if (tokens.isEmpty()) return false
    val path = resolvePath(sender, root, tokens, onFailure) ?: return false
    val arguments = parseInvocation(path, tokens, onFailure) ?: return false
    return invoke(sender, path, arguments, onFailure)
}

/** Stage 1 result: the node to run, the chain that led to it and where its arguments start. */
internal class ResolvedPath(
    val chain: List<CompiledCommand>,
    val firstArgIndex: Int,
    /** As typed, e.g. `/gm check`. */
    val typed: String,
) {
    val node: CompiledCommand get() = chain[chain.size - 1]
}

/** Stage 1: walks subcommand tokens, checking each node's permission. */
internal fun resolvePath(
    sender: CommandSender,
    root: CompiledCommand,
    tokens: List<String>,
    onFailure: FailureSink,
): ResolvedPath? {
    val chain = ArrayList<CompiledCommand>(4)
    chain.add(root)
    var node = root
    var index = 1
    if (!checkPermission(sender, node, tokens, index, chain, onFailure)) return null

    while (index < tokens.size && !isLongOption(tokens[index])) {
        val sub = node.findSubcommand(tokens[index]) ?: break
        node = sub
        chain.add(sub)
        index++
        if (!checkPermission(sender, node, tokens, index, chain, onFailure)) return null
    }
    return ResolvedPath(chain, index, formatTypedPath(tokens, index))
}

/** Stage 2: splits the remaining tokens into positionals and normalized (lowercase) flag names. */
internal fun parseInvocation(path: ResolvedPath, tokens: List<String>, onFailure: FailureSink): Arguments? {
    val node = path.node
    var positionals: ArrayList<String>? = null
    var flags: HashSet<String>? = null

    for (i in path.firstArgIndex until tokens.size) {
        val token = tokens[i]
        if (isLongOption(token)) {
            val match = LONG_FLAG_REGEX.matchEntire(token)
            if (match == null) {
                onFailure(invalidUsage(path, "Malformed flag '$token'."), path.chain)
                return null
            }
            val rawName = match.groupValues[1]
            if (match.groups[2] != null) {
                val flagName = node.findFlag(rawName)?.name ?: rawName
                onFailure(invalidUsage(path, "Flag '--$flagName' does not take a value."), path.chain)
                return null
            }
            if (rawName.equals("help", ignoreCase = true) || rawName == "?") {
                onFailure(CommandFailure.HelpRequested(node.source, path.typed, node.usageText), path.chain)
                return null
            }
            val set = flags ?: HashSet<String>(4).also { flags = it }
            recordFlag(set, node.findFlag(rawName), rawName)
        } else {
            // Single-dash tokens are flags only when declared, so `-4` stays a positional number.
            val declared = if (token.length > 1 && token[0] == '-') node.findFlag(token) else null
            if (declared != null) {
                val set = flags ?: HashSet<String>(4).also { flags = it }
                recordFlag(set, declared, declared.name)
            } else {
                val list = positionals ?: ArrayList<String>(4).also { positionals = it }
                list.add(token)
            }
        }
    }

    if (!node.source.hasExecutor) {
        val failure = if (positionals == null && node.subcommands.isNotEmpty()) {
            CommandFailure.HelpRequested(node.source, path.typed, node.usageText)
        } else {
            invalidUsage(path, null)
        }
        onFailure(failure, path.chain)
        return null
    }
    return Arguments(tokens = positionals ?: emptyList(), flags = flags ?: emptySet())
}

/** Stage 3: runs user code. [IllegalArgumentException] means bad input; anything else is a bug. */
internal fun invoke(
    sender: CommandSender,
    path: ResolvedPath,
    arguments: Arguments,
    onFailure: FailureSink,
): Boolean {
    val node = path.node
    return try {
        node.source.execute(sender, arguments)
        true
    } catch (ex: IllegalArgumentException) {
        onFailure(invalidUsage(path, ex.message), path.chain)
        false
    } catch (thrown: Throwable) {
        onFailure(CommandFailure.ExecutionFailed(node.source, path.typed, node.usageText, thrown), path.chain)
        false
    }
}

private fun invalidUsage(path: ResolvedPath, detail: String?) = CommandFailure.InvalidUsage(path.node.source, path.typed, path.node.usageText, detail)

private fun checkPermission(
    sender: CommandSender,
    node: CompiledCommand,
    tokens: List<String>,
    endIndex: Int,
    chain: List<CompiledCommand>,
    onFailure: FailureSink,
): Boolean {
    if (node.isVisibleTo(sender)) return true
    val failure = CommandFailure.PermissionDenied(node.source, formatTypedPath(tokens, endIndex), node.usageText, node.permission)
    onFailure(failure, chain)
    return false
}

/** Flags are stored lowercase with their aliases so `Arguments.hasFlag` is a plain set lookup. */
private fun recordFlag(out: MutableSet<String>, flag: CommandFlag?, rawName: String) {
    if (flag == null) {
        out.add(rawName.lowercase(Locale.ROOT))
        return
    }
    out.add(flag.name.lowercase(Locale.ROOT))
    for (alias in flag.aliases) out.add(alias.lowercase(Locale.ROOT))
}

/** `/label sub` exactly as typed, up to (excluding) [endIndex]. */
private fun formatTypedPath(tokens: List<String>, endIndex: Int): String = buildString {
    append('/')
    for (i in 0 until endIndex) {
        if (i > 0) append(' ')
        append(tokens[i])
    }
}
