package dev.sectile.network.protocol.shared

import dev.sectile.network.api.buffer.WriteBuffer
import dev.sectile.network.api.buffer.writeSlot
import dev.sectile.network.protocol.DataSize
import dev.sectile.network.protocol.ProtocolFormatException

/*
 * Helpers for the "fixed block of offset slots + variable block" layout used by Hytale packets.
 * A slot holds the offset of its value relative to the start of the variable block, or `-1` for null.
 */

/** @throws ProtocolFormatException if [size] is outside `0..MAX_ARRAY_LENGTH`. */
internal fun checkCommandArrayBounds(size: Int, field: String) {
    if (size !in 0..DataSize.MAX_ARRAY_LENGTH) {
        throw ProtocolFormatException("Array too long in field '$field': $size")
    }
}

internal fun WriteBuffer.writeStringSlot(slot: Int, varBlockStart: Int, value: String?) {
    writeSlot(slot, varBlockStart, value) { writeVarString(it, DataSize.MAX_STRING_LENGTH) }
}

internal fun WriteBuffer.writeStringListSlot(
    slot: Int,
    varBlockStart: Int,
    values: List<String>?,
    field: String,
) {
    writeListSlot(slot, varBlockStart, values, field) { writeVarString(it, DataSize.MAX_STRING_LENGTH) }
}

internal inline fun <T> WriteBuffer.writeListSlot(
    slot: Int,
    varBlockStart: Int,
    values: List<T>?,
    field: String,
    writeItem: (T) -> Unit,
) {
    writeSlot(slot, varBlockStart, values) { list ->
        checkCommandArrayBounds(list.size, field)
        writeVarInt(list.size)
        for (i in list.indices) writeItem(list[i])
    }
}
