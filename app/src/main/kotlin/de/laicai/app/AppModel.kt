package de.laicai.app

import android.app.Application
import android.net.Uri
import androidx.annotation.VisibleForTesting
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import de.laicai.app.bank.BankConnections
import de.laicai.app.data.LedgerStore
import de.laicai.app.data.LoginStore
import de.laicai.app.data.BankStore
import de.laicai.app.data.OnlineStore
import de.laicai.app.widget.Widgets
import de.laicai.connect.OnlineAccount
import de.laicai.core.Account
import de.laicai.core.Backup
import de.laicai.core.BackupException
import de.laicai.core.Category
import de.laicai.core.CategoryRule
import de.laicai.core.CategoryRules
import de.laicai.core.CategoryStyle
import de.laicai.core.Deleting
import de.laicai.core.Entry
import de.laicai.core.Importer
import de.laicai.core.InsightCard
import de.laicai.core.Ledger
import de.laicai.core.Merchants
import de.laicai.core.MergeRule
import de.laicai.core.MergeRules
import de.laicai.core.Merging
import de.laicai.core.Money
import de.laicai.core.OtherCurrencies
import de.laicai.core.Overview
import de.laicai.core.Pairing
import de.laicai.core.Repair
import de.laicai.core.ShopCategory
import de.laicai.core.Splitting
import de.laicai.core.Statement
import de.laicai.core.StatementParser
import de.laicai.core.Suggestion
import de.laicai.core.Suggestions
import de.laicai.core.Tx
import de.laicai.core.UnknownFormatException
import de.laicai.core.nameOf
import de.laicai.core.sameMerchant
import de.laicai.core.titleOf
import de.laicai.core.withAccountName
import de.laicai.core.withAccountOrder
import de.laicai.core.withCards
import de.laicai.core.withCategory
import de.laicai.core.withMerchantName
import de.laicai.core.withName
import de.laicai.core.withNameFor
import de.laicai.core.withNewCategory
import de.laicai.core.withOrder
import de.laicai.core.withRestored
import de.laicai.core.withShopCategory
import de.laicai.core.withStyle
import de.laicai.core.withoutCategory
import de.laicai.core.withoutShopCategory
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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
class Notice(
    val text: String, val undo: Ledger? = null, val after: Ledger? = null,
    /** The ledger with the change for one transaction only, when [text] is about all from a shop. */
    val onlyThis: Ledger? = null,
    /** Something was finished, which the phone confirms with a light tap. */
    val felt: Boolean = false,
)

class AppModel(app: Application) : AndroidViewModel(app) {
    private val store = LedgerStore(app)

    private val _state = MutableStateFlow<Loaded>(Loaded.Loading)
    val state: StateFlow<Loaded> = _state

    private val _busy = MutableStateFlow(false)
    val busy: StateFlow<Boolean> = _busy

    /** Null in the versions without this connection. */
    val online: Online? = if (BuildConfig.FLAVOR == "online") Online(OnlineStore(app), viewModelScope, ::addOnline, ::newest, { say(it) }) else null

    /** Null in the version without internet access. */
    val banks: DirectBanks? = BankConnections.create(app)?.let { DirectBanks(it, BankStore(app), LoginStore(app), viewModelScope, { s -> addOnline(s, false) }, ::newestDays, { say(it) }) }

    private val noticeChannel = Channel<Notice>(Channel.BUFFERED)
    val notices = noticeChannel.receiveAsFlow()

    private val saves = Channel<Ledger>(Channel.CONFLATED)

    init {
        viewModelScope.launch {
            _state.value = withContext(Dispatchers.IO) {
                runCatching {
                    val saved = store.load()
                    val current = saved?.let(::upToDate) ?: Ledger()
                    if (saved != null && current != saved) saves.trySend(current)
                    Loaded.Ready(Shown(Overview(current)))
                }.getOrDefault(Loaded.Unreadable)
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            for (ledger in saves) {
                runCatching { store.save(ledger) }.onFailure { say("Couldn't save your last change. Is the phone's storage full?") }
                runCatching { Widgets.refresh(app) }
            }
        }
    }

    /** A repair that fails must not make readable data look unreadable. */
    private fun upToDate(saved: Ledger) = runCatching { Repair.run(saved) }.getOrDefault(saved)

    private val ledger: Ledger? get() = (_state.value as? Loaded.Ready)?.shown?.ledger

    private fun say(text: String, undo: Ledger? = null, onlyThis: Ledger? = null, felt: Boolean = false) { noticeChannel.trySend(Notice(text, undo, ledger, onlyThis, felt)) }

    private fun set(next: Ledger) {
        _state.value = Loaded.Ready(Shown(Overview(next)))
        saves.trySend(next)
    }

    /** Applies a change at once. With [done], a notice offers to undo it. */
    private fun change(done: String? = null, felt: Boolean = false, action: (Ledger) -> Ledger) {
        val before = ledger ?: return
        val after = action(before)
        if (after == before) return
        set(after)
        if (done != null) say(done, undo = before, felt = felt)
    }

    /**
     * Applies a change to one transaction, or to [everywhere] from its shop, and says how many it
     * reached. [one] and [many] finish the sentence; [reached] says whether an entry looks changed.
     */
    private fun changeShop(tx: Tx, everywhere: Boolean, one: String, many: String, reached: (Entry) -> Boolean, action: (Ledger, Boolean) -> Ledger) {
        val before = ledger ?: return
        val after = action(before, everywhere)
        if (after == before) return
        set(after)
        val view = (_state.value as Loaded.Ready).shown.overview
        val same = if (everywhere) view.entry(tx.id)?.let(view::sameMerchant).orEmpty() else emptyList()
        val count = same.count(reached)
        val shop = after.titleOf(tx)
        val text = if (!everywhere) one else if (count < 2) "$one, like new ones from $shop" else "${if (count == same.size) "All " else ""}$count from $shop $many"
        say(text, undo = before, onlyThis = if (count > 1) action(before, false) else null, felt = true)
    }

    /** Takes a change back for all others from the shop. */
    fun onlyThis(notice: Notice) {
        val next = notice.onlyThis ?: return
        if (ledger != notice.after) return say("Something else changed since, so this can't be undone here.")
        set(next)
        say("Changed only for this one", undo = notice.undo)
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

    fun merge(paybackId: String, billId: String, amount: Long? = null) = change("Merged", felt = true) { Merging.merge(it, paybackId, billId, amount) }
    /** Merges any transactions into the one with [leadId]. */
    fun combine(leadId: String, otherIds: Collection<String>, name: String? = null) = change("Merged", felt = true) { Merging.combine(it, leadId, otherIds, name) }
    fun takeOut(txId: String) = change("Taken out") { MergeRules.leaveAlone(Merging.takeOut(it, txId), listOf(txId)) }
    fun split(txId: String) = change("Merge undone") { MergeRules.leaveAlone(Merging.split(it, txId), Merging.members(it, txId)) }
    fun renameGroup(txId: String, name: String) = change { Merging.rename(it, txId, name) }
    fun unmerge(paybackId: String, billId: String) = change("Merge undone") { MergeRules.leaveAlone(Merging.unmerge(it, paybackId, billId), Merging.members(it, paybackId)) }
    fun dismiss(paybackId: String) = change("Suggestion dismissed") { it.copy(dismissed = it.dismissed + paybackId) }
    fun unpair(txId: String) = change("Pair undone") { Pairing.unpair(it, txId) }
    fun setCards(cards: List<InsightCard>, done: String? = null) = change(done) { it.withCards(cards) }
    /** What a payment in another currency was in euros, without a sign. */
    fun setEuros(txId: String, cents: Long) = change("Now counted with ${Money.format(cents)}", felt = true) { OtherCurrencies.set(it, txId, cents) }
    /** The same, taken from another row that shows them. */
    fun setEurosFrom(txId: String, row: Tx) = change("Now counted with ${Money.format(kotlin.math.abs(row.amount))}", felt = true) { OtherCurrencies.takeFrom(it, txId, row.id) }
    fun setLimit(cents: Long?) = change("Limit saved") { it.copy(monthlyLimit = cents) }

    /** Merges what the rule finds now, except [without], and from now on every new one. */
    fun addRule(rule: MergeRule, without: Collection<String>) = change("They now merge by themselves", felt = true) { MergeRules.add(it, rule, without) }
    /** Adds a rule made from conditions, or changes it. What an earlier form of it merged stays merged. */
    fun saveRule(rule: MergeRule, without: Collection<String>) = change("Rule saved", felt = true) { MergeRules.add(it, rule, without) }
    /** Adds a rule that sorts into a category, or changes it. */
    fun saveCategoryRule(rule: CategoryRule) = change("Rule saved", felt = true) { CategoryRules.save(it, rule) }
    fun deleteCategoryRule(id: String) = change("Rule deleted") { CategoryRules.delete(it, id) }
    /** Changes the category chosen for a whole shop. */
    fun setShopCategory(shop: ShopCategory, category: Category) = change { it.withShopCategory(shop.keys, category) }
    fun deleteShopCategory(shop: ShopCategory) = change("Not set for ${shop.title} any more") { it.withoutShopCategory(shop.keys, shop.category.isIncome) }
    fun orderCategoryRules(ids: List<String>) = change { CategoryRules.order(it, ids) }
    fun deleteRule(id: String) = change("Rule deleted") { MergeRules.delete(it, id) }
    fun renameRule(id: String, name: String) = change { MergeRules.rename(it, id, name) }
    fun removeFromRule(id: String, part: Int) = change("Removed from the rule") { MergeRules.removePart(it, id, part) }

    fun setOwnTransfer(tx: Tx, on: Boolean) =
        change(if (on) "Not counted any more" else "Counted again") { Merging.setOwnTransfer(it, tx.id, on) }

    fun setStyle(category: Category, style: CategoryStyle) = change { it.withStyle(category, style) }

    /** Adds a category, or a subcategory of [parent], and returns it, so it can be named right away. */
    fun newCategory(parent: Category? = null, income: Boolean = false): Category? {
        change { it.withNewCategory(parent, income) }
        return ledger?.ownCategories?.lastOrNull()
    }
    fun orderCategories(order: List<Category>) = change { it.withOrder(order) }
    fun renameCategory(category: Category, name: String) = change { it.withName(category, name) }
    fun deleteCategory(category: Category, into: Category) = change("Category deleted") { it.withoutCategory(category, into) }
    fun restoreCategory(category: Category) = change { it.withRestored(category) }
    fun orderAccounts(accounts: List<Account>) = change { it.withAccountOrder(accounts.map { a -> a.id }) }
    fun renameAccount(id: String, name: String) = change { it.withAccountName(id, name) }

    /** Lets one purchase count toward several categories; [amounts] are in cents. */
    fun splitPurchase(txId: String, amounts: List<Pair<Category, Long>>) = change("Split", felt = true) { Splitting.set(it, txId, amounts) }
    fun unsplitPurchase(txId: String) = change("Not split any more") { Splitting.remove(it, txId) }

    /** Without a word for a [fresh] category, which has no name yet and opens right away. */
    fun setCategory(tx: Tx, category: Category, everywhere: Boolean, fresh: Boolean = false) {
        val name = ledger?.nameOf(category) ?: return
        if (fresh) change { it.withCategory(tx, category, everywhere) }
        else changeShop(tx, everywhere, "Now $name", "are now $name", { it.category == category }) { l, all -> l.withCategory(tx, category, all) }
    }

    // --- Several at once ---

    /** Only for these transactions, or with [everywhere] for all from their shops. */
    fun setCategories(txs: List<Tx>, category: Category, everywhere: Boolean, fresh: Boolean = false) {
        val name = ledger?.nameOf(category) ?: return
        change(if (fresh) null else if (txs.size == 1) "Now $name" else "${txs.size} are now $name", felt = true) { l -> txs.fold(l) { it, tx -> it.withCategory(tx, category, everywhere) } }
    }

    fun setFixed(txs: List<Tx>, fixed: Boolean) = change(
        if (txs.size == 1) (if (fixed) "Now a fixed cost" else "No fixed cost any more") else "${txs.size} are ${if (fixed) "now" else "no"} fixed costs${if (fixed) "" else " any more"}", felt = true,
    ) { l -> l.copy(txFixed = l.txFixed + txs.associate { it.id to fixed }) }

    fun delete(ids: List<String>) = change(if (ids.size == 1) "Deleted" else "${ids.size} deleted", felt = true) { Deleting.delete(it, ids) }
    fun restore(ids: List<String>) = change(if (ids.size == 1) "Restored" else "${ids.size} restored", felt = true) { Deleting.restore(it, ids) }

    fun renameMerchant(tx: Tx, name: String) = change("Renamed", felt = true) { it.withMerchantName(tx, name) }
    /** Renames everything called [title]. An empty name goes back to the original one. */
    fun renameAll(title: String, name: String) = change(if (name.isBlank()) "Original name is back" else "Renamed", felt = true) { it.withNameFor(title, name) }

    fun setFixed(tx: Tx, fixed: Boolean, everywhere: Boolean) = changeShop(
        tx, everywhere, if (fixed) "Now a fixed cost" else "No fixed cost any more", if (fixed) "are now fixed costs" else "are no fixed costs any more", { it.fixed == fixed },
    ) { it, all ->
        if (all) {
            it.copy(merchantFixed = it.merchantFixed + (Merchants.key(tx) to fixed), txFixed = it.txFixed - tx.id)
        } else {
            it.copy(txFixed = it.txFixed + (tx.id to fixed))
        }
    }

    // --- Backup reminder ---

    /** When the last backup was saved, and until when the reminder was put off. Only these two times are kept outside the ledger. */
    data class BackupState(val savedAt: Long = 0, val quietUntil: Long = 0) {
        fun isDue(now: Long = System.currentTimeMillis()) = now - savedAt > MONTH_MS && now > quietUntil
    }

    private val times = app.getSharedPreferences("backup", Application.MODE_PRIVATE)
    private val _backup = MutableStateFlow(BackupState(times.getLong("savedAt", 0), times.getLong("quietUntil", 0)))
    val backup: StateFlow<BackupState> = _backup

    private fun remember(next: BackupState) {
        times.edit().putLong("savedAt", next.savedAt).putLong("quietUntil", next.quietUntil).apply()
        _backup.value = next
    }

    fun remindLater() = remember(_backup.value.copy(quietUntil = System.currentTimeMillis() + MONTH_MS))

    // --- Files ---

    fun importFiles(uris: List<Uri>) = work {
        val before = ledger ?: return@work
        var next = before
        val lines = mutableListOf<String>()
        var merged = 0
        for (uri in uris) {
            val statement = try {
                StatementParser.parse(read(uri, MAX_CSV))
            } catch (e: UnknownFormatException) {
                lines += e.message!!
                continue
            }
            val result = Importer.import(next, statement)
            next = result.ledger
            merged += result.merged
            lines += describe(result.accountName, result.added, statement, result.withoutEuros)
        }
        if (merged > 0) lines += mergedLine(merged)
        if (next != before) set(next)
        say(lines.joinToString("\n"), undo = before.takeIf { next != before })
    }

    private fun mergedLine(count: Int) = "$count merged by your rules"

    private fun describe(account: String, added: Int, s: Statement, withoutEuros: Int) = buildString {
        append("$account: ")
        append(if (added == 0) "nothing new" else if (added == 1) "1 new transaction" else "$added new transactions")
        if (s.pendingSkipped > 0) append(", ${s.pendingSkipped} pending left out")
        if (withoutEuros > 0) append(", $withoutEuros without an amount in €")
        if (s.foreignSkipped > 0) append(", ${s.foreignSkipped} in another currency left out")
        if (s.unreadable > 0) append(", ${s.unreadable} lines couldn't be read")
    }

    fun exportBackup(uri: Uri, password: String) = work {
        val current = ledger ?: return@work
        val bytes = Backup.write(current, password.toCharArray())
        getApplication<Application>().contentResolver.openOutputStream(uri, "wt")!!.use { it.write(bytes) }
        remember(_backup.value.copy(savedAt = System.currentTimeMillis()))
        say("Backup saved", felt = true)
    }

    fun restoreBackup(uri: Uri, password: String) = work {
        val before = ledger
        val restored = try {
            upToDate(Backup.read(read(uri, MAX_BACKUP), password.toCharArray()))
        } catch (e: BackupException) {
            say(e.message!!)
            return@work
        }
        if (before == null) store.setAsideUnreadable()
        set(restored)
        // The file it came from is a backup of exactly this.
        remember(_backup.value.copy(savedAt = System.currentTimeMillis()))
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

    /** With [quiet], nothing is said when there is nothing new. */
    private fun addStatements(statements: List<Statement>, quiet: Boolean = false) {
        val current = ledger ?: return
        var next = current
        var added = 0
        var merged = 0
        val lines = statements.map { s ->
            val r = Importer.import(next, s)
            next = r.ledger
            added += r.added
            merged += r.merged
            describe(r.accountName, r.added, s, r.withoutEuros)
        } + if (merged > 0) listOf(mergedLine(merged)) else emptyList()
        if (next != current) set(next)
        if (!quiet || added > 0) say(lines.joinToString("\n"), undo = current.takeIf { next != current })
    }

    /** Coming back from the browser can start the app, so this waits until the saved ledger is there. */
    private suspend fun addOnline(statements: List<Statement>, quiet: Boolean): Boolean {
        if (_state.first { it != Loaded.Loading } !is Loaded.Ready) return false
        addStatements(statements, quiet)
        return true
    }

    private suspend fun newest(account: OnlineAccount): LocalDate? {
        _state.first { it != Loaded.Loading }
        val now = ledger ?: return null
        val id = Importer.accountId(now, account.kind, account.key)
        return now.txs.filter { it.accountId == id }.maxOfOrNull { it.date }
    }

    private suspend fun newestDays(): Map<String, LocalDate> {
        _state.first { it != Loaded.Loading }
        return ledger?.txs.orEmpty().groupBy { it.accountId }.mapValues { (_, txs) -> txs.maxOf { it.date } }
    }

    override fun onCleared() { banks?.cancel() }

    companion object {
        const val MONTH_MS = 30L * 24 * 60 * 60 * 1000
        private const val MAX_CSV = 20 * 1024 * 1024
        private const val MAX_BACKUP = 50 * 1024 * 1024
    }
}
