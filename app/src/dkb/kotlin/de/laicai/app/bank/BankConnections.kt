package de.laicai.app.bank

import android.content.Context
import de.laicai.app.BuildConfig
import de.laicai.core.Statement
import de.laicai.fints.DkbClient
import de.laicai.fints.DkbException
import de.laicai.fints.DkbLogin
import java.io.File
import java.time.LocalDate

object BankConnections {
    fun create(context: Context): BankConnection? = DkbConnection(File(context.noBackupFilesDir, "dkb-session.dat"))
}

private class DkbConnection(private val session: File) : BankConnection {
    private val client = DkbClient(session, BuildConfig.VERSION_NAME.substringBefore('-').take(5))

    override fun fetch(login: BankLogin, since: LocalDate, onWaiting: () -> Unit): List<Statement> = try {
        client.fetch(
            DkbLogin(login.user, login.password, login.productId, login.sessionKey),
            since,
            object : DkbClient.Listener { override fun waitingForApproval() = onWaiting() },
        )
    } catch (e: DkbException) {
        throw BankException(e.message.orEmpty(), e.passwordRejected)
    }

    override fun cancel() = client.cancel()
    override fun forget() { session.delete() }
}
