package de.laicai.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.Transient
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalDate

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = read(decoder.decodeString())

    /** Every start reads thousands of dates, and this way takes a fraction of the time of [LocalDate.parse], which still reads anything unusual. */
    private fun read(s: String): LocalDate {
        fun number(from: Int, to: Int): Int = (from until to).fold(0) { n, i -> if (n < 0 || s[i] !in '0'..'9') -1 else n * 10 + (s[i] - '0') }
        if (s.length != 10 || s[4] != '-' || s[7] != '-') return LocalDate.parse(s)
        val (year, month, day) = Triple(number(0, 4), number(5, 7), number(8, 10))
        return if (year < 0 || month < 0 || day < 0) LocalDate.parse(s) else LocalDate.of(year, month, day)
    }
}

@Serializable
enum class AccountKind { DKB_GIRO, DKB_CARD, PAYPAL, SPARKASSE_GIRO, SPARKASSE_CARD }

@Serializable
data class Account(
    val id: String,
    val name: String,
    val kind: AccountKind,
    val iban: String? = null,
    val balance: Long? = null,
    @Serializable(LocalDateSerializer::class) val balanceDate: LocalDate? = null,
)

@Serializable
enum class TxRole {
    NORMAL,

    /** Money moving between your own accounts by nature, such as PayPal drawing from the bank. */
    INTERNAL,
}

/** Where the euros of a payment in another currency come from. */
@Serializable
enum class EuroSource { PAYPAL, BANK, YOU }

/** What a payment was in its own currency. [amount] is in hundredths and signed like [Tx.amount], whatever the currency. */
@Serializable
data class Foreign(
    val currency: String,
    val amount: Long,
    /** Null as long as nobody knows the amount in euros. */
    val source: EuroSource? = null,
) {
    fun isSameMoney(other: Foreign?) = other != null && currency == other.currency && amount == other.amount
}

/** One line of a bank statement. Amounts are in euro cents, negative when money leaves the account. */
@Serializable
data class Tx(
    val id: String,
    val accountId: String,
    @Serializable(LocalDateSerializer::class) val date: LocalDate,
    val amount: Long,
    val name: String,
    val purpose: String = "",
    val iban: String? = null,
    /** The bank's own transaction code, when it has one. Unique within the account. */
    val externalId: String? = null,
    /** PayPal's link from a funding row to the purchase it paid for. */
    val relatedId: String? = null,
    val role: TxRole = TxRole.NORMAL,
    /** Set when it was paid in another currency; see [needsEuros]. */
    val foreign: Foreign? = null,
) {
    /** Its [amount] is 0 until the euros are known, so it counts nowhere; see [OtherCurrencies]. */
    val needsEuros: Boolean get() = foreign != null && foreign.source == null

    /** Below 0 for money spent and above for money received, also without euros. Only the sign means anything. */
    val direction: Long get() = if (needsEuros) foreign!!.amount else amount

    @Transient private var read: TxText? = null
    internal val text: TxText get() = read ?: TxText.of(this).also { read = it }
}

/** Part of a payback (money received) that is merged into a bill (money spent). */
@Serializable
data class Allocation(val paybackId: String, val billId: String, val amount: Long)

/**
 * The same money seen in two accounts. [bankId] is always the bank's side and is left out of all
 * totals; [otherId] is the PayPal row, or the other own account for a plain transfer.
 */
@Serializable
data class TransferPair(val bankId: String, val otherId: String)

/**
 * Several transactions in the same direction shown as one, such as rent and electricity. The first
 * id leads: its date, category and fixed-cost setting stand for all of them.
 */
@Serializable
data class TxGroup(val txIds: List<String>, val name: String? = null)

/** Everything the app knows. Immutable: every action returns a new ledger. */
@Serializable
data class Ledger(
    val version: Int = 1,
    val accounts: List<Account> = emptyList(),
    val txs: List<Tx> = emptyList(),
    val allocations: List<Allocation> = emptyList(),
    val pairs: List<TransferPair> = emptyList(),
    /** Bank rows whose pairing was undone by hand and must not be paired again. */
    val noAutoPair: Set<String> = emptySet(),
    /** Rows marked by hand as transfers between own accounts, such as to savings. */
    val ownTransfers: Set<String> = emptySet(),
    val txCategory: Map<String, Category> = emptyMap(),
    val merchantCategory: Map<String, Category> = emptyMap(),
    val txFixed: Map<String, Boolean> = emptyMap(),
    val merchantFixed: Map<String, Boolean> = emptyMap(),
    /** Payback ids for which merge suggestions were dismissed. */
    val dismissed: Set<String> = emptySet(),
    val monthlyLimit: Long? = null,
    val groups: List<TxGroup> = emptyList(),
    /** Merges of rows in [ownTransfers], kept so they come back when the mark is removed. */
    val pausedAllocations: List<Allocation> = emptyList(),
    /** The look of your own categories, and of built-in ones whose color or icon was changed; see [styleOf]. */
    val categoryStyles: Map<Category, CategoryStyle> = emptyMap(),
    /** Categories you added, deleted ones included, so an id is never used twice. */
    val ownCategories: List<Category> = emptyList(),
    /** Names of your own categories, and of built-in ones you renamed; see [nameOf]. */
    val categoryNames: Map<Category, String> = emptyMap(),
    /** Deleted categories, each with the one that took over its transactions; see [current]. */
    val deletedCategories: Map<Category, Category> = emptyMap(),
    /** Purchases that count toward several categories, by transaction id; see [Splitting]. */
    val splits: Map<String, List<SplitPart>> = emptyMap(),
    /** Merges that repeat, such as rent and electricity every month; see [MergeRules]. */
    val mergeRules: List<MergeRule> = emptyList(),
    /** Categories of received money: like [txCategory] and [merchantCategory], which are for spending. */
    val txIncome: Map<String, Category> = emptyMap(),
    val merchantIncome: Map<String, Category> = emptyMap(),
    /** Categories you moved, with everything listed next to them; see [withOrder]. */
    val categoryOrder: List<Category> = emptyList(),
    /** The cards you chose for Insights, or null for the ones the app starts with; see [cards]. */
    val insightCards: List<InsightCard>? = null,
    /** Your own names for shops and people, by [Merchants.key]. */
    val merchantNames: Map<String, String> = emptyMap(),
    /** Rows you deleted. They stay in [txs], so that an import still knows them; see [Deleting]. */
    val deleted: Set<String> = emptySet(),
    /** Rules that sort transactions into categories, the most important one first; see [CategoryRules]. */
    val categoryRules: List<CategoryRule> = emptyList(),
)

/** Merging and categorizing keep the same list of rows from ledger to ledger, so the last index usually still fits. */
@Volatile private var lastIndex: Pair<List<Tx>, Map<String, Tx>> = emptyList<Tx>() to emptyMap()

/** The rows by their id. */
internal val Ledger.txById: Map<String, Tx>
    get() {
        val last = lastIndex
        return if (last.first === txs) last.second else txs.associateBy { it.id }.also { lastIndex = txs to it }
    }

/** How a shop or person is called on screen: your own name, or a tidy version of the bank's. */
fun Ledger.titleOf(tx: Tx): String = merchantNames[tx.text.shop.key] ?: tx.text.shop.title
