package de.laicai.app.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import de.laicai.app.R
import de.laicai.core.Brand

/** A brand's logo as a tile in the shape of [Badge]. The thin line keeps white tiles visible on white. */
@Composable
fun BrandLogo(brand: Brand, modifier: Modifier = Modifier, size: Dp = 44.dp, label: String? = brand.label) {
    val shape = RoundedCornerShape(size * 0.32f)
    Image(painterResource(brand.logo), label, modifier.size(size).clip(shape).border(1.dp, MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f), shape))
}

/** A brand's logo with the usual badge small in its corner, so the category stays visible. */
@Composable
fun BrandBadge(brand: Brand, size: Dp = 44.dp, corner: @Composable (Dp) -> Unit) = Box(Modifier.size(size)) {
    BrandLogo(brand, size = size)
    val small = size * 0.41f
    Box(
        Modifier.align(Alignment.BottomEnd).offset(size * 0.15f, size * 0.15f)
            .background(MaterialTheme.colorScheme.background, RoundedCornerShape(small * 0.42f)).padding(2.dp),
    ) { corner(small) }
}

/**
 * Drawn from Simple Icons and theSVG, see `licenses`. The logos belong to their owners. No `else`
 * here, so a new brand without a logo doesn't compile.
 */
@get:DrawableRes
private val Brand.logo: Int
    get() = when (this) {
        Brand.REWE -> R.drawable.brand_rewe
        Brand.EDEKA -> R.drawable.brand_edeka
        Brand.ALDI_SUED -> R.drawable.brand_aldi_sued
        Brand.ALDI_NORD -> R.drawable.brand_aldi_nord
        Brand.LIDL -> R.drawable.brand_lidl
        Brand.NETTO -> R.drawable.brand_netto
        Brand.PENNY -> R.drawable.brand_penny
        Brand.KAUFLAND -> R.drawable.brand_kaufland
        Brand.GLOBUS -> R.drawable.brand_globus
        Brand.DM -> R.drawable.brand_dm
        Brand.ROSSMANN -> R.drawable.brand_rossmann
        Brand.MUELLER -> R.drawable.brand_mueller
        Brand.KIK -> R.drawable.brand_kik
        Brand.MCDONALDS -> R.drawable.brand_mcdonalds
        Brand.BURGER_KING -> R.drawable.brand_burger_king
        Brand.KFC -> R.drawable.brand_kfc
        Brand.SUBWAY -> R.drawable.brand_subway
        Brand.STARBUCKS -> R.drawable.brand_starbucks
        Brand.DOMINOS -> R.drawable.brand_dominos
        Brand.FIVE_GUYS -> R.drawable.brand_five_guys
        Brand.PIZZA_HUT -> R.drawable.brand_pizza_hut
        Brand.WOLT -> R.drawable.brand_wolt
        Brand.UBER_EATS -> R.drawable.brand_uber_eats
        Brand.HELLOFRESH -> R.drawable.brand_hellofresh
        Brand.DEUTSCHE_BAHN -> R.drawable.brand_deutsche_bahn
        Brand.BVG -> R.drawable.brand_bvg
        Brand.UBER -> R.drawable.brand_uber
        Brand.BOLT -> R.drawable.brand_bolt
        Brand.OEBB -> R.drawable.brand_oebb
        Brand.SNCF -> R.drawable.brand_sncf
        Brand.ARAL -> R.drawable.brand_aral
        Brand.SHELL -> R.drawable.brand_shell
        Brand.JET -> R.drawable.brand_jet
        Brand.LUFTHANSA -> R.drawable.brand_lufthansa
        Brand.RYANAIR -> R.drawable.brand_ryanair
        Brand.EASYJET -> R.drawable.brand_easyjet
        Brand.BOOKING -> R.drawable.brand_booking
        Brand.AIRBNB -> R.drawable.brand_airbnb
        Brand.EXPEDIA -> R.drawable.brand_expedia
        Brand.MARRIOTT -> R.drawable.brand_marriott
        Brand.HILTON -> R.drawable.brand_hilton
        Brand.NETFLIX -> R.drawable.brand_netflix
        Brand.SPOTIFY -> R.drawable.brand_spotify
        Brand.DISNEY_PLUS -> R.drawable.brand_disney_plus
        Brand.YOUTUBE -> R.drawable.brand_youtube
        Brand.GOOGLE -> R.drawable.brand_google
        Brand.APPLE -> R.drawable.brand_apple
        Brand.AUDIBLE -> R.drawable.brand_audible
        Brand.DAZN -> R.drawable.brand_dazn
        Brand.PRIME_VIDEO -> R.drawable.brand_prime_video
        Brand.SKY -> R.drawable.brand_sky
        Brand.RTL -> R.drawable.brand_rtl
        Brand.CRUNCHYROLL -> R.drawable.brand_crunchyroll
        Brand.DEEZER -> R.drawable.brand_deezer
        Brand.TIDAL -> R.drawable.brand_tidal
        Brand.SOUNDCLOUD -> R.drawable.brand_soundcloud
        Brand.PATREON -> R.drawable.brand_patreon
        Brand.TWITCH -> R.drawable.brand_twitch
        Brand.ANTHROPIC -> R.drawable.brand_anthropic
        Brand.OPENAI -> R.drawable.brand_openai
        Brand.PERPLEXITY -> R.drawable.brand_perplexity
        Brand.GITHUB -> R.drawable.brand_github
        Brand.CURSOR -> R.drawable.brand_cursor
        Brand.JETBRAINS -> R.drawable.brand_jetbrains
        Brand.FIGMA -> R.drawable.brand_figma
        Brand.NOTION -> R.drawable.brand_notion
        Brand.MICROSOFT -> R.drawable.brand_microsoft
        Brand.ADOBE -> R.drawable.brand_adobe
        Brand.CANVA -> R.drawable.brand_canva
        Brand.DROPBOX -> R.drawable.brand_dropbox
        Brand.LINKEDIN -> R.drawable.brand_linkedin
        Brand.DISCORD -> R.drawable.brand_discord
        Brand.DUOLINGO -> R.drawable.brand_duolingo
        Brand.UDEMY -> R.drawable.brand_udemy
        Brand.NORDVPN -> R.drawable.brand_nordvpn
        Brand.PROTON -> R.drawable.brand_proton
        Brand.HETZNER -> R.drawable.brand_hetzner
        Brand.CLOUDFLARE -> R.drawable.brand_cloudflare
        Brand.IONOS -> R.drawable.brand_ionos
        Brand.STRAVA -> R.drawable.brand_strava
        Brand.KOMOOT -> R.drawable.brand_komoot
        Brand.STEAM -> R.drawable.brand_steam
        Brand.PLAYSTATION -> R.drawable.brand_playstation
        Brand.NINTENDO -> R.drawable.brand_nintendo
        Brand.XBOX -> R.drawable.brand_xbox
        Brand.EPIC_GAMES -> R.drawable.brand_epic_games
        Brand.ROBLOX -> R.drawable.brand_roblox
        Brand.AMAZON -> R.drawable.brand_amazon
        Brand.ZALANDO -> R.drawable.brand_zalando
        Brand.EBAY -> R.drawable.brand_ebay
        Brand.IKEA -> R.drawable.brand_ikea
        Brand.MEDIAMARKT -> R.drawable.brand_mediamarkt
        Brand.SATURN -> R.drawable.brand_saturn
        Brand.OTTO -> R.drawable.brand_otto
        Brand.DECATHLON -> R.drawable.brand_decathlon
        Brand.KLEINANZEIGEN -> R.drawable.brand_kleinanzeigen
        Brand.VINTED -> R.drawable.brand_vinted
        Brand.ETSY -> R.drawable.brand_etsy
        Brand.ALIEXPRESS -> R.drawable.brand_aliexpress
        Brand.HM -> R.drawable.brand_hm
        Brand.ZARA -> R.drawable.brand_zara
        Brand.UNIQLO -> R.drawable.brand_uniqlo
        Brand.NIKE -> R.drawable.brand_nike
        Brand.ADIDAS -> R.drawable.brand_adidas
        Brand.PUMA -> R.drawable.brand_puma
        Brand.NEW_BALANCE -> R.drawable.brand_new_balance
        Brand.THE_NORTH_FACE -> R.drawable.brand_the_north_face
        Brand.LEGO -> R.drawable.brand_lego
        Brand.SAMSUNG -> R.drawable.brand_samsung
        Brand.TELEKOM -> R.drawable.brand_telekom
        Brand.VODAFONE -> R.drawable.brand_vodafone
        Brand.O2 -> R.drawable.brand_o2
        Brand.EINS_UND_EINS -> R.drawable.brand_eins_und_eins
        Brand.DHL -> R.drawable.brand_dhl
        Brand.DEUTSCHE_POST -> R.drawable.brand_deutsche_post
        Brand.HERMES -> R.drawable.brand_hermes
        Brand.DPD -> R.drawable.brand_dpd
        Brand.UPS -> R.drawable.brand_ups
        Brand.ALLIANZ -> R.drawable.brand_allianz
        Brand.AXA -> R.drawable.brand_axa
        Brand.KLARNA -> R.drawable.brand_klarna
        Brand.TICKETMASTER -> R.drawable.brand_ticketmaster
        Brand.TESLA -> R.drawable.brand_tesla
        Brand.TRADE_REPUBLIC -> R.drawable.brand_trade_republic
        Brand.REVOLUT -> R.drawable.brand_revolut
        Brand.WISE -> R.drawable.brand_wise
    }
