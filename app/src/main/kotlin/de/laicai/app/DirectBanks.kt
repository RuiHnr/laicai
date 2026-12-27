package de.laicai.app

import de.laicai.app.bank.BankConnection
import de.laicai.app.bank.BankException
import de.laicai.app.bank.BankLogin
import de.laicai.app.bank.BankQuestions
import de.laicai.app.data.BankData
import de.laicai.app.data.BankStorage
import de.laicai.app.data.LoginStorage
import de.laicai.core.AccountKind
import de.laicai.core.Bank
import de.laicai.core.Statement
import java.security.SecureRandom
import java.time.LocalDate
import java.util.concurrent.CompletableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Where reading a bank stands, and what it wants from you. */
sealed interface BankStep {
    val bank: Bank
    data class Talking(override val bank: Bank) : BankStep
    data class Approve(override val bank: Bank) : BankStep
    class Tan(override val bank: Bank, val instructions: String, val image: ByteArray?) : BankStep
    data class Device(override val bank: Bank, val names: List<String>) : BankStep
}

/**
 * Banks that this phone reads by itself over FinTS, one after another. Only ever on your request, because
 * the login is locked behind your fingerprint and the bank may want an approval.
 */
class DirectBanks(
    val connection: BankConnection,
    private val store: BankStorage,
    private val logins: LoginStorage,
    private val scope: CoroutineScope,
    /** Adds what was read to the ledger, or returns false when there is no ledger. */
    private val add: suspend (List<Statement>) -> Boolean,
    /** The day of the newest transaction for each account id. */
    private val newest: suspend () -> Map<String, LocalDate>,
    private val say: (String) -> Unit,
) {
    private val _data = MutableStateFlow(BankData())
    val data: StateFlow<BankData> = _data

    private val _step = MutableStateFlow<BankStep?>(null)
    /** Null when nothing is going on. */
    val step: StateFlow<BankStep?> = _step

    /**
     * Whether the app is on screen. Android cuts apps off from the internet soon after you leave them, so
     * while you approve in the bank's app, the next question to the bank waits until you are back.
     */
    @Volatile var onScreen = true

    @Volatile private var cancelled = false
    @Volatile private var answer: CompletableFuture<String?>? = null
    @Volatile var isBusy = false
        private set
    private val loaded = scope.launch { _data.value = withContext(Dispatchers.IO) { store.load() } ?: BankData() }

    private suspend fun set(next: BankData) {
        withContext(Dispatchers.IO) { if (next.links.isEmpty()) store.delete() else store.save(next) }
        _data.value = next
    }

    private suspend fun keep(link: BankData.Link) =
        set(BankData(if (_data.value.links.any { it.code == link.code }) _data.value.links.map { if (it.code == link.code) link else it } else _data.value.links + link))

    private fun link(code: String) = _data.value.links.find { it.code == code }

    /** Call this right after the phone confirmed your fingerprint or PIN. Main thread only, like all the others. */
    fun connect(bank: Bank, user: String, password: String) {
        if (isBusy || !isReady()) return
        val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val login = BankLogin(user.trim(), password, key)
        runCatching { logins.save(bank.code, login) }.onFailure {
            logins.delete(bank.code)
            say("Couldn't store the login securely. Does your phone have a screen lock?")
            return
        }
        // It was encrypted with the old login's key.
        connection.forget(bank.code)
        work {
            keep(BankData.Link(bank.code, bank.name, readAt = link(bank.code)?.readAt ?: 0))
            read(bank, login)
        }
    }

    /** Reads one bank, or all of them. Call this right after the phone confirmed your fingerprint or PIN. */
    fun refresh(code: String? = null) {
        if (isBusy || !isReady()) return
        // All at once, because the phone hands them out only for a moment after the check.
        val ready = _data.value.links.filter { (code == null || it.code == code) && !it.loginGone }.map { it to runCatching { logins.load(it.code) }.getOrNull() }
        work {
            val banks = withContext(Dispatchers.IO) { connection.banks() }
            for ((link, login) in ready) {
                val bank = banks.find { it.code == link.code }
                if (login == null) {
                    logins.delete(link.code)
                    keep(link.copy(loginGone = true))
                    say("The login for ${link.name} can't be unlocked any more. Please enter it again.")
                } else if (bank == null) {
                    say("${link.name} isn't in the list of banks any more. It may have merged with another one.")
                } else {
                    read(bank, login)
                }
                if (cancelled) break
            }
        }
    }

    private fun isReady() = connection.isReady.also { if (!it) say("Connecting a ${connection.brand.label} account doesn't work yet. It needs an update of Laicai.") }

    private fun work(block: suspend () -> Unit) {
        isBusy = true
        cancelled = false
        scope.launch {
            try {
                loaded.join()
                block()
            } catch (e: Exception) {
                say("That didn't work: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _step.value = null
                isBusy = false
            }
        }
    }

    private suspend fun read(bank: Bank, login: BankLogin) {
        _step.value = BankStep.Talking(bank)
        val before = link(bank.code) ?: return
        val started = System.currentTimeMillis()
        var link = before.copy(triedAt = started)
        val questions = object : BankQuestions {
            override fun approve() {
                if (_step.value !is BankStep.Approve) _step.value = BankStep.Approve(bank)
                while (!onScreen && !cancelled) Thread.sleep(200)
            }

            override fun tan(instructions: String, image: ByteArray?) = ask(BankStep.Tan(bank, instructions, image))

            override fun device(names: List<String>) =
                link.device?.takeIf { it in names } ?: ask(BankStep.Device(bank, names))?.also { link = link.copy(device = it) }
        }
        try {
            val days = newest()
            val result = withContext(Dispatchers.IO) {
                connection.fetch(bank, login, { kind, key -> since(kind, key, days) }, questions)
            }
            if (add(result.statements) && result.unread.isEmpty()) link = link.copy(readAt = started)
            if (result.unread.isNotEmpty()) say("${bank.name} didn't hand out the account ending in ${result.unread.joinToString(" and ")}. The rest is up to date.")
            keep(link)
        } catch (e: BankException) {
            if (e.passwordRejected) {
                logins.delete(bank.code)
                connection.forget(bank.code)
                if (link.readAt == 0L) set(BankData(_data.value.links.filter { it.code != bank.code })) else keep(link.copy(loginGone = true))
            } else {
                keep(if (e.cancelled) link.copy(triedAt = before.triedAt) else link)
            }
            if (!e.cancelled) say(e.message!!)
        }
    }

    /** Blocks the library's thread until you answered on the main one. */
    private fun ask(step: BankStep): String? {
        val waiting = CompletableFuture<String?>()
        answer = waiting
        if (cancelled) return null
        _step.value = step
        return waiting.get().also { _step.value = BankStep.Talking(step.bank) }
    }

    fun answer(text: String) { answer?.complete(text) }

    fun cancel() {
        cancelled = true
        connection.cancel()
        answer?.complete(null)
    }

    fun delete(code: String) {
        if (isBusy) return
        val link = link(code) ?: return
        logins.delete(code)
        connection.forget(code)
        scope.launch {
            set(BankData(_data.value.links.filter { it.code != code }))
            say("${link.name} is disconnected. Your transactions stay.")
        }
    }

    companion object {
        /** Older bookings need an extra TAN at many banks. */
        private const val MOST_DAYS = 89L

        /** Goes back a little further than the last known booking, because banks add some late. */
        fun since(kind: AccountKind, key: String, newest: Map<String, LocalDate>): LocalDate {
            val oldest = LocalDate.now().minusDays(MOST_DAYS)
            val last = newest["${kind.name}:$key"] ?: return oldest
            return maxOf(last.minusDays(10), oldest)
        }
    }
}
