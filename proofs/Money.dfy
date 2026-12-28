/** The rules behind Laicai's money calculations, written so that Dafny can prove them for every input.
  * Names follow the Kotlin code they mirror. Amounts are whole cents. */

function Sum(s: seq<int>): int { if |s| == 0 then 0 else s[0] + Sum(s[1..]) }

lemma SumAppend(a: seq<int>, b: seq<int>) ensures Sum(a + b) == Sum(a) + Sum(b) {
  if |a| == 0 { assert a + b == b; } else { assert (a + b)[1..] == a[1..] + b; SumAppend(a[1..], b); }
}
lemma SumUpdate(s: seq<int>, i: nat, v: int) requires i < |s| ensures Sum(s[i := v]) == Sum(s) - s[i] + v {
  if i == 0 { assert s[i := v][1..] == s[1..]; } else { assert s[i := v][1..] == s[1..][i-1 := v]; SumUpdate(s[1..], i - 1, v); }
}
lemma SumBounds(s: seq<int>, lo: int, hi: int) requires forall i | 0 <= i < |s| :: lo <= s[i] <= hi ensures lo * |s| <= Sum(s) <= hi * |s| {
  if |s| > 0 {
    SumBounds(s[1..], lo, hi);
    assert lo * |s| == lo + lo * |s[1..]| && hi * |s| == hi + hi * |s[1..]|;
  } else { assert lo * |s| == 0 == hi * |s|; }
}
lemma Distribute(a: int, b: int, c: int) ensures Times(a + b, c) == Times(a, c) + Times(b, c) && (a + b) * c == a * c + b * c {}
/** Multiplication with a name, which keeps the prover from trying everything it knows about it. */
function Times(a: int, b: int): int { a * b }
lemma WholeAndRest(a: int, b: int) requires b > 0 ensures Times(a / b, b) + a % b == a {}

// ---------- Splitting.divide ----------

/** Splitting.divide: whole parts first, then one cent each for the parts in [order], which is the largest remainders first.
  * Proven: the parts add up to the total exactly, none is negative, and each is less than one cent away from its exact share. */
method Divide(total: int, shares: seq<int>, order: seq<nat>) returns (cents: seq<int>)
  requires total >= 0 && Sum(shares) > 0 && forall i | 0 <= i < |shares| :: shares[i] >= 0
  // sortedByDescending gives every index exactly once.
  requires |order| == |shares| && (forall i | 0 <= i < |order| :: order[i] < |shares|)
  requires forall i, j | 0 <= i < j < |order| :: order[i] != order[j]
  ensures |cents| == |shares| && Sum(cents) == total
  ensures forall i | 0 <= i < |cents| :: cents[i] >= 0
  ensures forall i | 0 <= i < |cents| :: -Sum(shares) < cents[i] * Sum(shares) - shares[i] * total <= Sum(shares)
{
  var sum := Sum(shares);
  var floors := seq(|shares|, i requires 0 <= i < |shares| => shares[i] * total / sum);
  var rests := seq(|shares|, i requires 0 <= i < |shares| => shares[i] * total % sum);
  forall i | 0 <= i < |shares| ensures Times(floors[i], sum) + rests[i] == Times(shares[i], total) { WholeAndRest(shares[i] * total, sum); }
  Parts(total, sum, shares, floors, rests);
  forall i | 0 <= i < |shares| ensures floors[i] >= 0 && floors[i] * sum + rests[i] == shares[i] * total && 0 <= rests[i] < sum {
    assert shares[i] * total >= 0;
  }
  var left := total - Sum(floors);
  SumBounds(rests, 0, sum - 1);
  LeftBounds(left, sum, |shares|, Sum(rests));
  cents := floors;
  var k := 0;
  while k < left
    invariant 0 <= k <= left && |cents| == |floors| && Sum(cents) == Sum(floors) + k
    invariant forall i | 0 <= i < |cents| :: cents[i] == floors[i] || cents[i] == floors[i] + 1
    invariant forall j | k <= j < |order| :: cents[order[j]] == floors[order[j]]
  {
    SumUpdate(cents, order[k], cents[order[k]] + 1);
    cents := cents[order[k] := cents[order[k]] + 1];
    k := k + 1;
  }
  forall i | 0 <= i < |cents| ensures -sum < cents[i] * sum - shares[i] * total <= sum {
    assert floors[i] * sum + rests[i] == shares[i] * total;
    assert (floors[i] + 1) * sum == floors[i] * sum + sum;
  }
}

lemma Parts(total: int, sum: int, shares: seq<int>, floors: seq<int>, rests: seq<int>)
  requires |floors| == |rests| == |shares|
  requires forall i | 0 <= i < |shares| :: Times(floors[i], sum) + rests[i] == Times(shares[i], total)
  ensures Times(Sum(floors), sum) + Sum(rests) == Times(Sum(shares), total)
{
  if |shares| > 0 {
    Parts(total, sum, shares[1..], floors[1..], rests[1..]);
    Distribute(floors[0], Sum(floors[1..]), sum);
    Distribute(shares[0], Sum(shares[1..]), total);
  }
}

lemma LeftBounds(left: int, sum: int, n: int, rests: int)
  requires sum > 0 && left * sum == rests && 0 <= rests <= (sum - 1) * n && n >= 0
  ensures 0 <= left <= n
{
  if left < 0 { assert left * sum <= -sum; }
  if left > n { assert left * sum >= (n + 1) * sum == n * sum + sum; assert (sum - 1) * n == n * sum - n; }
}

// ---------- Merging.merge ----------

datatype Allocation = Allocation(payback: nat, bill: nat, amount: int)

function Given(a: seq<Allocation>, p: nat): int { if |a| == 0 then 0 else (if a[0].payback == p then a[0].amount else 0) + Given(a[1..], p) }
function Taken(a: seq<Allocation>, b: nat): int { if |a| == 0 then 0 else (if a[0].bill == b then a[0].amount else 0) + Taken(a[1..], b) }

lemma GivenAppend(a: seq<Allocation>, x: Allocation, p: nat) ensures Given(a + [x], p) == Given(a, p) + (if x.payback == p then x.amount else 0) {
  if |a| == 0 { assert a + [x] == [x]; } else { assert (a + [x])[1..] == a[1..] + [x]; GivenAppend(a[1..], x, p); }
}
lemma TakenAppend(a: seq<Allocation>, x: Allocation, b: nat) ensures Taken(a + [x], b) == Taken(a, b) + (if x.bill == b then x.amount else 0) {
  if |a| == 0 { assert a + [x] == [x]; } else { assert (a + [x])[1..] == a[1..] + [x]; TakenAppend(a[1..], x, b); }
}

function Min(a: int, b: int): int { if a < b then a else b }

/** Merging.merge without its look-ups: [received] and [cost] are the sizes of the payback and bill rows, [rest] the merges
  * that stay, and [limit] the amount that was typed, or nothing for "as much as fits".
  * Proven: no payback is ever given out twice, every merge is of a positive amount, no more than the typed amount is merged,
  * and without a typed amount no bill gets back more than it cost. */
method Merge(received: seq<int>, cost: seq<int>, rest: seq<Allocation>, limit: int, typed: bool) returns (all: seq<Allocation>)
  requires |cost| > 0 && limit >= 0
  requires forall a | a in rest :: a.amount > 0
  requires forall p | 0 <= p < |received| :: Given(rest, p) <= received[p]
  ensures forall a | a in all :: a.amount > 0
  ensures forall p | 0 <= p < |received| :: Given(all, p) <= received[p]
  ensures !typed ==> forall b | 0 <= b < |cost| :: Taken(all, b) <= cost[b] || Taken(all, b) == Taken(rest, b)
  ensures Amounts(all) - Amounts(rest) <= limit
{
  all := rest;
  var open := limit;
  var p := 0;
  while p < |received|
    invariant 0 <= p <= |received| && open >= 0 && Amounts(all) - Amounts(rest) == limit - open
    invariant forall a | a in all :: a.amount > 0
    invariant forall q | 0 <= q < |received| :: Given(all, q) <= received[q]
    invariant forall b | 0 <= b < |cost| :: Taken(all, b) <= cost[b] || Taken(all, b) == Taken(rest, b)
  {
    var b := 0;
    while b < |cost|
      invariant 0 <= b <= |cost| && open >= 0 && Amounts(all) - Amounts(rest) == limit - open
      invariant forall a | a in all :: a.amount > 0
      invariant forall q | 0 <= q < |received| :: Given(all, q) <= received[q]
      invariant forall c | 0 <= c < |cost| :: Taken(all, c) <= cost[c] || Taken(all, c) == Taken(rest, c)
    {
      var cents := Min(open, Min(received[p] - Given(all, p), cost[b] - Taken(all, b)));
      if cents > 0 { all := Give(all, Allocation(p, b, cents)); open := open - cents; }
      b := b + 1;
    }
    p := p + 1;
  }
  if typed {
    // What is left of the typed amount goes to the first bill, which then got back more than it cost.
    p := 0;
    while p < |received|
      invariant 0 <= p <= |received| && open >= 0 && Amounts(all) - Amounts(rest) == limit - open
      invariant forall a | a in all :: a.amount > 0
      invariant forall q | 0 <= q < |received| :: Given(all, q) <= received[q]
    {
      var cents := Min(open, received[p] - Given(all, p));
      if cents > 0 { all := Give(all, Allocation(p, 0, cents)); open := open - cents; }
      p := p + 1;
    }
  }
}

function Amounts(a: seq<Allocation>): int { if |a| == 0 then 0 else a[0].amount + Amounts(a[1..]) }

method Give(a: seq<Allocation>, x: Allocation) returns (r: seq<Allocation>)
  ensures r == a + [x] && Amounts(r) == Amounts(a) + x.amount
  ensures forall p: nat :: Given(r, p) == Given(a, p) + (if x.payback == p then x.amount else 0)
  ensures forall b: nat :: Taken(r, b) == Taken(a, b) + (if x.bill == b then x.amount else 0)
{
  r := a + [x];
  AmountsAppend(a, x);
  forall p: nat { GivenAppend(a, x, p); }
  forall b: nat { TakenAppend(a, x, b); }
}
lemma AmountsAppend(a: seq<Allocation>, x: Allocation) ensures Amounts(a + [x]) == Amounts(a) + x.amount {
  if |a| == 0 { assert a + [x] == [x]; } else { assert (a + [x])[1..] == a[1..] + [x]; AmountsAppend(a[1..], x); }
}

// ---------- Overview.entry ----------

/** The amount a row shows: a bill with its paybacks taken off, a payback without what was merged. */
function Net(amount: int, id: nat, all: seq<Allocation>): int { if amount < 0 then amount + Taken(all, id) else amount - Given(all, id) }

function Total(rows: seq<int>, all: seq<Allocation>, n: nat): int requires n <= |rows| { if n == 0 then 0 else Total(rows, all, n - 1) + Net(rows[n - 1], n - 1, all) }
function Plain(rows: seq<int>, n: nat): int requires n <= |rows| { if n == 0 then 0 else Plain(rows, n - 1) + rows[n - 1] }

/** Merging only moves money between rows. Whatever is merged, all rows together still add up to what the bank says. */
lemma NothingIsLost(rows: seq<int>, all: seq<Allocation>)
  requires forall a | a in all :: a.payback < |rows| && a.bill < |rows| && rows[a.payback] > 0 && rows[a.bill] < 0
  ensures Total(rows, all, |rows|) == Plain(rows, |rows|)
{
  if |all| == 0 { WithoutMerges(rows, all, |rows|); return; }
  var x := all[0];
  NothingIsLost(rows, all[1..]);
  Moves(rows, all, |rows|);
}
lemma WithoutMerges(rows: seq<int>, all: seq<Allocation>, n: nat) requires n <= |rows| && all == [] ensures Total(rows, all, n) == Plain(rows, n) { if n > 0 { WithoutMerges(rows, all, n - 1); } }
/** One merge adds its amount to the bill and takes the same off the payback. */
lemma Moves(rows: seq<int>, all: seq<Allocation>, n: nat)
  requires n <= |rows| && |all| > 0
  requires all[0].payback < |rows| && all[0].bill < |rows| && rows[all[0].payback] > 0 && rows[all[0].bill] < 0
  ensures Total(rows, all, n) == Total(rows, all[1..], n) + (if all[0].bill < n then all[0].amount else 0) - (if all[0].payback < n then all[0].amount else 0)
{ if n > 0 { Moves(rows, all, n - 1); } }

/** A payback never shows less than nothing, given what Merge guarantees. */
lemma PaybackStaysPositive(amount: int, id: nat, all: seq<Allocation>) requires amount >= 0 && Given(all, id) <= amount ensures Net(amount, id, all) >= 0 {}
