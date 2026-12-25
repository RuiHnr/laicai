# Laicai

A private finance tracker for Android. It shows what is left of your monthly limit, and merges
friends' paybacks into the bill they belong to, so a shared dinner shows only your own share.

Everything stays on the phone. There is no server, no account and no tracking.

## Two versions

| Version | Internet | How transactions get in |
|---|---|---|
| `offline` | No internet permission at all | CSV files from DKB and PayPal |
| `dkb` | Only to talk to `fints.dkb.de` | CSV files, plus a direct DKB connection |

They install over each other and keep your data. The DKB connection needs a FinTS product
registration number, which you enter in the app. Never put that number into the source code.

## Install on your phone

1. Copy `apk/laicai-offline.apk` to the phone and open it.
2. Android asks whether to allow installs from that app. Allow it once.

## Build it yourself

You need JDK 17 or newer and the Android SDK.

```
./gradlew :core:test :fints:test    # all logic tests
./gradlew assembleRelease         # both versions, in app/build/outputs/apk
```

The signing key lives in `keystore/`, which git ignores. **Back that folder up.** Without it, a
new build can't update the installed app, only replace it after an uninstall, which deletes its data.

## How it is put together

- `core`: reading CSV files, importing without duplicates, PayPal pairing, merging, suggestions,
  categories, the monthly numbers and the backup file. Plain Kotlin with no Android in it.
- `fints`: the DKB connection, built on [hbci4j](https://github.com/hbci4j/hbci4java) (LGPL 2.1).
  It can read balances and statements and has no code to send money.
- `app`: the screens, encrypted storage and the fingerprint lock.

The bank's rows are never changed. Merges, categories and pairs are stored next to them, which is
why every one of them can be undone.
