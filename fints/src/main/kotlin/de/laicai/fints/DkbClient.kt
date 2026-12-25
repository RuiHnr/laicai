package de.laicai.fints

import de.laicai.core.AccountKind
import de.laicai.core.Statement
import org.kapott.hbci.GV_Result.GVRKUms
import org.kapott.hbci.GV_Result.GVRSaldoReq
import org.kapott.hbci.callback.AbstractHBCICallback
import org.kapott.hbci.callback.HBCICallback
import org.kapott.hbci.manager.HBCIHandler
import org.kapott.hbci.manager.HBCIUtils
import org.kapott.hbci.manager.HBCIVersion
import org.kapott.hbci.passport.AbstractHBCIPassport
import org.kapott.hbci.passport.HBCIPassport
import org.kapott.hbci.structures.Konto
import org.kapott.hbci.structures.Value
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Collections
import java.util.Date
import java.util.Properties
import java.util.concurrent.atomic.AtomicBoolean

class DkbLogin(
    val user: String,
    val password: String,
    /** The FinTS product registration number from Deutsche Kreditwirtschaft. */
    val productId: String,
    /** Encrypts the session file, which remembers this phone's registration with the bank. */
    val sessionKey: String,
)

class DkbException(message: String, val passwordRejected: Boolean = false, cause: Throwable? = null) : Exception(message, cause)

/**
 * Reads accounts from DKB over FinTS, straight from this device. It only ever asks for balances and
 * statements and contains no code to send money.
 */
class DkbClient(private val sessionFile: File, private val appVersion: String, private val host: String = HOST) {
    interface Listener {
        /** Called when the bank waits for approval in the DKB app. */
        fun waitingForApproval()
    }

    private val cancelled = AtomicBoolean(false)

    fun cancel() = cancelled.set(true)

    /** Blocks until done. hbci4j keeps its settings per thread group, so each run gets its own. */
    fun fetch(login: DkbLogin, since: LocalDate, listener: Listener): List<Statement> {
        cancelled.set(false)
        val errors = Collections.synchronizedList(mutableListOf<String>())
        var result: Result<List<Statement>>? = null
        val worker = Thread(ThreadGroup("fints"), { result = runCatching { run(login, since, listener, errors) } }, "fints", STACK)
        worker.start()
        worker.join()
        return result!!.getOrElse { throw explain(it, errors.joinToString("\n")) }
    }

    private fun run(login: DkbLogin, since: LocalDate, listener: Listener, errors: MutableList<String>): List<Statement> {
        System.setProperty("javax.xml.parsers.DocumentBuilderFactory", "org.apache.xerces.jaxp.DocumentBuilderFactoryImpl")
        val settings = Properties().apply {
            setProperty("client.product.name", login.productId)
            setProperty("client.product.version", appVersion)
            setProperty("client.passport.default", "PinTan")
            setProperty("client.passport.PinTan.init", "1")
            setProperty("log.loglevel.default", "3")
        }
        HBCIUtils.init(settings, Callback(login, listener, errors))
        var passport: HBCIPassport? = null
        var handler: HBCIHandler? = null
        try {
            passport = AbstractHBCIPassport.getInstance(sessionFile).apply {
                setCountry("DE")
                setHost(host)
                setPort(443)
                setFilterType("Base64")
            }
            handler = HBCIHandler(HBCIVersion.HBCI_300.id, passport)
            val accounts = passport.accounts.orEmpty().filter { it.allows("HKKAZ") || it.allows("HKCAZ") }
            if (accounts.isEmpty()) throw DkbException("DKB didn't offer any account whose transactions can be read.")
            return accounts.map { read(handler, it, since) }
        } finally {
            runCatching { handler?.close() ?: passport?.close() }
            runCatching { HBCIUtils.doneThread() }
        }
    }

    private fun Konto.allows(segment: String) = allowedGVs.orEmpty().any { it.toString() == segment }

    private fun read(handler: HBCIHandler, account: Konto, since: LocalDate): Statement {
        val job = when {
            account.allows("HKKAZ") && handler.isSupported("KUmsAll") -> "KUmsAll"
            account.allows("HKCAZ") && handler.isSupported("KUmsAllCamtRaw") -> "KUmsAllCamtRaw"
            else -> throw DkbException("DKB offers the transactions only in a format this app can't read.")
        }
        val balance = if (account.allows("HKSAL") && handler.isSupported("SaldoReq")) {
            handler.newJob("SaldoReq").apply { setParam("my", account); addToQueue() }
        } else {
            null
        }
        val statement = handler.newJob(job).apply {
            setParam("my", account)
            setParam("startdate", Date.from(since.atStartOfDay(ZONE).toInstant()))
            addToQueue()
        }
        val status = handler.execute()
        val result = statement.jobResult as GVRKUms
        if (!result.isOK) throw DkbException(status.toString())

        val camt = result.camtBooked.map(Camt::parse)
        val rows = if (job == "KUmsAll") result.flatData.mapNotNull(::row) else camt.flatMap { it.rows }
        val saldo = (balance?.jobResult as? GVRSaldoReq)?.takeIf { it.isOK }?.entries?.firstOrNull()?.ready
        val camtBalance = camt.filter { it.balanceDate != null }.maxByOrNull { it.balanceDate!! }

        val isCard = account.iban.isNullOrBlank()
        return Statement(
            kind = if (isCard) AccountKind.DKB_CARD else AccountKind.DKB_GIRO,
            accountKey = if (isCard) account.number else account.iban,
            accountName = if (isCard) "DKB credit card" else "DKB account",
            rows = rows,
            balance = saldo?.value?.cents() ?: camtBalance?.balance,
            balanceDate = if (saldo?.value != null) saldo.timestamp?.toLocalDate() ?: LocalDate.now() else camtBalance?.balanceDate,
        )
    }

    private inner class Callback(private val login: DkbLogin, private val listener: Listener, private val errors: MutableList<String>) :
        AbstractHBCICallback() {
        override fun callback(passport: HBCIPassport?, reason: Int, msg: String?, datatype: Int, data: StringBuffer) {
            if (cancelled.get()) throw DkbException("Cancelled.")
            fun answer(text: String) { data.replace(0, data.length, text) }
            when (reason) {
                HBCICallback.NEED_PASSPHRASE_LOAD, HBCICallback.NEED_PASSPHRASE_SAVE -> answer(login.sessionKey)
                HBCICallback.NEED_PT_PIN -> answer(login.password)
                HBCICallback.NEED_BLZ -> answer(BANK_CODE)
                HBCICallback.NEED_COUNTRY -> answer("DE")
                HBCICallback.NEED_HOST -> answer(host)
                HBCICallback.NEED_PORT -> answer("443")
                HBCICallback.NEED_FILTER -> answer("Base64")
                HBCICallback.NEED_USERID, HBCICallback.NEED_CUSTOMERID -> answer(login.user)
                HBCICallback.NEED_PT_SECMECH -> answer(chooseMethod(data.toString()))
                HBCICallback.NEED_PT_TANMEDIA -> answer(data.toString().substringBefore('|'))
                HBCICallback.NEED_PT_DECOUPLED, HBCICallback.NEED_PT_DECOUPLED_RETRY -> listener.waitingForApproval()
                HBCICallback.NEED_PT_TAN, HBCICallback.NEED_PT_PHOTOTAN, HBCICallback.NEED_PT_QRTAN ->
                    throw DkbException("DKB asked for a TAN code. This app only supports approval in the DKB app.")
            }
        }

        // Often the only place hbci4j names the real cause. It can contain account data, so it is
        // kept in memory to explain a failure and never written anywhere.
        override fun log(msg: String?, level: Int, date: Date?, trace: StackTraceElement?) {
            if (msg != null && (level <= HBCIUtils.LOG_ERR || "Exception" in msg) && errors.size < 100) errors += msg
        }

        override fun status(passport: HBCIPassport?, statusTag: Int, o: Array<out Any?>?) = Unit
    }

    companion object {
        const val HOST = "fints.dkb.de/fints"
        private const val BANK_CODE = "12030000"
        private const val STACK = 4L * 1024 * 1024
        private val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

        /** Options look like "940:DKB App|920:chipTAN optisch". Approval in the app is preferred. */
        internal fun chooseMethod(options: String): String {
            val methods = options.split('|').map { it.substringBefore(':') to it.substringAfter(':', "").lowercase() }
            val inApp = methods.firstOrNull { (_, name) -> "app" in name || "push" in name || "decoupled" in name }
            return (inApp ?: methods.first()).first
        }

        internal fun row(line: GVRKUms.UmsLine): Statement.Row? {
            val date = (line.bdate ?: line.valuta)?.toLocalDate() ?: return null
            val other = line.other
            val name = listOfNotNull(other?.name, other?.name2).joinToString("").trim()
            val purpose = line.usage.orEmpty().joinToString("").trim()
            return Statement.Row(
                date = date,
                amount = line.value?.cents() ?: return null,
                name = name.ifBlank { line.text.orEmpty() }.ifBlank { purpose },
                purpose = purpose,
                iban = other?.iban ?: other?.number,
            )
        }

        private val offline = Regex("UnknownHostException|ConnectException|SocketException|SocketTimeoutException|NoRouteToHost")

        private fun Value.cents() = longValue
        private fun Date.toLocalDate(): LocalDate = Instant.ofEpochMilli(time).atZone(ZONE).toLocalDate()

        /** Turns hbci4j's nested exceptions and the bank's return codes into one clear sentence. */
        internal fun explain(error: Throwable, log: String = ""): DkbException {
            val chain = generateSequence(error) { it.cause.takeIf { c -> c !== it } }.take(20).toList()
            val text = chain.joinToString("\n") { it.toString() } + "\n" + log
            fun code(vararg codes: String) = codes.any { Regex("(^|\\D)$it(\\D|$)").containsMatchIn(text) }
            return when {
                code("9078") -> DkbException("DKB doesn't accept the registration number. Check it in the settings.", cause = error)
                code("9931", "9930") -> DkbException("DKB has locked this access. Unlock it in DKB's web banking first.", true, error)
                code("9942", "9910", "9340") -> DkbException("DKB rejected the login. Check your user name and password before trying again.", true, error)
                code("3956") || "maximum number of decoupled" in text -> DkbException("The approval in the DKB app didn't arrive in time.", cause = error)
                offline.containsMatchIn(text) ->
                    DkbException("DKB can't be reached. Check your internet connection.", cause = error)
                else -> chain.filterIsInstance<DkbException>().firstOrNull()
                    ?: DkbException("DKB couldn't be read: ${chain.lastOrNull { !it.message.isNullOrBlank() }?.message?.take(300) ?: error}", cause = error)
            }
        }
    }
}
