# The TrafficPolicy little language and the 11 rules

A *little language* (domain-specific language) is a small notation for one narrow job. Ours describes **when** the traffic
agent should act and **what** it should do. Rule text is *data*: the program reads it, turns it into objects (the AST) and
executes it, so rules can be changed without touching Java code.

## Syntax

```
rule <Name> when <condition> then <action> [, <action> ...] ;
```

Comments start with `//` and run to the end of the line. Layout and line breaks do not matter.

### Conditions

| Form | Meaning |
|---|---|
| `queue(A1) > 20` | total cars waiting at A1 compared with a number. Operators: `>  <  >=  <=  ==  !=` |
| `speed(A3) < 10.5` | average speed in km/h (decimals allowed) |
| `silence(B2) > 30` | seconds since B2's sensor was last heard from |
| `queue(A1) > 20 for 3 readings` | the comparison held for each of the newest 3 readings (N from 1 to 10); false while fewer than N readings exist |
| `emergency(A1)`, `accident(B1)`, `pedestrian(A2)` | the flag is set in the newest reading of that intersection |
| `time between 07:00 and 09:30` | local time is in `[07:00, 09:30)`: start inclusive, end exclusive. If the start is later than the end the window wraps past midnight (`23:00` to `05:00`) |
| `not C`, `C1 and C2`, `C1 or C2`, `( C )` | combinations. Precedence: `not` binds tightest, then `and`, then `or` |

### Actions

| Action | Effect |
|---|---|
| `extendGreen(A1, 15)` / `shortenGreen(A1, 10)` | change green time by whole seconds; always clamped to 10-90 s by `Intersection` |
| `clearRoute(A1, B3)` | give +30 s green to every intersection on the shortest route that avoids accident sites (uses the recursive route search) |
| `reroute(A1, B3)` | advise a detour avoiding accident sites (information only, no state change) |
| `markDegraded(B2)` | mark the intersection degraded (sensor silent); it recovers when a new reading arrives |
| `useCycle(A1, long)` | switch signal cycle: `short`, `normal` or `long` |
| `addWalkPhase(A2)` | add a pedestrian phase |
| `flashingYellow(B3)` / `resume(B3)` | enter / leave flashing-yellow mode |
| `alert("text")` | raise an operator alert |

## The 11 rules (rules/traffic.rules)

| # | Rule | In plain English | Kind of rule |
|---|---|---|---|
| 1 | `HeavyQueue` | If more than 20 cars have been waiting at A1 for 3 readings in a row, add 15 s of green | threshold + duration |
| 2 | `LightQueue` | If fewer than 5 cars have waited at A1 for 5 readings in a row, take 10 s of green back | threshold + duration |
| 3 | `Ambulance` | If an emergency vehicle approaches A1, give priority along the shortest clear route to B3 (the hospital junction) | event; recursive routing |
| 4 | `SensorLost` | If B2 has been silent for more than 30 s, mark it degraded | absence of data |
| 5 | `Accident` | If B1 reports an accident, advise a detour from A1 to B3 around it and raise an alert | event, two actions; recursive routing |
| 6 | `Gridlock` | If A3's speed is under 10 km/h **and** more than 15 cars wait, raise a congestion alert | compound condition |
| 7 | `RushHour` | Between 07:00 and 09:30, A1 runs the long cycle | time window |
| 8 | `Pedestrian` | If a pedestrian requests to cross at A2, add a walk phase | event |
| 9 | `NightMode` | Between 23:00 and 05:00, if fewer than 3 cars wait at B3, flash yellow | time window that wraps midnight + condition |
| 10 | `Spillover` | If A1 is jammed (over 25) while its neighbour B1 is quiet (under 10), add 10 s of green at A1 | cross-intersection |
| 11 | `WakeUp` | Between 05:00 and 23:00, B3 returns to normal operation | counterpart of rule 9 |

The assignment asks for at least 10 rules; rule 11 exists so that rule 9 can be undone.

## Semantics (the decisions we made and wrote down)

1. **All matching rules fire**, in the order they appear in the file. Conflicts are resolved by the data type, not by rule
   priority: `Intersection` clamps green time into its legal range, so `HeavyQueue` and `Spillover` may both extend A1 and the
   result can never leave 10-90 s.
2. **Level-triggered.** While a condition stays true, every evaluation fires the rule again. Commands are therefore safe to
   repeat (clamped or idempotent). The log marks repeats that changed nothing with `(no change)`.
3. **Event time.** The clock in "time between" and "silence" is the timestamp of the event being processed, interpreted in the
   `Asia/Karachi` zone. The computer's clock is never read.
4. **When a rule is evaluated.** A *data-driven* rule (no time window, no silence) is checked when a reading arrives for an
   intersection it reads. A *time-driven* rule (time window or silence) is checked on each clock tick.
5. **Rule ownership.** Each rule belongs to the zone of its *home* intersection: the alphabetically first intersection its
   condition reads or, if the condition names none, the first intersection named by its actions. Only that zone's worker
   evaluates the rule. A rule may read intersections of another zone and then sees their newest reading as processed so far
   (it can lag by one instant).
6. **Bad rules are skipped, not fatal.** Syntax errors, unknown intersections, duplicate names, `for 0 readings`,
   `for 11 readings` (only 10 readings are remembered), `silence ... for N readings`, non-whole seconds, empty time windows and
   invalid clock times are reported with a line number; every other rule still loads.

## Why a little language for this? (the Assignment 2 question)

*Benefits we get:* a rule is one readable line instead of dozens of lines of Java; operators can change rules without
recompiling; every rule is checked when it loads (unknown intersection, impossible duration) rather than failing at 3 a.m.

*Trade-offs we accepted:* a grammar, a visitor and an evaluator had to be built and tested; operators must learn the notation;
there is a risk of *language creep*. We resisted it on purpose: there are no variables, loops, functions or arithmetic, and each
grammar feature exists because one of the 11 rules needs it.

*When it is the right tool:* many similar, declarative rules that change more often than the program. *When it would not be:*
a one-off calculation, or logic that needs general computation. Then plain Java (or a library) is better.
