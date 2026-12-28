package de.laicai.core

/** Turns the noisy names on bank statements into something readable and comparable. */
object Merchants {
    private val payPalShop = Regex("""(?:Ihr Einkauf bei|Your purchase at)\s+([^/]+)""", RegexOption.IGNORE_CASE)
    private val payPalCard = Regex("""PAYPAL\s*\*\s*(.+)""", RegexOption.IGNORE_CASE)
    private val noise = setOf(
        "gmbh", "ag", "kg", "co", "ohg", "ug", "se", "mbh", "sagt", "danke", "filiale", "fil", "markt",
        "the", "und", "sarl", "et", "cie", "sca", "inc", "ltd", "bv", "eu", "de", "com", "www",
    )

    /** The shop or person to show for a transaction, looking through PayPal where possible. */
    fun displayName(tx: Tx): String = tx.text.shop.name

    internal fun readName(tx: Tx): String {
        payPalCard.find(tx.name)?.let { return it.groupValues[1].trim() }
        if ("paypal" in tx.name.lowercase()) {
            payPalShop.find(tx.purpose)?.let { return it.groupValues[1].trim().trimEnd(',', '.') }
        }
        return tx.name.ifBlank { tx.purpose }.ifBlank { "Unknown" }.trim()
    }

    private val place = Regex("""(//.*|/[^/]+/[A-Z]{2,3})$""")
    private val thanks = Regex("""[\s.]+sagt[\s.]+danke\b.*$""", RegexOption.IGNORE_CASE)
    private val branch = Regex("""[\s,.]+(filiale|fil\.?|nr\.?|store)\s*\d+.*$""", RegexOption.IGNORE_CASE)
    private val number = Regex("""[\s,.#*-]+\d{2,}$""")
    private val company = Regex("""[\s,]+(gmbh( ?& ?co\.?)?( ?kg)?|ag|ab|kg|ohg|ug|se|mbh|inc\.?|ltd\.?|b\.?v\.?|e\.?u\.?|s\.?a\.?r\.?l\.?( et cie\.?)?|s\.?c\.?a\.?)$""", RegexOption.IGNORE_CASE)

    /**
     * [displayName] without what only the bank needs: legal forms, branch numbers and thanks. A
     * known brand is written the way it writes itself.
     */
    fun cleanName(tx: Tx): String = tx.text.shop.title

    internal fun readTitle(raw: String, brand: String?): String {
        var name = raw.replace(place, "").replace(thanks, "").replace(branch, "").trim()
        // One can hide behind the other, as in "Nord GmbH 4711".
        repeat(3) { name = name.replace(number, "").replace(company, "").trim() }
        if (name.count { it.isLetter() } < 2) name = raw
        name = calm(name)
        if (brand == null) return name
        // "Amazon Prime" says more than "Amazon", but a long rest is only an address or an order number.
        val rest = name.split(' ').takeIf { it.size == 2 && it[0].equals(brand, ignoreCase = true) && it[1].all(Char::isLetter) } ?: return brand
        return "$brand ${rest[1]}"
    }

    /** Not everything has to shout. Short words can be initials, so they stay. */
    private fun calm(name: String): String {
        if (name.any { it.isLowerCase() }) return name
        return name.split(' ').joinToString(" ") { w -> if (w.count { it.isLetter() } <= 3) w else w.lowercase().replaceFirstChar { it.uppercase() } }
    }

    /** Stable key used to remember corrections for a shop across its slightly different spellings. */
    fun key(tx: Tx): String = tx.text.shop.key

    /** Words that say who it is, without filler such as "GmbH" or the "danke" in "REWE SAGT DANKE". */
    fun nameWords(name: String): List<String> = words(name).filter { it !in noise }

    /** Everything between the letters is left out, and so are single letters. */
    fun words(text: String): List<String> = buildList {
        val s = text.lowercase()
        var start = 0
        var i = 0
        while (i <= s.length) {
            val c = if (i < s.length) s.codePointAt(i) else 0
            if (!Character.isLetter(c)) {
                if (i - start > 1) add(s.substring(start, i))
                start = i + Character.charCount(c)
            }
            i += Character.charCount(c)
        }
    }
}
