package dev.sectile.network.internal.io.compression

import com.github.luben.zstd.Zstd
import com.github.luben.zstd.ZstdCompressCtx
import com.github.luben.zstd.ZstdDecompressCtx
import dev.sectile.network.internal.NetworkInternal
import dev.sectile.network.internal.io.ProtocolException
import io.netty.buffer.ByteBuf
import io.netty.buffer.ByteBufAllocator
import io.netty.util.concurrent.FastThreadLocal
import io.netty.util.concurrent.FastThreadLocalThread

object PacketCompression {

    private class CompressState {
        val ctx = ZstdCompressCtx()
        var lastLevel = Int.MIN_VALUE
    }

    private val compressState = object : FastThreadLocal<CompressState>() {
        override fun initialValue(): CompressState = CompressState()
        override fun onRemoval(value: CompressState) {
            value.ctx.close()
        }
    }

    private val decompressCtx = object : FastThreadLocal<ZstdDecompressCtx>() {
        override fun initialValue(): ZstdDecompressCtx = ZstdDecompressCtx()
        override fun onRemoval(value: ZstdDecompressCtx) {
            value.close()
        }
    }

    private inline fun <R> withCompressCtx(level: Int, block: (ZstdCompressCtx) -> R): R {
        if (Thread.currentThread() is FastThreadLocalThread) {
            val state = compressState.get()
            if (state.lastLevel != level) {
                state.ctx.setLevel(level)
                state.lastLevel = level
            }
            return block(state.ctx)
        }
        return ZstdCompressCtx().use { ctx ->
            ctx.setLevel(level)
            block(ctx)
        }
    }

    private inline fun <R> withDecompressCtx(block: (ZstdDecompressCtx) -> R): R {
        if (Thread.currentThread() is FastThreadLocalThread) {
            return block(decompressCtx.get())
        }
        return ZstdDecompressCtx().use(block)
    }

    fun compress(
        src: ByteBuf,
        dst: ByteBuf,
        dstOffset: Int,
        maxDstSize: Int,
        level: Int = NetworkInternal.config.zstdCompressionLevel,
    ): Int {
        val srcSize = src.readableBytes()
        if (srcSize == 0) return 0

        return withCompressCtx(level) { ctx ->
            if (src.isDirect && src.nioBufferCount() == 1 && dst.isDirect && dst.nioBufferCount() == 1) {
                val srcNio = src.internalNioBuffer(src.readerIndex(), srcSize)
                val dstNio = dst.nioBuffer(dstOffset, maxDstSize)

                val compressedSize = try {
                    ctx.compress(dstNio, srcNio)
                } catch (e: RuntimeException) {
                    throw ProtocolException("Zstd compression failed: ${e.message}")
                }

                if (Zstd.isError(compressedSize.toLong())) {
                    throw ProtocolException("Zstd compression failed: ${Zstd.getErrorName(compressedSize.toLong())}")
                }
                return@withCompressCtx compressedSize
            }

            // Fallback path for heap or composite buffers.
            val srcBytes = ByteArray(srcSize)
            src.getBytes(src.readerIndex(), srcBytes)
            val compressed = try {
                ctx.compress(srcBytes)
            } catch (e: RuntimeException) {
                throw ProtocolException("Zstd compression failed: ${e.message}")
            }
            if (compressed.size > maxDstSize) {
                throw ProtocolException("Zstd output ${compressed.size} exceeds buffer $maxDstSize")
            }
            dst.setBytes(dstOffset, compressed)
            compressed.size
        }
    }

    fun decompress(
        alloc: ByteBufAllocator,
        src: ByteBuf,
        srcOffset: Int,
        srcLength: Int,
        maxDecompressedSize: Int,
    ): ByteBuf {
        return withDecompressCtx { ctx ->
            if (src.isDirect && src.nioBufferCount() == 1) {
                val srcNio = src.internalNioBuffer(srcOffset, srcLength)

                val decompressedSize = Zstd.getFrameContentSize(srcNio)
                validateContentSize(decompressedSize, maxDecompressedSize)

                val sizeInt = decompressedSize.toInt()
                val dst = alloc.directBuffer(sizeInt)

                return@withDecompressCtx try {
                    val dstNio = dst.nioBuffer(0, sizeInt)
                    val result = try {
                        ctx.decompress(dstNio, srcNio)
                    } catch (e: RuntimeException) {
                        throw ProtocolException("Zstd decompression failed: ${e.message}")
                    }

                    if (Zstd.isError(result.toLong())) {
                        throw ProtocolException("Zstd decompression failed: ${Zstd.getErrorName(result.toLong())}")
                    }
                    if (result != sizeInt) {
                        throw ProtocolException("Zstd decompressed $result bytes, frame declared $sizeInt")
                    }

                    dst.writerIndex(result)
                } catch (e: Exception) {
                    dst.release()
                    throw e
                }
            }

            // Heap or composite buffer path.
            val srcBytes = ByteArray(srcLength)
            src.getBytes(srcOffset, srcBytes)

            val decompressedSize = Zstd.getFrameContentSize(srcBytes)
            validateContentSize(decompressedSize, maxDecompressedSize)

            val out = try {
                ctx.decompress(srcBytes, decompressedSize.toInt())
            } catch (e: RuntimeException) {
                throw ProtocolException("Zstd decompression failed: ${e.message}")
            }
            alloc.directBuffer(out.size).writeBytes(out)
        }
    }

    private fun validateContentSize(size: Long, max: Int) {
        // -1 = unknown size, -2 = error; any negative value is invalid (including overflowing sizes).
        if (size < 0) throw ProtocolException("Zstd frame content size is unknown or invalid")
        if (size > max) throw ProtocolException("Decompressed size $size exceeds maximum $max")
    }
}
