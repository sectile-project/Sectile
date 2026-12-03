package dev.sectile.sdk.util

import java.util.concurrent.TimeUnit
import kotlin.time.Duration

const val NANO_SCALE = 1L
const val MICRO_SCALE = 1000L * NANO_SCALE
const val MILLI_SCALE = 1000L * MICRO_SCALE
const val SECOND_SCALE = 1000L * MILLI_SCALE
const val MINUTE_SCALE = 60L * SECOND_SCALE
const val HOUR_SCALE = 60L * MINUTE_SCALE
const val DAY_SCALE = 24L * HOUR_SCALE
const val YEAR_SCALE = 365L * DAY_SCALE

/**
 * Parses a human-readable duration string into a [Duration].
 *
 * The string is a sequence of `<number><unit>` pairs, optionally separated by spaces.
 * Pairs are summed, so `"1h 30m"` equals 90 minutes.
 *
 * Supported units:
 * | Suffix        | Unit                       |
 * |---------------|----------------------------|
 * | `y`           | years (fixed at 365 days)  |
 * | `d`           | days                       |
 * | `h`           | hours                      |
 * | `m`           | minutes                    |
 * | `s`           | seconds                    |
 * | `ms`          | milliseconds               |
 * | `us`, `µs`    | microseconds               |
 * | `ns`          | nanoseconds                |
 *
 * Example:
 * ```
 * parseHumanDuration("1d 2h 30m 15s", DurationUnit.SECONDS) // 95415 seconds
 * ```
 *
 * Note: values are accumulated internally as nanoseconds in a [Long], so inputs
 * longer than roughly 292 years will overflow.
 *
 * @param string the text to parse, e.g. `"2h 45m"`.
 * @param scale the scale factor for the resulting duration.
 * @param throwsOnInvalid if `true`, an unrecognized character causes an
 *   [IllegalStateException]; if `false` (default), the function returns `null` instead.
 * @return the parsed [Duration], or `null` if the string contains an invalid character
 *   and [throwsOnInvalid] is `false`.
 * @throws IllegalStateException if [throwsOnInvalid] is `true` and the string contains
 *   an unrecognized character.
 */
fun parseHumanDuration(string: String?, scale: TimeUnit = TimeUnit.NANOSECONDS, throwsOnInvalid: Boolean = true, default: Long = -1): Long {
    if (string == null) return default

    var time = 0L
    var currentValue = 0L
    val length = string.length
    var i = 0

    while (i < length) {
        when (val char = string[i++]) {
            in '0'..'9' -> {
                currentValue = currentValue * 10 + (char - '0')
                continue
            }
            ' ' -> continue
            'y' -> time += currentValue * YEAR_SCALE
            'd' -> time += currentValue * DAY_SCALE
            'h' -> time += currentValue * HOUR_SCALE
            's' -> time += currentValue * SECOND_SCALE
            'm' -> {
                if (i < length && string[i] == 's') {
                    i++
                    time += currentValue * MILLI_SCALE
                } else {
                    time += currentValue * MINUTE_SCALE
                }
            }
            // 'u', 'µ' (U+00B5) y 'μ' (U+03BC, Greek letter)
            'u', '\u00B5', '\u03BC' -> {
                if (i < length && string[i] == 's') i++
                time += currentValue * MICRO_SCALE
            }

            'n' -> {
                if (i < length && string[i] == 's') i++
                time += currentValue * NANO_SCALE
            }

            else -> {
                if (throwsOnInvalid) error("Invalid duration format found '$char': $string")
                return default
            }
        }
        currentValue = 0
    }

    return scale.convert(time, TimeUnit.NANOSECONDS)
}
