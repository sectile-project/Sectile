package dev.sectile.sdk.util

import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import java.util.*

object DecimalFormatter {
    /**
     * Decimal formatter that uses German locale (comma as decimal separator).
     * Pattern "#.#" ensures at most one decimal digit.
     */
    private val DECIMAL_FORMAT = ThreadLocal.withInitial {
        DecimalFormat("#.#", DecimalFormatSymbols.getInstance(Locale.GERMANY))
    }

    /**
     * Currency formatter for long numbers with thousand separators.
     * Uses US locale (comma as thousand separator, no decimal places).
     * Pattern "#,##0" formats numbers like 1,234,567
     */
    private val LONG_CURRENCY_FORMAT = ThreadLocal.withInitial {
        DecimalFormat("#,##0", DecimalFormatSymbols.getInstance(Locale.US))
    }

    /**
     * Formats a long amount with abbreviations (K, M, B, T, Q).
     *
     * <p>The method converts large numbers into human-readable format with suffixes:
     * <ul>
     *   <li>K (Thousand) - for values >= 1,000</li>
     *   <li>M (Million) - for values >= 1,000,000</li>
     *   <li>B (Billion) - for values >= 1,000,000,000</li>
     *   <li>T (Trillion) - for values >= 1,000,000,000,000</li>
     *   <li>Q (Quadrillion) - for values >= 1,000,000,000,000,000</li>
     * </ul>
     *
     * <p>Examples:
     * <pre>
     * formatCurrency(500)        → "500"
     * formatCurrency(1,500)      → "1,5K"    (uses comma as decimal separator)
     * formatCurrency(1,234,567)  → "1,2M"
     * formatCurrency(5,000,000,000) → "5B"
     * </pre>
     *
     * @param amount the amount to format
     * @return formatted string with appropriate suffix
     */
    fun formatCurrency(amount: Long): String {
        if (amount == Long.MIN_VALUE) {
            return formatNumber(amount / 1_000_000_000_000_000.0) + 'Q'
        }
        val negative = amount < 0L
        val absAmount = if (negative) -amount else amount
        if (absAmount < 1000L) {
            return amount.toString()
        }
        val sign = if (negative) "-" else ""
        if (absAmount < 1_000_000L) {
            return sign + formatNumber(absAmount / 1000.0) + 'K'
        }
        if (absAmount < 1_000_000_000L) {
            return sign + formatNumber(absAmount / 1_000_000.0) + 'M'
        }
        if (absAmount < 1_000_000_000_000L) {
            return sign + formatNumber(absAmount / 1_000_000_000.0) + 'B'
        }
        if (absAmount < 1_000_000_000_000_000L) {
            return sign + formatNumber(absAmount / 1_000_000_000_000.0) + 'T'
        }
        return sign + formatNumber(absAmount / 1_000_000_000_000_000.0) + 'Q'
    }

    /**
     * Formats a long amount with thousand separators.
     *
     * <p>Uses US locale formatting where commas are used as thousand separators.
     *
     * <p>Examples:
     * <pre>
     * formatCurrencyLong(1234)      → "1,234"
     * formatCurrencyLong(1234567)   → "1,234,567"
     * formatCurrencyLong(1000000)   → "1,000,000"
     * </pre>
     *
     * @param amount the amount to format
     * @return formatted string with thousand separators
     */
    fun formatCurrencyLong(amount: Long): String = LONG_CURRENCY_FORMAT.get().format(amount)

    /**
     * Formats a double value with at most one decimal place.
     *
     * <p>Uses German locale formatting where comma (, ) is used as the decimal separator.
     *
     * <p>Examples:
     * <pre>
     * formatNumber(123.0)    → "123"
     * formatNumber(123.4)    → "123,4"
     * formatNumber(123.45)   → "123,4"   (rounded due to "#.#" pattern)
     * formatNumber(123.9)    → "123,9"
     * </pre>
     *
     * @param value the double value to format
     * @return formatted string
     */
    fun formatNumber(value: Double): String = DECIMAL_FORMAT.get().format(value)
}
