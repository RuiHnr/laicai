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

    fun guess(tx: Tx): Category {
        val name = " ${Merchants.displayName(tx).lowercase()} "
        rules.firstOrNull { (_, words) -> words.any { startsWord(name, it) } }?.let { return it.first }
        val purpose = " ${tx.purpose.lowercase()} "
        return rules.firstOrNull { (_, words) -> words.any { startsWord(purpose, it) } }?.first ?: Category.OTHER
    }

    private fun startsWord(text: String, word: String): Boolean {
        var i = text.indexOf(word)
        while (i >= 0) {
            if (i == 0 || !text[i - 1].isLetter()) return true
            i = text.indexOf(word, i + 1)
        }
        return false
    }
}
