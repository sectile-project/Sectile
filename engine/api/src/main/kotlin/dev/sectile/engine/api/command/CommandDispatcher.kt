package dev.sectile.engine.api.command

import dev.sectile.engine.api.player.Player

/**
 * Read-only access to the registered commands: lookup, execution and completion. Thread-safe.
 *
 * Names are matched case-insensitively. Nothing here writes text to a sender on its own: problems are
 * reported as [CommandFailure]s (see [Command.onFailure]).
 */
interface CommandDispatcher {
    /** Snapshot of the registered root commands, in registration order. */
    val all: Collection<Command>

    /** The root command named or aliased [nameOrAlias] (case-insensitive), or null. */
    fun resolve(nameOrAlias: String): Command?

    /** Completions for [argTypeId] starting with [partial], at most [limit], without duplicates. */
    fun completeArgType(sender: CommandSender, argTypeId: String, partial: String, limit: Int = Int.MAX_VALUE): List<String>

    /** Tells clients to drop cached values for [argTypeIds] (e.g. after the set of warps changed). */
    fun invalidateArgCache(vararg argTypeIds: String)

    /** Re-sends the command tree [player] can see (e.g. after their permissions changed). */
    fun syncCommandTree(player: Player)

    fun syncCommandTreeToAll()

    /**
     * Runs [commandLine] (leading `/` optional) as [sender].
     *
     * @return `true` only if an executor ran and returned normally.
     */
    fun execute(sender: CommandSender, commandLine: String): Boolean

    /** Suggestions for the word under [cursorIndex], honoring quotes like [execute] does. */
    fun suggest(
        sender: CommandSender,
        commandLine: String,
        cursorIndex: Int = commandLine.length,
    ): List<String>
}
