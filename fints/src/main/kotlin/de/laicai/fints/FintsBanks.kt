package de.laicai.fints

import de.laicai.core.Bank
import de.laicai.core.BankBrand
import org.kapott.hbci.manager.HBCIUtils

object FintsBanks {
    val DKB = Bank("12030000", "DKB", "Berlin", "fints.dkb.de/fints", BankBrand.DKB)

    /**
     * All Sparkassen with a FinTS server, from the list that comes with hbci4j. Its lines look like
     * "37050198=Sparkasse KölnBonn|Köln|BIC|check digits|RDH host|https address|...". Reads a file, so not for the main thread.
     */
    fun sparkassen(): List<Bank> =
        HBCIUtils::class.java.getResourceAsStream("/blz.properties")!!.bufferedReader().useLines { lines -> lines.mapNotNull(::sparkasse).sortedBy { it.name }.toList() }

    internal fun sparkasse(line: String): Bank? {
        val code = line.substringBefore('=')
        val parts = line.substringAfter('=', "").split('|')
        val address = parts.getOrNull(5).orEmpty()
        // Only the Sparkassen's own computer center runs these servers, and merged banks end in "-alt-".
        if (code.length != 8 || !SERVER.matches(address) || !parts[0].contains("spark", ignoreCase = true) || "-alt-" in parts[0]) return null
        return Bank(code, parts[0].trim(), parts[1].trim(), address.removePrefix("https://"), BankBrand.SPARKASSE)
    }

    private val SERVER = Regex("https://[a-z0-9-]+\\.s-fints-pt-[a-z]+\\.de/fints30")
}
