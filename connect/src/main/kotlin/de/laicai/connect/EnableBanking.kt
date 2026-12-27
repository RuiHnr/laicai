package de.laicai.connect

import de.laicai.connect.ConnectException.Reason
import de.laicai.core.Statement
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

class Application(val active: Boolean, val redirectUrls: List<String>)

class Bank(val name: String, val country: String, val longestApproval: Duration)

class Session(val id: String, val validUntil: Instant, val accounts: List<OnlineAccount>)

/**
 * Reads accounts through Enable Banking, a licensed service between the banks and this device.
 * It only asks for balances and transactions and contains no code to send money.
 * Every call blocks.
 */
class EnableBanking(private val key: AccessKey, private val base: String = "https://api.enablebanking.com") {

    fun application(): Application {
        val a = call("GET", "/application")
        return Application(a.text("active") != "false", a.list("redirect_urls").mapNotNull { it.plain })
    }

    fun bank(provider: Provider): Bank {
        for (country in provider.countries) {
            val all = call("GET", "/aspsps", mapOf("country" to country, "psu_type" to "personal")).list("aspsps").mapNotNull { it as? JsonObject }
            val found = all.filter { provider.matches(it.text("name").orEmpty(), it.text("bic").orEmpty()) }.minByOrNull { it.text("name").orEmpty().length } ?: continue
            val longest = found.text("maximum_consent_validity")?.toDoubleOrNull()?.toLong()?.takeIf { it > 0 }
            return Bank(found.text("name")!!, found.text("country") ?: country, longest?.let(Duration::ofSeconds) ?: Duration.ofDays(90))
        }
        throw ConnectException("Enable Banking doesn't list ${provider.label} at the moment.")
    }

    /** Returns the page where you approve the access. It sends you back to [redirectUrl] with a code. */
    fun startApproval(bank: Bank, redirectUrl: String, state: String, now: Instant = Instant.now()): String {
        val until = now.plus(minOf(bank.longestApproval, MAX_APPROVAL)).minus(5, ChronoUnit.MINUTES).truncatedTo(ChronoUnit.SECONDS)
        val body = buildJsonObject {
            putJsonObject("access") {
                put("valid_until", until.toString())
                put("balances", true)
                put("transactions", true)
            }
            putJsonObject("aspsp") {
                put("name", bank.name)
                put("country", bank.country)
            }
            put("state", state)
            put("redirect_url", redirectUrl)
            put("psu_type", "personal")
        }
        val url = call("POST", "/auth", body = body).text("url").orEmpty()
        if (!url.startsWith("https://")) throw ConnectException("Enable Banking didn't send an approval page.")
        return url
    }

    fun finishApproval(provider: Provider, code: String): Session {
        val s = call("POST", "/sessions", body = buildJsonObject { put("code", code) })
        val accounts = s.list("accounts").mapNotNull { (it as? JsonObject)?.let { a -> OnlineAccount.read(provider, a) } }
        if (accounts.isEmpty()) {
            throw ConnectException("Enable Banking shared no ${provider.label} account. Link it to your application on their website first, then try again.")
        }
        val until = s.obj("access")?.text("valid_until")?.let(::instant) ?: Instant.now().plus(90, ChronoUnit.DAYS)
        return Session(s.text("session_id") ?: throw ConnectException("Enable Banking sent an incomplete answer."), until, accounts)
    }

    fun endSession(id: String) { call("DELETE", "/sessions/${encode(id)}") }

    /**
     * Reads one account. Right after an approval most banks hand out older transactions too, which
     * [asMuchAsPossible] asks for. Banks that refuse get asked for the usual 90 days.
     */
    fun statement(account: OnlineAccount, since: LocalDate, asMuchAsPossible: Boolean = false, today: LocalDate = LocalDate.now()): Statement {
        val rows = try {
            transactions(account, since, if (asMuchAsPossible) "longest" else null)
        } catch (e: ConnectException) {
            if (!asMuchAsPossible || e.reason != Reason.OTHER) throw e
            transactions(account, maxOf(since, today.minusDays(89)), null)
        }
        val balances = call("GET", "/accounts/${encode(account.uid)}/balances").list("balances").mapNotNull { it as? JsonObject }
        return OnlineRows.statement(account, rows, balances, today)
    }

    private fun transactions(account: OnlineAccount, since: LocalDate, strategy: String?): List<JsonObject> {
        val rows = mutableListOf<JsonObject>()
        val seen = HashSet<String>()
        var next: String? = null
        do {
            val query = buildMap {
                put("date_from", since.toString())
                put("transaction_status", "BOOK")
                strategy?.let { put("strategy", it) }
                next?.let { put("continuation_key", it) }
            }
            val page = call("GET", "/accounts/${encode(account.uid)}/transactions", query)
            rows += page.list("transactions").mapNotNull { it as? JsonObject }
            next = page.text("continuation_key")?.takeIf { it.isNotEmpty() }
        } while (next != null && seen.add(next))
        // Half a list would look complete, so nothing is taken from it.
        if (next != null) throw ConnectException("The bank kept sending the same page. Please try again later.")
        return rows
    }

    private fun call(method: String, path: String, query: Map<String, String> = emptyMap(), body: JsonObject? = null): JsonObject {
        val address = base + path + query.entries.joinToString("&", if (query.isEmpty()) "" else "?") { "${it.key}=${encode(it.value)}" }
        val connection = URI(address).toURL().openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 20_000
            connection.readTimeout = 90_000
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.setRequestProperty("Authorization", "Bearer ${key.token()}")
            connection.setRequestProperty("Accept", "application/json")
            if (body != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(body.toString().toByteArray()) }
            }
            val status = connection.responseCode
            val text = (if (status < 400) connection.inputStream else connection.errorStream)?.use { it.readBytes().decodeToString() }.orEmpty()
            val answer = runCatching { Json.parseToJsonElement(text) as JsonObject }.getOrNull()
            if (status !in 200..299) throw explain(status, answer)
            return answer ?: if (text.isBlank()) JsonObject(emptyMap()) else throw ConnectException("Enable Banking sent an answer this app can't read.")
        } catch (e: IOException) {
            throw ConnectException("Enable Banking can't be reached. Are you online?", Reason.OFFLINE, e)
        } finally {
            connection.disconnect()
        }
    }

    internal companion object {
        val MAX_APPROVAL: Duration = Duration.ofDays(180)

        fun explain(status: Int, answer: JsonObject?): ConnectException {
            val code = answer?.text("error").orEmpty()
            val message = answer?.text("message")?.take(200).orEmpty()
            return when {
                code in setOf("EXPIRED_SESSION", "CLOSED_SESSION", "REVOKED_SESSION", "INVALID_SESSION", "SESSION_DOES_NOT_EXIST") ->
                    ConnectException("The approval has ended.", Reason.APPROVAL_ENDED)
                status == 429 -> ConnectException("The bank allows only a few updates a day. Try again in about six hours.", Reason.TOO_OFTEN)
                code == "REDIRECT_URI_NOT_ALLOWED" -> ConnectException("The return address isn't registered in your application at Enable Banking.")
                status == 401 -> ConnectException("Enable Banking doesn't accept the application ID and key file.", Reason.KEY_REJECTED)
                status == 403 -> ConnectException("Enable Banking refused. Is your application active, with your accounts linked?${detail(message, code)}")
                status == 408 || status >= 500 -> ConnectException("The bank didn't answer. Please try again later.${detail(message, code)}")
                else -> ConnectException("Enable Banking reported a problem ($status).${detail(message, code)}")
            }
        }

        private fun detail(message: String, code: String) = message.ifEmpty { code }.let { if (it.isEmpty()) "" else " It said: $it" }

        private fun encode(text: String) = URLEncoder.encode(text, "UTF-8").replace("+", "%20")

        private fun instant(text: String): Instant? =
            runCatching { java.time.OffsetDateTime.parse(text).toInstant() }.getOrNull()
    }
}
