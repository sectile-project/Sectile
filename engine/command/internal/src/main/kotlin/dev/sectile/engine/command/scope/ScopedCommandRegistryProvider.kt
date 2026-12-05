package dev.sectile.engine.command.scope

import dev.sectile.engine.api.command.Command
import dev.sectile.engine.api.command.CommandRegistration
import dev.sectile.engine.api.command.CommandRegistry
import dev.sectile.engine.command.DefaultCommandRegistry
import dev.sectile.kernel.plugin.scope.provider.CloseableDependencyProvider
import dev.sectile.kernel.plugin.scope.provider.ProtectedDependencyProvider

/**
 * The `CommandRegistry` a plugin gets from `scope.commands()`.
 *
 * Reads go straight to the root registry. Registrations are tracked here: the plugin can only
 * unregister its own commands, and [close] (plugin disable / hot-reload) removes all of them with a
 * single registry change and a single tree sync.
 *
 * Thread-safety: [lock] guards [owned] and [closed]; the root registry is never called while holding it.
 */
class ScopedCommandRegistryProvider(
    private val root: DefaultCommandRegistry,
    override val type: Class<CommandRegistry> = CommandRegistry::class.java,
) : CommandRegistry by root,
    CloseableDependencyProvider<CommandRegistry>,
    ProtectedDependencyProvider {

    private val lock = Any()
    private val owned = ArrayList<Command>()

    @Volatile
    private var closed = false

    /** @throws IllegalStateException if the scope is already closed. */
    override fun register(command: Command): CommandRegistration = registerAll(arrayOf(command))[0]

    /** @throws IllegalStateException if the scope is already closed. */
    override fun register(vararg commands: Command): List<CommandRegistration> = registerAll(commands)

    private fun registerAll(commands: Array<out Command>): List<CommandRegistration> {
        synchronized(lock) { checkOpen() }
        root.register(*commands)
        val lateClose = synchronized(lock) {
            if (!closed) {
                for (command in commands) if (!owned.contains(command)) owned.add(command)
            }
            closed
        }
        if (lateClose) {
            // close() ran while we were registering: undo, the scope must not leak commands.
            root.unregisterAll(commands.asList())
            checkOpen()
        }
        val out = ArrayList<CommandRegistration>(commands.size)
        for (command in commands) out.add(ScopedRegistration(command))
        return out
    }

    override fun unregister(name: String): Boolean {
        val target = synchronized(lock) {
            owned.firstOrNull { it.name.equals(name, ignoreCase = true) }?.also { owned.remove(it) }
        } ?: return false
        return root.unregister(target)
    }

    override fun unregister(command: Command): Boolean {
        val removed = synchronized(lock) { owned.remove(command) }
        return removed && root.unregister(command)
    }

    override fun provide(): CommandRegistry = this

    override fun close() {
        val snapshot = synchronized(lock) {
            if (closed) return
            closed = true
            ArrayList(owned).also { owned.clear() }
        }
        if (snapshot.isNotEmpty()) root.unregisterAll(snapshot)
    }

    private fun checkOpen() = check(!closed) { "CommandRegistry scope is already closed" }

    private inner class ScopedRegistration(override val command: Command) : CommandRegistration {
        override fun unregister() {
            unregister(command)
        }
    }
}
