package de.laicai.fints

import de.laicai.core.Money
import de.laicai.core.Statement
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.time.LocalDate
import javax.xml.parsers.DocumentBuilderFactory

/** Reads the few parts of a camt.052 report that the app needs, whatever its version. */
internal object Camt {
    data class Report(val rows: List<Statement.Row>, val balance: Long?, val balanceDate: LocalDate?)

    fun parse(xml: String): Report {
        // The XML was handed over as ISO-8859-1 characters holding the original bytes.
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
        }
        val root = factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.toByteArray(Charsets.ISO_8859_1))).documentElement
        val reports = root.all("Rpt")
        val balances = reports.flatMap { it.children("Bal") }.mapNotNull { b ->
            val code = b.path("Tp", "CdOrPrtry", "Cd")?.text()
            val date = b.path("Dt", "Dt")?.text() ?: b.path("Dt", "DtTm")?.text()
            if (code !in setOf("CLBD", "ITBD") || date == null) return@mapNotNull null
            signed(b)?.let { LocalDate.parse(date.take(10)) to it }
        }
        val latest = balances.maxByOrNull { it.first }
        return Report(reports.flatMap { it.children("Ntry") }.mapNotNull(::row), latest?.second, latest?.first)
    }

    private fun row(entry: Element): Statement.Row? {
        val status = entry.child("Sts")?.let { it.child("Cd")?.text() ?: it.text() }
        if (status != null && status != "BOOK") return null
        val amount = signed(entry) ?: return null
        val date = (entry.path("BookgDt", "Dt") ?: entry.path("BookgDt", "DtTm"))?.text() ?: return null
        val details = entry.path("NtryDtls", "TxDtls")
        val parties = details?.child("RltdPties")
        val side = if (amount < 0) "Cdtr" else "Dbtr"
        val party = parties?.child(side)
        val name = (party?.child("Nm") ?: party?.path("Pty", "Nm"))?.text().orEmpty()
        val purpose = details?.child("RmtInf")?.children("Ustrd").orEmpty().joinToString("") { it.textContent }.trim()
        val info = entry.child("AddtlNtryInf")?.text().orEmpty()
        return Statement.Row(
            date = LocalDate.parse(date.take(10)),
            amount = amount,
            name = name.ifBlank { info }.ifBlank { purpose },
            purpose = purpose,
            iban = parties?.path("${side}Acct", "Id", "IBAN")?.text(),
        )
    }

    private fun signed(e: Element): Long? {
        val cents = e.child("Amt")?.text()?.let { Money.parse(if ('.' in it) it.replace('.', ',') else it) } ?: return null
        return if (e.child("CdtDbtInd")?.text() == "DBIT") -cents else cents
    }

    private fun Element.children(name: String): List<Element> =
        generateSequence(firstChild) { it.nextSibling }.filter { it.nodeType == Node.ELEMENT_NODE && it.localName == name }.map { it as Element }.toList()

    private fun Element.child(name: String) = children(name).firstOrNull()
    private fun Element.path(vararg names: String) = names.fold(this as Element?) { e, n -> e?.child(n) }
    private fun Element.all(name: String) = getElementsByTagNameNS("*", name).let { l -> (0 until l.length).map { l.item(it) as Element } }
    private fun Element.text() = textContent.trim()
}
