package dev.sectile.network.internal.io.frame

import com.github.luben.zstd.Zstd
import dev.sectile.network.api.packet.OutboundPacket
import dev.sectile.network.api.packet.PacketDefinition
import dev.sectile.network.internal.io.ProtocolException
import dev.sectile.network.internal.io.compression.PacketCompression
import dev.sectile.network.internal.packet.buffer.NettyWriteBuffer
import dev.sectile.network.internal.quic.QuicProtocol
import dev.sectile.network.protocol.DataSize
import io.netty.buffer.ByteBuf
import io.netty.buffer.PooledByteBufAllocator
import io.netty.buffer.Unpooled
import io.netty.util.concurrent.FastThreadLocal
import io.netty.util.concurrent.FastThreadLocalThread

object PacketFramer {

    private const val PAYLOAD_FIELD_SIZE = DataSize.INT
    private const val DEFAULT_INITIAL_CAPACITY = 256
    private const val SCRATCH_INITIAL_CAPACITY = 4096
    private const val SCRATCH_MAX_RETAINED_CAPACITY = 64 * 1024

    private class ScratchState {
        var buffer: ByteBuf? = null
        var inUse: Boolean = false

        fun release() {
            buffer?.let {
                if (it.refCnt() > 0) it.release()
            }
            buffer = null
        }
    }

    private val scratchThreadLocal = object : FastThreadLocal<ScratchState>() {
        override fun initialValue(): ScratchState = ScratchState()
        override fun onRemoval(value: ScratchState) {
            value.release()
        }
    }

    private fun acquireScratch(state: ScratchState, initialCapacity: Int): ByteBuf {
        state.inUse = true
        var buf = state.buffer
        if (buf == null || buf.refCnt() == 0) {
            val capacity = maxOf(SCRATCH_INITIAL_CAPACITY, initialCapacity)
            buf = PooledByteBufAllocator.DEFAULT.directBuffer(capacity)
            state.buffer = buf
        } else {
            buf.clear()
            if (buf.capacity() < initialCapacity) {
                buf.ensureWritable(initialCapacity)
            }
        }
        return buf
    }

    private fun releaseScratch(state: ScratchState, buf: ByteBuf) {
        try {
            if (buf.capacity() > SCRATCH_MAX_RETAINED_CAPACITY) {
                // Avoid pinning oversized direct memory on this thread after a large packet.
                state.release()
            } else {
                buf.clear()
            }
        } finally {
            state.inUse = false
        }
    }

    fun writeFramedPacket(
        packet: OutboundPacket,
        out: ByteBuf,
    ) {
        val definition = packet.definition
        val lengthIndex = out.writerIndex()

        out.writeZero(PAYLOAD_FIELD_SIZE)
        out.writeIntLE(definition.id)

        val payloadStart = out.writerIndex()

        if (!definition.compressed) {
            packet.write(NettyWriteBuffer(out))

            val payloadSize = out.writerIndex() - payloadStart
            if (payloadSize > definition.maxSize || payloadSize > QuicProtocol.MAX_PACKET_SIZE) {
                out.writerIndex(lengthIndex)
                throw ProtocolException("Packet too large: $payloadSize > ${definition.maxSize}")
            }
            out.setIntLE(lengthIndex, payloadSize)
            return
        }

        val initialCapacity = if (packet.size() > 0) packet.size() else DEFAULT_INITIAL_CAPACITY
        // Direct buffer required by Zstd ByteBuffer compression; reused per FastThreadLocalThread when not re-entrant.
        val scratchState = if (Thread.currentThread() is FastThreadLocalThread) scratchThreadLocal.get() else null
        val useThreadLocal = scratchState != null && !scratchState.inUse
        val payloadBuf = if (useThreadLocal) {
            acquireScratch(scratchState, initialCapacity)
        } else {
            out.alloc().directBuffer(initialCapacity)
        }

        try {
            packet.write(NettyWriteBuffer(payloadBuf))
            val uncompressedSize = payloadBuf.readableBytes()

            if (uncompressedSize > definition.maxSize || uncompressedSize > QuicProtocol.MAX_PACKET_SIZE) {
                throw ProtocolException("Packet too large before compression: $uncompressedSize")
            }

            val maxCompressedSize = Zstd.compressBound(uncompressedSize.toLong()).toInt()

            out.ensureWritable(maxCompressedSize)

            val compressedSize = PacketCompression.compress(
                payloadBuf,
                out,
                payloadStart,
                maxCompressedSize,
            )

            if (compressedSize > definition.maxSize || compressedSize > QuicProtocol.MAX_PACKET_SIZE) {
                throw ProtocolException("Compressed packet too large: $compressedSize")
            }

            out.writerIndex(payloadStart + compressedSize)
            out.setIntLE(lengthIndex, compressedSize)
        } catch (t: Throwable) {
            out.writerIndex(lengthIndex)
            throw t
        } finally {
            if (useThreadLocal) {
                releaseScratch(scratchState, payloadBuf)
            } else {
                payloadBuf.release()
            }
        }
    }

    /**
     * Extracts (and Zstd-decompresses when required) an inbound payload slice of [payloadLength] bytes.
     *
     * The returned [ByteBuf] is owned by the caller, except when [payloadLength] is `0`, in which case
     * [Unpooled.EMPTY_BUFFER] is returned.
     */
    fun extractPayload(
        buf: ByteBuf,
        definition: PacketDefinition,
        payloadLength: Int,
    ): ByteBuf {
        if (payloadLength == 0) {
            return Unpooled.EMPTY_BUFFER
        }

        try {
            if (definition.compressed) {
                val payload = PacketCompression.decompress(
                    buf.alloc(),
                    buf,
                    buf.readerIndex(),
                    payloadLength,
                    minOf(definition.maxSize, QuicProtocol.MAX_PACKET_SIZE),
                )
                buf.skipBytes(payloadLength)
                return payload
            }
            return buf.readRetainedSlice(payloadLength)
        } catch (e: Exception) {
            if (buf.readableBytes() >= payloadLength) {
                buf.skipBytes(payloadLength)
            }
            throw e
        }
    }
}
