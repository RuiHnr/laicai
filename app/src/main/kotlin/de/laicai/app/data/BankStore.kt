package de.laicai.app.data

import android.content.Context
import kotlinx.serialization.Serializable

/** Which banks are read over FinTS. The logins are kept apart, see [LoginStore]. */
@Serializable
data class BankData(val links: List<Link> = emptyList()) {
    /** [readAt] and [triedAt] are in milliseconds, 0 for never. */
    @Serializable
    data class Link(
        val code: String,
        val name: String,
        val readAt: Long = 0,
        val triedAt: Long = 0,
        /** The phone or TAN generator you chose, when the bank knows several. */
        val device: String? = null,
        /** The bank rejected the login, or the phone can't unlock it any more. */
        val loginGone: Boolean = false,
    )
}

interface BankStorage {
    fun load(): BankData?
    fun save(data: BankData)
    fun delete()
}

class BankStore(context: Context) : SecretFile<BankData>(context, "banks.bin", "laicai-banks", BankData.serializer()), BankStorage

/** The most urgent thing first. Null when nothing is connected or was read yet. */
fun BankData.freshness(now: Long = System.currentTimeMillis()): Freshness? {
    links.find { it.loginGone }?.let { return Freshness("${it.name} needs your login again", true, needsApproval = true) }
    links.find { it.triedAt > it.readAt }?.let { l ->
        return Freshness("${l.name} couldn't be updated." + if (l.readAt > 0) " Last read ${ago(l.readAt, now)}." else "", true)
    }
    return links.minOfOrNull { it.readAt }?.takeIf { it > 0 }?.let { Freshness("Updated ${ago(it, now)}", false, at = it) }
}
