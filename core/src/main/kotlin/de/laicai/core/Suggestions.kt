package de.laicai.core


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
        val sides = bills.map(::Bill)
        return incoming.mapNotNull { p ->
            if (p.txs.any { notPayback.containsMatchIn(it.name + " " + it.purpose) }) return@mapNotNull null
            // Salary, an allowance or a category of your own says that nobody is paying you back.
            if (p.category.top != Category.MONEY_BACK && p.category.top != Category.OTHER_INCOME) return@mapNotNull null
            val payback = Received(p)
            val candidates = sides.mapNotNull { b -> score(payback, b)?.let { Suggestion.Candidate(b.entry, p.net, it) } }
                .filter { it.score >= THRESHOLD }
                .sortedWith(compareByDescending<Suggestion.Candidate> { it.score }.thenByDescending { it.bill.tx.date })
                .take(3)
            val best = candidates.firstOrNull() ?: return@mapNotNull null
            Suggestion(p, candidates.filter { it.score >= best.score - 3 })
        }
    }

    /** What is asked about a bill for every payment, read once. */
    private class Bill(val entry: Entry) {
        val day = entry.tx.date.toEpochDay()
        val words by lazy { (entry.txs.flatMap { it.text.shop.words } + (entry.parts.map { it.title } + entry.title).flatMap(Merchants::nameWords)).filterTo(HashSet()) { it.length > 2 } }
        val mains by lazy { entry.categories.map { it.top } }
    }

    /** The same for a payment. */
    private class Received(val entry: Entry) {
        val tx = entry.tx
        val day = tx.date.toEpochDay()
        val fromCompany by lazy { company.containsMatchIn(tx.name) }
        val mentioned by lazy { hints.filterValues { it.containsMatchIn(tx.purpose) }.keys }
    }

    private fun score(p: Received, b: Bill): Int? {
        val days = p.day - b.day
        if (days < -3 || days > MAX_DAYS) return null
        val payback = p.entry
        val bill = b.entry
        if (payback.net > -bill.net) return null

        val refund = bill.txs.any { p.tx.text.shop.key == it.text.shop.key }
        if (!refund && p.fromCompany) return null

        var score = 0
        if (refund) score += 6
        if (p.tx.text.purposeWords.any { it in b.words }) score += 5
        if (b.mains.any { it in p.mentioned }) score += 3
        if ((1..10).any { n -> kotlin.math.abs(payback.net * n + bill.gross) <= n }) score += 3
        if (bill.paybacks.any { it.amount == payback.net }) score += 2
        if (b.mains.any { it in social }) score += 1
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
}
