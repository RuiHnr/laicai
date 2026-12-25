package de.laicai.core

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.time.LocalDate

object LocalDateSerializer : KSerializer<LocalDate> {
    override val descriptor = PrimitiveSerialDescriptor("LocalDate", PrimitiveKind.STRING)
    override fun serialize(encoder: Encoder, value: LocalDate) = encoder.encodeString(value.toString())
    override fun deserialize(decoder: Decoder): LocalDate = LocalDate.parse(decoder.decodeString())
}

@Serializable
enum class AccountKind { DKB_GIRO, DKB_CARD, PAYPAL }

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
)

/** Part of a payback (money received) that is merged into a bill (money spent). */
@Serializable
data class Allocation(val paybackId: String, val billId: String, val amount: Long)

/**
 * The same money seen in two accounts. [bankId] is always the DKB side and is left out of all
 * totals; [otherId] is the PayPal row, or the other own account for a plain transfer.
 */
@Serializable
data class TransferPair(val bankId: String, val otherId: String)

@Serializable
enum class Category(val label: String) {
    GROCERIES("Groceries"),
    EATING_OUT("Eating out"),
    TRANSPORT("Transport"),
    HOUSING("Housing"),
    SHOPPING("Shopping"),
    LEISURE("Leisure"),
    SUBSCRIPTIONS("Subscriptions"),
    HEALTH("Health"),
    INSURANCE("Insurance"),
    TRAVEL("Travel"),
    CASH("Cash"),
    OTHER("Other"),
}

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
)
