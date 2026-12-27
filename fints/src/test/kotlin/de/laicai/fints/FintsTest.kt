package de.laicai.fints

import de.laicai.core.Bank
import de.laicai.core.search
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.kapott.hbci.GV_Result.GVRKUms
import java.io.File
import java.time.LocalDate

class FintsTest {
    private val camt = """<?xml version="1.0" encoding="UTF-8"?>
<Document xmlns="urn:iso:std:iso:20022:tech:xsd:camt.052.001.08"><BkToCstmrAcctRpt><Rpt>
<Bal><Tp><CdOrPrtry><Cd>PRCD</Cd></CdOrPrtry></Tp><Amt Ccy="EUR">1.00</Amt><CdtDbtInd>CRDT</CdtDbtInd><Dt><Dt>2026-12-20</Dt></Dt></Bal>
<Bal><Tp><CdOrPrtry><Cd>CLBD</Cd></CdOrPrtry></Tp><Amt Ccy="EUR">1234.5</Amt><CdtDbtInd>CRDT</CdtDbtInd><Dt><Dt>2026-12-24</Dt></Dt></Bal>
<Ntry><Amt Ccy="EUR">80.00</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>BOOK</Cd></Sts><BookgDt><Dt>2026-12-20</Dt></BookgDt><NtryDtls><TxDtls>
<RltdPties><Cdtr><Pty><Nm>Gasthof Größe</Nm></Pty></Cdtr><CdtrAcct><Id><IBAN>DE01</IBAN></Id></CdtrAcct></RltdPties><RmtInf><Ustrd>Tisch </Ustrd><Ustrd>4</Ustrd></RmtInf></TxDtls></NtryDtls></Ntry>
<Ntry><Amt Ccy="EUR">1000</Amt><CdtDbtInd>CRDT</CdtDbtInd><Sts>BOOK</Sts><BookgDt><Dt>2026-12-21</Dt></BookgDt><NtryDtls><TxDtls>
<RltdPties><Dbtr><Nm>Max Muster</Nm></Dbtr></RltdPties></TxDtls></NtryDtls></Ntry>
<Ntry><Amt Ccy="EUR">5.00</Amt><CdtDbtInd>DBIT</CdtDbtInd><Sts><Cd>PDNG</Cd></Sts><BookgDt><Dt>2026-12-24</Dt></BookgDt></Ntry>
</Rpt></BkToCstmrAcctRpt></Document>"""

    @Test fun readsCamt() {
        val r = Camt.parse(String(camt.toByteArray(), Charsets.ISO_8859_1))
        assertEquals(123450L, r.balance)
        assertEquals(LocalDate.of(2026, 12, 24), r.balanceDate)
        assertEquals(listOf(-8000L, 100000L), r.rows.map { it.amount })
        assertEquals(listOf("Gasthof Größe", "Max Muster"), r.rows.map { it.name })
        assertEquals("Tisch 4", r.rows[0].purpose)
        assertEquals("DE01", r.rows[0].iban)
    }

    @Test fun readsMt940() {
        val result = GVRKUms()
        result.appendMT940Data(
            listOf(
                "", ":20:STARTUMS", ":25:12030000/1234567", ":28C:0", ":60F:C261220EUR100,00",
                ":61:2612211221D80,00NDDTNONREF", ":86:106?00KARTENZAHLUNG?20SVWZ+Tisch 4?32Trattoria Roma",
                ":61:2612221222C20,00NTRFNONREF", ":86:166?00GUTSCHRIFT?20SVWZ+Essen?32Max Muster",
                ":62F:C261222EUR40,00", "-",
            ).joinToString("\r\n"),
        )
        val rows = result.flatData.mapNotNull(FintsClient::row)
        assertEquals(listOf(-8000L, 2000L), rows.map { it.amount })
        assertEquals(listOf("Trattoria Roma", "Max Muster"), rows.map { it.name })
        assertEquals(LocalDate.of(2026, 12, 21), rows[0].date)
        assertTrue(rows[1].purpose.contains("Essen"))
    }

    private val sparkasse = FintsBanks.sparkassen().first { it.code == "37050198" }

    @Test fun keepsOnlyTheTextOfAPurpose() {
        assertEquals("Miete Januar", FintsClient.purpose("EREF+NOTPROVIDEDMREF+M1CRED+DE98SVWZ+Miete JanuarABWA+Max"))
        assertEquals("Miete Januar", FintsClient.purpose(" Miete Januar "))
        assertEquals("EREF+1SVWZ+", FintsClient.purpose("EREF+1SVWZ+"))
    }

    @Test fun prefersApprovalInTheApp() {
        assertEquals("940", FintsClient.chooseMethod("920:chipTAN optisch|940:DKB-App"))
        assertEquals("920", FintsClient.chooseMethod("920:chipTAN optisch"))
        assertEquals("923", FintsClient.chooseMethod("910:chipTAN manuell|911:chipTAN optisch|922:pushTAN|923:pushTAN-cas"))
        assertEquals("910", FintsClient.chooseMethod("911:chipTAN optisch|913:chipTAN-QR|910:chipTAN manuell"))
    }

    @Test fun showsTheBanksOwnInstructions() {
        assertEquals("Bitte TAN eingeben\nfür Konto 1", FintsClient.instructions("pushTAN\nTAN\n\nBitte <b>TAN</b> eingeben<br>für Konto 1"))
    }

    @Test fun knowsTheSparkassen() {
        val all = FintsBanks.sparkassen()
        assertTrue("${all.size}", all.size > 300)
        assertEquals(all.size, all.map { it.code }.toSet().size)
        assertEquals("Sparkasse KölnBonn", sparkasse.name)
        assertTrue(sparkasse.host, sparkasse.host.startsWith("banking-") && sparkasse.host.endsWith("/fints30"))
        for (q in listOf("köln bonn", "Koelnbonn", "koln", "3705 0198", "DE12 3705 0198 0000 0000 00")) assertTrue(q, sparkasse in all.search(q))
        assertEquals(emptyList<Bank>(), all.search(" "))
        assertEquals("Hamburger Sparkasse", all.search("hamburger").single().name)
    }

    @Test fun explainsBankErrors() {
        assertTrue(FintsClient.explain(sparkasse, Exception("x", Exception("9942:PIN falsch"))).passwordRejected)
        assertTrue("registration" in FintsClient.explain(sparkasse, Exception("9078:Produkt nicht registriert")).message!!)
        assertFalse(FintsClient.explain(sparkasse, Exception("timeout 19942")).passwordRejected)
        assertFalse(FintsClient.explain(sparkasse, Exception("9941:TAN ungültig")).passwordRejected)
        assertTrue(FintsClient.explain(sparkasse, Exception("x", FintsException("Cancelled.", cancelled = true)), "9942").cancelled)
    }

    /** Starts the whole library up to the first network call, which nothing answers here. */
    @Test fun unreachableBankGivesAClearMessage() {
        val file = File.createTempFile("session", ".dat").also { it.delete() }
        try {
            FintsClient(sparkasse.copy(host = "127.0.0.1/fints"), file, "1.0").fetch(
                FintsLogin("user", "secret", "TEST", "key"), { _, _ -> LocalDate.now() },
                object : FintsClient.Listener {
                    override fun waitingForApproval() = fail()
                    override fun tan(instructions: String, image: ByteArray?) = null
                    override fun device(names: List<String>) = null
                },
            )
            fail("must not succeed")
        } catch (e: FintsException) {
            assertEquals("Sparkasse KölnBonn can't be reached. Check your internet connection.", e.message)
        } finally {
            file.delete()
        }
    }
}
