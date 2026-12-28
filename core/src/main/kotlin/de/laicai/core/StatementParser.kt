package de.laicai.core

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** A bank statement after reading, before it is added to the ledger. */
data class Statement(
    val kind: AccountKind,
    /** Identifies the account across imports: IBAN, card number, or "paypal". */
    val accountKey: String,
    val accountName: String,
    val rows: List<Row>,
    val balance: Long? = null,
    val balanceDate: LocalDate? = null,
    val pendingSkipped: Int = 0,
    val unreadable: Int = 0,
    val foreignSkipped: Int = 0,
) {
    data class Row(
        val date: LocalDate,
        val amount: Long,
        val name: String,
        val purpose: String = "",
        val iban: String? = null,
        val externalId: String? = null,
        val relatedId: String? = null,
        val role: TxRole = TxRole.NORMAL,
        val foreign: Foreign? = null,
    ) {
        /** See [Tx.needsEuros]. */
        val needsEuros: Boolean get() = foreign != null && foreign.source == null
    }
}

class UnknownFormatException(message: String) : Exception(message)

object StatementParser {
    fun parse(bytes: ByteArray): Statement = parse(Csv.decode(bytes))

    fun parse(text: String): Statement {
        val rows = Csv.parse(text.removePrefix("\uFEFF"))
        for ((i, row) in rows.withIndex()) {
            val header = Header(row)
            when {
                header.has("Transaktionscode", "Transaction ID") && header.has("Brutto", "Gross", "Netto", "Net") ->
                    return payPal(header, rows.drop(i + 1))
                header.has("Buchungsdatum", "Buchungstag") && header.hasPrefix("Betrag") ->
                    return dkbGiro(rows.take(i), header, rows.drop(i + 1))
                header.has("Belegdatum") && header.hasPrefix("Betrag") ->
                    return dkbCard(rows.take(i), header, rows.drop(i + 1))
            }
        }
        throw UnknownFormatException("This doesn't look like a CSV file from DKB or PayPal.")
    }

    private class Header(row: List<String>) {
        private val names = row.map { it.trim().lowercase() }
        fun index(vararg options: String) = options.firstNotNullOfOrNull { o -> names.indexOf(o.lowercase()).takeIf { it >= 0 } }
        fun prefixIndex(prefix: String) = names.indexOfFirst { it.startsWith(prefix.lowercase()) }.takeIf { it >= 0 }
        fun has(vararg options: String) = index(*options) != null
        fun hasPrefix(prefix: String) = prefixIndex(prefix) != null
    }

    private fun List<String>.at(index: Int?) = index?.let { getOrNull(it) }.orEmpty()

    // --- DKB ---

    private data class Preamble(val key: String?, val balance: Long?, val date: LocalDate?)

    private fun preamble(rows: List<List<String>>): Preamble {
        var key: String? = null
        var balance: Long? = null
        var date: LocalDate? = null
        for (row in rows) {
            val label = row.at(0)
            val value = row.at(1)
            when {
                label.startsWith("Kontostand vom") || label.startsWith("Saldo") -> {
                    balance = Money.parse(value)
                    date = Regex("""\d{2}\.\d{2}\.\d{2,4}""").find(label)?.let { date(it.value) }
                }
                key == null && value.isNotBlank() && !label.startsWith("Zeitraum") -> key = value.substringBefore(" /").filterNot { it == ' ' }
            }
        }
        return Preamble(key, balance, date)
    }

    private fun dkbGiro(before: List<List<String>>, h: Header, rows: List<List<String>>): Statement {
        val payer = h.index("Zahlungspflichtige*r", "Zahlungspflichtiger")
        val payee = h.index("Zahlungsempfänger*in", "Zahlungsempfänger")
        val oldName = h.index("Auftraggeber / Begünstigter")
        val purpose = h.index("Verwendungszweck")
        val type = h.index("Umsatztyp", "Buchungstext")
        val iban = h.index("IBAN", "Kontonummer")
        return dkb(AccountKind.DKB_GIRO, "dkb-giro", before, h, h.index("Buchungsdatum", "Buchungstag"), rows) { r, d, a ->
            val name = if (oldName != null) r.at(oldName) else if (a < 0) r.at(payee) else r.at(payer)
            Statement.Row(d, a, name.ifBlank { r.at(type) }, r.at(purpose), r.at(iban).ifBlank { null })
        }
    }

    private fun dkbCard(before: List<List<String>>, h: Header, rows: List<List<String>>): Statement {
        val name = h.index("Beschreibung")
        val foreign = h.prefixIndex("Fremdwährung")
        return dkb(AccountKind.DKB_CARD, "dkb-card", before, h, h.index("Belegdatum"), rows) { r, d, a -> Statement.Row(d, a, r.at(name), r.at(foreign)) }
    }

    /** What both have in common. [row] gets the cells, the date and the cents of a booked row. */
    private fun dkb(
        kind: AccountKind, unnamed: String, before: List<List<String>>, h: Header, date: Int?, rows: List<List<String>>,
        row: (List<String>, LocalDate, Long) -> Statement.Row,
    ): Statement {
        val status = h.index("Status")
        val amount = h.prefixIndex("Betrag")
        var pending = 0
        var bad = 0
        val out = rows.filterNot { r -> r.all { it.isBlank() } }.mapNotNull { r ->
            if (isPending(r.at(status))) { pending++; return@mapNotNull null }
            val d = date(r.at(date))
            val a = Money.parse(r.at(amount))
            if (d == null || a == null) { bad++; null } else row(r, d, a)
        }
        val p = preamble(before)
        return Statement(kind, p.key ?: unnamed, kind.plainName, out, p.balance, p.date, pending, bad)
    }

    private fun isPending(status: String) = status.lowercase().let { it.startsWith("vorgemerkt") || it.startsWith("nicht ausgeführt") }

    // --- PayPal ---

    private val memoTypes = Regex("autorisierung|authorization|einbehaltung|account hold|general hold|payment hold", RegexOption.IGNORE_CASE)
    private class PayPalRow(
        val at: LocalDateTime, val type: String, val name: String, val note: String, val currency: String,
        val amount: Long, val balance: Long?, val id: String, val related: String,
    )

    private fun payPal(h: Header, rows: List<List<String>>): Statement {
        val date = h.index("Datum", "Date")
        val time = h.index("Uhrzeit", "Time")
        val type = h.index("Typ", "Type", "Beschreibung", "Description")
        val name = h.index("Name")
        val status = h.index("Status")
        val currency = h.index("Währung", "Currency")
        val amount = h.index("Netto", "Net", "Brutto", "Gross")
        val balance = h.index("Guthaben", "Balance")
        val id = h.index("Transaktionscode", "Transaction ID")
        val related = h.index("Zugehöriger Transaktionscode", "Reference Txn ID")
        val subject = h.index("Betreff", "Subject", "Artikelbezeichnung", "Item Title")
        val note = h.index("Hinweis", "Note")
        val effect = h.index("Auswirkung auf Guthaben", "Balance Impact")
        var pending = 0
        var bad = 0
        var foreign = 0

        val parsed = rows.filterNot { r -> r.all { it.isBlank() } }.mapNotNull { r ->
            if (r.at(effect).equals("Memo", true) || memoTypes.containsMatchIn(r.at(type))) return@mapNotNull null
            val s = r.at(status).lowercase()
            if (s.startsWith("ausstehend") || s.startsWith("pending")) { pending++; return@mapNotNull null }
            if (s.startsWith("abgelehnt") || s.startsWith("denied") || s.startsWith("storniert") || s.startsWith("cancel")) return@mapNotNull null
            val d = date(r.at(date))
            val a = Money.parse(r.at(amount))
            if (d == null || a == null || r.at(id).isBlank()) { bad++; return@mapNotNull null }
            val t = runCatching { LocalTime.parse(r.at(time)) }.getOrDefault(LocalTime.MIDNIGHT)
            PayPalRow(
                LocalDateTime.of(d, t), r.at(type), r.at(name),
                listOf(r.at(subject), r.at(note)).filter { it.isNotBlank() }.joinToString(" "),
                r.at(currency), a, Money.parse(r.at(balance)), r.at(id), r.at(related),
            )
        }

        val conversions = parsed.filter { PayPalRows.isConversion(it.type) }
        val out = (parsed - conversions.toSet()).mapNotNull { p ->
            var cents = p.amount
            var other: Foreign? = null
            if (p.currency != "EUR") {
                val euro = conversions.filter {
                    it.currency == "EUR" && it.related.isNotBlank() && (it.related == p.id || it.related == p.related)
                }
                if (p.currency.isBlank()) { foreign++; return@mapNotNull null }
                // Without a conversion nobody knows the euros yet. Moves between own accounts count nowhere anyway.
                if (euro.isEmpty() && PayPalRows.role(p.type, p.name, p.amount) == TxRole.INTERNAL) return@mapNotNull null
                cents = euro.sumOf { it.amount }
                other = Foreign(p.currency, p.amount, EuroSource.PAYPAL.takeIf { euro.isNotEmpty() })
            }
            Statement.Row(
                date = p.at.toLocalDate(),
                amount = cents,
                name = p.name.ifBlank { p.type },
                purpose = p.note.ifBlank { p.type },
                externalId = p.id,
                relatedId = p.related.ifBlank { null },
                role = PayPalRows.role(p.type, p.name, if (other?.source == null) p.amount else cents),
                foreign = other,
            )
        }

        // PayPal lists newest or oldest first, so rows sharing a timestamp are ordered by file direction.
        val euros = parsed.filter { it.currency == "EUR" && it.balance != null }
        val newestFirst = euros.size > 1 && euros.first().at > euros.last().at
        val latest = (if (newestFirst) euros.reversed() else euros).withIndex()
            .maxWithOrNull(compareBy({ it.value.at }, { it.index }))?.value
        return Statement(
            AccountKind.PAYPAL, "paypal", "PayPal", out, latest?.balance, latest?.at?.toLocalDate(), pending, bad, foreign,
        )
    }

    private val formats = listOf("dd.MM.yyyy", "dd.MM.yy", "yyyy-MM-dd", "dd/MM/yyyy", "d.M.yyyy").map(DateTimeFormatter::ofPattern)

    private fun date(text: String): LocalDate? =
        formats.firstNotNullOfOrNull { f -> runCatching { LocalDate.parse(text.trim(), f) }.getOrNull() }
}
