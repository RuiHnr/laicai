package de.laicai.core

/** Whose logo and name an account carries. The Sparkassen are many banks with one brand. */
enum class BankBrand(val label: String) { DKB("DKB"), PAYPAL("PayPal"), SPARKASSE("Sparkasse") }

val AccountKind.brand
    get() = when (this) {
        AccountKind.DKB_GIRO, AccountKind.DKB_CARD -> BankBrand.DKB
        AccountKind.PAYPAL -> BankBrand.PAYPAL
        AccountKind.SPARKASSE_GIRO, AccountKind.SPARKASSE_CARD -> BankBrand.SPARKASSE
    }

/** A bank that can be read directly. [code] is the Bankleitzahl, [host] the address of its FinTS server. */
data class Bank(val code: String, val name: String, val city: String, val host: String, val brand: BankBrand) {
    /** The app in which you approve an access. */
    val approvalApp get() = if (brand == BankBrand.SPARKASSE) "S-pushTAN app" else "${brand.label} app"
}

/** Finds banks by parts of their name or city, by bank code, or by an IBAN. */
fun List<Bank>.search(query: String): List<Bank> {
    val compact = query.filterNot { it.isWhitespace() }.uppercase()
    if (compact.length >= 12 && compact.startsWith("DE")) return filter { it.code == compact.substring(4, 12) }
    if (compact.isNotEmpty() && compact.all { it.isDigit() }) return filter { it.code.startsWith(compact) }
    val asked = plainWords(query)
    if (asked.isEmpty()) return emptyList()
    return filter { bank -> plainWords(bank.name + " " + bank.city).let { words -> asked.all { a -> words.any { a in it } } } }
}

/** "Köln", "Koeln" and "Koln" all count as the same. */
private fun plainWords(text: String): List<String> = text.lowercase()
    .replace("ä", "a").replace("ö", "o").replace("ü", "u").replace("ß", "ss")
    .replace("ae", "a").replace("oe", "o").replace("ue", "u")
    .split(Regex("[^a-z0-9]+")).filter { it.isNotEmpty() }
