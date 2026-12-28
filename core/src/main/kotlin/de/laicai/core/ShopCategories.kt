package de.laicai.core

/** A category you chose for everything from one shop or person, saved in [Ledger.merchantCategory] or [Ledger.merchantIncome]. */
data class ShopCategory(
    val title: String,
    /** The [Merchants.key]s it was saved under. Several can show under one name. */
    val keys: Set<String>,
    val category: Category,
    /** The transactions that have their category because of it, newest first. */
    val entries: List<Entry>,
)

/** Every category chosen for a whole shop, by name. */
fun Overview.shopCategories(): List<ShopCategory> {
    val titles = ledger.txs.associate { Merchants.key(it) to ledger.titleOf(it) }
    val sorted = visible.filter { CategoryRules.isByShop(ledger, it) }.groupBy { (it.kind == EntryKind.INCOME) to Merchants.key(it.tx) }
    return (ledger.merchantCategory.toList() + ledger.merchantIncome.toList())
        .groupBy { (key, category) -> (titles[key] ?: ledger.merchantNames[key] ?: key.replaceFirstChar(Char::uppercase)) to ledger.current(category) }
        .map { (what, choices) ->
            val keys = choices.map { it.first }.toSet()
            ShopCategory(what.first, keys, what.second, keys.flatMap { sorted[what.second.isIncome to it].orEmpty() }.sortedByDescending { it.tx.date })
        }.sortedBy { it.title.lowercase() }
}

fun Ledger.withShopCategory(keys: Set<String>, category: Category): Ledger =
    if (category.isIncome) copy(merchantIncome = merchantIncome + keys.associateWith { category }) else copy(merchantCategory = merchantCategory + keys.associateWith { category })

/** The app guesses again, or a rule decides. What was chosen for a single transaction stays. */
fun Ledger.withoutShopCategory(keys: Set<String>, income: Boolean): Ledger =
    if (income) copy(merchantIncome = merchantIncome - keys) else copy(merchantCategory = merchantCategory - keys)
