package dev.sectile.engine.world

import dev.sectile.engine.api.player.Player
import dev.sectile.engine.api.world.World
import dev.sectile.engine.internal.InternalPlayer
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

class SimpleWorld(
    override val id: String,
    override val name: String,
) : World {

    private val _players: MutableSet<Player> = ConcurrentHashMap.newKeySet()
    override val players: Set<Player> = Collections.unmodifiableSet(_players)

    override fun add(player: Player) {
        if (_players.add(player)) {
            if (player is InternalPlayer) {
                player.world = this
            }
        }
    }

    override fun remove(player: Player) {
        _players.remove(player)
    }
}
