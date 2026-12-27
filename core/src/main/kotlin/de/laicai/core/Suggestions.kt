package de.laicai.core

import java.time.temporal.ChronoUnit

data class Suggestion(val payback: Entry, val candidates: List<Candidate>) {
    data class Candidate(val bill: Entry, val amount: Long, val score: Int)
}

/** Proposes which bill a received payment belongs to. Nothing is merged without confirmation. */
object Suggestions {
    private const val THRESHOLD = 5
    private const val MAX_DAYS = 45L

    /** Older payments are left alone, so a first import of years of history doesn't flood you. */
    private const val RECENT_DAYS = 90L
    private val notPayback = Regex("gehalt|lohn|salary|bezüge|bafög|bafoeg|kindergeld|rente|zinsen|dividende|steuererstattung", RegexOption.IGNORE_CASE)
    private val company = Regex("\\b(gmbh|ag|kg|se|ug|ohg|mbh|inc|ltd|bank|finanzamt|bundesagentur|landeskasse)\\b", RegexOption.IGNORE_CASE)
    private val social = setOf(Category.EATING_OUT, Category.LEISURE, Category.TRAVEL, Category.GROCERIES)

    fun of(view: Overview): List<Suggestion> {
        val bills = view.visible.filter { it.kind == EntryKind.SPENDING && it.net < 0 && !it.fixed }
        val newest = view.ledger.txs.maxOfOrNull { it.date } ?: return emptyList()
        val incoming = view.visible.filter {
            it.kind == EntryKind.INCOME && it.tx.amount > 0 && it.txs.none { t -> t.id in view.ledger.dismissed } && it.tx.date >= newest.minusDays(RECENT_DAYS)
        }
        return incoming.mapNotNull { p ->
            if (p.txs.any { notPayback.containsMatchIn(it.name + " " + it.purpose) }) return@mapNotNull null
            // Salary, an allowance or a category of your own says that nobody is paying you back.
            if (p.category.top != Category.MONEY_BACK && p.category.top != Category.OTHER_INCOME) return@mapNotNull null
            val candidates = bills.mapNotNull { b -> score(p, b)?.let { Suggestion.Candidate(b, p.net, it) } }
                .filter { it.score >= THRESHOLD }
                .sortedWith(compareByDescending<Suggestion.Candidate> { it.score }.thenByDescending { it.bill.tx.date })
                .take(3)
            val best = candidates.firstOrNull() ?: return@mapNotNull null
            Suggestion(p, candidates.filter { it.score >= best.score - 3 })
        }
    }

    private fun score(payback: Entry, bill: Entry): Int? {
        val days = ChronoUnit.DAYS.between(bill.tx.date, payback.tx.date)
        if (days < -3 || days > MAX_DAYS) return null
        if (payback.net > -bill.net) return null

        val billWords = (bill.txs.map(Merchants::displayName) + bill.parts.map { it.title } + bill.title).flatMap(Merchants::nameWords).filter { it.length > 2 }.toSet()
        val refund = bill.txs.any { Merchants.key(payback.tx) == Merchants.key(it) }
        if (!refund && company.containsMatchIn(payback.tx.name)) return null

        var score = 0
        if (refund) score += 6
        if (Merchants.words(payback.tx.purpose).any { it in billWords }) score += 5
        if (bill.categories.any { mentions(payback.tx.purpose, it.top) }) score += 3
        if ((1..10).any { n -> kotlin.math.abs(payback.net * n + bill.gross) <= n }) score += 3
        if (bill.paybacks.any { it.amount == payback.net }) score += 2
        if (bill.categories.any { it.top in social }) score += 1
        score += if (days <= 3) 2 else if (days <= 10) 1 else 0
        return score
    }

    private val hints = mapOf(
        Category.EATING_OUT to Regex("essen|dinner|pizza|lunch|mittag|abendessen|brunch|restaurant|food|burger|sushi|kaffee", RegexOption.IGNORE_CASE),
        Category.LEISURE to Regex("kino|konzert|ticket|karten|bowling|theater|cinema|movie", RegexOption.IGNORE_CASE),
        Category.TRAVEL to Regex("hotel|urlaub|reise|flug|airbnb|trip|hostel", RegexOption.IGNORE_CASE),
        Category.GROCERIES to Regex("einkauf|grillen|getränke|groceries|kochen", RegexOption.IGNORE_CASE),
        Category.TRANSPORT to Regex("taxi|uber|bahn|sprit|tanken|fahrt", RegexOption.IGNORE_CASE),
    )

    private fun mentions(text: String, category: Category) = hints[category]?.containsMatchIn(text) == true
}
