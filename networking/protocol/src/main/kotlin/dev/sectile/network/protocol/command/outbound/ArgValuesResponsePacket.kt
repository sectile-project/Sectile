package dev.sectile.network.protocol.command.outbound

import dev.sectile.network.api.buffer.WriteBuffer
import dev.sectile.network.api.packet.OutboundPacket
import dev.sectile.network.api.packet.PacketDefinition
import dev.sectile.network.protocol.DataSize
import dev.sectile.network.protocol.ProtocolPacketTable
import dev.sectile.network.protocol.shared.checkCommandArrayBounds
import dev.sectile.network.protocol.shared.writeStringSlot

private const val VARIABLE_BLOCK_START = 14

/**
 * Answers an ArgValuesRequest with the first [count] entries of [values].
 *
 * Sectile never sends continuations, so the continuation list is [count] `false` values written in a
 * loop; the caller passes its own list plus a limit instead of copying or truncating it.
 */
class ArgValuesResponsePacket(
    private val argTypeId: String,
    private val values: List<String>,
    private val count: Int = values.size,
    private val isComplete: Boolean = true,
) : OutboundPacket {

    init {
        require(count in 0..values.size) { "count $count outside 0..${values.size}" }
    }

    override val definition: PacketDefinition = ProtocolPacketTable.ARG_VALUES_RESPONSE

    override fun write(buf: WriteBuffer) {
        checkCommandArrayBounds(count, "Values")
        buf.writeByte(0x07) // argTypeId, values, continuations are never null
        buf.writeBoolean(isComplete)

        val argTypeIdSlot = buf.reserveOffset()
        val valuesSlot = buf.reserveOffset()
        val continuationsSlot = buf.reserveOffset()
        val varBlockStart = buf.index

        buf.writeStringSlot(argTypeIdSlot, varBlockStart, argTypeId)

        buf.writeIntAt(valuesSlot, buf.index - varBlockStart)
        buf.writeVarInt(count)
        for (i in 0 until count) buf.writeVarString(values[i], DataSize.MAX_STRING_LENGTH)

        buf.writeIntAt(continuationsSlot, buf.index - varBlockStart)
        buf.writeVarInt(count)
        for (i in 0 until count) buf.writeBoolean(false)
    }

    override fun size(): Int {
        var total = VARIABLE_BLOCK_START + DataSize.varStringSize(argTypeId) + 2 * DataSize.varInt(count) + count * DataSize.BOOLEAN
        for (i in 0 until count) total += DataSize.varStringSize(values[i])
        return total
    }
}
