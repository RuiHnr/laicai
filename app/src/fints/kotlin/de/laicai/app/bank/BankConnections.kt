package de.laicai.app.bank

import android.content.Context
import de.laicai.app.BuildConfig
import de.laicai.core.AccountKind
import de.laicai.core.Bank
import de.laicai.core.BankBrand
import de.laicai.fints.FintsBanks
import de.laicai.fints.FintsClient
import de.laicai.fints.FintsException
import de.laicai.fints.FintsLogin
import java.io.File
import java.time.LocalDate

/** Shared by the online and dkb flavors. */
object BankConnections {
    fun create(context: Context): BankConnection? = FintsConnection(context.noBackupFilesDir)
}

private class FintsConnection(private val folder: File) : BankConnection {
    @Volatile private var client: FintsClient? = null

    override val brand = if (BuildConfig.FLAVOR == "dkb") BankBrand.DKB else BankBrand.SPARKASSE
    override val isReady = BuildConfig.FINTS_NUMBER.isNotEmpty()
    override fun banks(): List<Bank> = if (brand == BankBrand.DKB) listOf(FintsBanks.DKB) else FintsBanks.sparkassen()

    override fun fetch(bank: Bank, login: BankLogin, since: (AccountKind, String) -> LocalDate, questions: BankQuestions): BankAnswer = try {
        val c = FintsClient(bank, session(bank.code), BuildConfig.VERSION_NAME.substringBefore('-').take(5)).also { client = it }
        val result = c.fetch(
            FintsLogin(login.user, login.password, BuildConfig.FINTS_NUMBER, login.sessionKey), since,
            object : FintsClient.Listener {
                override fun waitingForApproval() = questions.approve()
                override fun tan(instructions: String, image: ByteArray?) = questions.tan(instructions, image)
                override fun device(names: List<String>) = questions.device(names)
            },
        )
        BankAnswer(result.statements, result.unread)
    } catch (e: FintsException) {
        throw BankException(e.message.orEmpty(), e.passwordRejected, e.cancelled)
    } finally {
        client = null
    }

    override fun cancel() { client?.cancel() }
    override fun forget(code: String) { session(code).delete() }

    /** Encrypted by the library with the session key, which is part of the login. */
    private fun session(code: String) = File(folder, "fints-$code.dat")
}
