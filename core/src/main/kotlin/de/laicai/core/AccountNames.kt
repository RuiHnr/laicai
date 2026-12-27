package de.laicai.core

/** What an account is called until you rename it. */
val AccountKind.plainName
    get() = when (this) {
        AccountKind.DKB_GIRO -> "DKB account"
        AccountKind.DKB_CARD -> "DKB credit card"
        AccountKind.PAYPAL -> "PayPal"
        AccountKind.SPARKASSE_GIRO -> "Sparkasse account"
        AccountKind.SPARKASSE_CARD -> "Sparkasse credit card"
    }

val Account.isRenamed: Boolean get() = name != kind.plainName

/** The end of the IBAN or card number, or nothing when the statement didn't have one. */
val Account.lastDigits: String get() = id.substringAfter(':').filterNot { it.isWhitespace() }.takeLast(4).takeIf { t -> t.length == 4 && t.all { it.isDigit() } }.orEmpty()

/** Your name for an account. Accounts that would read the same also show their last digits. */
fun List<Account>.nameOf(account: Account): String =
    if (account.lastDigits.isNotEmpty() && count { it.name == account.name } > 1) "${account.name} ${account.lastDigits}" else account.name

/** Puts the accounts in this order everywhere. Ones that [ids] doesn't name stay behind the others. */
fun Ledger.withAccountOrder(ids: List<String>): Ledger =
    copy(accounts = accounts.sortedBy { a -> ids.indexOf(a.id).let { if (it < 0) ids.size else it } })

/** An empty name goes back to the original one. */
fun Ledger.withAccountName(id: String, name: String): Ledger =
    copy(accounts = accounts.map { if (it.id == id) it.copy(name = name.trim().ifEmpty { it.kind.plainName }) else it })
