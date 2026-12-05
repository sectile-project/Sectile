package dev.sectile.engine.command.compiled

import dev.sectile.engine.api.command.Command
import dev.sectile.engine.api.command.CommandSender
import dev.sectile.engine.api.command.argument.CommandArg
import dev.sectile.engine.api.command.argument.CommandFlag
import dev.sectile.engine.api.command.argument.TabContext
import dev.sectile.network.protocol.command.contracts.CommandArgData
import dev.sectile.network.protocol.command.contracts.CommandNodeData
import dev.sectile.network.protocol.command.contracts.CommandOptionData

/**
 * Immutable snapshot of a registered [Command] tree, built once by [compileCommand] at registration.
 *
 * Everything the parser, the completer and the tree packet need (usage line, hint, arg type ids,
 * permission, class loader) is computed here, so no stage formats or walks the user's [Command]
 * again. Properties that a [Command] could still change after registration (description,
 * permission, subcommands...) are frozen at registration time.
 *
 * ```
 * /warp <name>                 path = "warp"     usageText = "/warp <name>"   hint = " ..."
 *  └─ go <target>              path = "warp/go"  usageText = "/warp go <target>"
 *        arg 0 with completer  argTypeId = "cmd:warp/go:0"
 * ```
 */
class CompiledCommand internal constructor(
    /** The user's command; only its executor, failure hook and flags are consulted after compilation. */
    val source: Command,
    /** Canonical names joined by `/`, e.g. `warp/go`. */
    val path: String,
    override val name: String,
    override val aliases: List<String>,
    override val description: String?,
    override val usageText: String,
    override val hint: String,
    val permission: String,
    /** Class loader of the root command, installed as context loader around plugin code. */
    val classLoader: ClassLoader?,
    override val subcommands: List<CompiledCommand>,
    override val requiredArgs: List<CompiledArg>,
    override val optionalArgs: List<CompiledOption>,
    /** Args of this node and all its subcommands that register their own completer type id. */
    val ownedCompleters: List<CompiledArg>,
) : CommandNodeData<CompiledCommand> {

    fun isVisibleTo(sender: CommandSender): Boolean = permission.isEmpty() || sender.hasPermission(permission)

    /** Case-insensitive lookup by name first, then by alias (same rule as root commands). */
    fun findSubcommand(token: String): CompiledCommand? {
        for (i in subcommands.indices) {
            if (subcommands[i].name.equals(token, ignoreCase = true)) return subcommands[i]
        }
        for (i in subcommands.indices) {
            val aliases = subcommands[i].aliases
            for (j in aliases.indices) {
                if (aliases[j].equals(token, ignoreCase = true)) return subcommands[i]
            }
        }
        return null
    }

    fun findFlag(token: String): CommandFlag? = source.findFlag(token)
}

/** A positional argument with its resolved [argTypeId]. */
class CompiledArg internal constructor(
    override val name: String,
    override val argTypeId: String,
    override val description: String?,
    val completer: (TabContext.() -> Iterable<String>)?,
    /** True when this arg registers [completer] under [argTypeId] (not a built-in id). */
    val ownsCompleter: Boolean,
) : CommandArgData {
    override val argTypeName: String get() = name
    override val valueCount: Int get() = 0
}

/** A `--flag`; flags never take a value. */
class CompiledOption internal constructor(
    override val name: String,
    override val description: String?,
) : CommandOptionData {
    override val hint: String get() = ""
    override val argTypeId: String? get() = null
}

/** Arg type ids served by the registry itself; they are never owned by a command. */
internal val BUILTIN_ARG_TYPE_IDS: Set<String> = setOf("string", "boolean", "player", "world")

/** Pure: builds the immutable tree of [command]. Does not touch any registry. */
internal fun compileCommand(command: Command): CompiledCommand = compileNode(command, command.name, command.javaClass.classLoader)

private fun compileNode(command: Command, path: String, classLoader: ClassLoader?): CompiledCommand {
    val args = command.args
    val compiledArgs = ArrayList<CompiledArg>(args.size)
    for (i in args.indices) compiledArgs.add(compileArg(args[i], path, i))

    val flags = command.flags
    val compiledFlags = ArrayList<CompiledOption>(flags.size)
    for (flag in flags) compiledFlags.add(CompiledOption("--${flag.name}", flag.description))

    val subs = command.subcommands
    val compiledSubs = ArrayList<CompiledCommand>(subs.size)
    for (sub in subs) compiledSubs.add(compileNode(sub, "$path/${sub.name}", classLoader))

    var owned: ArrayList<CompiledArg>? = null
    for (arg in compiledArgs) if (arg.ownsCompleter) (owned ?: ArrayList<CompiledArg>(2).also { owned = it }).add(arg)
    for (sub in compiledSubs) if (sub.ownedCompleters.isNotEmpty()) (owned ?: ArrayList<CompiledArg>(2).also { owned = it }).addAll(sub.ownedCompleters)

    val rawAliases = command.aliases
    val aliases = ArrayList<String>(rawAliases.size)
    for (alias in rawAliases) aliases.add(alias)

    return CompiledCommand(
        source = command,
        path = path,
        name = command.name,
        aliases = aliases,
        description = command.description,
        usageText = usageText(path, args),
        hint = hint(command),
        permission = command.permission,
        classLoader = classLoader,
        subcommands = compiledSubs,
        requiredArgs = compiledArgs,
        optionalArgs = compiledFlags,
        ownedCompleters = owned ?: emptyList(),
    )
}

private fun compileArg(arg: CommandArg, path: String, index: Int): CompiledArg {
    val completer = arg.completer
    val typeId = arg.typeId ?: if (completer != null) "cmd:$path:$index" else "string"
    return CompiledArg(
        name = arg.name,
        argTypeId = typeId,
        description = arg.description,
        completer = completer,
        ownsCompleter = completer != null && typeId !in BUILTIN_ARG_TYPE_IDS,
    )
}

/** `/warp go <target>` from path `warp/go`. */
private fun usageText(path: String, args: List<CommandArg>): String = buildString {
    append('/')
    for (c in path) append(if (c == '/') ' ' else c)
    for ((name) in args) append(" <").append(name).append('>')
}

private fun hint(command: Command): String {
    if (command.subcommands.isNotEmpty()) return " ..."
    val args = command.args
    if (args.isEmpty()) return ""
    return buildString {
        for (i in args.indices) {
            if (i > 0) append(' ')
            append('<').append(args[i].name).append('>')
        }
    }
}
