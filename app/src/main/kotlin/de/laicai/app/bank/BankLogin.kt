package de.laicai.app.bank

import de.laicai.core.Statement
import kotlinx.serialization.Serializable
import java.time.LocalDate

@Serializable
data class BankLogin(val user: String, val password: String, val productId: String, val sessionKey: String)

/** The password was wrong or the access is locked, so it must not be tried again unasked. */
class BankException(message: String, val passwordRejected: Boolean) : Exception(message)

/** Direct connection to the bank. Only the dkb flavor has a working one. */
interface BankConnection {
    /** Blocks. Calls [onWaiting] when the bank waits for approval in its own app. */
    fun fetch(login: BankLogin, since: LocalDate, onWaiting: () -> Unit): List<Statement>
    fun cancel()
    fun forget()
}
