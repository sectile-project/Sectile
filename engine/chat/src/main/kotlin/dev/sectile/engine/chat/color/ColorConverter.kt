package dev.sectile.engine.chat.color

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

object ColorConverter {
    private const val DEFAULT_RGB_INT = 0xFFFFFF

    fun cymkToRgb(cyan: Float, yellow: Float, magenta: Float, key: Float): IntArray {
        val invK = 1f - key
        val r = (255f * (1f - cyan) * invK).roundToInt()
        val g = (255f * (1f - magenta) * invK).roundToInt()
        val b = (255f * (1f - yellow) * invK).roundToInt()
        return intArrayOf(r, g, b)
    }

    fun rgbToCYMK(red: Int, green: Int, blue: Int): DoubleArray {
        val rNorm = red / 255.0
        val gNorm = green / 255.0
        val bNorm = blue / 255.0

        val k = 1.0 - max(max(rNorm, gNorm), bNorm)
        if (k == 1.0) {
            return doubleArrayOf(0.0, 0.0, 0.0, 1.0)
        }

        val invK = 1.0 - k
        val c = (1.0 - rNorm - k) / invK
        val m = (1.0 - gNorm - k) / invK
        val y = (1.0 - bNorm - k) / invK
        return doubleArrayOf(c, m, y, k)
    }

    fun hexToRgbInt(hex: String, defaultRgb: Int = DEFAULT_RGB_INT): Int {
        if (hex.isEmpty()) return defaultRgb

        val start = if (hex[0] == '#') 1 else 0
        val len = hex.length - start

        return try {
            when (len) {
                // RGB
                3 -> {
                    val r = hex[start].digitToInt(16) * 17
                    val g = hex[start + 1].digitToInt(16) * 17
                    val b = hex[start + 2].digitToInt(16) * 17
                    packRgb(r, g, b)
                }
                // RRGGBB
                6 -> {
                    val r = (hex[start].digitToInt(16) shl 4) or hex[start + 1].digitToInt(16)
                    val g = (hex[start + 2].digitToInt(16) shl 4) or hex[start + 3].digitToInt(16)
                    val b = (hex[start + 4].digitToInt(16) shl 4) or hex[start + 5].digitToInt(16)
                    packRgb(r, g, b)
                }
                else -> defaultRgb
            }
        } catch (_: IllegalArgumentException) {
            defaultRgb
        }
    }

    fun hexToRGB(hex: String, default: IntArray?): IntArray {
        val packed = hexToRgbInt(hex, defaultRgb = -1)
        if (packed == -1) return default ?: intArrayOf(255, 255, 255)
        return rgbIntToArray(packed)
    }

    fun packRgb(red: Int, green: Int, blue: Int): Int =
        ((red and 0xFF) shl 16) or ((green and 0xFF) shl 8) or (blue and 0xFF)

    fun rgbToIntArray(red: Int, green: Int, blue: Int): IntArray =
        intArrayOf(red, green, blue)

    fun rgbIntToArray(rgb: Int): IntArray =
        intArrayOf(
            (rgb ushr 16) and 0xFF,
            (rgb ushr 8) and 0xFF,
            rgb and 0xFF
        )

    fun rgbToDoubleArray(red: Int, green: Int, blue: Int): DoubleArray =
        doubleArrayOf(red.toDouble(), green.toDouble(), blue.toDouble())

    fun rgbToHsl(red: Int, green: Int, blue: Int): DoubleArray {
        val rNorm = red / 255.0
        val gNorm = green / 255.0
        val bNorm = blue / 255.0

        val cMax = max(rNorm, max(gNorm, bNorm))
        val cMin = min(rNorm, min(gNorm, bNorm))
        val delta = cMax - cMin

        val h = when {
            delta == 0.0 -> 0.0
            cMax == rNorm -> (60.0 * ((gNorm - bNorm) / delta) + 360.0) % 360.0
            cMax == gNorm -> (60.0 * ((bNorm - rNorm) / delta) + 120.0) % 360.0
            else -> (60.0 * ((rNorm - gNorm) / delta) + 240.0) % 360.0
        }

        val l = (cMax + cMin) / 2.0
        val s = if (delta == 0.0) 0.0 else delta / (1.0 - abs(2.0 * l - 1.0))

        return doubleArrayOf(h.roundToInt().toDouble(), s, l)
    }
}
