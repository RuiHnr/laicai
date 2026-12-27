package de.laicai.fints

import de.laicai.core.AccountKind
import de.laicai.core.Bank
import de.laicai.core.BankBrand
import de.laicai.core.Statement
import de.laicai.core.plainName
import org.kapott.hbci.GV_Result.GVRKUms
import org.kapott.hbci.GV_Result.GVRSaldoReq
import org.kapott.hbci.callback.AbstractHBCICallback
import org.kapott.hbci.callback.HBCICallback
import org.kapott.hbci.manager.HBCIHandler
import org.kapott.hbci.manager.HBCIUtils
import org.kapott.hbci.manager.HBCIVersion
import org.kapott.hbci.manager.MatrixCode
import org.kapott.hbci.manager.QRCode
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

class FintsLogin(
    val user: String,
    val password: String,
    /** The FinTS product registration number from Deutsche Kreditwirtschaft. */
    val productId: String,
    /** Encrypts the session file, which remembers this phone's registration with the bank. */
    val sessionKey: String,
)

class FintsException(message: String, val passwordRejected: Boolean = false, cause: Throwable? = null, val cancelled: Boolean = false) :
    Exception(message, cause)

/** What was read, and the last digits of accounts the bank offered but didn't hand out this time. */
class FintsResult(val statements: List<Statement>, val unread: List<String>)

/**
 * Reads accounts from a bank over FinTS, straight from this device. It only ever asks for balances and
 * statements and contains no code to send money.
 */
class FintsClient(private val bank: Bank, private val sessionFile: File, private val appVersion: String) {
    /** Called on a thread of its own, which may be blocked until there is an answer. Null means cancelled. */
    interface Listener {
        /** The bank waits for approval in its app. It is asked whether you did as soon as this returns. */
        fun waitingForApproval()

        /** The bank wants a TAN. [image] is the code to scan, for methods that have one. */
        fun tan(instructions: String, image: ByteArray?): String?

        /** Several phones or TAN generators are registered with the bank. */
        fun device(names: List<String>): String?
    }

    private val cancelled = AtomicBoolean(false)

    fun cancel() = cancelled.set(true)

    /** Blocks until done. hbci4j keeps its settings per thread group, so each run gets its own. */
    fun fetch(login: FintsLogin, since: (AccountKind, String) -> LocalDate, listener: Listener): FintsResult {
        cancelled.set(false)
        val errors = Collections.synchronizedList(mutableListOf<String>())
        var result: Result<FintsResult>? = null
        val worker = Thread(ThreadGroup("fints"), { result = runCatching { run(login, since, listener, errors) } }, "fints", STACK)
        worker.start()
        worker.join()
        return result!!.getOrElse { throw explain(bank, it, errors.joinToString("\n")) }
    }

    private fun run(login: FintsLogin, since: (AccountKind, String) -> LocalDate, listener: Listener, errors: MutableList<String>): FintsResult {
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
                setHost(bank.host)
                setPort(443)
                setFilterType("Base64")
            }
            handler = HBCIHandler(HBCIVersion.HBCI_300.id, passport)
            val accounts = passport.accounts.orEmpty().filter { (it.allows("HKKAZ") || it.allows("HKCAZ")) && (it.curr.isNullOrBlank() || it.curr == "EUR") }
            if (accounts.isEmpty()) throw FintsException("${bank.name} didn't offer any account whose transactions can be read.")
            val unread = mutableListOf<String>()
            var problem: Throwable? = null
            // A bank can refuse a single account, such as an old savings account. The others still count.
            val statements = accounts.mapNotNull { account ->
                runCatching { read(handler, account, since) }.getOrElse {
                    if (cancelled.get() || explain(bank, it, errors.joinToString("\n")).passwordRejected) throw it
                    if (problem == null) problem = it
                    unread += (account.iban?.takeIf(String::isNotBlank) ?: account.number.orEmpty()).takeLast(4)
                    null
                }
            }
            problem?.let { if (statements.isEmpty()) throw it }
            return FintsResult(statements, unread)
        } finally {
            runCatching { handler?.close() ?: passport?.close() }
            runCatching { HBCIUtils.doneThread() }
        }
    }

    private fun Konto.allows(segment: String) = allowedGVs.orEmpty().any { it.toString() == segment }

    private fun read(handler: HBCIHandler, account: Konto, since: (AccountKind, String) -> LocalDate): Statement {
        val isCard = account.iban.isNullOrBlank()
        val kind = when (bank.brand) {
            BankBrand.SPARKASSE -> if (isCard) AccountKind.SPARKASSE_CARD else AccountKind.SPARKASSE_GIRO
            else -> if (isCard) AccountKind.DKB_CARD else AccountKind.DKB_GIRO
        }
        val key = if (isCard) account.number else account.iban
        val job = when {
            account.allows("HKKAZ") && handler.isSupported("KUmsAll") -> "KUmsAll"
            account.allows("HKCAZ") && handler.isSupported("KUmsAllCamtRaw") -> "KUmsAllCamtRaw"
            else -> throw FintsException("${bank.name} offers the transactions only in a format this app can't read.")
        }
        val balance = if (account.allows("HKSAL") && handler.isSupported("SaldoReq")) {
            handler.newJob("SaldoReq").apply { setParam("my", account); addToQueue() }
        } else {
            null
        }
        val statement = handler.newJob(job).apply {
            setParam("my", account)
            setParam("startdate", Date.from(since(kind, key).atStartOfDay(ZONE).toInstant()))
            addToQueue()
        }
        val status = handler.execute()
        val result = statement.jobResult as GVRKUms
        if (!result.isOK) throw FintsException(status.toString())

        val camt = result.camtBooked.map(Camt::parse)
        val rows = if (job == "KUmsAll") result.flatData.mapNotNull(::row) else camt.flatMap { it.rows }
        val saldo = (balance?.jobResult as? GVRSaldoReq)?.takeIf { it.isOK }?.entries?.firstOrNull()?.ready
        val camtBalance = camt.filter { it.balanceDate != null }.maxByOrNull { it.balanceDate!! }

        return Statement(
            kind = kind,
            accountKey = key,
            accountName = kind.plainName,
            rows = rows,
            balance = saldo?.value?.cents() ?: camtBalance?.balance,
            balanceDate = if (saldo?.value != null) saldo.timestamp?.toLocalDate() ?: LocalDate.now() else camtBalance?.balanceDate,
        )
    }

    private inner class Callback(private val login: FintsLogin, private val listener: Listener, private val errors: MutableList<String>) :
        AbstractHBCICallback() {
        override fun callback(passport: HBCIPassport?, reason: Int, msg: String?, datatype: Int, data: StringBuffer) {
            if (cancelled.get()) throw stopped()
            fun answer(text: String?) { data.replace(0, data.length, text ?: throw stopped()) }
            when (reason) {
                HBCICallback.NEED_PASSPHRASE_LOAD, HBCICallback.NEED_PASSPHRASE_SAVE -> answer(login.sessionKey)
                HBCICallback.NEED_PT_PIN -> answer(login.password)
                HBCICallback.NEED_BLZ -> answer(bank.code)
                HBCICallback.NEED_COUNTRY -> answer("DE")
                HBCICallback.NEED_HOST -> answer(bank.host)
                HBCICallback.NEED_PORT -> answer("443")
                HBCICallback.NEED_FILTER -> answer("Base64")
                HBCICallback.NEED_USERID, HBCICallback.NEED_CUSTOMERID -> answer(login.user)
                HBCICallback.NEED_PT_SECMECH -> answer(chooseMethod(data.toString()))
                HBCICallback.NEED_PT_TANMEDIA -> answer(data.split('|').filter { it.isNotBlank() }.distinct().let { if (it.size > 1) listener.device(it) else it.firstOrNull().orEmpty() })
                HBCICallback.NEED_PT_DECOUPLED, HBCICallback.NEED_PT_DECOUPLED_RETRY -> listener.waitingForApproval()
                HBCICallback.NEED_PT_TAN -> {
                    // What comes along is the flickering code of an optical TAN generator.
                    if (data.isNotBlank()) throw FintsException("${bank.name} wants a TAN by flickering code, which this app can't show. Choose approval in the ${bank.approvalApp} in your web banking.")
                    answer(listener.tan(instructions(msg), null))
                }
                HBCICallback.NEED_PT_PHOTOTAN -> answer(listener.tan(instructions(msg), MatrixCode.tryParse(data.toString())?.image))
                HBCICallback.NEED_PT_QRTAN -> answer(listener.tan(instructions(msg), QRCode.tryParse(data.toString(), msg)?.image))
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
        private const val STACK = 4L * 1024 * 1024
        private val ZONE: ZoneId = ZoneId.of("Europe/Berlin")

        private fun stopped() = FintsException("Cancelled.", cancelled = true)

        /** Options look like "923:pushTAN-cas|910:chipTAN manuell". The least work for you goes first. */
        internal fun chooseMethod(options: String): String {
            val methods = options.split('|').map { it.substringBefore(':') to it.substringAfter(':', "").lowercase() }
            return methods.minBy { (_, name) ->
                when {
                    "decoupled" in name || "-dec" in name || "-cas" in name -> 0
                    "app" in name -> 1
                    "push" in name -> 2
                    "sms" in name || "mobile" in name -> 3
                    "man" in name -> 4
                    "qr" in name || "photo" in name -> 5
                    else -> 6
                }
            }.first
        }

        /** The bank's own words, after the method's name and a blank line. Some send them with HTML tags. */
        internal fun instructions(message: String?): String = message.orEmpty().substringAfter("\n\n")
            .replace(Regex("<br ?/?>", RegexOption.IGNORE_CASE), "\n").replace(Regex("<[^>]*>"), "").trim()

        private val tag = Regex("(EREF|KREF|MREF|CRED|DEBT|COAM|OAMT|SVWZ|ABWA|ABWE|IBAN|BIC)\\+")

        /** Banks pack references and the actual text into one field: "EREF+123MREF+45SVWZ+Rent". */
        internal fun purpose(text: String): String {
            val start = text.indexOf("SVWZ+").takeIf { it >= 0 }?.plus(5) ?: return text.trim()
            return text.substring(start, tag.find(text, start)?.range?.first ?: text.length).trim().ifEmpty { text.trim() }
        }

        internal fun row(line: GVRKUms.UmsLine): Statement.Row? {
            val date = (line.bdate ?: line.valuta)?.toLocalDate() ?: return null
            val other = line.other
            val name = listOfNotNull(other?.name, other?.name2).joinToString("").trim()
            val purpose = purpose(line.usage.orEmpty().joinToString(""))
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
        internal fun explain(bank: Bank, error: Throwable, log: String = ""): FintsException {
            val chain = generateSequence(error) { it.cause.takeIf { c -> c !== it } }.take(20).toList()
            val text = chain.joinToString("\n") { it.toString() } + "\n" + log
            fun code(vararg codes: String) = codes.any { Regex("(^|\\D)$it(\\D|$)").containsMatchIn(text) }
            val name = bank.name
            chain.filterIsInstance<FintsException>().find { it.cancelled }?.let { return it }
            return when {
                code("9078") -> FintsException("$name doesn't know the app's registration number. New numbers can take a few weeks to reach every bank.", cause = error)
                code("9931", "9930", "3938") -> FintsException("$name has locked this access. Unlock it in its web banking first.", true, error)
                code("9941") -> FintsException("$name didn't accept the TAN. It was wrong or too old. Try again.", cause = error)
                code("9942", "9910", "9340") -> FintsException("$name rejected the login. Check your user name and password before trying again.", true, error)
                code("3956") || "maximum number of decoupled" in text -> FintsException("The approval in the ${bank.approvalApp} didn't arrive in time.", cause = error)
                offline.containsMatchIn(text) -> FintsException("$name can't be reached. Check your internet connection.", cause = error)
                else -> chain.filterIsInstance<FintsException>().firstOrNull()
                    ?: FintsException("$name couldn't be read: ${chain.lastOrNull { !it.message.isNullOrBlank() }?.message?.take(300) ?: error}", cause = error)
            }
        }
    }
}
