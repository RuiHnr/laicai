package de.laicai.core

object Categorizer {
    private val rules: List<Pair<Category, List<String>>> = listOf(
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
    private val subRules: List<Pair<Category, List<String>>> = listOf(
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

    private val incomeRules: List<Pair<Category, List<String>>> = listOf(
        Category.SALARY to listOf("gehalt", "lohn", "salary", "bezüge", "besoldung"),
        Category.ALLOWANCE to listOf("taschengeld", "unterhalt", "kindergeld", "bafög", "bafoeg", "allowance", "stipendium"),
        Category.INTEREST to listOf("zinsen", "dividende", "habenzins"),
        Category.MONEY_BACK to listOf("erstattung", "rückerstattung", "rueckerstattung", "steuererstattung", "refund", "rückzahlung", "retoure"),
    )

    /** The category for money received or spent, with a subcategory when the words say which. */
    fun guess(tx: Tx): Category {
        val name = " ${Merchants.displayName(tx).lowercase()} "
        val purpose = " ${tx.purpose.lowercase()} "
        // Money from a shop you'd know from its name is a refund.
        if (tx.amount > 0) return find(incomeRules, purpose) ?: find(incomeRules, name) ?: if (find(rules, name) != null) Category.MONEY_BACK else Category.OTHER_INCOME
        val main = find(rules, name) ?: find(rules, purpose) ?: return Category.OTHER
        val subs = subRules.filter { it.first.parent == main }
        return find(subs, name) ?: find(subs, purpose) ?: main
    }

    private fun find(rules: List<Pair<Category, List<String>>>, text: String) = rules.firstOrNull { (_, words) -> words.any { startsWord(text, it) } }?.first

    private fun startsWord(text: String, word: String): Boolean {
        var i = text.indexOf(word)
        while (i >= 0) {
            if (i == 0 || !text[i - 1].isLetter()) return true
            i = text.indexOf(word, i + 1)
        }
        return false
    }
}
