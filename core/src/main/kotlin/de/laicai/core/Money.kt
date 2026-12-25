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

    fun format(cents: Long, sign: Boolean = false): String {
        val a = abs(cents)
        val euros = (a / 100).toString().reversed().chunked(3).joinToString(".").reversed()
        val prefix = if (cents < 0) "\u2212" else if (sign && cents > 0) "+" else ""
        return "$prefix$euros,${(a % 100).toString().padStart(2, '0')}\u00a0€"
    }
}
