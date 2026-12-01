package dev.sectile.network.internal.packet.buffer

import dev.sectile.network.api.packet.OutboundPacket
import dev.sectile.network.protocol.ProtocolFormatException
import dev.sectile.network.protocol.auth.outbound.AuthGrantPacket
import io.netty.buffer.Unpooled
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import java.util.UUID

/**
 * The write buffer controls wire layout: if it fails to reserve space for offset slots,
 * the variable block overwrites the slots and the client reads garbage.
 */
class NettyWriteBufferTest {

    private fun write(packet: OutboundPacket): ByteArray {
        val buf = Unpooled.buffer()
        try {
            packet.write(NettyWriteBuffer(buf))
            return ByteArray(buf.readableBytes()).also { buf.readBytes(it) }
        } finally {
            buf.release()
        }
    }

    @Test
    fun `reserves the space of the offset slots`() {
        val bytes = write(AuthGrantPacket("grant", "identity"))

        // nullBits(1) + 2 slots(8) + variable block.
        assertEquals(0x03, bytes[0].toInt() and 0xFF)
        // Slot 1: offset of grant (0).
        assertEquals(0, readIntLE(bytes, 1))
        // Slot 5: offset of identity token (varint(5) + "grant" = 6 bytes).
        assertEquals(6, readIntLE(bytes, 5))
        // Grant starts at offset 9 (right after the slots).
        assertEquals(5, bytes[9].toInt())
        assertEquals("grant", String(bytes, 10, 5, Charsets.US_ASCII))
    }

    @Test
    fun `skip advances the writer index`() {
        val buf = Unpooled.buffer()
        try {
            val writer = NettyWriteBuffer(buf)
            writer.writeByte(0x7F)
            val before = writer.index
            writer.skip(4)
            assertEquals(before + 4, writer.index)
            assertEquals(before + 4, buf.writerIndex())
        } finally {
            buf.release()
        }
    }

    @Test
    fun `round-trips UUID, UTF-8, ASCII, and fixed ASCII strings`() {
        val buf = Unpooled.directBuffer(256)
        try {
            val writer = NettyWriteBuffer(buf)
            val uuid = UUID.fromString("01234567-89ab-cdef-fedc-ba9876543210")

            writer.writeUUID(uuid)
            writer.writeVarString("Hola mundo 🌍 café", 64)
            writer.writeVarAsciiString("sectile-v1", 32)
            writer.writeFixedAscii("abc", 8)
            writer.writeFixedAscii("héllo", 5)

            val reader = NettyReadBuffer(buf)
            assertEquals(uuid, reader.readUUID())
            assertEquals("Hola mundo 🌍 café", reader.readVarString(64, "utf8"))
            assertEquals("sectile-v1", reader.readVarAsciiString(32, "ascii"))
            assertEquals("abc", reader.readFixedAscii(8))
            assertEquals("h?llo", reader.readFixedAscii(5))
            assertEquals(0, buf.readableBytes())
        } finally {
            buf.release()
        }
    }

    @Test
    fun `readVarString rejects malformed UTF-8 and readVarAsciiString rejects non-ASCII`() {
        val buf = Unpooled.directBuffer(32)
        try {
            val writer = NettyWriteBuffer(buf)
            writer.writeVarInt(2)
            writer.writeByte(0xC0)
            writer.writeByte(0xAF)

            val reader = NettyReadBuffer(buf)
            assertThrows(ProtocolFormatException::class.java) {
                reader.readVarString(16, "badUtf8")
            }

            buf.clear()
            writer.writeVarInt(3)
            writer.writeByte('a'.code)
            writer.writeByte(0x80)
            writer.writeByte('b'.code)

            assertThrows(ProtocolFormatException::class.java) {
                reader.readVarAsciiString(16, "badAscii")
            }
        } finally {
            buf.release()
        }
    }

    private fun readIntLE(bytes: ByteArray, offset: Int): Int {
        var value = 0
        for (shift in 0 until 4) {
            value = value or ((bytes[offset + shift].toInt() and 0xFF) shl (shift * 8))
        }
        return value
    }
}
