package de.laicai.app

import android.net.Uri
import de.laicai.app.data.OnlineData
import de.laicai.app.data.OnlineStorage
import de.laicai.connect.AccessKey
import de.laicai.connect.ConnectException
import de.laicai.connect.ConnectException.Reason
import de.laicai.connect.EnableBanking
import de.laicai.connect.OnlineAccount
import de.laicai.connect.Provider
import de.laicai.core.Statement
import java.security.SecureRandom
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** The direct connection to DKB and PayPal through Enable Banking. Only the online version has internet access for it. */
class Online(
    private val store: OnlineStorage,
    private val scope: CoroutineScope,
    /** Adds what was read to the ledger, or returns false when there is no ledger. With quiet, nothing is said when there is nothing new. */
    private val add: suspend (statements: List<Statement>, quiet: Boolean) -> Boolean,
    /** The day of the newest transaction the ledger has for this account. */
    private val newest: suspend (OnlineAccount) -> LocalDate?,
    private val say: (String) -> Unit,
    private val service: (OnlineData) -> EnableBanking = { EnableBanking(AccessKey(it.appId, it.pem)) },
) {
    private val _data = MutableStateFlow<OnlineData?>(null)
    val data: StateFlow<OnlineData?> = _data

    private val _working = MutableStateFlow(false)
    val working: StateFlow<Boolean> = _working

    private val pageChannel = Channel<String>(Channel.BUFFERED)
    /** Pages to open in the browser, where you approve the access. */
    val pages = pageChannel.receiveAsFlow()

    private val lock = Mutex()
    private val loaded = scope.launch { _data.value = withContext(Dispatchers.IO) { store.load() } }

    /** One thing at a time, in order, and never before the saved data is there. */
    private fun work(quiet: Boolean = false, block: suspend () -> Unit) = scope.launch {
        loaded.join()
        lock.withLock {
            _working.value = true
            try {
                block()
            } catch (e: ConnectException) {
                if (!quiet) say(e.message!!)
            } catch (e: Exception) {
                if (!quiet) say("That didn't work: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _working.value = false
            }
        }
    }

    private suspend fun <T> away(block: () -> T): T = withContext(Dispatchers.IO) { block() }

    private suspend fun set(next: OnlineData) {
        away { store.save(next) }
        _data.value = next
    }

    /** Checks the application ID and key with Enable Banking, then keeps them. */
    fun setUp(appId: String, pem: String) = work {
        val old = _data.value?.takeIf { it.appId == appId.trim() }
        val next = OnlineData(appId.trim(), pem, "", old?.connections.orEmpty())
        val app = away { service(next).application() }
        val address = app.redirectUrls.find { it in RETURN_ADDRESSES } ?: app.redirectUrls.firstOrNull { it.startsWith("https://") }
            ?: throw ConnectException("Your application at Enable Banking has no return address yet. Add ${RETURN_ADDRESSES[0]} there.")
        set(next.copy(redirectUrl = address))
        say(if (app.active) "Access works. Now connect DKB and PayPal." else "Access works, but the application isn't active yet. Link your accounts at Enable Banking first.")
    }

    fun connect(provider: Provider) = work {
        val now = _data.value ?: return@work
        val state = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        val page = away { service(now).run { startApproval(bank(provider), now.redirectUrl, state) } }
        set(now.copy(pending = OnlineData.Pending(provider, state, System.currentTimeMillis())))
        pageChannel.send(page)
    }

    /** Takes the address that the browser was sent to after the approval. */
    fun comeBack(address: String) = work {
        val now = _data.value
        val pending = now?.pending ?: throw ConnectException("No approval is open. Tap DKB or PayPal to start one.")
        val uri = Uri.parse(address.trim())
        if (!uri.isHierarchical || uri.getQueryParameter("state") != pending.state) {
            throw ConnectException("This address doesn't belong to the approval you started last.")
        }
        val code = uri.getQueryParameter("code")
        if (code.isNullOrEmpty()) {
            set(now.copy(pending = null))
            throw ConnectException("${pending.provider.label} wasn't connected. The approval was cancelled or refused.")
        }
        val session = away { service(now).finishApproval(pending.provider, code) }
        val old = now.connections.find { it.provider == pending.provider }
        val fresh = OnlineData.Connection(
            pending.provider, session.id, session.validUntil.toEpochMilli(), session.accounts,
            old?.readAt.orEmpty().filterKeys { key -> session.accounts.any { it.key == key } },
        )
        set(now.copy(pending = null, connections = (now.connections.filter { it.provider != pending.provider } + fresh).sortedBy { it.provider }))
        read(listOf(pending.provider), quiet = false)
    }

    fun refresh() = work { read(Provider.entries, quiet = false) }

    /** Banks allow about four updates a day, so opening the app only starts one when the last is a while ago. */
    fun refreshIfDue(now: Long = System.currentTimeMillis()) = work(quiet = true) {
        val due = _data.value?.connections.orEmpty().filter { !it.ended && now - it.triedAt > PAUSE_MS }
        read(due.map { it.provider }, quiet = true)
    }

    private suspend fun read(providers: List<Provider>, quiet: Boolean) {
        val statements = mutableListOf<Statement>()
        val problems = mutableListOf<String>()
        for (provider in providers) {
            val now = _data.value ?: return
            var c = now.connections.find { it.provider == provider } ?: continue
            val started = System.currentTimeMillis()
            if (c.ended || c.validUntil <= started) {
                if (!c.ended) keep(c.copy(ended = true))
                problems += "${provider.label}: the approval has ended. Renew it in the settings."
                continue
            }
            c = c.copy(triedAt = started)
            keep(c)
            val before = c
            try {
                val service = service(now)
                for (account in c.accounts) {
                    // Older versions left out payments in other currencies, so PayPal is read from the start once more.
                    val since = if (provider == Provider.PAYPAL && !c.currenciesRead) null else since(c.readAt[account.key], newest(account))
                    statements += away { service.statement(account, since ?: LocalDate.now().minusYears(1), asMuchAsPossible = since == null) }
                    c = c.copy(readAt = c.readAt + (account.key to started))
                }
                c = c.copy(currenciesRead = true)
            } catch (e: ConnectException) {
                if (e.reason == Reason.APPROVAL_ENDED) c = c.copy(ended = true)
                // Being offline when opening the app is normal and shouldn't use up the next try.
                if (e.reason == Reason.OFFLINE) c = c.copy(triedAt = 0)
                if (!quiet || c.ended) problems += "${provider.label}: ${e.message}" + if (c.ended) " Renew it in the settings." else ""
            }
            // The ledger comes first: if saving the time fails, the same rows are simply read again.
            if (statements.isNotEmpty() && !add(statements.toList(), quiet)) c = c.copy(readAt = before.readAt, currenciesRead = before.currenciesRead)
            statements.clear()
            keep(c)
        }
        if (problems.isNotEmpty()) say(problems.joinToString("\n"))
    }

    private suspend fun keep(connection: OnlineData.Connection) {
        val now = _data.value ?: return
        set(now.copy(connections = now.connections.map { if (it.provider == connection.provider) connection else it }))
    }

    /**
     * Goes back a little further than last time, because banks add some bookings late. An older backup may
     * have been restored since then, so the newest known transaction counts too. Null for a first time.
     */
    private fun since(before: Long?, newest: LocalDate?): LocalDate? {
        if (before == null || newest == null) return null
        val last = minOf(Instant.ofEpochMilli(before).atZone(ZoneId.systemDefault()).toLocalDate(), newest)
        return maxOf(last.minusDays(10), LocalDate.now().minusDays(89))
    }

    fun delete() = work {
        val old = _data.value ?: return@work
        // Ends the approvals at the banks as well, as far as that works right now.
        away { for (c in old.connections) runCatching { service(old).endSession(c.sessionId) } }
        away { store.delete() }
        _data.value = null
        say("Direct connection deleted. Your transactions stay.")
    }

    companion object {
        /** The app's manifest names both. */
        val RETURN_ADDRESSES = listOf("https://laicai.invalid/laicai", "https://example.com/laicai")
        const val PAUSE_MS = 8 * 60 * 60 * 1000L
    }
}
