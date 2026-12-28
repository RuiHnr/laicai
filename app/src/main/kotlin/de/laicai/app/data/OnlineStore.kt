package de.laicai.app.data

import android.content.Context
import de.laicai.connect.OnlineAccount
import de.laicai.connect.Provider
import kotlinx.serialization.Serializable

/** Everything needed to read your accounts through Enable Banking. Times are in milliseconds. */
@Serializable
data class OnlineData(
    val appId: String,
    val pem: String,
    val redirectUrl: String,
    val connections: List<Connection> = emptyList(),
    val pending: Pending? = null,
) {
    @Serializable
    data class Connection(
        val provider: Provider,
        val sessionId: String,
        val validUntil: Long,
        val accounts: List<OnlineAccount>,
        /** When each account was last read completely, by its key. */
        val readAt: Map<String, Long> = emptyMap(),
        /** Banks count every try, so failed ones are remembered too. */
        val triedAt: Long = 0,
        val ended: Boolean = false,
        /** False until PayPal was read from the start once by a version that keeps payments in other currencies. */
        val currenciesRead: Boolean = false,
    )

    /** An approval that was started and hasn't come back yet. [state] proves that an answer belongs to it. */
    @Serializable
    data class Pending(val provider: Provider, val state: String, val startedAt: Long)
}

interface OnlineStorage {
    fun load(): OnlineData?
    fun save(data: OnlineData)
    fun delete()
}

/**
 * Keeps the key file and the approvals encrypted. Unlike a bank password they can only read, and need
 * no fingerprint of their own, so that the app can update itself when you open it.
 */
class OnlineStore(context: Context) :
    SecretFile<OnlineData>(context, "online.bin", "laicai-online", OnlineData.serializer()), OnlineStorage

/** What Home says about the direct connection: how old the numbers are, or what keeps them from being new. */
data class Freshness(val text: String, val problem: Boolean, val needsApproval: Boolean = false) {
    /** The time the text is about. */
    var at = 0L
        private set

    constructor(text: String, problem: Boolean, at: Long) : this(text, problem) { this.at = at }
}

private const val DAY_MS = 24 * 60 * 60 * 1000L

/** The most urgent thing first. Null when nothing is connected. */
fun OnlineData.freshness(now: Long = System.currentTimeMillis()): Freshness? {
    if (connections.isEmpty()) return null
    connections.find { it.ended || it.validUntil <= now }?.let { return Freshness("${it.provider.label} needs a new approval", true, needsApproval = true) }
    /** An account that was never read counts as very old. */
    fun readAt(c: OnlineData.Connection) = c.accounts.minOfOrNull { c.readAt[it.key] ?: 0 } ?: c.triedAt
    connections.find { it.triedAt > readAt(it) }?.let { c ->
        val last = readAt(c).takeIf { it > 0 }?.let { " Last read ${ago(it, now)}." }.orEmpty()
        return Freshness("${c.provider.label} couldn't be updated.$last", true)
    }
    connections.minBy { it.validUntil }.let { c ->
        val days = (c.validUntil - now) / DAY_MS
        if (days < 7) return Freshness("The approval for ${c.provider.label} ends ${if (days < 1) "today" else if (days == 1L) "tomorrow" else "in $days days"}", true, needsApproval = true)
    }
    val oldest = connections.minOf(::readAt)
    return if (oldest > 0) Freshness("Updated ${ago(oldest, now)}", false, at = oldest) else null
}

/** Roughly how long ago, for a time in the past. */
fun ago(then: Long, now: Long = System.currentTimeMillis()): String {
    val minutes = (now - then) / 60_000
    val hours = minutes / 60
    return when {
        minutes < 2 -> "just now"
        minutes < 60 -> "$minutes minutes ago"
        hours == 1L -> "an hour ago"
        hours < 24 -> "$hours hours ago"
        hours < 48 -> "yesterday"
        else -> "${hours / 24} days ago"
    }
}
