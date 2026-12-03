package dev.sectile.sdk.util

import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.time.Duration
import kotlin.time.Duration.Companion.days
import kotlin.time.Duration.Companion.hours
import kotlin.time.Duration.Companion.microseconds
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.nanoseconds
import kotlin.time.Duration.Companion.seconds
import kotlin.time.DurationUnit
import kotlin.time.toDuration

class TimeFormatterTest {

    private fun parse(input: String): Duration? {
        val parseHumanDuration = parseHumanDuration(input, TimeUnit.NANOSECONDS, throwsOnInvalid = false)
        return if (parseHumanDuration == -1L) null else parseHumanDuration.toDuration(DurationUnit.NANOSECONDS)
    }

    @Test
    fun parsesMultiDigitValues() {
        // Regression: digits used to be summed instead of concatenated ("12s" -> 3s).
        assertEquals(12.seconds, parse("12s"))
        assertEquals(305.seconds, parse("305s"))
    }

    @Test
    fun parsesMinutes() {
        assertEquals(5.minutes, parse("5m"))
    }

    @Test
    fun parsesHours() {
        assertEquals(3.hours, parse("3h"))
    }

    @Test
    fun parsesDays() {
        assertEquals(2.days, parse("2d"))
    }

    @Test
    fun parsesYearsAsFixed365Days() {
        assertEquals(365.days, parse("1y"))
        assertEquals(730.days, parse("2y"))
    }

    @Test
    fun parsesMilliseconds() {
        assertEquals(250.milliseconds, parse("250ms"))
    }

    @Test
    fun parsesMicrosecondsWithAsciiPrefix() {
        assertEquals(7.microseconds, parse("7us"))
    }

    @Test
    fun parsesMicrosecondsWithMicroSign() {
        assertEquals(7.microseconds, parse("7\u00B5s")) // µs (micro sign)
        assertEquals(7.microseconds, parse("7\u03BCs")) // μs (Greek small mu)
    }

    @Test
    fun parsesNanoseconds() {
        assertEquals(8.nanoseconds, parse("8ns"))
    }

    @Test
    fun distinguishesMinutesFromMilliseconds() {
        assertEquals(5.minutes, parse("5m"))
        assertEquals(5.milliseconds, parse("5ms"))
        assertEquals(5.minutes + 5.milliseconds, parse("5m 5ms"))
    }

    @Test
    fun sumsMultipleUnits() {
        assertEquals(90.minutes, parse("1h 30m"))
        assertEquals(95_415.seconds, parse("1d 2h 30m 15s"))
    }

    @Test
    fun acceptsInputWithoutSpaces() {
        assertEquals(1.hours + 30.minutes, parse("1h30m"))
    }

    @Test
    fun acceptsExtraSpaces() {
        assertEquals(1.hours + 30.minutes, parse("  1h   30m  "))
    }

    @Test
    fun parsesEveryUnitInOneString() {
        val expected = 1.days * 365 + 2.days + 3.hours + 4.minutes + 5.seconds +
            6.milliseconds + 7.microseconds + 8.nanoseconds
        assertEquals(expected, parse("1y 2d 3h 4m 5s 6ms 7us 8ns"))
    }

    @Test
    fun emptyStringIsZero() {
        assertEquals(Duration.ZERO, parse(""))
    }

    @Test
    fun zeroValueIsZero() {
        assertEquals(Duration.ZERO, parse("0s"))
    }

    @Test
    fun returnsNullOnUnknownUnit() {
        assertNull(parse("5x"))
    }

    @Test
    fun returnsNullOnPureText() {
        assertNull(parse("abc"))
    }

    @Test
    fun returnsNullWhenInvalidCharAppearsAfterValidPart() {
        assertNull(parse("1h 30q"))
    }

    @Test
    fun throwsWhenConfiguredAndInputIsInvalid() {
        val error = assertFailsWith<IllegalStateException> {
            parseHumanDuration("5x", TimeUnit.NANOSECONDS, throwsOnInvalid = true)
        }
        assertNotNull(error.message)
        assertEquals(true, error.message!!.contains("'x'"))
        assertEquals(true, error.message!!.contains("5x"))
    }

    @Test
    fun doesNotThrowWhenInputIsValidAndThrowingIsEnabled() {
        val result = parse("1m")
        assertEquals(1.minutes, result)
    }
}
