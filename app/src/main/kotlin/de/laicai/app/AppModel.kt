package de.laicai.app

import android.app.Application
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.laicai.app.bank.BankConnections
import de.laicai.app.bank.BankException
import de.laicai.app.bank.BankLogin
import de.laicai.app.data.LedgerStore
import de.laicai.app.data.LoginStore
import de.laicai.core.AccountKind
import de.laicai.core.Backup
import de.laicai.core.BackupException
import de.laicai.core.Category
import de.laicai.core.Importer
import de.laicai.core.Ledger
import de.laicai.core.Merchants
import de.laicai.core.Merging
import de.laicai.core.Overview
import de.laicai.core.Pairing
import de.laicai.core.Statement
import de.laicai.core.StatementParser
import de.laicai.core.Suggestion
import de.laicai.core.Suggestions
import de.laicai.core.Tx
import de.laicai.core.UnknownFormatException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.time.LocalDate

/** Everything the screens show, derived once from the ledger. */
class Shown(val overview: Overview) {
    val ledger: Ledger get() = overview.ledger
    val suggestions: List<Suggestion> = Suggestions.of(overview)
}

sealed interface Loaded {
    data object Loading : Loaded
    data class Ready(val shown: Shown) : Loaded
    data object Unreadable : Loaded
}

/** [undo] is the ledger before the change that [text] reports, and [after] the one it led to. */
class Notice(val text: String, val undo: Ledger? = null, val after: Ledger? = null)

enum class BankState { IDLE, CONNECTING, WAITING_FOR_APPROVAL }

class AppModel(app: Application) : AndroidViewModel(app) {
    private val store = LedgerStore(app)
    private val logins = LoginStore(app)
    private val bank = BankConnections.create(app)

    private val _state = MutableStateFlow<Loaded>(Loaded.Loading)
    val state: StateFlow<Loaded> = _state

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    private val _bankState = MutableStateFlow(BankState.IDLE)
    val bankState: StateFlow<BankState> = _bankState

    private val _hasLogin = MutableStateFlow(logins.exists)
    val hasLogin: StateFlow<Boolean> = _hasLogin
    val canConnect: Boolean get() = bank != null

    private val noticeChannel = Channel<Notice>(Channel.BUFFERED)
    val notices = noticeChannel.receiveAsFlow()

    private val saves = Channel<Ledger>(Channel.CONFLATED)

    init {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                runCatching { Loaded.Ready(Shown(Overview(store.load() ?: Ledger()))) }.getOrDefault(Loaded.Unreadable)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            for (ledger in saves) {
                runCatching { store.save(ledger) }.onFailure { say("Couldn't save your last change. Is the phone's storage full?") }
            }
        }
    }

    private val ledger: Ledger? get() = (_state.value as? Loaded.Ready)?.shown?.ledger

    private fun say(text: String, undo: Ledger? = null) { noticeChannel.trySend(Notice(text, undo, ledger)) }

    private fun set(next: Ledger) {
        _state.value = Loaded.Ready(Shown(Overview(next)))
        saves.trySend(next)
    }

    /** Applies a change at once. With [done], a notice offers to undo it. */
    private fun change(done: String? = null, action: (Ledger) -> Ledger) {
        val before = ledger ?: return
        val after = action(before)
        if (after == before) return
        set(after)
        if (done != null) say(done, undo = before)
    }

    /** Goes back only if nothing else changed since, so an old notice can't wipe newer work. */
    fun undo(notice: Notice) {
        val before = notice.undo ?: return
        if (ledger == notice.after) set(before) else say("Something else changed since, so this can't be undone here.")
    }

    @VisibleForTesting
    fun replace(next: Ledger) = set(next)

    fun startFresh() {
        viewModelScope.launch {
            withContext(Dispatchers.IO) { store.setAsideUnreadable() }
            set(Ledger())
        }
    }

    // --- Merging and corrections ---

    fun merge(paybackId: String, billId: String, amount: Long? = null) = change("Merged") { Merging.merge(it, paybackId, billId, amount) }
    fun unmerge(paybackId: String, billId: String) = change("Merge undone") { Merging.unmerge(it, paybackId, billId) }
    fun dismiss(paybackId: String) = change("Suggestion dismissed") { it.copy(dismissed = it.dismissed + paybackId) }
    fun unpair(txId: String) = change("Pair undone") { Pairing.unpair(it, txId) }
    fun setLimit(cents: Long?) = change("Limit saved") { it.copy(monthlyLimit = cents) }

    fun setOwnTransfer(tx: Tx, on: Boolean) = change {
        it.copy(
            ownTransfers = if (on) it.ownTransfers + tx.id else it.ownTransfers - tx.id,
            allocations = if (on) it.allocations.filterNot { a -> a.billId == tx.id || a.paybackId == tx.id } else it.allocations,
        )
    }

    fun setCategory(tx: Tx, category: Category, everywhere: Boolean) = change {
        if (everywhere) {
            it.copy(merchantCategory = it.merchantCategory + (Merchants.key(tx) to category), txCategory = it.txCategory - tx.id)
        } else {
            it.copy(txCategory = it.txCategory + (tx.id to category))
        }
    }

    fun setFixed(tx: Tx, fixed: Boolean, everywhere: Boolean) = change {
        if (everywhere) {
            it.copy(merchantFixed = it.merchantFixed + (Merchants.key(tx) to fixed), txFixed = it.txFixed - tx.id)
        } else {
            it.copy(txFixed = it.txFixed + (tx.id to fixed))
        }
    }

    // --- Files ---

    fun importFiles(uris: List<Uri>) = work {
        val before = ledger ?: return@work
        var next = before
        val lines = mutableListOf<String>()
        for (uri in uris) {
            val statement = try {
                StatementParser.parse(read(uri, MAX_CSV))
            } catch (e: UnknownFormatException) {
                lines += e.message!!
                continue
            }
            val result = Importer.import(next, statement)
            next = result.ledger
            lines += describe(result.accountName, result.added, statement)
        }
        if (next != before) set(next)
        say(lines.joinToString("\n"), undo = before.takeIf { next != before })
    }

    private fun describe(account: String, added: Int, s: Statement) = buildString {
        append("$account: ")
        append(if (added == 0) "nothing new" else if (added == 1) "1 new transaction" else "$added new transactions")
        if (s.pendingSkipped > 0) append(", ${s.pendingSkipped} pending left out")
        if (s.foreignSkipped > 0) append(", ${s.foreignSkipped} in another currency left out")
        if (s.unreadable > 0) append(", ${s.unreadable} lines couldn't be read")
    }

    fun exportBackup(uri: Uri, password: String) = work {
        val current = ledger ?: return@work
        val bytes = Backup.write(current, password.toCharArray())
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
        say("Backup saved")
    }

    fun restoreBackup(uri: Uri, password: String) = work {
        val before = ledger
        val restored = try {
            Backup.read(read(uri, MAX_BACKUP), password.toCharArray())
        } catch (e: BackupException) {
            say(e.message!!)
            return@work
        }
        if (before == null) store.setAsideUnreadable()
        set(restored)
        say("Backup restored", undo = before)
    }

    private fun read(uri: Uri, limit: Int): ByteArray {
        val bytes = getApplication<Application>().contentResolver.openInputStream(uri)!!.use { input ->
            val out = java.io.ByteArrayOutputStream()
            val buffer = ByteArray(64 * 1024)
            while (out.size() <= limit) {
                val n = input.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
            }
            out.toByteArray()
        }
        if (bytes.size > limit) throw java.io.IOException("The file is too large.")
        return bytes
    }

    private fun work(block: suspend () -> Unit) {
        if (_busy.value) return
        _busy.value = true
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) { block() }
            } catch (e: Exception) {
                say("That didn't work: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _busy.value = false
            }
        }
    }

    // --- DKB ---

    /** Call right after the phone confirmed your fingerprint or PIN. */
    fun saveLogin(user: String, password: String, productId: String) {
        val key = ByteArray(24).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
        runCatching {
            bank?.forget()
            logins.save(BankLogin(user.trim(), password, productId.trim(), key))
        }.onFailure {
            logins.delete()
            say("Couldn't store the login securely. Does your phone have a screen lock?")
        }
        _hasLogin.value = logins.exists
    }

    fun deleteLogin() {
        logins.delete()
        bank?.forget()
        _hasLogin.value = false
        say("DKB login deleted from this phone")
    }

    /** Call right after the phone confirmed your fingerprint or PIN. */
    fun refreshFromBank() {
        val connection = bank ?: return
        val before = ledger ?: return
        if (_bankState.value != BankState.IDLE) return
        val login = runCatching { logins.load() }.getOrElse {
            say("The saved DKB login can't be unlocked any more. Please enter it again.")
            logins.delete()
            _hasLogin.value = false
            return
        }
        _bankState.value = BankState.CONNECTING
        viewModelScope.launch {
            try {
                val statements = withContext(Dispatchers.IO) {
                    connection.fetch(login, since(before)) { _bankState.value = BankState.WAITING_FOR_APPROVAL }
                }
                val current = ledger ?: return@launch
                var next = current
                val lines = statements.map { s ->
                    val r = Importer.import(next, s)
                    next = r.ledger
                    describe(r.accountName, r.added, s)
                }
                if (next != current) set(next)
                say(lines.joinToString("\n"), undo = current.takeIf { next != current })
            } catch (e: BankException) {
                if (e.passwordRejected) {
                    logins.delete()
                    _hasLogin.value = false
                }
                say(e.message ?: "DKB couldn't be read.")
            } catch (e: Exception) {
                say("DKB couldn't be read: ${e.message ?: e.javaClass.simpleName}")
            } finally {
                _bankState.update { BankState.IDLE }
            }
        }
    }

    fun cancelRefresh() { bank?.cancel() }

    /** Goes back a little further than the last known booking, because banks add some late. */
    private fun since(ledger: Ledger): LocalDate {
        val giro = ledger.accounts.filter { it.kind == AccountKind.DKB_GIRO }.map { it.id }.toSet()
        val oldest = LocalDate.now().minusDays(89)
        val last = ledger.txs.filter { it.accountId in giro }.maxOfOrNull { it.date } ?: return oldest
        return maxOf(last.minusDays(10), oldest)
    }

    private companion object {
        const val MAX_CSV = 20 * 1024 * 1024
        const val MAX_BACKUP = 50 * 1024 * 1024
    }
}
