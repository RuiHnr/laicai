package de.laicai.core

object Categorizer {
    private val rules = WordList(
        Category.GROCERIES to listOf(
            "rewe", "edeka", "aldi", "lidl", "netto", "penny", "kaufland", "dm drogerie", "dm fil", "dm-",
            "rossmann", "alnatura", "denns", "tegut", "norma", "globus", "hit markt", "bäckerei", "baeckerei", "metzgerei",
        ),
        Category.EATING_OUT to listOf(
            "restaurant", "pizz", "burger", "mcdonald", "subway", "lieferando", "wolt", "uber eats", "ubereats",
            "starbucks", "café", "cafe", "bistro", "sushi", "döner", "doener", "kebab", "gasthaus", "gasthof",
            "trattoria", "ristorante", "osteria", "brauhaus", "biergarten", "imbiss", "ramen", "vapiano", "l'osteria",
            "mensa", "kantine", "canteen", "coffee", "kaffee", "espresso", "eiscafé", "eisdiele",
        ),
        Category.SUBSCRIPTIONS to listOf(
            "netflix", "spotify", "disney", "youtube", "google one", "icloud", "apple.com/bill", "audible", "dazn",
            "patreon", "adobe", "openai", "anthropic", "telekom", "vodafone", "telefonica", "o2 ", "1&1", "congstar",
            "fitnessstudio", "mcfit", "urban sports", "rundfunk",
        ),
        Category.TRANSPORT to listOf(
            "deutsche bahn", "db vertrieb", "db fernverkehr", "bvg", "mvg", "hvv", "kvb", "rmv", "vrr", "flixbus",
            "flixtrain", "uber", "bolt", "freenow", "free now", "miles mobility", "share now", "tier mobility", "lime",
            "aral", "shell", "esso", "total energies", "jet tankstelle", "tankstelle", "parkhaus", "deutschlandticket",
        ),
        Category.TRAVEL to listOf(
            "lufthansa", "ryanair", "easyjet", "eurowings", "booking.com", "airbnb", "hotel", "hostel", "expedia",
        ),
        Category.INSURANCE to listOf(
            "versicherung", "allianz", "huk", "ergo ", "devk", "haftpflicht",
        ),
        Category.HOUSING to listOf(
            "miete", "hausverwaltung", "wohnungsbau", "immobilien", "stadtwerke", "vattenfall", "e.on", "eon ",
            "enbw", "strom", "nebenkosten", "vonovia",
        ),
        Category.HEALTH to listOf(
            "apotheke", "arztpraxis", "zahnarzt", "praxis", "krankenhaus", "optik", "fielmann",
        ),
        Category.LEISURE to listOf(
            "kino", "cinema", "cinestar", "cinemaxx", "uci ", "eventim", "theater", "museum", "steam", "playstation",
            "nintendo", "kletter", "bowling", "schwimmbad", "ticketmaster",
        ),
        Category.CASH to listOf("bargeld", "geldautomat", "atm ", "auszahlung"),
        Category.SHOPPING to listOf(
            "amazon", "amzn", "zalando", "ebay", "ikea", "media markt", "mediamarkt", "saturn", "h&m", "otto ",
            "decathlon", "thalia", "kleinanzeigen", "vinted", "etsy", "obi ", "bauhaus", "hornbach", "tk maxx",
        ),
    )

    /** What tells the subcategories of the category above apart. Without a match, the main category is enough. */
    private val subRules = WordList(
        Category.DRUGSTORE to listOf("dm drogerie", "dm fil", "dm-", "rossmann"),
        Category.BAKERY to listOf("bäckerei", "baeckerei"),
        Category.SUPERMARKET to listOf(
            "rewe", "edeka", "aldi", "lidl", "netto", "penny", "kaufland", "alnatura", "denns", "tegut", "norma", "globus", "hit markt",
        ),
        Category.CANTEEN to listOf("mensa", "kantine", "canteen"),
        Category.COFFEE to listOf("starbucks", "café", "cafe", "coffee", "kaffee", "espresso", "eiscafé", "eisdiele"),
        Category.TAKEAWAY to listOf(
            "mcdonald", "burger king", "subway", "lieferando", "wolt", "uber eats", "ubereats", "imbiss", "döner", "doener", "kebab",
        ),
        Category.DRINKS to listOf("biergarten"),
        Category.RESTAURANT to listOf(
            "restaurant", "pizz", "burger", "bistro", "sushi", "gasthaus", "gasthof", "trattoria", "ristorante", "osteria",
            "brauhaus", "ramen", "vapiano", "l'osteria",
        ),
        Category.STREAMING to listOf("netflix", "spotify", "disney", "youtube", "audible", "dazn"),
        Category.PHONE to listOf("telekom", "vodafone", "telefonica", "o2 ", "1&1", "congstar"),
        Category.SOFTWARE to listOf("google one", "icloud", "adobe", "openai", "anthropic"),
        Category.FUEL to listOf("aral", "shell", "esso", "total energies", "jet tankstelle", "tankstelle", "parkhaus"),
        Category.TAXI to listOf("uber", "bolt", "freenow", "free now", "miles mobility", "share now", "tier mobility", "lime"),
        Category.PUBLIC_TRANSPORT to listOf(
            "deutsche bahn", "db vertrieb", "db fernverkehr", "bvg", "mvg", "hvv", "kvb", "rmv", "vrr", "flixbus", "flixtrain", "deutschlandticket",
        ),
        Category.FLIGHTS to listOf("lufthansa", "ryanair", "easyjet", "eurowings"),
        Category.STAYS to listOf("booking.com", "airbnb", "hotel", "hostel"),
        Category.ENERGY to listOf("stadtwerke", "vattenfall", "e.on", "eon ", "enbw", "strom"),
        Category.RENT to listOf("miete", "hausverwaltung", "wohnungsbau", "immobilien", "vonovia"),
        Category.PHARMACY to listOf("apotheke"),
        Category.DOCTOR to listOf("arztpraxis", "zahnarzt", "praxis", "krankenhaus"),
        Category.EVENTS to listOf("kino", "cinema", "cinestar", "cinemaxx", "uci ", "eventim", "theater", "museum", "ticketmaster"),
        Category.GAMES to listOf("steam", "playstation", "nintendo"),
        Category.SPORTS to listOf("kletter", "bowling", "schwimmbad"),
        Category.CLOTHES to listOf("zalando", "h&m", "tk maxx", "vinted"),
        Category.ELECTRONICS to listOf("media markt", "mediamarkt", "saturn"),
        Category.HOME to listOf("ikea", "obi ", "bauhaus", "hornbach"),
    )

    private val incomeRules = WordList(
        Category.SALARY to listOf("gehalt", "lohn", "salary", "bezüge", "besoldung"),
        Category.ALLOWANCE to listOf("taschengeld", "unterhalt", "kindergeld", "bafög", "bafoeg", "allowance", "stipendium"),
        Category.INTEREST to listOf("zinsen", "dividende", "habenzins"),
        Category.MONEY_BACK to listOf("erstattung", "rückerstattung", "rueckerstattung", "steuererstattung", "refund", "rückzahlung", "retoure"),
    )

    /** The category for money received or spent, with a subcategory when the words say which. */
    fun guess(tx: Tx): Category = tx.text.guess

    internal fun read(tx: Tx, shop: ShopText): Category {
        val purpose = padded(tx.purpose)
        // Money from a shop you'd know from its name is a refund.
        if (tx.direction > 0) return incomeRules.find(purpose) ?: shop.income ?: if (shop.spending != null) Category.MONEY_BACK else Category.OTHER_INCOME
        val main = shop.spending ?: rules.find(purpose) ?: return Category.OTHER
        val isPart = { c: Category -> c.parent == main }
        return subRules.find(padded(shop.name), isPart) ?: subRules.find(purpose, isPart) ?: main
    }

    internal fun incomeIn(name: String) = incomeRules.find(padded(name))
    internal fun spendingIn(name: String) = rules.find(padded(name))
    private fun padded(text: String) = " ${text.lowercase()} "
}

/** Finds which category's words a text has. A word also counts at the start of a longer one. The first category that fits wins. */
private class WordList(vararg categories: Pair<Category, List<String>>) {
    private class Word(val text: String, val category: Category, val place: Int)

    private val byLetter: Map<Char, List<Word>> = categories.flatMapIndexed { i, (c, words) -> words.map { Word(it, c, i) } }.groupBy { it.text[0] }

    fun find(text: String, belongs: (Category) -> Boolean = { true }): Category? {
        var best: Word? = null
        for (i in text.indices) {
            if (i > 0 && text[i - 1].isLetter()) continue
            for (w in byLetter[text[i]] ?: continue) if (w.place < (best?.place ?: Int.MAX_VALUE) && belongs(w.category) && text.startsWith(w.text, i)) best = w
        }
        return best?.category
    }
}
