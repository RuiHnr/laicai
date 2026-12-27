package de.laicai.core

import java.text.Normalizer
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap

/**
 * Well-known shops and services whose logo ships with the app. Matching happens on the phone, on
 * the name of the transaction.
 *
 * [phrases] are whole words, lowercase, with umlauts written out ("mueller") and "&" as "und". A
 * `*` at the end also matches longer words. A `?` at the start marks a word that is also a person's
 * name or an everyday word: it only counts when the transaction looks like it came from a shop.
 */
enum class Brand(val label: String, vararg val phrases: String) {
    REWE("REWE", "rewe*"),
    EDEKA("EDEKA", "edeka*", "e center", "e neukauf"),
    /** ALDI without a direction shows as Süd, the two can't be told apart then. */
    ALDI_SUED("ALDI SÜD", "aldi*", "aldi sued", "aldi sud"),
    ALDI_NORD("ALDI Nord", "aldi nord"),
    LIDL("Lidl", "lidl*"),
    NETTO("Netto", "netto"),
    PENNY("PENNY", "penny markt", "?penny"),
    KAUFLAND("Kaufland", "kaufland*"),
    GLOBUS("Globus", "globus markthallen", "globus handels*", "globus sb*", "?globus"),
    DM("dm", "dm drogerie*", "dm fil*", "?dm"),
    ROSSMANN("Rossmann", "dirk rossmann", "rossmann online*", "?rossmann"),
    MUELLER("Müller", "mueller drogerie*", "drogerie mueller", "mueller handels*", "mueller holding", "mueller ltd", "mueller sagt danke"),
    KIK("KiK", "kik textil*", "?kik"),

    MCDONALDS("McDonald's", "mcdonald*", "mc donald*"),
    BURGER_KING("Burger King", "burger king*", "burgerking*"),
    KFC("KFC", "kfc", "kentucky fried chicken"),
    SUBWAY("Subway", "subway"),
    STARBUCKS("Starbucks", "starbucks*"),
    DOMINOS("Domino's", "domino s", "dominos*"),
    FIVE_GUYS("Five Guys", "five guys", "fiveguys"),
    PIZZA_HUT("Pizza Hut", "pizza hut", "pizzahut"),
    WOLT("Wolt", "wolt"),
    UBER_EATS("Uber Eats", "uber eats", "ubereats"),
    HELLOFRESH("HelloFresh", "hellofresh*", "hello fresh"),

    DEUTSCHE_BAHN("Deutsche Bahn", "deutsche bahn", "db vertrieb", "db fernverkehr", "db regio", "db bahn", "bahn de"),
    BVG("BVG", "bvg", "berliner verkehrsbetriebe"),
    UBER("Uber", "uber"),
    BOLT("Bolt", "bolt eu", "bolt operations", "bolt services", "?bolt"),
    OEBB("ÖBB", "oebb*", "obb personenverkehr"),
    SNCF("SNCF", "sncf"),
    ARAL("Aral", "aral"),
    SHELL("Shell", "shell"),
    JET("JET", "jet tank*", "?jet"),
    LUFTHANSA("Lufthansa", "lufthansa*", "deutsche lufthansa"),
    RYANAIR("Ryanair", "ryanair*"),
    EASYJET("easyJet", "easyjet*"),
    BOOKING("Booking.com", "booking com", "booking bv", "booking b v"),
    AIRBNB("Airbnb", "airbnb*"),
    EXPEDIA("Expedia", "expedia*"),
    MARRIOTT("Marriott", "marriott hotel*", "?marriott"),
    HILTON("Hilton", "hilton hotel*", "?hilton"),

    NETFLIX("Netflix", "netflix*"),
    SPOTIFY("Spotify", "spotify*"),
    DISNEY_PLUS("Disney+", "disney plus", "disneyplus*", "disney"),
    YOUTUBE("YouTube", "youtube*", "google youtube*"),
    GOOGLE("Google", "google*"),
    APPLE("Apple", "apple com", "apple store", "apple distribution", "apple retail", "itunes*", "?apple"),
    AUDIBLE("Audible", "audible*"),
    DAZN("DAZN", "dazn*"),
    PRIME_VIDEO("Prime Video", "prime video", "primevideo*", "amazon prime video", "amazon video"),
    SKY("Sky", "sky deutschland", "sky oesterreich", "?sky"),
    RTL("RTL+", "rtl*"),
    CRUNCHYROLL("Crunchyroll", "crunchyroll*"),
    DEEZER("Deezer", "deezer*"),
    TIDAL("TIDAL", "tidal"),
    SOUNDCLOUD("SoundCloud", "soundcloud*"),
    PATREON("Patreon", "patreon*"),
    TWITCH("Twitch", "twitch*"),

    ANTHROPIC("Anthropic", "anthropic*", "claude ai", "claude sub*", "claude pro", "claude max"),
    OPENAI("OpenAI", "openai*", "chatgpt*"),
    PERPLEXITY("Perplexity", "perplexity*"),
    GITHUB("GitHub", "github*"),
    CURSOR("Cursor", "cursor ai", "?cursor"),
    JETBRAINS("JetBrains", "jetbrains*"),
    FIGMA("Figma", "figma*"),
    NOTION("Notion", "notion labs", "?notion"),
    MICROSOFT("Microsoft", "microsoft*", "msft"),
    ADOBE("Adobe", "adobe*"),
    CANVA("Canva", "canva"),
    DROPBOX("Dropbox", "dropbox*"),
    LINKEDIN("LinkedIn", "linkedin*"),
    DISCORD("Discord", "discord*"),
    DUOLINGO("Duolingo", "duolingo*"),
    UDEMY("Udemy", "udemy*"),
    NORDVPN("NordVPN", "nordvpn*", "nord vpn"),
    PROTON("Proton", "proton ag", "proton technologies", "protonmail*", "protonvpn*", "?proton"),
    HETZNER("Hetzner", "hetzner online", "?hetzner"),
    CLOUDFLARE("Cloudflare", "cloudflare*"),
    IONOS("IONOS", "ionos*", "1 und 1 ionos"),
    STRAVA("Strava", "strava"),
    KOMOOT("komoot", "komoot"),
    STEAM("Steam", "steam", "steampowered*", "steamgames*", "valve corporation"),
    PLAYSTATION("PlayStation", "playstation*", "sony interactive"),
    NINTENDO("Nintendo", "nintendo*"),
    XBOX("Xbox", "xbox*", "microsoft xbox"),
    EPIC_GAMES("Epic Games", "epic games", "epicgames*"),
    ROBLOX("Roblox", "roblox*"),

    AMAZON("Amazon", "amazon*", "amzn*"),
    ZALANDO("Zalando", "zalando*"),
    EBAY("eBay", "ebay*"),
    IKEA("IKEA", "ikea*"),
    MEDIAMARKT("MediaMarkt", "mediamarkt*", "media markt*"),
    SATURN("Saturn", "saturn electro*", "saturn online", "?saturn"),
    OTTO("OTTO", "otto versand", "otto payments", "?otto"),
    DECATHLON("Decathlon", "decathlon*"),
    KLEINANZEIGEN("Kleinanzeigen", "kleinanzeigen*", "ebay kleinanzeigen"),
    VINTED("Vinted", "vinted*"),
    ETSY("Etsy", "etsy*"),
    ALIEXPRESS("AliExpress", "aliexpress*"),
    HM("H&M", "h und m", "hennes und mauritz", "hennes mauritz", "hm com"),
    ZARA("Zara", "?zara"),
    UNIQLO("Uniqlo", "uniqlo*"),
    NIKE("Nike", "nike retail", "?nike"),
    ADIDAS("adidas", "adidas*"),
    PUMA("Puma", "puma"),
    NEW_BALANCE("New Balance", "new balance"),
    THE_NORTH_FACE("The North Face", "north face"),
    LEGO("LEGO", "lego"),
    SAMSUNG("Samsung", "samsung*"),

    TELEKOM("Telekom", "telekom", "deutsche telekom"),
    VODAFONE("Vodafone", "vodafone*"),
    O2("O2", "o2", "telefonica germany", "telefonica"),
    EINS_UND_EINS("1&1", "1 und 1", "1und1"),
    DHL("DHL", "dhl"),
    DEUTSCHE_POST("Deutsche Post", "deutsche post"),
    HERMES("Hermes", "hermes germany", "hermes europe", "hermes paket*", "hermes logistik*", "myhermes"),
    DPD("DPD", "dpd"),
    UPS("UPS", "ups", "united parcel service"),
    ALLIANZ("Allianz", "allianz*"),
    AXA("AXA", "axa"),
    KLARNA("Klarna", "klarna*"),
    TICKETMASTER("Ticketmaster", "ticketmaster*"),
    TESLA("Tesla", "tesla"),
    TRADE_REPUBLIC("Trade Republic", "trade republic", "traderepublic"),
    REVOLUT("Revolut", "revolut*"),
    WISE("Wise", "wise payments", "wise europe", "transferwise*", "?wise"),
}

/** The brand to show for this entry. Merged rows only have one when all of them are from it. */
val Entry.brand: Brand? get() = if (kind == EntryKind.TRANSFER) null else txs.map(Brands::of).distinct().singleOrNull()

object Brands {
    private class Phrase(val brand: Brand, val text: String, val shopOnly: Boolean)

    private val phrases = Brand.entries.flatMap { b ->
        b.phrases.map { p ->
            val words = p.removePrefix("?")
            Phrase(b, if (words.endsWith('*')) " " + words.dropLast(1) else " $words ", p.startsWith('?'))
        }
    }

    private val company = setOf("gmbh", "ag", "se", "kg", "co", "ohg", "mbh", "ltd", "inc", "bv", "sarl", "de", "com", "eu", "sagt", "danke", "filiale", "fil", "store", "online", "deutschland", "germany")
    private val card = Regex("kartenzahlung|kartenumsatz|debitkarte|kreditkarte|girocard", RegexOption.IGNORE_CASE)
    private val accents = Regex("\\p{M}+")
    private val separators = Regex("[^a-z0-9]+")

    /** Names repeat and never change, so each is read once. */
    private val known = ConcurrentHashMap<Pair<String, Boolean>, Optional<Brand>>()

    fun of(tx: Tx): Brand? = known.getOrPut(Merchants.displayName(tx) to card.containsMatchIn(tx.purpose)) {
        Optional.ofNullable(find(Merchants.displayName(tx), card.containsMatchIn(tx.purpose)))
    }.orElse(null)

    /** The brand named first wins, and the longer phrase if two start at the same word ("Uber Eats"). */
    fun find(name: String, paidByCard: Boolean = false): Brand? {
        val text = plain(name)
        val shop by lazy {
            val words = text.trim().split(' ')
            paidByCard || words.size == 1 || words.any { it in company || it.all(Char::isDigit) }
        }
        return phrases.mapNotNull { p -> text.indexOf(p.text).takeIf { it >= 0 && (!p.shopOnly || shop) }?.let { p to it } }
            .minWithOrNull(compareBy({ it.second }, { -it.first.text.length }))?.first?.brand
    }

    private fun plain(name: String): String {
        val spelled = name.lowercase().replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss").replace("&", " und ")
        return " " + accents.replace(Normalizer.normalize(spelled, Normalizer.Form.NFD), "").replace(separators, " ").trim() + " "
    }
}
