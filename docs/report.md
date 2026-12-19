# SmartTraffic Agent: design report

**Domain:** Smart Cities & Transport (dynamic traffic management).
**One-sentence summary:** an agent ingests simulated traffic telemetry, evaluates operator-written rules in a custom little language, and
issues signal-control commands, using one worker thread per zone of the city.

## 1. System overview

```
policy text --> PolicyParser (ANTLR lexer/parser + visitor) --> AST (Rule, Expr, Command)
                                                                      |
telemetry (CSV scenario) --> Agent --> ZoneAgentWorker threads --> RuleEngine --> SystemGrid (Intersections)
                                                                              \--> EventJournal (EventLog entries)
```

* City: six intersections A1-A3, B1-B3 on a 2x3 road grid; two zones (ZoneA = A-row, ZoneB = B-row).
* Telemetry per reading: lane queues, average speed, emergency / accident / pedestrian flags, timestamp.
* The agent loop: **sense** (a reading arrives and is stored), **decide** (rules that could have changed are evaluated), **act**
  (the commands of the matching rules are applied and logged).
* Everything is deterministic and repeatable because the agent uses **event time** (the timestamps of the data), never the wall clock.

## 2. Concept mapping and reasoning

| Course concept | Where in the code | Why we did it this way |
|---|---|---|
| UML & architecture | `docs/uml.md` | One diagram per package, plus a sequence diagram of a reading travelling through the system |
| Defensive contracts | Javadoc on every public method (`Requires:` / `Effects:`, `@param`, `@return`, `@throws`) | Contracts state what is true before and after in declarative terms ("green becomes min(old + seconds, MAX_GREEN)") rather than describing steps |
| Immutability & defensive copying | `TelemetryRecord`, `Command` (records), `EventLog`, `RoadNetwork` | Data that crosses thread boundaries must not change; immutable objects need no locks. `TelemetryRecord` copies its lane list on the way in (`List.copyOf`) and the stored list is unmodifiable, so no copy is needed on the way out |
| Equivalence partitioning & boundaries | `src/test/java`, section 6 below | Every numeric contract is tested at each side of each boundary (e.g. `extendGreen` at 60, 61 s from the 30 s start) |
| Recursive routing | `RouteFinder.shortestRoute` | Emergency routing and detours are naturally "from here, try each neighbour": base cases and a termination proof in section 3.3 |
| ADTs with AF / RI / `checkRep` | `Intersection`, `RoadNetwork`, `SystemGrid`, `EventJournal` | Each owns an invariant (green within 10-90 s, symmetric roads, ...) and checks it with `assert checkRep()` at the start and end of every public method |
| Rep-exposure prevention | private fields; copies/unmodifiable views returned; reflection audit test | A caller must never obtain a handle on internal state (section 4.1) |
| ANTLR grammar | `TrafficPolicy.g4` | One grammar for 11 rule shapes; precedence of `not > and > or` comes from the order of alternatives |
| AST & visitor | `Expr`, `Rule`, `PolicyBuilder` | The parse tree mirrors the text; the AST mirrors the *meaning*. The visitor is the only place that knows both |
| Syntax-error recovery | `PolicyParser` | Errors are collected, never thrown; each rule is isolated, so one bad rule does not stop the others loading |
| Message passing & shared memory | `Agent` queues (message passing); `SystemGrid` (shared memory) | Zones are independent most of the time (queues, no locks); the few interactions (routes crossing zones, cross-zone reads) go through thread-safe shared state |
| Thread safety & race proofs | arguments in the Javadoc of `Intersection`, `SystemGrid`, `EventJournal`, `RuleEngine`, `Agent`; stress and structural tests | Section 5 |
| DSL execution engine (code as data) | `RuleEngine`, `Expr.eval`, `Rule.evaluate` | Rules are objects; the engine just walks them against live state |
| Git flow & reviews | `docs/git-workflow.md` | Feature and bugfix branches, small commits, PRs with written reviews |

## 3. Phase 1: foundations

### 3.1 Immutable DTOs

`TelemetryRecord` has only `private final` fields and no setters. Its constructor validates (non-blank id, non-empty lanes each
in [0, 10 000], speed in [0, 200], non-null time) and stores `List.copyOf(laneQueues)`, validating the *copy* so that a caller
cannot change the list between validation and storage. `Command` is a sealed interface whose ten permitted variants are records;
`EventLog` is a record whose components are all immutable. `EventJournal`, the collection of log entries, is a separate
thread-safe ADT (a mutable collection cannot be an immutable DTO).

### 3.2 Contracts

Every public method documents `Requires:` (precondition), `Effects:` (postcondition), parameters, return value and exceptions.
Convention: `NullPointerException` for null arguments, `IllegalArgumentException` for violated value constraints, so a caller
can tell a programming error from bad data. Javadoc builds without warnings for all hand-written code.

### 3.3 Recursive routing and its termination

`RouteFinder.search(current, goal)` returns the shortest route from `current` to `goal` that never reuses an intersection and
never enters a blocked one:

* **Base case 1:** `current == goal` returns the one-element route.
* **Base case 2:** no unvisited, unblocked neighbour returns "no route".
* **Recursive step:** for each neighbour in sorted order, mark it as on the path, recurse, unmark it (backtrack) and keep the
  shortest result; ties keep the first found, so the answer is deterministic.
* **Termination:** each recursive call is made from an intersection that was not on the path and is added to it before the
  call. The path therefore grows by one with every level and can never exceed the number of intersections (6), so the depth is
  bounded and every call returns.
* **Cost:** it explores every simple path (exponential in general, trivial for six nodes). A real city would use Dijkstra.
* Verified against an independent breadth-first search for every pair of intersections.

The condition tree evaluation `Expr.eval` is a second recursion (structural recursion over a finite tree: base cases are the leaf
comparisons; each call descends to a strictly smaller subtree).

## 4. Phase 2: ADTs and the language

### 4.1 ADTs

Full AF / RI / rep-exposure text is in the Javadoc of each class; the essentials:

**`Intersection`** (mutable, thread-safe)
* *AF:* the intersection named `id`, whose main green lasts `greenSeconds`, running cycle `cycle` in mode `mode`, which has served
  `walkPhases` pedestrian phases, whose sensor was last heard at `lastSeen`, and whose newest readings are `recent` (oldest first).
* *RI:* `id` non-blank; 10 <= `greenSeconds` <= 90; `walkPhases` >= 0; no null field; `recent.size()` <= 10; every reading in
  `recent` belongs to this intersection and is in non-decreasing time order; if `recent` is non-empty, `lastSeen` equals its newest timestamp.
* *Rep exposure:* all fields private; the only mutable field (`recent`, a deque) is never returned: queries copy its immutable
  elements into a fresh unmodifiable list. A reflection test asserts that every field is private and no public method returns a `Deque`.

**`RoadNetwork`** (immutable)
* *AF:* the two-way road graph where `v` in `adjacency[u]` means a road between `u` and `v`, plus the zone of each intersection.
* *RI:* same node set in both maps; no self loops; roads symmetric; neighbour lists sorted and duplicate-free.
* *Rep exposure:* both maps and all lists are unmodifiable copies made in the constructor; a test mutates the caller's maps after
  construction and proves the network does not change.

**`SystemGrid`**: one `Intersection` per network node, and the place where commands are carried out. *RI:* exactly one entry per node, with matching id.

**`EventJournal`**: append-only list; *RI:* no null entries; `snapshot()` returns an unmodifiable copy.

**`checkRep()`** is private, returns a boolean and is invoked as `assert checkRep();` at the start and end of every public method
(run with `-ea`; Maven Surefire and `mvn exec:exec` enable it). Tests also call it by reflection after random operation sequences
(5 000 random steps) to show the invariant survives any sequence of calls.

### 4.2 Grammar, AST and error recovery

`TrafficPolicy.g4` has two parser rules that matter: `expr` (conditions, with labelled alternatives `Not`, `And`, `Or`,
`Parens`, `Compare`, `Flag`, `TimeWindow`) and `action` (ten labelled alternatives). Alternatives are listed from highest to
lowest precedence, which is how ANTLR resolves `not` before `and` before `or`.

`PolicyBuilder` extends the generated base visitor and returns AST objects: `Expr` records for conditions, `Command` records for
actions, and a `Rule` per `ruleDef`. Constraints a grammar cannot express (durations of at least 1, at most 10 readings; whole
seconds; non-empty and valid time windows; no `for N readings` on silence) are enforced by the AST constructors; `PolicyParser`
turns their exceptions into messages with line numbers.

**Recovery:** lexer and parser errors go to an error listener that collects messages instead of printing. After a syntax error
ANTLR resynchronises, and `PolicyParser` keeps every `ruleDef` whose subtree contains no error node, so rules before and after a
broken one still load (tested: `First`, broken, `Third` loads `First` and `Third`, and the error names line 2). Unknown
intersections and duplicate names are reported the same way. A 500-case random token-soup test shows the parser never throws.

## 5. Phase 3: concurrency

### 5.1 Design

* **Message passing:** `Agent` owns one `LinkedBlockingQueue` per zone and one `ZoneAgentWorker` thread per zone. A reading goes to the
  queue of its zone; a clock tick is copied into every zone's queue. Producers and workers share nothing but the queues.
* **Shared memory:** workers share the `SystemGrid`. A rule evaluated by ZoneA's worker may command intersections in ZoneB (for example
  an emergency route that crosses zones) while ZoneB's worker is recording readings for the same intersection. This is the real race
  the locking has to handle.
* **Rule ownership:** each rule is evaluated by exactly one zone's worker (the zone of its home intersection). This makes every rule's
  evaluations sequential and prevents duplicate firing (bug 2 in the bug log).
* **Determinism:** `ScenarioReplayer` submits all events of one instant, then waits (`Agent.awaitIdle`) until every worker is done before
  moving to the next instant. Zones therefore work in parallel *within* an instant, but instants stay ordered. Within an instant readings
  precede ticks, and each zone's FIFO queue guarantees a tick is processed after that zone's readings (bug 1). The concurrent run is tested
  to produce exactly the same log as a single-threaded run, 40 times in a row.

### 5.2 Thread-safety arguments

* **`Intersection`:** all state is private; every public method except the final-field accessor `id()` is `synchronized` on `this`, so every
  method is atomic with respect to every other. The invariant holds whenever the lock is free, hence no thread can ever observe it broken.
  There is only this one lock, so there is no deadlock. Green changes return a `GreenChange(before, after)` measured inside the lock, so
  "did it change?" is never computed from two separate reads.
* **`SystemGrid`:** the map of intersections is built once and never modified (safe publication through a `final` field), so lookups need
  no lock. No method holds one intersection's lock while acquiring another, so lock-ordering deadlock is impossible. A multi-intersection
  command (`ClearRoute`) is a sequence of individually atomic, clamped, commutative steps, not one atomic unit. That is acceptable here and
  stated openly.
* **`EventJournal`:** every public method is `synchronized`; a snapshot is always a consistent prefix of the history.
* **`RuleEngine`:** immutable after construction; all shared state it touches is in the two classes above.
* **`Agent`:** `pending` (events submitted but not finished) is incremented *before* an event is queued and decremented *after* it was
  handled, so it is never zero while work remains. `awaitIdle` checks and waits under a lock and the last worker signals under the same
  lock, so a wake-up cannot be lost. Workers survive failures: any `RuntimeException` or `AssertionError` while handling an event is
  reported and the worker carries on (bug 4).
* **Known limitation:** a rule's check-then-act is not atomic as a whole (another zone may change a queue between the check and the
  action). Every command is individually atomic and keeps every invariant, which is the guarantee we claim.

### 5.3 How the race claims are tested

* `concurrentGreenChangesAreNeverLost`: six threads run 200 000 x (extend 1 s, shorten 1 s) on one intersection that starts mid-range.
  Any interleaving of *atomic* operations nets to zero and cannot reach a limit, so the final value must equal the start; a lost update
  makes it drift. (It was rewritten after mutation testing showed the first version could not fail; see bug 3.)
* `everyPublicMethodIsSynchronized...` (also for `EventJournal`): a structural test of the written argument. It fails deterministically if
  anyone removes a lock, which a probabilistic stress test cannot promise.
* Reader/writer test: one thread records 20 000 readings while another takes snapshots; no exception, every snapshot ordered.
* Agent tests: six producer threads stream 3 000 readings in parallel; none is lost.

## 6. Testing

216 JUnit 5 tests (`mvn test`).

**Black-box, by equivalence partitioning and boundary values** (derived from the contracts). Example, `Intersection.extendGreen(seconds)`
from the default 30 s:

| Partition | Representative / boundary values | Expected |
|---|---|---|
| invalid | 0, -1, `Integer.MIN_VALUE` | `IllegalArgumentException`, state unchanged |
| normal | 1, 10, 59 | green grows by that much |
| reaches the limit exactly | 60 | 90 s |
| beyond the limit | 61, 1000, `Integer.MAX_VALUE` | 90 s (clamped; the large value checks for overflow) |

`TelemetryRecord`: id (valid, blank, null), lanes (valid, empty, null, null element, -1, 0, 10 000, 10 001), speed (-0.1, 0, 200, 200.1, NaN,
infinity), timestamp (valid, null). Each shipped rule is tested where it fires, where it must not, and at every number and time boundary
(`queue` 20 vs 21, silence 30 vs 31 s, 06:59:59 / 07:00 / 09:29:59 / 09:30, 22:59 / 23:00 / 04:59 / 05:00, ...).

**White-box:** invariant after 5 000 random operations; rep-exposure audit by reflection; defensive-copy and unmodifiable-view tests.

**Mutation testing.** To check that the tests can actually fail, we broke the code on purpose in a scratch copy and ran the suite:

| Deliberate fault | Caught by |
|---|---|
| `>` behaves like `>=` | 7 tests (rule boundaries) |
| no defensive copy in `TelemetryRecord` | `constructorMakesDefensiveCopy` |
| midnight wrap of a time window broken | 9 tests |
| route search forgets to backtrack | 2 tests |
| route search ignores blocked intersections | 3 tests |
| green clamp at the maximum removed | 7 tests |
| `synchronized` removed from `extendGreen` | stress test (usually) and structural test (always) |
| `synchronized` removed from `shortenGreen`, `latest()` | structural test |
| `synchronized` removed from `record()` / `EventJournal.append` | structural tests, and the reader-writer / journal stress tests |
| rule ownership removed | 3 tests (bug 2 returns) |
| readings no longer sorted before ticks | 2 tests (bug 1 returns) |
| worker no longer survives `AssertionError` | regression test (bug 4 returns) |

The first attempt at the `synchronized` mutation was **not** caught; that led to bug 3 and the stronger tests.

## 7. Limitations and future work

* The routing is exhaustive search: fine for 6 intersections, not for a real city.
* Rules are level-triggered and have no priorities; conflicts are resolved by clamping. An `else` branch or priorities would be the next language feature (deliberately not added: language creep).
* A cross-zone *read* can lag by one instant. A rule that needs a perfectly consistent view across zones would need a stronger (slower) protocol.
* The demo scenario is scripted; the agent has no sensors. The `Event` / `EventHandler` seam is where a real feed would plug in.
* Time zone is fixed (`Asia/Karachi`).
