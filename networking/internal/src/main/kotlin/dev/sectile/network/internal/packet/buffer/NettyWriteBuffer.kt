package dev.sectile.network.internal.packet.buffer

import dev.sectile.network.api.buffer.WriteBuffer
import dev.sectile.network.protocol.ProtocolFormatException
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufUtil
import java.util.UUID

class NettyWriteBuffer(
    private val buf: ByteBuf,
) : WriteBuffer {

    override fun writeBytes(bytes: ByteArray) {
        buf.writeBytes(bytes)
    }

    override fun writeBoolean(condition: Boolean) {
        buf.writeByte(if (condition) 1 else 0)
    }

    override fun writeByte(value: Byte) {
        buf.writeByte(value.toInt())
    }

    override fun writeByte(value: Int) {
        buf.writeByte(value)
    }

    override fun writeShort(value: Int) {
        buf.writeShortLE(value)
    }

    override fun writeInt(value: Int) {
        buf.writeIntLE(value)
    }

    override fun writeLong(value: Long) {
        buf.writeLongLE(value)
    }

    override fun writeFloat(value: Float) {
        buf.writeFloatLE(value)
    }

    override fun writeDouble(value: Double) {
        buf.writeDoubleLE(value)
    }

    override fun writeUUID(value: UUID) {
        // RFC 4122: the entire UUID is in big-endian (network byte order).
        buf.writeLong(value.mostSignificantBits)
        buf.writeLong(value.leastSignificantBits)
    }

    override fun writeVarInt(value: Int) {
        if (value < 0) throw ProtocolFormatException("VarInt cannot encode negative values: $value")
        var remaining = value
        while (remaining and 0x7F.inv() != 0) {
            buf.writeByte((remaining and 0x7F) or 0x80)
            remaining = remaining ushr 7
        }
        buf.writeByte(remaining)
    }

    override fun writeVarBytes(bytes: ByteArray) {
        writeVarInt(bytes.size)
        writeBytes(bytes)
    }

    override fun writeVarAsciiString(value: String, maxLength: Int) {
        val length = value.length
        if (length > maxLength) {
            throw ProtocolFormatException("String too long: $length > $maxLength")
        }
        writeVarInt(length)
        writeAsciiChars(value)
    }

    override fun writeVarByteArray(bytes: ByteArray, maxLength: Int) {
        if (bytes.size > maxLength) {
            throw ProtocolFormatException("Byte array too long: ${bytes.size} > $maxLength")
        }
        writeVarInt(bytes.size)
        buf.writeBytes(bytes)
    }

    override fun writeFixedAscii(value: String, length: Int) {
        val strLen = value.length
        if (strLen > length) {
            throw ProtocolFormatException("String too long: $strLen > $length")
        }
        buf.ensureWritable(length)
        writeAsciiChars(value)
        if (strLen < length) buf.writeZero(length - strLen)
    }

    override fun writeVarString(value: String, maxLength: Int) {
        val utf8Length = ByteBufUtil.utf8Bytes(value)
        if (utf8Length > maxLength) {
            throw ProtocolFormatException("String too long: $utf8Length > $maxLength")
        }
        writeVarInt(utf8Length)
        ByteBufUtil.reserveAndWriteUtf8(buf, value, utf8Length)
    }

    private fun writeAsciiChars(value: String) {
        val length = value.length
        if (length == 0) return
        buf.ensureWritable(length)
        for (i in 0 until length) {
            val c = value[i].code
            buf.writeByte(if (c <= 0x7F) c else '?'.code)
        }
    }

    override fun writeIntAt(index: Int, value: Int) {
        buf.setIntLE(index, value)
    }

    override fun revert(amountBytes: Int) {
        buf.writerIndex(buf.writerIndex() - amountBytes)
    }

    override fun skip(amountBytes: Int) {
        buf.writeZero(amountBytes)
    }

    override val index: Int
        get() = buf.writerIndex()
}
