package de.laicai.core

/**
 * PayPal lists a payment and the money it pulls in to cover it as separate rows. The second kind only
 * moves money between your own accounts, so it is neither spending nor income.
 */
object PayPalRows {
    private val ownMoney = Regex(
        "bankgutschrift|bank deposit|kartengutschrift|card deposit|kreditkarteneinzahlung|" +
            "gutschrift auf (?:kredit|debit)karte|abbuchung von (?:kredit|debit)karte|card withdrawal|" +
            "eingeleitete abbuchung|initiated withdrawal|allgemeine abbuchung|general withdrawal|abbuchung auf bankkonto|" +
            "rückbuchung von ach|reversal of ach",
        RegexOption.IGNORE_CASE,
    )
    private val credit = Regex("käuferkredit|buyer credit", RegexOption.IGNORE_CASE)
    private val conversion = Regex("währungsumrechnung|currency conversion", RegexOption.IGNORE_CASE)
    private val payPalItself = Regex("""^paypal\s*\(?\s*europe""", RegexOption.IGNORE_CASE)

    fun role(type: String, name: String, amount: Long): TxRole = when {
        ownMoney.containsMatchIn(type) -> TxRole.INTERNAL
        name.isBlank() && credit.containsMatchIn(type) -> TxRole.INTERNAL
        isRepayment(name, amount) -> TxRole.INTERNAL
        else -> TxRole.NORMAL
    }

    /** The role a stored row should have. Rows without a name were stored with their type as the name. */
    fun role(tx: Tx): TxRole = if (tx.role == TxRole.INTERNAL || isRepayment(tx)) TxRole.INTERNAL else role(tx.name, "", tx.direction)

    /** Paying back "pay later" or an instalment: the purchase itself was already counted. */
    fun isRepayment(tx: Tx) = isRepayment(tx.name, tx.direction)
    private fun isRepayment(name: String, amount: Long) = amount < 0 && payPalItself.containsMatchIn(name)

    /** One side of changing money from one currency into another. */
    fun isConversion(type: String) = conversion.containsMatchIn(type)

    /** PayPal lent the money for a purchase and collects it from the bank about a month later. */
    fun isCredit(tx: Tx) = tx.amount > 0 && credit.containsMatchIn(tx.name)
}
