package dev.sectile.network.protocol.command

import dev.sectile.network.api.buffer.WriteBuffer
import java.io.ByteArrayOutputStream
import java.util.UUID

/** Minimal little-endian [WriteBuffer] mirroring the Netty implementation, for wire-format tests. */
internal class ByteArrayWriteBuffer : WriteBuffer {
    private var bytes = ByteArray(256)
    override var index: Int = 0
        private set

    fun toByteArray(): ByteArray = bytes.copyOf(index)

    private fun ensure(extra: Int) {
        if (index + extra > bytes.size) bytes = bytes.copyOf(maxOf(bytes.size * 2, index + extra))
    }

    override fun writeByte(value: Int) {
        ensure(1)
        bytes[index++] = value.toByte()
    }

    override fun writeByte(value: Byte) = writeByte(value.toInt())

    override fun writeBoolean(condition: Boolean) = writeByte(if (condition) 1 else 0)

    override fun writeBytes(bytes: ByteArray) {
        ensure(bytes.size)
        System.arraycopy(bytes, 0, this.bytes, index, bytes.size)
        index += bytes.size
    }

    override fun writeInt(value: Int) {
        ensure(4)
        writeIntAt(index, value)
        index += 4
    }

    override fun writeIntAt(index: Int, value: Int) {
        for (i in 0 until 4) bytes[index + i] = (value ushr (8 * i)).toByte()
    }

    override fun writeVarInt(value: Int) {
        var remaining = value
        while (remaining and 0x7F.inv() != 0) {
            writeByte((remaining and 0x7F) or 0x80)
            remaining = remaining ushr 7
        }
        writeByte(remaining)
    }

    override fun writeVarString(value: String, maxLength: Int) {
        val utf8 = value.toByteArray(Charsets.UTF_8)
        writeVarInt(utf8.size)
        writeBytes(utf8)
    }

    override fun skip(amountBytes: Int) {
        ensure(amountBytes)
        index += amountBytes
    }

    override fun revert(amountBytes: Int) {
        index -= amountBytes
    }

    override fun writeVarAsciiString(value: String, maxLength: Int) = writeVarString(value, maxLength)
    override fun writeVarByteArray(bytes: ByteArray, maxLength: Int) = writeVarBytes(bytes)
    override fun writeFixedAscii(value: String, length: Int) = writeBytes(value.toByteArray(Charsets.US_ASCII).copyOf(length))
    override fun writeVarBytes(bytes: ByteArray) {
        writeVarInt(bytes.size)
        writeBytes(bytes)
    }
    override fun writeShort(value: Int) {
        writeByte(value)
        writeByte(value ushr 8)
    }
    override fun writeLong(value: Long) {
        writeInt(value.toInt())
        writeInt((value ushr 32).toInt())
    }
    override fun writeFloat(value: Float) = writeInt(value.toRawBits())
    override fun writeDouble(value: Double) = writeLong(value.toRawBits())
    override fun writeUUID(value: UUID) {
        val out = ByteArrayOutputStream(16)
        for (i in 7 downTo 0) out.write((value.mostSignificantBits ushr (8 * i)).toInt())
        for (i in 7 downTo 0) out.write((value.leastSignificantBits ushr (8 * i)).toInt())
        writeBytes(out.toByteArray())
    }
}
