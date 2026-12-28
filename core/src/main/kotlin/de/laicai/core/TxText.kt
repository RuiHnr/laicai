package de.laicai.core

import java.util.concurrent.ConcurrentHashMap

/**
 * What the app reads from the names and purpose on a transaction. That is the slow part, and the text never
 * changes, so each answer is worked out once, when it is first needed. See [Tx.text].
 */
internal class TxText private constructor(private val tx: Tx) {
    val shop = ShopText.of(Merchants.readName(tx), Brands.isCard(tx.purpose))
    val guess: Category by once { Categorizer.read(tx, shop) }
    val isPayPal: Boolean by once { "paypal" in tx.name.lowercase() || "paypal" in tx.purpose.lowercase() }
    /** Of the bank's name, and not the one the app shows. */
    val bankWords: Set<String> by once { Merchants.words(tx.name).toSet() }
    val purposeWords: Set<String> by once { Merchants.words(tx.purpose).toSet() }

    companion object {
        /** Reading the saved file again, as the widgets do, finds the same answers. */
        private val known = ConcurrentHashMap<Tx, TxText>()
        fun of(tx: Tx): TxText = known.getOrPut(tx) { TxText(tx) }
    }
}

/** The part that only depends on the shop or person, whose name repeats with every purchase. */
internal class ShopText private constructor(/** See [Merchants.displayName]. */ val name: String, byCard: Boolean) {
    val words: List<String> by once { Merchants.nameWords(name) }
    /** See [Merchants.key]. */
    val key: String by once { words.take(2).joinToString(" ").ifEmpty { name.lowercase() } }
    val brand: Brand? by once { Brands.find(name, byCard) }
    /** See [Merchants.cleanName]. */
    val title: String by once { Merchants.readTitle(name, brand?.label) }
    /** What the [Categorizer] finds in the name alone. */
    val income: Category? by once { Categorizer.incomeIn(name) }
    val spending: Category? by once { Categorizer.spendingIn(name) }

    companion object {
        private val known = ConcurrentHashMap<Pair<String, Boolean>, ShopText>()
        fun of(name: String, byCard: Boolean): ShopText = known.getOrPut(name to byCard) { ShopText(name, byCard) }
    }
}

private fun <T> once(read: () -> T) = lazy(LazyThreadSafetyMode.PUBLICATION, read)
