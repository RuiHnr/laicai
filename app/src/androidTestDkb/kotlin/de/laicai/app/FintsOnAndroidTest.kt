package de.laicai.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import de.laicai.fints.DkbClient
import de.laicai.fints.DkbException
import de.laicai.fints.DkbLogin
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
        val session = File(InstrumentationRegistry.getInstrumentation().targetContext.cacheDir, "session.dat").apply { delete() }
        val error = assertThrows(DkbException::class.java) {
            DkbClient(session, "1.0", host = "127.0.0.1/fints").fetch(
                DkbLogin("user", "secret", "TEST", "key"), LocalDate.now(),
                object : DkbClient.Listener { override fun waitingForApproval() = Unit },
            )
        }
        assertEquals("DKB can't be reached. Check your internet connection.", error.message)
    }
}
