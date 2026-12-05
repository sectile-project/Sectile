package dev.sectile.engine.command.boot

import dev.sectile.engine.api.Engine
import dev.sectile.engine.api.player.Player
import dev.sectile.engine.command.CommandSync
import dev.sectile.engine.command.compiled.CompiledCommand
import dev.sectile.network.api.Network
import dev.sectile.network.api.player.connection.PlayerConnection
import dev.sectile.network.protocol.command.outbound.ArgCacheInvalidationPacket
import dev.sectile.network.protocol.command.outbound.CommandTreeSyncPacket

/**
 * Sends registry changes to clients: one [CommandTreeSyncPacket] per online player (each filtered by
 * that player's permissions, written straight from the compiled snapshot) and arg-cache invalidations.
 */
internal class NetworkCommandSync : CommandSync {

    override fun syncTree(player: Player, commands: List<CompiledCommand>) {
        if (!player.connection.isOnline()) return
        player.connection.sendPacket(CommandTreeSyncPacket(commands) { it.isVisibleTo(player) })
    }

    override fun syncTreeToAll(commands: List<CompiledCommand>) {
        if (!Engine.isInitialized()) return
        for (player in Engine.players.all()) syncTree(player, commands)
    }

    override fun invalidateArgCache(argTypeIds: List<String>) {
        if (argTypeIds.isEmpty() || !Engine.isInitialized()) return
        val players = Engine.players.all()
        val connections = ArrayList<PlayerConnection>(players.size)
        for (player in players) if (player.connection.isOnline()) connections.add(player.connection)
        if (connections.isEmpty()) return

        val packet = ArgCacheInvalidationPacket(argTypeIds)
        if (connections.size > 1 && Network.isInitialized()) {
            Network.packetsSender.sendPacket(connections, packet)
        } else {
            for (connection in connections) connection.sendPacket(packet)
        }
    }
}
