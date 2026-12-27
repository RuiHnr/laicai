package de.laicai.app.bank

import de.laicai.core.AccountKind
import de.laicai.core.Bank
import de.laicai.core.BankBrand
import de.laicai.core.Statement
import java.time.LocalDate
import kotlinx.serialization.Serializable

@Serializable
data class BankLogin(val user: String, val password: String, val sessionKey: String)

/** With [passwordRejected], the password was wrong or the access is locked, so it must not be tried again unasked. */
class BankException(message: String, val passwordRejected: Boolean, val cancelled: Boolean = false) : Exception(message)

/** [unread] holds the last digits of accounts that the bank refused this time. */
class BankAnswer(val statements: List<Statement>, val unread: List<String> = emptyList())

/** What a bank wants from you in between. These block, and null means that you cancelled. */
interface BankQuestions {
    fun approve()
    fun tan(instructions: String, image: ByteArray?): String?
    fun device(names: List<String>): String?
}

/** Reads banks straight from this phone over FinTS. The offline flavor has none. */
interface BankConnection {
    val brand: BankBrand

    /** False while the app has no FinTS registration number, without which no bank answers. */
    val isReady: Boolean

    /** Reads a file, so not for the main thread. */
    fun banks(): List<Bank>

    /** Blocks. [since] says from which day on to read an account, given its kind and number. */
    fun fetch(bank: Bank, login: BankLogin, since: (AccountKind, String) -> LocalDate, questions: BankQuestions): BankAnswer
    fun cancel()

    /** Deletes what the library remembers about your access to a bank. */
    fun forget(code: String)
}
