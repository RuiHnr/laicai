package de.laicai.core

import java.time.LocalDate

/** Made-up statements in the layouts DKB and PayPal use. */
object Fixtures {
    const val IBAN = "DE02120300000000202051"

    fun giro(vararg rows: String, balance: String = "1.234,56 €", balanceDate: String = "24.12.2026") = buildString {
        append("\uFEFF\"Girokonto\";\"$IBAN\"\n\"Zeitraum:\";\"01.12.2026 - 24.12.2026\"\n")
        append("\"Kontostand vom $balanceDate:\";\"$balance\"\n\"\"\n")
        append("\"Buchungsdatum\";\"Wertstellung\";\"Status\";\"Zahlungspflichtige*r\";\"Zahlungsempfänger*in\";\"Verwendungszweck\";\"Umsatztyp\";\"IBAN\";\"Betrag (€)\";\"Gläubiger-ID\";\"Mandatsreferenz\";\"Kundenreferenz\"\n")
        rows.forEach { append(it).append('\n') }
    }

    fun row(date: String, name: String, purpose: String, amount: String, status: String = "Gebucht"): String {
        val spent = amount.startsWith("-")
        val (payer, payee) = if (spent) "Laurin Test" to name else name to "Laurin Test"
        return "\"$date\";\"$date\";\"$status\";\"$payer\";\"$payee\";\"$purpose\";\"${if (spent) "Ausgang" else "Eingang"}\";\"DE00\";\"$amount\";\"\";\"\";\"\""
    }

    const val PAYPAL_HEADER =
        "\"Datum\",\"Uhrzeit\",\"Zeitzone\",\"Beschreibung\",\"Währung\",\"Brutto\",\"Entgelt\",\"Netto\",\"Guthaben\",\"Transaktionscode\",\"Absender E-Mail-Adresse\",\"Name\",\"Name der Bank\",\"Bankkonto\",\"Versand- und Bearbeitungsgebühr\",\"Umsatzsteuer\",\"Rechnungsnummer\",\"Zugehöriger Transaktionscode\"\n"

    fun payPal(vararg rows: String) = "\uFEFF" + PAYPAL_HEADER + rows.joinToString("\n")

    fun pp(date: String, time: String, type: String, name: String, amount: String, balance: String, id: String, related: String = "", currency: String = "EUR") =
        "\"$date\",\"$time\",\"Europe/Berlin\",\"$type\",\"$currency\",\"$amount\",\"0,00\",\"$amount\",\"$balance\",\"$id\",\"\",\"$name\",\"\",\"\",\"0,00\",\"0,00\",\"\",\"$related\""

    fun Ledger.add(csv: String) = Importer.import(this, StatementParser.parse(csv)).ledger
    fun Ledger.find(name: String) = txs.first { name in it.name }
    fun day(text: String): LocalDate = LocalDate.parse(text)
}
