package de.laicai.core

import kotlinx.serialization.Serializable

/**
 * What a transaction was for. Only the id is saved with a transaction; name, look, place and
 * deletion are in the [Ledger].
 *
 * The id also says what kind of category it is. A subcategory has its parent's id in front, as in
 * "EATING_OUT/COFFEE", and categories for received money start with "IN_".
 */
@Serializable
@JvmInline
value class Category(val id: String) {
    /** The category a subcategory belongs to, or null for a main category. */
    val parent: Category? get() = if ('/' in id) Category(id.substringBefore('/')) else null

    /** The main category: the parent of a subcategory, or this one. */
    val top: Category get() = parent ?: this

    /** Whether it is for received money instead of spending. */
    val isIncome: Boolean get() = id.startsWith(INCOME)

    companion object {
        private const val INCOME = "IN_"

        val GROCERIES = Category("GROCERIES")
        val EATING_OUT = Category("EATING_OUT")
        val TRANSPORT = Category("TRANSPORT")
        val HOUSING = Category("HOUSING")
        val SHOPPING = Category("SHOPPING")
        val LEISURE = Category("LEISURE")
        val SUBSCRIPTIONS = Category("SUBSCRIPTIONS")
        val HEALTH = Category("HEALTH")
        val INSURANCE = Category("INSURANCE")
        val TRAVEL = Category("TRAVEL")
        val CASH = Category("CASH")
        val OTHER = Category("OTHER")

        val SALARY = Category("IN_SALARY")
        val ALLOWANCE = Category("IN_ALLOWANCE")
        val MONEY_BACK = Category("IN_MONEY_BACK")
        val INCOME_GIFTS = Category("IN_GIFTS")
        val INTEREST = Category("IN_INTEREST")
        val OTHER_INCOME = Category("IN_OTHER")

        val SUPERMARKET = GROCERIES.sub("SUPERMARKET")
        val BAKERY = GROCERIES.sub("BAKERY")
        val DRUGSTORE = GROCERIES.sub("DRUGSTORE")
        val RESTAURANT = EATING_OUT.sub("RESTAURANT")
        val CANTEEN = EATING_OUT.sub("CANTEEN")
        val COFFEE = EATING_OUT.sub("COFFEE")
        val DRINKS = EATING_OUT.sub("DRINKS")
        val TAKEAWAY = EATING_OUT.sub("TAKEAWAY")
        val PUBLIC_TRANSPORT = TRANSPORT.sub("PUBLIC")
        val TAXI = TRANSPORT.sub("TAXI")
        val FUEL = TRANSPORT.sub("FUEL")
        val RENT = HOUSING.sub("RENT")
        val ENERGY = HOUSING.sub("ENERGY")
        val CLOTHES = SHOPPING.sub("CLOTHES")
        val ELECTRONICS = SHOPPING.sub("ELECTRONICS")
        val HOME = SHOPPING.sub("HOME")
        val EVENTS = LEISURE.sub("EVENTS")
        val GAMES = LEISURE.sub("GAMES")
        val SPORTS = LEISURE.sub("SPORTS")
        val STREAMING = SUBSCRIPTIONS.sub("STREAMING")
        val PHONE = SUBSCRIPTIONS.sub("PHONE")
        val SOFTWARE = SUBSCRIPTIONS.sub("SOFTWARE")
        val PHARMACY = HEALTH.sub("PHARMACY")
        val DOCTOR = HEALTH.sub("DOCTOR")
        val FLIGHTS = TRAVEL.sub("FLIGHTS")
        val STAYS = TRAVEL.sub("STAYS")

        /** The spending categories the app starts with and sorts into by itself, with their names. */
        val builtIn: Map<Category, String> = linkedMapOf(
            GROCERIES to "Groceries", EATING_OUT to "Eating out", TRANSPORT to "Transport", HOUSING to "Housing",
            SHOPPING to "Shopping", LEISURE to "Leisure", SUBSCRIPTIONS to "Subscriptions", HEALTH to "Health",
            INSURANCE to "Insurance", TRAVEL to "Travel", CASH to "Cash", OTHER to "Other",
        )

        /** The same for received money. */
        val builtInIncome: Map<Category, String> = linkedMapOf(
            SALARY to "Salary", ALLOWANCE to "Allowance", MONEY_BACK to "Money back", INCOME_GIFTS to "Gifts",
            INTEREST to "Interest", OTHER_INCOME to "Other income",
        )

        /** Only where they help: insurance, cash and other start without any. */
        val builtInSubs: Map<Category, String> = linkedMapOf(
            SUPERMARKET to "Supermarket", BAKERY to "Bakery", DRUGSTORE to "Drugstore",
            RESTAURANT to "Restaurant", CANTEEN to "Canteen", COFFEE to "Coffee", DRINKS to "Drinks", TAKEAWAY to "Takeaway",
            PUBLIC_TRANSPORT to "Bus and train", TAXI to "Taxi and rental", FUEL to "Fuel and parking",
            RENT to "Rent", ENERGY to "Energy",
            CLOTHES to "Clothes", ELECTRONICS to "Electronics", HOME to "Home",
            EVENTS to "Movies and events", GAMES to "Games", SPORTS to "Sports",
            STREAMING to "Streaming", PHONE to "Phone and internet", SOFTWARE to "Software",
            PHARMACY to "Pharmacy", DOCTOR to "Doctor",
            FLIGHTS to "Flights", STAYS to "Stays",
        )

        private val names = builtIn + builtInIncome + builtInSubs

        /** What a category of the app is called unless you rename it, or null for your own. */
        fun originalName(category: Category): String? = names[category]

        const val UNNAMED = "New category"
        const val UNNAMED_SUB = "New subcategory"

        private fun Category.sub(id: String) = Category("${this.id}/$id")

        internal fun own(number: Int, parent: Category?, income: Boolean) = when {
            parent != null -> parent.sub("OWN_$number")
            income -> Category("${INCOME}OWN_$number")
            else -> Category("OWN_$number")
        }
    }
}

/** The main spending categories to choose from, in your order. */
val Ledger.categories: List<Category> get() = inOrder(Category.builtIn.keys) { it.parent == null && !it.isIncome }

/** The main categories for received money, in your order. */
val Ledger.incomeCategories: List<Category> get() = inOrder(Category.builtInIncome.keys) { it.parent == null && it.isIncome }

/** Both kinds of main categories in one list, where they can be mixed in your order. */
val Ledger.mainCategories: List<Category>
    get() = categoryOrder.withIndex().associate { (i, c) -> c to i }.let { places -> (categories + incomeCategories).sortedBy { places[it] ?: Int.MAX_VALUE } }

/** What [category] is divided into, in your order. Many have none. */
fun Ledger.subcategories(category: Category): List<Category> = inOrder(Category.builtInSubs.keys) { it.parent == category }

/** The categories that [category] is listed with: its kind's main ones, or its parent's subcategories. */
fun Ledger.siblings(category: Category): List<Category> =
    category.parent?.let { subcategories(it) } ?: if (category.isIncome) incomeCategories else categories

/** Built-in ones first and then your own, until you put them in another order. New ones go last. */
private fun Ledger.inOrder(builtIn: Set<Category>, belongs: (Category) -> Boolean): List<Category> {
    val all = (builtIn + ownCategories).filter { belongs(it) && it !in deletedCategories }
    if (categoryOrder.isEmpty()) return all
    val places = categoryOrder.withIndex().associate { (i, c) -> c to i }
    return all.sortedBy { places[it] ?: Int.MAX_VALUE }
}

/** Puts categories that are listed together in this order, or all [mainCategories]. The order of all others stays. */
fun Ledger.withOrder(order: List<Category>): Ledger {
    if (order.isEmpty()) return this
    require(order.toSet().let { it == siblings(order.first()).toSet() || it == mainCategories.toSet() }) { "These aren't listed together" }
    // They share the places they had, so that they stay mixed with the other kind. A deleted one keeps its place in case it comes back.
    val next = order.iterator()
    val old = categoryOrder + order.filter { it !in categoryOrder }
    val moving = order.toSet()
    return copy(categoryOrder = old.map { if (it in moving) next.next() else it })
}

fun Ledger.nameOf(category: Category): String =
    categoryNames[category] ?: Category.originalName(category) ?: if (category.parent == null) Category.UNNAMED else Category.UNNAMED_SUB

/** With the parent in front for a subcategory, for places that don't show the parent. */
fun Ledger.fullNameOf(category: Category): String = category.parent?.let { "${nameOf(it)} · ${nameOf(category)}" } ?: nameOf(category)

/** The category itself, or whichever took over after it or its parent was deleted. */
fun Ledger.current(category: Category): Category {
    var c = category
    // Bounded, so a damaged file can't loop forever.
    repeat(deletedCategories.size) { c = deletedCategories[c] ?: c.parent?.let { deletedCategories[it] } ?: return c }
    return c
}

/**
 * Adds a category at the end of its list: a subcategory with [parent], otherwise a main one for
 * spending or [income], in the color that is used least.
 */
fun Ledger.withNewCategory(parent: Category? = null, income: Boolean = false): Ledger {
    require(parent == null || parent.parent == null) { "A subcategory can't be divided further" }
    val new = Category.own(ownCategories.size + 1, parent, income)
    val siblings = siblings(new)
    val used = siblings.groupingBy { styleOf(it).color }.eachCount()
    val color = CategoryStyle.FRESH.minBy { used[it] ?: 0 }
    return copy(
        ownCategories = ownCategories + new,
        // A subcategory has its parent's color.
        categoryStyles = if (parent != null) categoryStyles else categoryStyles + (new to CategoryStyle(color, "tag")),
    )
}

/** An empty name goes back to the original one. */
fun Ledger.withName(category: Category, name: String): Ledger {
    val clean = name.trim()
    return copy(
        categoryNames = if (clean.isEmpty() || clean == Category.originalName(category)) categoryNames - category else categoryNames + (category to clean),
    )
}

/**
 * Deletes a category. What was in it, and what the app would sort into it later, goes to [into],
 * together with everything in its subcategories. A subcategory can go to its parent.
 */
fun Ledger.withoutCategory(category: Category, into: Category): Ledger {
    require(category in siblings(category) && into in siblings(into) && category != into && into.parent != category) { "Both must exist and differ" }
    require(category.isIncome == into.isIncome) { "Spending and income stay apart" }
    return copy(deletedCategories = deletedCategories + (category to into))
}

/** Brings a deleted category back, with the transactions that were in it. */
fun Ledger.withRestored(category: Category): Ledger = copy(deletedCategories = deletedCategories - category)

/**
 * Sorts one transaction into a category, or everything from its shop or person. A [CategoryRule]
 * goes before what is chosen for a shop, so then [tx] itself also keeps the choice.
 */
fun Ledger.withCategory(tx: Tx, category: Category, everywhere: Boolean): Ledger {
    val key = Merchants.key(tx)
    val ruled = CategoryRules.fitting(this, tx, category.isIncome)?.let { current(it.category!!) != category } == true
    // The two kinds are kept apart, so sorting a refund doesn't change the purchases at the same shop.
    if (category.isIncome) {
        // A bill that brought in more than it cost says nothing about others from there.
        return if (everywhere && tx.direction > 0) copy(merchantIncome = merchantIncome + (key to category), txIncome = if (ruled) txIncome + (tx.id to category) else txIncome - tx.id) else copy(txIncome = txIncome + (tx.id to category))
    }
    // A split whose parts fell into one category still decides the category until another one is chosen.
    val whole = Splitting.remove(this, tx.id)
    return if (everywhere) whole.copy(merchantCategory = merchantCategory + (key to category), txCategory = if (ruled) txCategory + (tx.id to category) else txCategory - tx.id) else whole.copy(txCategory = txCategory + (tx.id to category))
}
