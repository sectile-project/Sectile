package dev.sectile.engine.api.command

/**
 * Handle of one registration. [unregister] is idempotent: only the first call has an effect.
 * `use { }` / [close] unregisters too.
 */
interface CommandRegistration : AutoCloseable {
    val command: Command

    fun unregister()

    override fun close() = unregister()
}

/**
 * A [CommandDispatcher] that can also register commands.
 *
 * Plugins only ever see the one from `scope.commands()`: everything registered there is unregistered
 * when the plugin's scope closes (disable, hot-reload). `Engine.commands` is read-only on purpose.
 *
 * Rules:
 * - Names and aliases are case-insensitive; a command name always wins over another command's alias.
 * - Registering a name that is already taken replaces the previous command.
 * - The command tree is compiled at registration: later changes to a [Command]'s properties are not seen.
 * - Thread-safe; every change re-syncs the client command tree once (a batch counts as one change).
 */
interface CommandRegistry : CommandDispatcher {
    /**
     * @throws IllegalArgumentException if the command name is blank.
     * @throws IllegalStateException if a completer type id is owned by another command, or the scope is closed.
     */
    @Throws(IllegalArgumentException::class, IllegalStateException::class)
    fun register(command: Command): CommandRegistration

    /** Registers all [commands] as one change; same failures as [register], and then nothing is registered. */
    @Throws(IllegalArgumentException::class, IllegalStateException::class)
    fun register(vararg commands: Command): List<CommandRegistration>

    /** Unregisters the command whose canonical name is [name] (aliases do not match). */
    fun unregister(name: String): Boolean

    /** Unregisters [command] if it is the registered instance. */
    fun unregister(command: Command): Boolean
}
