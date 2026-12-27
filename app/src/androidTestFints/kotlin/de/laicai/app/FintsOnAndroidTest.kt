package de.laicai.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.laicai.fints.FintsBanks
import de.laicai.fints.FintsClient
import de.laicai.fints.FintsException
import de.laicai.fints.FintsLogin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/** The FinTS library was made for desktops. This starts all of it on Android, up to the network. */
@RunWith(AndroidJUnit4::class)
class FintsOnAndroidTest {
    @Test fun libraryStartsAndReportsAnUnreachableBank() {
        val bank = FintsBanks.sparkassen().first().copy(host = "127.0.0.1/fints")
        val session = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "session.dat").apply { delete() }
        val error = assertThrows(FintsException::class.java) {
            FintsClient(bank, session, "1.0").fetch(
                FintsLogin("user", "secret", "TEST", "key"), { _, _ -> LocalDate.now() },
                object : FintsClient.Listener {
                    override fun waitingForApproval() = Unit
                    override fun tan(instructions: String, image: ByteArray?) = null
                    override fun device(names: List<String>) = null
                },
            )
        }
        assertEquals("${bank.name} can't be reached. Check your internet connection.", error.message)
    }
}
