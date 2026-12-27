package de.laicai.core

import kotlinx.serialization.Serializable

/**
 * How a category looks. [color] is a position in the app's palette, so each color can have a light
 * and a dark shade, and [icon] is the name of one of the app's icons.
 */
@Serializable
data class CategoryStyle(val color: Int, val icon: String) {
    companion object {
        const val COLORS = 30

        /** Colors no built-in category starts with, offered first to new categories. */
        val FRESH = listOf(20, 29, 13, 17, 23, 21, 25, 12, 18, 24, 15, 27, 14, 28, 16, 26, 19, 22)

        val defaults: Map<Category, CategoryStyle> = mapOf(
            Category.GROCERIES to CategoryStyle(0, "shopping-cart"),
            Category.EATING_OUT to CategoryStyle(7, "tools-kitchen-2"),
            Category.TRANSPORT to CategoryStyle(8, "train"),
            Category.HOUSING to CategoryStyle(4, "home"),
            Category.SHOPPING to CategoryStyle(3, "shopping-bag"),
            Category.LEISURE to CategoryStyle(6, "ticket"),
            Category.SUBSCRIPTIONS to CategoryStyle(5, "repeat"),
            Category.HEALTH to CategoryStyle(1, "heart"),
            Category.INSURANCE to CategoryStyle(10, "shield-check"),
            Category.TRAVEL to CategoryStyle(9, "plane"),
            Category.CASH to CategoryStyle(2, "cash"),
            Category.OTHER to CategoryStyle(11, "dots"),
            Category.SALARY to CategoryStyle(8, "briefcase"),
            Category.ALLOWANCE to CategoryStyle(7, "pig-money"),
            Category.MONEY_BACK to CategoryStyle(0, "arrow-down-left"),
            Category.INCOME_GIFTS to CategoryStyle(6, "gift"),
            Category.INTEREST to CategoryStyle(9, "building-bank"),
            Category.OTHER_INCOME to CategoryStyle(16, "coins"),
        )

        /** Subcategories only have an icon of their own. The color is their parent's. */
        val subIcons: Map<Category, String> = mapOf(
            Category.SUPERMARKET to "basket", Category.BAKERY to "bread", Category.DRUGSTORE to "bottle",
            Category.RESTAURANT to "pizza", Category.CANTEEN to "meat", Category.COFFEE to "coffee", Category.DRINKS to "beer", Category.TAKEAWAY to "burger",
            Category.PUBLIC_TRANSPORT to "bus", Category.TAXI to "car", Category.FUEL to "gas-station",
            Category.RENT to "key", Category.ENERGY to "bolt",
            Category.CLOTHES to "shirt", Category.ELECTRONICS to "device-mobile", Category.HOME to "sofa",
            Category.EVENTS to "movie", Category.GAMES to "device-gamepad-2", Category.SPORTS to "barbell",
            Category.STREAMING to "device-tv", Category.PHONE to "wifi", Category.SOFTWARE to "cloud",
            Category.PHARMACY to "pill", Category.DOCTOR to "stethoscope",
            Category.FLIGHTS to "plane", Category.STAYS to "tent",
        )
    }
}

fun Ledger.styleOf(category: Category): CategoryStyle {
    val parent = category.parent ?: return categoryStyles[category] ?: CategoryStyle.defaults[category] ?: CategoryStyle(11, "tag")
    return CategoryStyle(styleOf(parent).color, categoryStyles[category]?.icon ?: CategoryStyle.subIcons[category] ?: "tag")
}

/** The look the app gave a category, or null for your own. */
fun Ledger.originalStyleOf(category: Category): CategoryStyle? =
    CategoryStyle.defaults[category] ?: CategoryStyle.subIcons[category]?.let { CategoryStyle(styleOf(category).color, it) }

/** Choosing the default again removes the entry, so later changes to the defaults still arrive. */
fun Ledger.withStyle(category: Category, style: CategoryStyle): Ledger {
    require(style.color in 0 until CategoryStyle.COLORS) { "Not a color of the palette" }
    return copy(
        categoryStyles = if (style == originalStyleOf(category)) categoryStyles - category else categoryStyles + (category to style),
    )
}
