# What is proven, and what is tested

`Money.dfy` holds the rules behind the money calculations, written for [Dafny](https://dafny.org), which checks
the proofs for every possible input and not only for examples. Check them again with Dafny 4.11:

```
dafny verify proofs/Money.dfy
```

| Rule | Proven in `Money.dfy` | Checked on the real code |
|---|---|---|
| Splitting a purchase never loses or adds a cent, no part is negative, and each is within a cent of its exact share | `Divide` | `MoneyLawsTest.dividingNeverLosesACent` |
| A payback is never given out twice or for more than you received | `Merge` | `MoneyLawsTest.mergingOnlyMovesMoney` |
| Without a typed amount, merging never gives a bill more than it cost | `Merge` | `MergeTest` |
| Merging only moves money: all rows together still add up to what the bank says | `NothingIsLost` | `MoneyLawsTest.mergingOnlyMovesMoney` |

Dafny proves the rules as they are written there, not the Kotlin code itself. They follow it step by step, but keeping both
the same is up to whoever changes one of them, which is what the tests in the last column are for. Not proven are
the screens, reading files, the encryption, the bank connections, and Android and the libraries.

Two things the proofs assume: the app only merges rows that aren't money between your own accounts, as its screens do, and
amounts stay below what 64 bits can hold, which is about 92 quadrillion euros.
