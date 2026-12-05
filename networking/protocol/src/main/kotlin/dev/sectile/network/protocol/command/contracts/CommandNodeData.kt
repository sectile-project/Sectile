package dev.sectile.network.protocol.command.contracts

/**
 * Read-only view of one command node as the client's command tree needs it.
 *
 * [CommandTreeSyncPacket][dev.sectile.network.protocol.command.outbound.CommandTreeSyncPacket] writes
 * straight from these nodes, so the engine can hand over its own immutable command model without
 * building wire DTOs per player. Implementations must not change while a packet referencing them is
 * being serialized.
 *
 * @param N the concrete node type, so [subcommands] stay typed for the visibility filter.
 */
interface CommandNodeData<N : CommandNodeData<N>> {
    val name: String
    val aliases: List<String>

    /** Full usage line, e.g. `/warp go <target>`. */
    val usageText: String
    val description: String?

    /** Text shown by the parent after this node's name: `<a> <b>`, ` ...` if it has subcommands, or empty. */
    val hint: String
    val subcommands: List<N>
    val requiredArgs: List<CommandArgData>
    val optionalArgs: List<CommandOptionData>
}

/** A positional argument; [argTypeId] is the id the client sends back in ArgValuesRequest. */
interface CommandArgData {
    val name: String
    val argTypeId: String
    val argTypeName: String
    val valueCount: Int
    val description: String?
}

/** An optional argument such as a `--flag`; [argTypeId] is null when it takes no value. */
interface CommandOptionData {
    val name: String
    val hint: String
    val argTypeId: String?
    val description: String?
}
