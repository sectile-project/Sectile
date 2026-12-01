package dev.sectile.network.internal.io.compression

import dev.sectile.network.internal.io.ProtocolException
import io.netty.buffer.PooledByteBufAllocator
import io.netty.buffer.Unpooled
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PacketCompressionTest {

    @Test
    fun `direct buffer compress and decompress round-trips across repeated calls and levels`() {
        val alloc = PooledByteBufAllocator.DEFAULT
        val payload = "Sectile Hytale QUIC packet payload ".repeat(64).toByteArray(Charsets.UTF_8)

        for (level in listOf(1, 3, 1, 6)) {
            val src = alloc.directBuffer(payload.size)
            val dst = alloc.directBuffer(payload.size + 128)
            try {
                src.writeBytes(payload)
                val compressedSize = PacketCompression.compress(src, dst, 0, dst.capacity(), level)
                assertTrue(compressedSize > 0 && compressedSize < payload.size)
                dst.writerIndex(compressedSize)

                val decompressed = PacketCompression.decompress(alloc, dst, 0, compressedSize, payload.size)
                try {
                    val result = ByteArray(decompressed.readableBytes())
                    decompressed.readBytes(result)
                    assertArrayEquals(payload, result)
                } finally {
                    decompressed.release()
                }
            } finally {
                src.release()
                dst.release()
            }
        }
    }

    @Test
    fun `heap buffer fallback compress and decompress round-trips`() {
        val alloc = PooledByteBufAllocator.DEFAULT
        val payload = "Heap fallback compression payload ".repeat(32).toByteArray(Charsets.UTF_8)

        val src = Unpooled.buffer(payload.size)
        val dst = Unpooled.buffer(payload.size + 128)
        try {
            src.writeBytes(payload)
            val compressedSize = PacketCompression.compress(src, dst, 0, dst.capacity(), level = 3)
            assertTrue(compressedSize > 0)
            dst.writerIndex(compressedSize)

            val decompressed = PacketCompression.decompress(alloc, dst, 0, compressedSize, payload.size)
            try {
                val result = ByteArray(decompressed.readableBytes())
                decompressed.readBytes(result)
                assertArrayEquals(payload, result)
            } finally {
                decompressed.release()
            }
        } finally {
            src.release()
            dst.release()
        }
    }

    @Test
    fun `decompress rejects frames exceeding maxDecompressedSize`() {
        val alloc = PooledByteBufAllocator.DEFAULT
        val payload = ByteArray(512) { 0x41 }
        val src = alloc.directBuffer(payload.size)
        val dst = alloc.directBuffer(payload.size + 64)
        try {
            src.writeBytes(payload)
            val compressedSize = PacketCompression.compress(src, dst, 0, dst.capacity(), level = 1)
            dst.writerIndex(compressedSize)

            assertThrows(ProtocolException::class.java) {
                PacketCompression.decompress(alloc, dst, 0, compressedSize, maxDecompressedSize = 128)
            }
        } finally {
            src.release()
            dst.release()
        }
    }

    @Test
    fun `empty payload returns zero compressed bytes`() {
        val alloc = PooledByteBufAllocator.DEFAULT
        val src = alloc.directBuffer(0)
        val dst = alloc.directBuffer(16)
        try {
            assertEquals(0, PacketCompression.compress(src, dst, 0, dst.capacity(), level = 3))
        } finally {
            src.release()
            dst.release()
        }
    }
}
