package de.laicai.core

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs

object Money {
    /** Reads "1.234,56", "-19,99 €", "1,234.56" or "12.50" into cents. */
    fun parse(text: String): Long? {
        var s = text.replace("€", "").replace("EUR", "")
            .filterNot { it.isWhitespace() || it == '\u00a0' || it == '\u202f' || it == '\'' }
            .replace('\u2212', '-')
        if (s.isEmpty()) return null
        if (s.endsWith("-")) s = "-" + s.dropLast(1)
        val comma = s.lastIndexOf(',')
        val dot = s.lastIndexOf('.')
        s = when {
            comma >= 0 && dot >= 0 ->
                if (comma > dot) s.replace(".", "").replace(',', '.') else s.replace(",", "")
            comma >= 0 -> s.replace(',', '.')
            // A lone dot followed by exactly three digits is a German thousands separator.
            dot >= 0 && (s.length - dot == 4 || s.count { it == '.' } > 1) -> s.replace(".", "")
            else -> s
        }
        val value = s.toBigDecimalOrNull() ?: return null
        return value.multiply(BigDecimal(100)).setScale(0, RoundingMode.HALF_UP).toLong()
    }

    fun format(cents: Long, sign: Boolean = false): String =
        "${prefix(cents, sign)}${grouped(abs(cents) / 100)},${(abs(cents) % 100).toString().padStart(2, '0')}\u00a0€"

    /** Without cents, for averages and charts, where they would only distract. */
    fun rounded(cents: Long, sign: Boolean = false): String {
        val euros = (abs(cents) + 50) / 100
        return "${if (euros == 0L) "" else prefix(cents, sign)}${grouped(euros)}\u00a0€"
    }

    private fun prefix(cents: Long, sign: Boolean) = if (cents < 0) "\u2212" else if (sign && cents > 0) "+" else ""
    private fun grouped(euros: Long) = euros.toString().reversed().chunked(3).joinToString(".").reversed()
}
