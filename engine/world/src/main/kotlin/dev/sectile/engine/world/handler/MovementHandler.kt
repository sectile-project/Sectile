package dev.sectile.engine.world.handler

import dev.sectile.engine.internal.InternalPlayer
import dev.sectile.engine.internal.registry.InternalPlayerRegistry
import dev.sectile.network.api.buffer.ReadBuffer
import dev.sectile.network.api.packet.PacketDefinition
import dev.sectile.network.api.packet.handler.PacketHandler
import dev.sectile.network.api.player.connection.PlayerConnection
import dev.sectile.network.protocol.ProtocolPacketTable

object MovementHandler : PacketHandler {
    override val definition: PacketDefinition = ProtocolPacketTable.CLIENT_MOVEMENT

    private const val MOVEMENT_ABS_POS_OFFSET = 12
    private const val MOVEMENT_LOOK_OFFSET = 48

    override fun handle(
        connection: PlayerConnection,
        buffer: ReadBuffer,
    ) {
        val player = InternalPlayerRegistry.byConnection(connection) as? InternalPlayer ?: return

        val base = buffer.index
        val nullBits = buffer.readUnsignedByte()
        val hasPosition = (nullBits and 0x04) != 0
        val hasLook = (nullBits and 0x10) != 0
        if (!hasPosition && !hasLook) return

        var x = 0.0
        var y = 0.0
        var z = 0.0
        if (hasPosition) {
            buffer.skipTo(base + MOVEMENT_ABS_POS_OFFSET)
            x = buffer.readDouble()
            y = buffer.readDouble()
            z = buffer.readDouble()
            if (!x.isFinite() || !y.isFinite() || !z.isFinite()) return
        }

        var yaw = 0.0f
        var pitch = 0.0f
        if (hasLook) {
            buffer.skipTo(base + MOVEMENT_LOOK_OFFSET)
            yaw = buffer.readFloat()
            pitch = buffer.readFloat()
            if (!yaw.isFinite() || !pitch.isFinite()) return
        }

        if (hasPosition) {
            player.x = x
            player.y = y
            player.z = z
        }

        if (hasLook) {
            player.yaw = yaw
            player.pitch = pitch
        }
    }
}
