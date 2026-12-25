package de.laicai.fints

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
        val rows = result.flatData.mapNotNull(DkbClient::row)
        assertEquals(listOf(-8000L, 2000L), rows.map { it.amount })
        assertEquals(listOf("Trattoria Roma", "Max Muster"), rows.map { it.name })
        assertEquals(LocalDate.of(2026, 12, 21), rows[0].date)
        assertTrue(rows[1].purpose.contains("Essen"))
    }

    @Test fun prefersApprovalInTheApp() {
        assertEquals("940", DkbClient.chooseMethod("920:chipTAN optisch|940:DKB-App"))
        assertEquals("920", DkbClient.chooseMethod("920:chipTAN optisch"))
    }

    @Test fun explainsBankErrors() {
        assertTrue(DkbClient.explain(Exception("x", Exception("9942:PIN falsch"))).passwordRejected)
        assertTrue("registration" in DkbClient.explain(Exception("9078:Produkt nicht registriert")).message!!)
        assertFalse(DkbClient.explain(Exception("timeout 19942")).passwordRejected)
    }

    /** Starts the whole library up to the first network call, which nothing answers here. */
    @Test fun unreachableBankGivesAClearMessage() {
        val file = File.createTempFile("session", ".dat").also { it.delete() }
        try {
            DkbClient(file, "1.0", host = "127.0.0.1/fints").fetch(
                DkbLogin("user", "secret", "TEST", "key"), LocalDate.now(),
                object : DkbClient.Listener { override fun waitingForApproval() = fail() },
            )
            fail("must not succeed")
        } catch (e: DkbException) {
            assertEquals("DKB can't be reached. Check your internet connection.", e.message)
        } finally {
            file.delete()
        }
    }
}
