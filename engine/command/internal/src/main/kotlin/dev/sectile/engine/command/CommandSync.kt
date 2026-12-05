package dev.sectile.engine.command

import dev.sectile.engine.api.player.Player
import dev.sectile.engine.command.compiled.CompiledCommand

/**
 * Client-facing side effects of the registry, implemented over the network by the boot module.
 *
 * The registry decides *when* (after a registration change, on request) and passes its current
 * immutable snapshot; implementations decide *how*. Calls happen outside the registry lock.
 */
interface CommandSync {
    fun syncTree(player: Player, commands: List<CompiledCommand>)

    /** Called exactly once per registry change, including batch removals such as a scope close. */
    fun syncTreeToAll(commands: List<CompiledCommand>)

    fun invalidateArgCache(argTypeIds: List<String>)
}

/** Used when no network is attached (tests, tools). */
object NoCommandSync : CommandSync {
    override fun syncTree(player: Player, commands: List<CompiledCommand>) = Unit
    override fun syncTreeToAll(commands: List<CompiledCommand>) = Unit
    override fun invalidateArgCache(argTypeIds: List<String>) = Unit
}
