# Laicai

A private finance tracker for Android. It shows what you spent this month and what is left of your
monthly limit, and merges
friends' paybacks into the bill they belong to, so a shared dinner shows only your own share.
Any other transactions, such as rent and electricity, can be merged into one as well,
and a rule can repeat such a merge every month. Rules can also be built from conditions in Settings, to merge transactions or to sort them into categories. The Insights tab shows the cards you choose, such as your
average month or what you can still spend per day.

Everything stays on the phone. There is no server of ours, no account and no tracking.

## Three versions

| Version | Internet | How transactions get in |
|---|---|---|
| `offline` | No internet permission at all | CSV files from DKB and PayPal |
| `online` | Only to talk to your Sparkasse and `api.enablebanking.com` | CSV files, plus Sparkassen directly, and DKB and PayPal through [Enable Banking](https://enablebanking.com) |
| `dkb` | Only to talk to `fints.dkb.de` | CSV files, plus a direct DKB connection |

They install over each other and keep your data. In `online`, DKB and PayPal transactions pass through Enable Banking,
a licensed service that is free for your own accounts. You create your own access there, and the app's
settings walk you through it. Its key file is yours alone: never commit it.

Sparkassen (in `online`) and DKB (in `dkb`) are read straight from the phone over FinTS, with nobody in between.
That needs a free [FinTS product registration](https://www.fints.org/de/hersteller/produktregistrierung) for the
app. Put the number into `keystore/fints.properties` as `number=...` before building, and nobody who gets the app
has to know it. Built without it, the app says that connecting doesn't work yet. Never put it into the source code.

## Install on your phone

1. Copy `apk/laicai-offline.apk` to the phone and open it.
2. Android asks whether to allow installs from that app. Allow it once.

## Build it yourself

You need JDK 17 or newer and the Android SDK.

```
./gradlew :core:test :connect:test :fints:test    # all logic tests
./gradlew :app:testOnlineDebugUnitTest   # walks through the screens, pictures in app/build/shots
./gradlew assembleRelease         # all versions, in app/build/outputs/apk
```

The money rules are also proven for every input with Dafny, see [`proofs`](proofs/README.md).

Release builds leave out unused code. What the libraries look up by name is kept in `app/proguard-rules.pro`, so after changing
a library, open a release build once before relying on it.

The signing key lives in `keystore/`, which git ignores. **Back that folder up.** Without it, a
new build can't update the installed app, only replace it after an uninstall, which deletes its data.

## How it is put together

- `core`: reading CSV files, importing without duplicates, PayPal pairing, merging, suggestions,
  categories, the monthly numbers and the backup file. Plain Kotlin with no Android in it.
- `fints`: the direct FinTS connection to Sparkassen and DKB, built on [hbci4j](https://github.com/hbci4j/hbci4java) (LGPL 2.1).
  It can read balances and statements and has no code to send money. `DirectBanks.kt` in `app` runs it, and
  `src/fints` is shared by the two flavors that have it.
- `connect`: reads balances and transactions through Enable Banking and turns them into the same rows a
  file gives. It has no code to send money. `Online.kt` in `app` decides when to read.
- `app`: the screens, encrypted storage and the fingerprint lock. `widget` holds the home screen widgets:
  each is one picture drawn in `WidgetArt.kt`, from the saved ledger, after every change and on the 1st.

The Insights tab is a list of cards (`InsightCard`) that you choose, set up and order yourself. The numbers behind
them are in `Insights.kt`, the drawing in `ui/InsightCards.kt`. As long as you never changed anything, the ledger
stores no list and the tab shows `InsightCard.START`.

Deleting a transaction (`Deleting.kt`) only hides it: its row stays, so that an import doesn't add it again.

The bank's rows are never changed. Merges, categories and pairs are stored next to them, which is
why every one of them can be undone.

Colors and icons of categories are saved as a palette position and an icon name (`CategoryStyle`).
A transaction only stores its category's id. Names, your own categories and deleted ones, each with the
category that took over, are kept in the ledger (`Category.kt`).
A subcategory is a category whose id starts with its parent's (`EATING_OUT/COFFEE`), and the ones for
received money start with `IN_`. Their choices are saved apart from those for spending (`txIncome`).
Category rules (`CategoryRules.kt`) are asked every time and write nothing to the transactions. What you
chose for one transaction goes first, then the highest rule that fits, then what you chose for a shop, and
last the app's own guess (`Categorizer.kt`).
What the app reads from a transaction's text, such as its shop and category, is worked out once and kept with it (`TxText.kt`).
Names on screen come from `Names.kt`: your own for a shop's key, or a tidy version of the bank's. Rules match
either one, and follow when you rename. Choices for a whole shop are listed by `ShopCategories.kt`.
A purchase can be split over several categories (`Splitting.kt`). The parts are saved as shares, so they
still add up when a payback or merge changes the total.
The month's bar and ring are one shape, drawn in `Ring.kt`.

Icons are from [Tabler Icons](https://tabler.io/icons) (MIT), the font is
[Outfit](https://github.com/Outfitio/Outfit-Fonts) (OFL), see `licenses`. The DKB, PayPal and Sparkasse logos
belong to their owners and only mark which account a transaction came through.

Brand logos come from [Simple Icons](https://simpleicons.org) (CC0),
[theSVG](https://github.com/glincker/thesvg) (MIT) and Wikimedia Commons (H&M). Those licenses don't cover the trademarks, which
belong to the brands, so check the rules again before publishing the app. To add a brand, add a line
to `Brands.kt`, a `brand_*.xml` drawing and its line in `BrandLogo.kt`.
