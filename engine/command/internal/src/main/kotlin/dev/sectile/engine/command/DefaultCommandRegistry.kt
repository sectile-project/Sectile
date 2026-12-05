package dev.sectile.engine.command

import dev.sectile.engine.api.Engine
import dev.sectile.engine.api.command.Command
import dev.sectile.engine.api.command.CommandFailure
import dev.sectile.engine.api.command.CommandRegistration
import dev.sectile.engine.api.command.CommandRegistry
import dev.sectile.engine.api.command.CommandSender
import dev.sectile.engine.api.command.argument.TabContext
import dev.sectile.engine.api.player.Player
import dev.sectile.engine.command.compiled.CompiledArg
import dev.sectile.engine.command.compiled.CompiledCommand
import dev.sectile.engine.command.compiled.compileCommand
import dev.sectile.engine.command.completion.suggestLine
import dev.sectile.engine.command.parser.parseAndExecute
import dev.sectile.engine.command.tokenizer.tokenizeCommand
import dev.sectile.kernel.Kernel
import dev.sectile.kernel.logger.Logger
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The root command registry.
 *
 * State is one immutable [RegistryState] published through a volatile field (copy-on-write):
 * reads (`resolve`, `execute`, completion, tree sync) never lock, and every mutation builds a new
 * state under [registrationLock] after validating it (validate-before-mutate). Mutations are rare
 * (plugin enable/disable), lookups are hot.
 *
 * Invariants:
 * - Names and aliases are case-insensitive; a command name always wins over another command's alias.
 * - Registering a name that already exists replaces the previous command (logged).
 * - Each custom completer type id has exactly one owning command; a registration that would steal
 *   one fails with [IllegalStateException] and changes nothing.
 * - [CommandSync.syncTreeToAll] runs once per mutation, outside the lock.
 */
class DefaultCommandRegistry(
    private val config: CommandConfig = CommandConfig(),
    private val logger: Logger = Kernel.globalLogger,
    private val sync: CommandSync = NoCommandSync,
) : CommandRegistry {

    private val registrationLock = Any()

    @Volatile
    private var state = EMPTY_STATE

    /** Registration-ordered immutable snapshot of the compiled roots. */
    internal val commands: List<CompiledCommand>
        get() = state.commands

    override val all: Collection<Command>
        get() = state.sources

    override fun register(command: Command): CommandRegistration = registerAll(arrayOf(command))[0]

    override fun register(vararg commands: Command): List<CommandRegistration> = registerAll(commands)

    private fun registerAll(commands: Array<out Command>): List<CommandRegistration> {
        val compiled = ArrayList<CompiledCommand>(commands.size)
        for (command in commands) {
            require(command.name.isNotBlank()) { "Registered command must have a non-blank name." }
            compiled.add(compileCommand(command))
        }

        val next = synchronized(registrationLock) {
            var list = state.commands
            for (node in compiled) list = withCommand(list, node)
            registryStateOf(list).also { state = it }
        }
        sync.syncTreeToAll(next.commands)

        val registrations = ArrayList<CommandRegistration>(commands.size)
        for (command in commands) registrations.add(DefaultRegistration(command))
        return registrations
    }

    /** Returns [list] with [node] added, replacing a command of the same name. Validates first. */
    private fun withCommand(list: List<CompiledCommand>, node: CompiledCommand): List<CompiledCommand> {
        var replacedIndex = -1
        for (i in list.indices) {
            if (list[i].name.equals(node.name, ignoreCase = true)) {
                replacedIndex = i
                break
            }
        }
        val replaced = if (replacedIndex >= 0) list[replacedIndex] else null
        checkCompleterOwnership(list, node, replaced)

        if (replaced != null && replaced.source !== node.source) {
            logger.warn("Command '/${node.name}' replaced a previously registered command with the same name.")
        }
        val out = ArrayList<CompiledCommand>(list.size + 1)
        for (i in list.indices) if (i != replacedIndex) out.add(list[i])
        out.add(node)
        return out
    }

    /**
     * @throws IllegalStateException if [node] declares a completer type id owned by a command
     *   other than [replaced].
     */
    private fun checkCompleterOwnership(list: List<CompiledCommand>, node: CompiledCommand, replaced: CompiledCommand?) {
        for (arg in node.ownedCompleters) {
            for (other in list) {
                if (other === replaced) continue
                for (owned in other.ownedCompleters) {
                    check(owned.argTypeId != arg.argTypeId) {
                        "Argument type '${arg.argTypeId}' of command '/${node.name}' is already registered by command '/${other.name}'."
                    }
                }
            }
        }
    }

    override fun unregister(name: String): Boolean = removeWhere { it.name.equals(name, ignoreCase = true) }

    override fun unregister(command: Command): Boolean = removeWhere { it.source === command }

    /** Removes every command in [commands] with a single state swap and a single tree sync. */
    fun unregisterAll(commands: Collection<Command>): Boolean = removeWhere { node ->
        var match = false
        for (command in commands) {
            if (node.source === command) {
                match = true
                break
            }
        }
        match
    }

    private inline fun removeWhere(predicate: (CompiledCommand) -> Boolean): Boolean {
        val next = synchronized(registrationLock) {
            val current = state.commands
            val out = ArrayList<CompiledCommand>(current.size)
            for (node in current) if (!predicate(node)) out.add(node)
            if (out.size == current.size) return false
            registryStateOf(out).also { state = it }
        }
        sync.syncTreeToAll(next.commands)
        return true
    }

    override fun resolve(nameOrAlias: String): Command? = resolveCompiled(nameOrAlias)?.source

    fun resolveCompiled(nameOrAlias: String): CompiledCommand? = state.index[nameOrAlias.lowercase(Locale.ROOT)]

    override fun completeArgType(
        sender: CommandSender,
        argTypeId: String,
        partial: String,
        limit: Int,
    ): List<String> {
        val prefix = partial.trim()
        when (argTypeId) {
            "string" -> return emptyList()

            "boolean" -> return filterSuggestions(BOOLEAN_VALUES, prefix, limit)

            "player" -> {
                if (!Engine.isInitialized()) return emptyList()
                val players = Engine.players.all()
                val out = ArrayList<String>(minOf(players.size, limit))
                for (player in players) addSuggestion(out, player.username, prefix, limit)
                return out
            }

            "world" -> {
                if (!Engine.isInitialized()) return emptyList()
                val worlds = Engine.worlds.all()
                val out = ArrayList<String>(minOf(worlds.size, limit))
                for (world in worlds) addSuggestion(out, world.id, prefix, limit)
                return out
            }
        }
        val owner = state.completers[argTypeId] ?: return emptyList()
        val completer = owner.arg.completer ?: return emptyList()
        val raw = withCommandClassLoader(owner.classLoader) { TabContext(sender, partial).completer() }
        return filterSuggestions(raw, prefix, limit)
    }

    override fun invalidateArgCache(vararg argTypeIds: String) {
        if (argTypeIds.isNotEmpty()) sync.invalidateArgCache(argTypeIds.asList())
    }

    override fun syncCommandTree(player: Player) = sync.syncTree(player, state.commands)

    override fun syncCommandTreeToAll() = sync.syncTreeToAll(state.commands)

    override fun execute(sender: CommandSender, commandLine: String): Boolean {
        val tokens = try {
            tokenizeCommand(commandLine)
        } catch (ex: IllegalArgumentException) {
            reportGlobal(sender, CommandFailure.InvalidSyntax(commandLine, ex.message))
            return false
        }
        if (tokens.isEmpty()) return false

        val commandName = tokens[0]
        val command = resolveCompiled(commandName)
        if (command == null) {
            reportGlobal(sender, CommandFailure.UnknownCommand(commandName))
            return false
        }

        logger.info("${sender.name} executed command: /$commandLine")

        return withCommandClassLoader(command.classLoader) {
            parseAndExecute(sender, command, tokens) { failure, chain ->
                if (failure is CommandFailure.ExecutionFailed) {
                    logger.error("Failed to execute command '/$commandLine' for ${sender.name}", failure.cause)
                }
                report(sender, failure, chain)
            }
        }
    }

    /**
     * Routes [failure] from the deepest command of [chain] up to the root, then to [CommandConfig.onFailure].
     * Handlers are plugin code: a throwing handler is logged and treated as unhandled.
     */
    private fun report(sender: CommandSender, failure: CommandFailure.OfCommand, chain: List<CompiledCommand>) {
        for (i in chain.indices.reversed()) {
            val handled = try {
                chain[i].source.onFailure(sender, failure)
            } catch (thrown: Throwable) {
                logger.error("Failure handler of command '/${chain[i].path}' threw", thrown)
                false
            }
            if (handled) return
        }
        reportGlobal(sender, failure)
    }

    private fun reportGlobal(sender: CommandSender, failure: CommandFailure) {
        try {
            config.onFailure(sender, failure)
        } catch (thrown: Throwable) {
            logger.error("Server-wide command failure handler threw", thrown)
        }
    }

    override fun suggest(
        sender: CommandSender,
        commandLine: String,
        cursorIndex: Int,
    ): List<String> = suggestLine(sender, state.commands, ::resolveCompiled, commandLine, cursorIndex)

    private inner class DefaultRegistration(
        override val command: Command,
    ) : CommandRegistration {
        private val unregistered = AtomicBoolean(false)

        override fun unregister() {
            if (unregistered.compareAndSet(false, true)) {
                unregister(command)
            }
        }
    }
}

private val BOOLEAN_VALUES = listOf("true", "false")

/** A custom completer and the root command (class loader) that owns it. */
private class CompleterOwner(
    val arg: CompiledArg,
    val classLoader: ClassLoader?,
)

/**
 * Immutable registry contents. [index] maps lowercase names and aliases to roots; names are put last
 * so they win over aliases, and later registrations win alias conflicts.
 */
private class RegistryState(
    val commands: List<CompiledCommand>,
    val sources: List<Command>,
    val index: Map<String, CompiledCommand>,
    val completers: Map<String, CompleterOwner>,
)

private val EMPTY_STATE = RegistryState(emptyList(), emptyList(), emptyMap(), emptyMap())

private fun registryStateOf(commands: List<CompiledCommand>): RegistryState {
    val sources = ArrayList<Command>(commands.size)
    val index = HashMap<String, CompiledCommand>(commands.size * 4)
    val completers = HashMap<String, CompleterOwner>()
    for (node in commands) {
        sources.add(node.source)
        for (alias in node.aliases) {
            if (alias.isNotBlank()) index[alias.lowercase(Locale.ROOT)] = node
        }
        for (arg in node.ownedCompleters) completers[arg.argTypeId] = CompleterOwner(arg, node.classLoader)
    }
    for (node in commands) index[node.name.lowercase(Locale.ROOT)] = node
    return RegistryState(commands, sources, index, completers)
}

/** Case-insensitive prefix filter without intermediate collections; keeps the first [limit] distinct matches. */
private fun filterSuggestions(raw: Iterable<String>, prefix: String, limit: Int): List<String> {
    val out = ArrayList<String>(if (raw is Collection<*>) minOf(raw.size, limit) else minOf(16, limit))
    for (candidate in raw) {
        if (out.size >= limit) break
        addSuggestion(out, candidate, prefix, limit)
    }
    return out
}

/** Adds [candidate] if it matches [prefix], is new, and [out] has room. Linear `contains`: [out] is bounded by [limit]. */
private fun addSuggestion(out: ArrayList<String>, candidate: String, prefix: String, limit: Int) {
    if (out.size < limit && candidate.startsWith(prefix, ignoreCase = true) && !out.contains(candidate)) out.add(candidate)
}

internal inline fun <T> withCommandClassLoader(classLoader: ClassLoader?, block: () -> T): T {
    if (classLoader == null) return block()
    val thread = Thread.currentThread()
    val previous = thread.contextClassLoader
    if (previous === classLoader) return block()
    thread.contextClassLoader = classLoader
    return try {
        block()
    } finally {
        thread.contextClassLoader = previous
    }
}
