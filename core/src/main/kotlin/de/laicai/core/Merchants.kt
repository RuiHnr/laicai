package de.laicai.core

/** Turns the noisy names on bank statements into something readable and comparable. */
object Merchants {
    private val payPalShop = Regex("""(?:Ihr Einkauf bei|Your purchase at)\s+([^/]+)""", RegexOption.IGNORE_CASE)
    private val payPalCard = Regex("""PAYPAL\s*\*\s*(.+)""", RegexOption.IGNORE_CASE)
    private val noise = setOf(
        "gmbh", "ag", "kg", "co", "ohg", "ug", "se", "mbh", "sagt", "danke", "filiale", "fil", "markt",
        "the", "und", "sarl", "et", "cie", "sca", "inc", "ltd", "bv", "eu", "de", "com", "www",
    )

    fun isPayPal(tx: Tx) = "paypal" in tx.name.lowercase() || "paypal" in tx.purpose.lowercase()

    /** The shop or person to show for a transaction, looking through PayPal where possible. */
    fun displayName(tx: Tx): String {
        payPalCard.find(tx.name)?.let { return it.groupValues[1].trim() }
        if ("paypal" in tx.name.lowercase()) {
            payPalShop.find(tx.purpose)?.let { return it.groupValues[1].trim().trimEnd(',', '.') }
        }
        return tx.name.ifBlank { tx.purpose }.ifBlank { "Unknown" }.trim()
    }

    /** Stable key used to remember corrections for a shop across its slightly different spellings. */
    fun key(tx: Tx): String {
        val words = words(displayName(tx)).filter { it !in noise }
        return words.take(2).joinToString(" ").ifEmpty { displayName(tx).lowercase() }
    }

    fun words(text: String): List<String> =
        text.lowercase().split(Regex("[^\\p{L}]+")).filter { it.length > 1 }
}
