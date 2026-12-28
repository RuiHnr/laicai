package de.laicai.connect

import de.laicai.core.AccountKind
import de.laicai.core.plainName
import de.laicai.core.EuroSource
import de.laicai.core.Foreign
import de.laicai.core.Importer
import de.laicai.core.PayPalRows
import de.laicai.core.Statement
import de.laicai.core.TxRole
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

@Serializable
enum class Provider(val label: String, internal val countries: List<String>) {
    DKB("DKB", listOf("DE")),
    PAYPAL("PayPal", listOf("DE", "LU"));

    internal fun matches(name: String, bic: String): Boolean = when (this) {
        DKB -> bic.startsWith("BYLADEM1", true) || Regex("\\bdkb\\b|deutsche kreditbank", RegexOption.IGNORE_CASE).containsMatchIn(name)
        PAYPAL -> name.contains("paypal", true)
    }
}

/** An account as Enable Banking names it. [uid] changes with every approval, [key] stays. */
@Serializable
data class OnlineAccount(val uid: String, val kind: AccountKind, val key: String) {
    internal companion object {
        /** Returns null for loans and for accounts in another currency, which the app doesn't show. */
        fun read(provider: Provider, a: JsonObject): OnlineAccount? {
            val uid = a.text("uid") ?: return null
            val type = a.text("cash_account_type")
            if (type == "LOAN" || (a.text("currency") ?: "EUR") !in setOf("EUR", "XXX")) return null
            if (provider == Provider.PAYPAL) return OnlineAccount(uid, AccountKind.PAYPAL, "paypal")
            val ids = listOfNotNull(a.obj("account_id")) + a.list("all_account_ids").mapNotNull { it as? JsonObject }
            val iban = ids.firstNotNullOfOrNull { it.text("iban") }?.filterNot { it.isWhitespace() }
            val other = ids.firstNotNullOfOrNull { it.obj("other")?.text("identification") ?: it.text("identification") }?.filterNot { it.isWhitespace() }
            val card = type == "CARD"
            val key = (if (card) other ?: iban else iban ?: other) ?: a.text("identification_hash") ?: uid
            return OnlineAccount(uid, if (card) AccountKind.DKB_CARD else AccountKind.DKB_GIRO, key)
        }
    }
}

/** Turns Enable Banking's rows into the same form that a CSV file is read into. */
internal object OnlineRows {
    private val bookedBalances = listOf("CLBD", "ITBD", "PRCD", "OPBD", "XPCD", "CLAV", "ITAV")

    fun statement(account: OnlineAccount, rows: List<JsonObject>, balances: List<JsonObject>, today: LocalDate): Statement {
        val payPal = account.kind == AccountKind.PAYPAL
        val sameSoFar = HashMap<String, Int>()
        var pending = 0
        var foreign = 0
        var bad = 0
        val out = rows.mapNotNull { r ->
            val status = r.text("status")
            if (status != null && status != "BOOK") {
                if (status == "PDNG" || status == "HOLD") pending++
                return@mapNotNull null
            }
            val money = r.obj("transaction_amount")
            val date = sequenceOf("booking_date", "transaction_date", "value_date").firstNotNullOfOrNull { date(r.text(it)) }
            val amount = cents(money?.text("amount"))?.let { signed(it, r.text("credit_debit_indicator")) }
            if (date == null || amount == null) { bad++; return@mapNotNull null }
            val currency = money?.text("currency") ?: "EUR"
            // Only PayPal books in several currencies.
            if (currency != "EUR" && !payPal) { foreign++; return@mapNotNull null }
            val party = if (amount < 0) "creditor" else "debtor"
            val type = r.obj("bank_transaction_code")?.text("description").orEmpty()
            val name = r.obj(party)?.text("name")?.trim().orEmpty()
            val purpose = r.list("remittance_information").mapNotNull { it.plain?.trim()?.ifEmpty { null } }.joinToString(" ")
                .ifEmpty { r.text("note").orEmpty() }
            val role = if (payPal) PayPalRows.role(listOf(type, purpose).joinToString(" "), name, amount) else TxRole.NORMAL
            val inEuros = currency == "EUR"
            // The other side of a currency conversion and moves between own accounts count nowhere.
            if (!inEuros && (role == TxRole.INTERNAL || PayPalRows.isConversion("$type $purpose $name"))) return@mapNotNull null
            val instructed = r.obj("exchange_rate")?.obj("instructed_amount")
            val other = if (payPal) cents(instructed?.text("amount"))?.takeIf { it != 0L }?.let { signed(it, if (amount < 0) "DBIT" else "CRDT") } else null
            val otherCurrency = instructed?.text("currency")
            // Euros are only taken from what PayPal itself says, never worked out from a rate.
            val euros = if (inEuros) amount else other?.takeIf { otherCurrency == "EUR" }
            val content = "$date|$amount|$name|$purpose" + if (inEuros) "" else "|$currency"
            val id = r.text("entry_reference")?.ifBlank { null } ?: "$content|${sameSoFar.merge(content, 1, Int::plus)}"
            Statement.Row(
                date = date,
                amount = euros ?: 0,
                name = name.ifEmpty { type }.ifEmpty { purpose },
                purpose = purpose.ifEmpty { type },
                iban = r.obj("${party}_account")?.text("iban"),
                // DKB's files have no ids, so its rows are recognized by day and amount, whichever way they come.
                externalId = if (payPal) Importer.ONLINE_ID + id else null,
                role = role,
                foreign = when {
                    !inEuros -> Foreign(currency, amount, EuroSource.PAYPAL.takeIf { euros != null })
                    other != null && otherCurrency != null && otherCurrency != "EUR" -> Foreign(otherCurrency, other, EuroSource.PAYPAL)
                    else -> null
                },
            )
        }
        val balance = bookedBalances.firstNotNullOfOrNull { type ->
            balances.find { it.text("balance_type") == type && it.obj("balance_amount")?.text("currency") == "EUR" }
        }
        return Statement(
            account.kind, account.key,
            account.kind.plainName,
            out,
            balance = cents(balance?.obj("balance_amount")?.text("amount"))?.let { signed(it, balance?.text("credit_debit_indicator")) },
            balanceDate = balance?.let { date(it.text("reference_date")) ?: today },
            pendingSkipped = pending, unreadable = bad, foreignSkipped = foreign,
        )
    }

    /** The service writes "1.000" for one euro, which [de.laicai.core.Money] would read as a thousand. */
    private fun cents(text: String?): Long? =
        text?.trim()?.toBigDecimalOrNull()?.multiply(BigDecimal(100))?.setScale(0, RoundingMode.HALF_UP)?.toLong()

    private fun signed(cents: Long, direction: String?) = when (direction) {
        "DBIT" -> -kotlin.math.abs(cents)
        "CRDT" -> kotlin.math.abs(cents)
        else -> cents
    }

    private fun date(text: String?): LocalDate? = text?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
}
