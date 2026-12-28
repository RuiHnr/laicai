package de.laicai.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Currency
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

    fun format(cents: Long, sign: Boolean = false): String = "${prefix(cents, sign)}${number(cents)}\u00a0€"

    /** What was paid in another currency. */
    fun format(foreign: Foreign, sign: Boolean = false): String {
        val whole = runCatching { Currency.getInstance(foreign.currency).defaultFractionDigits == 0 }.getOrDefault(false)
        val number = if (whole && foreign.amount % 100 == 0L) grouped(abs(foreign.amount) / 100) else number(foreign.amount)
        return "${prefix(foreign.amount, sign)}$number\u00a0${symbol(foreign.currency)}"
    }

    /** Only signs that stand for one currency alone in Germany; all others keep their code. */
    fun symbol(currency: String): String = when (currency) { "USD" -> "$"; "GBP" -> "£"; else -> currency }

    /** Reads an exchange rate such as "1,0876" or "1.0876". A lone dot is never a thousands separator here. */
    fun parseRate(text: String): BigDecimal? = text.trim().replace(',', '.').toBigDecimalOrNull()?.takeIf { it.signum() > 0 }

    /** [foreign] in euro cents without a sign. [rate] is what one euro costs, or with [ofForeign] what one unit of the other currency costs in euros. */
    fun convert(foreign: Foreign, rate: BigDecimal, ofForeign: Boolean): Long {
        val amount = BigDecimal(abs(foreign.amount))
        return (if (ofForeign) amount.multiply(rate).setScale(0, RoundingMode.HALF_UP) else amount.divide(rate, 0, RoundingMode.HALF_UP)).toLong()
    }

    /** Without cents, for averages and charts, where they would only distract. */
    fun rounded(cents: Long, sign: Boolean = false): String {
        val euros = (abs(cents) + 50) / 100
        return "${if (euros == 0L) "" else prefix(cents, sign)}${grouped(euros)}\u00a0€"
    }

    private fun prefix(cents: Long, sign: Boolean) = if (cents < 0) "\u2212" else if (sign && cents > 0) "+" else ""
    private fun number(cents: Long) = "${grouped(abs(cents) / 100)},${(abs(cents) % 100).toString().padStart(2, '0')}"
    private fun grouped(euros: Long) = euros.toString().reversed().chunked(3).joinToString(".").reversed()
}
