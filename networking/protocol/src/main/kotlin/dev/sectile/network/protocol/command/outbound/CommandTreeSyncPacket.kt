package dev.sectile.network.protocol.command.outbound

import dev.sectile.network.api.buffer.WriteBuffer
import dev.sectile.network.api.packet.OutboundPacket
import dev.sectile.network.api.packet.PacketDefinition
import dev.sectile.network.protocol.DataSize
import dev.sectile.network.protocol.ProtocolFormatException
import dev.sectile.network.protocol.ProtocolPacketTable
import dev.sectile.network.protocol.command.contracts.CommandArgData
import dev.sectile.network.protocol.command.contracts.CommandNodeData
import dev.sectile.network.protocol.command.contracts.CommandOptionData
import dev.sectile.network.protocol.shared.checkCommandArrayBounds
import dev.sectile.network.protocol.shared.writeStringListSlot
import dev.sectile.network.protocol.shared.writeStringSlot

private const val PACKET_VARIABLE_BLOCK_START = 1
private const val NODE_VARIABLE_BLOCK_START = 42
private const val ARG_VARIABLE_BLOCK_START = 21
private const val OPTION_VARIABLE_BLOCK_START = 17
private const val MAX_NESTING_DEPTH = 32

/**
 * Sends the commands a player can see.
 *
 * Nodes are written directly from [roots]; [isVisible] filters roots and subcommands at every depth.
 * [size] and [write] walk the same filtered tree, so [isVisible] must be deterministic for the
 * lifetime of the packet.
 *
 * Node layout (fixed block, then variable block):
 * ```
 * nullBits0 nullBits1 | name aliases usage desc variants(-1) subs subHints required optional overrides(-1)
 * ```
 */
class CommandTreeSyncPacket<N : CommandNodeData<N>>(
    val roots: List<N>,
    val isVisible: (N) -> Boolean,
) : OutboundPacket {

    override val definition: PacketDefinition = ProtocolPacketTable.COMMAND_TREE_SYNC

    override fun write(buf: WriteBuffer) {
        buf.writeByte(0x01)
        val count = countVisible(roots)
        checkCommandArrayBounds(count, "Commands")
        buf.writeVarInt(count)
        for (i in roots.indices) {
            val node = roots[i]
            if (isVisible(node)) writeNode(buf, node, 0)
        }
    }

    override fun size(): Int {
        var total = PACKET_VARIABLE_BLOCK_START + DataSize.varInt(countVisible(roots))
        for (i in roots.indices) {
            val node = roots[i]
            if (isVisible(node)) total += nodeSize(node, 0)
        }
        return total
    }

    private fun countVisible(nodes: List<N>): Int {
        var count = 0
        for (i in nodes.indices) if (isVisible(nodes[i])) count++
        return count
    }

    private fun writeNode(buf: WriteBuffer, node: N, depth: Int) {
        checkDepth(depth)
        val description = node.description

        var nullBits0 = 0xE7 // name, aliases, usage, subcommands, subHints, requiredArgs are never null
        if (description != null) nullBits0 = nullBits0 or 0x08
        buf.writeByte(nullBits0)
        buf.writeByte(0x01) // optionalArgs is never null

        val nameSlot = buf.reserveOffset()
        val aliasesSlot = buf.reserveOffset()
        val usageSlot = buf.reserveOffset()
        val descSlot = buf.reserveOffset()
        val variantsSlot = buf.reserveOffset()
        val subcommandsSlot = buf.reserveOffset()
        val subHintsSlot = buf.reserveOffset()
        val requiredSlot = buf.reserveOffset()
        val optionalSlot = buf.reserveOffset()
        val overridesSlot = buf.reserveOffset()
        val varBlockStart = buf.index

        buf.writeStringSlot(nameSlot, varBlockStart, node.name)
        buf.writeStringListSlot(aliasesSlot, varBlockStart, node.aliases, "Aliases")
        buf.writeStringSlot(usageSlot, varBlockStart, node.usageText)
        buf.writeStringSlot(descSlot, varBlockStart, description)
        buf.writeIntAt(variantsSlot, -1)

        val subs = node.subcommands
        val visibleSubs = countVisible(subs)
        checkCommandArrayBounds(visibleSubs, "Subcommands")
        buf.writeIntAt(subcommandsSlot, buf.index - varBlockStart)
        buf.writeVarInt(visibleSubs)
        for (i in subs.indices) if (isVisible(subs[i])) writeNode(buf, subs[i], depth + 1)

        buf.writeIntAt(subHintsSlot, buf.index - varBlockStart)
        buf.writeVarInt(visibleSubs)
        for (i in subs.indices) {
            if (isVisible(subs[i])) buf.writeVarString(subs[i].hint, DataSize.MAX_STRING_LENGTH)
        }

        val required = node.requiredArgs
        checkCommandArrayBounds(required.size, "RequiredArgs")
        buf.writeIntAt(requiredSlot, buf.index - varBlockStart)
        buf.writeVarInt(required.size)
        for (i in required.indices) writeArg(buf, required[i])

        val optional = node.optionalArgs
        checkCommandArrayBounds(optional.size, "OptionalArgs")
        buf.writeIntAt(optionalSlot, buf.index - varBlockStart)
        buf.writeVarInt(optional.size)
        for (i in optional.indices) writeOption(buf, optional[i])

        buf.writeIntAt(overridesSlot, -1)
    }

    private fun nodeSize(node: N, depth: Int): Int {
        checkDepth(depth)
        var total = NODE_VARIABLE_BLOCK_START +
            DataSize.varStringSize(node.name) +
            DataSize.stringListSize(node.aliases) +
            DataSize.varStringSize(node.usageText)
        node.description?.let { total += DataSize.varStringSize(it) }

        val subs = node.subcommands
        val visibleSubs = countVisible(subs)
        total += 2 * DataSize.varInt(visibleSubs)
        for (i in subs.indices) {
            val sub = subs[i]
            if (isVisible(sub)) total += nodeSize(sub, depth + 1) + DataSize.varStringSize(sub.hint)
        }

        val required = node.requiredArgs
        total += DataSize.varInt(required.size)
        for (i in required.indices) total += argSize(required[i])

        val optional = node.optionalArgs
        total += DataSize.varInt(optional.size)
        for (i in optional.indices) total += optionSize(optional[i])
        return total
    }
}

private fun checkDepth(depth: Int) {
    if (depth > MAX_NESTING_DEPTH) {
        throw ProtocolFormatException("CommandTreeEntry nesting depth exceeded $MAX_NESTING_DEPTH")
    }
}

private fun writeArg(buf: WriteBuffer, arg: CommandArgData) {
    val description = arg.description
    var nullBits = 0x07 // name, argTypeId, argTypeName are never null
    if (description != null) nullBits = nullBits or 0x08
    buf.writeByte(nullBits)
    buf.writeInt(arg.valueCount)

    val nameSlot = buf.reserveOffset()
    val typeIdSlot = buf.reserveOffset()
    val typeNameSlot = buf.reserveOffset()
    val descSlot = buf.reserveOffset()
    val varBlockStart = buf.index

    buf.writeStringSlot(nameSlot, varBlockStart, arg.name)
    buf.writeStringSlot(typeIdSlot, varBlockStart, arg.argTypeId)
    buf.writeStringSlot(typeNameSlot, varBlockStart, arg.argTypeName)
    buf.writeStringSlot(descSlot, varBlockStart, description)
}

private fun argSize(arg: CommandArgData): Int {
    var total = ARG_VARIABLE_BLOCK_START +
        DataSize.varStringSize(arg.name) +
        DataSize.varStringSize(arg.argTypeId) +
        DataSize.varStringSize(arg.argTypeName)
    arg.description?.let { total += DataSize.varStringSize(it) }
    return total
}

private fun writeOption(buf: WriteBuffer, option: CommandOptionData) {
    val argTypeId = option.argTypeId
    val description = option.description
    var nullBits = 0x03 // name, hint are never null
    if (argTypeId != null) nullBits = nullBits or 0x04
    if (description != null) nullBits = nullBits or 0x08
    buf.writeByte(nullBits)

    val nameSlot = buf.reserveOffset()
    val hintSlot = buf.reserveOffset()
    val typeIdSlot = buf.reserveOffset()
    val descSlot = buf.reserveOffset()
    val varBlockStart = buf.index

    buf.writeStringSlot(nameSlot, varBlockStart, option.name)
    buf.writeStringSlot(hintSlot, varBlockStart, option.hint)
    buf.writeStringSlot(typeIdSlot, varBlockStart, argTypeId)
    buf.writeStringSlot(descSlot, varBlockStart, description)
}

private fun optionSize(option: CommandOptionData): Int {
    var total = OPTION_VARIABLE_BLOCK_START +
        DataSize.varStringSize(option.name) +
        DataSize.varStringSize(option.hint)
    option.argTypeId?.let { total += DataSize.varStringSize(it) }
    option.description?.let { total += DataSize.varStringSize(it) }
    return total
}
