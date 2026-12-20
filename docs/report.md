---
title: SmartTraffic Agent — Final Technical Report
---

::: {.cover}

<div class="university">National University of Sciences &amp; Technology</div>
<div class="school">School of Electrical Engineering and Computer Science</div>
<div class="department">Department of Computing</div>
<div class="course">SE-314 Software Construction</div>
<div class="project-title">SmartTraffic Agent — Final Technical Report</div>
<div class="subtitle">Semester Project Deliverable</div>
<div class="instructor">Instructor: Dr. Sidra Sultana</div>
<div class="submission">Date: 20th December, 2026</div>
<div class="class-label">Class: BESE15A</div>

| Name | CMS |
|:---:|:---:|
| Mutee Ullah Akhtar | 507482 |
| Syed Abdul Momin Bukhari | 501993 |

<div class="repository">
<strong>GitHub Link for the Repository:</strong><br>
<a href="https://github.com/MuteeUllah007/Smart-Traffic-Agent">https://github.com/MuteeUllah007/Smart-Traffic-Agent</a>
</div>

:::

<!-- REPORT_TOC -->

# 1. Executive Overview and Domain Selection

## 1.1 Domain and problem

SmartTraffic Agent is a Java 17 simulation in the Smart Cities and Transport domain. A single fixed signal schedule cannot react to an ambulance, a growing queue, a failed sensor or an accident closing a road. The project demonstrates how timestamped observations and explicit traffic policies can control a simulated network while keeping signal durations within their specified limits.

The city has six intersections in an undirected grid. ZoneA covers A1–A3 and ZoneB covers B1–B3. Input readings carry lane queues, average speed, emergency, accident and pedestrian flags. Clock ticks drive policies that depend on local time or elapsed sensor silence. The agent senses by recording telemetry, decides by interpreting a policy condition, and acts by applying commands to the grid and recording outcomes. The model is driven by event time in the Asia/Karachi time zone for the shipped demonstration.

## 1.2 Project scope

The objectives are to keep policy editable independently of Java, give each mutable abstraction a clear invariant, and integrate independent zone workers with a repeatable demonstration. The project controls in-memory signals, produces detour advisories and logs alerts. Its operational scope is the simulation.

# 2. Phase 1 — Core Design & Verification

## 2.1 UML Diagrams & Architectural Specs

UML specifies types, ownership and interactions. Class diagrams establish who owns mutable city state and which values cross thread boundaries. Sequence diagrams establish when a reading becomes visible to a policy and when delivery accounting completes. The accompanying [editable UML diagrams in `docs/uml.md`](uml.md) cover the data model, parser, grid, engine and zone runtime, with signatures and multiplicities.

![Figure 1. System architecture from input to simulated state](figures/system-architecture.svg)

The two input paths meet in the engine. Policy loading produces rule values, while replay and zone workers deliver events. The engine changes the grid through its public API and writes a separate journal entry for each applied command. See the [detailed diagram](uml.md#8-architecture-and-road-network).

`src/main/java/traffic/engine/Main.java` assembles the network, parser, replay and runtime. `Agent.submit()` routes immutable events and workers delegate through `EventHandler`. In `src/main/java/traffic/engine/RuleEngine.java`, `onReading()` and `onTick()` interpret rules against the shared state. `SystemGrid.apply()` owns command application and the engine appends its outcome to the journal. This division lets parser, evaluator and worker tests isolate each boundary. `MainSmokeTest` checks the assembled system. The deployment represented here is one JVM with in-memory state.

**Source boundary:** `RuleEngine.onReading()` delegates storage to the grid before building the context that evaluates the event.

```java
Objects.requireNonNull(reading, "reading");
grid.ingest(reading);
String readingZone = grid.network().zoneOf(reading.intersectionId());
Context ctx = new GridContext(grid, reading.timestamp(), zone);
```

The dependency direction matters: the grid accepts records without knowing policy syntax or worker queues. This seam lets `RuleEngineTest` verify ingest, command application and recorded outcomes without scheduling threads. Its 14 cases passed. An architecture diagram explains dependencies and ordering. The sequence diagram in section 4.3 shows the interaction across those boundaries for one delivery.

## 2.2 Defensive Contracts (Pre/Postconditions)

A precondition defines a valid call. A postcondition states what follows from a successful call. Explicit conditions distinguish an invalid input from an implementation failure and let tests check the result without knowing the method body. The following excerpt from `src/main/java/traffic/grid/Intersection.java` specifies a signal change declaratively.

```java
 * <p>Requires: {@code seconds > 0}. Effects: green becomes
 * {@code min(old + seconds, MAX_GREEN)}.
 * @param seconds how many seconds to add
 * @return the green time before and after, measured atomically
 * @throws IllegalArgumentException if {@code seconds <= 0}
```

`extendGreen(int)` computes the sum as a `long` before clamping to 90, so a legal positive argument of `Integer.MAX_VALUE` remains safe. `shortenGreen(int)` clamps at 10. `TelemetryRecord` validates its ID, lane values, speed and timestamp and checks `q > Integer.MAX_VALUE - total` before adding each lane. Null references use `NullPointerException` where required. Malformed policy text instead produces diagnostics through `PolicyParser.parse()`, allowing the CLI to continue with valid rules.

Assertions test internal invariants when enabled. Public input validation uses ordinary exceptions and remains active without assertions. `IntersectionTest`, `TelemetryRecordTest`, `RoadNetworkAndRouteTest` and `PolicyParserTest` cover representative boundary and rejection contracts. An assertion is a diagnostic for internal state corruption. Sections 2.6 and 6 describe the assertion failure and the runtime settings.

**Specification styles:** The green-time postcondition states the relationship between the old and new values, leaving the implementation free to choose its arithmetic. In the body of `extendGreen()`, the cast to `long` is an operational choice:

```java
int before = greenSeconds;
greenSeconds = (int) Math.min((long) greenSeconds + seconds, MAX_GREEN);
assert checkRep();
return new GreenChange(before, greenSeconds);
```

The entry assertion checks an assumed valid receiver. The exit assertion checks that the operation preserved its invariant. A nonpositive argument is a caller error and takes the explicit exception path, which remains active in builds without assertions. The invariant test exercised an internal failure. Boundary tests checked clamping and invalid adjustments through the public API.

## 2.3 Equivalence Partitioning & Test-First

Equivalence partitioning groups inputs expected to behave alike. Boundary analysis selects adjacent points where behavior changes. Test-first regression development encodes a failure before applying a correction, then reruns the same test to preserve the intended behavior. For SmartTraffic, thresholds, memory limits and event ordering create small, precise cases that can detect policy drift.

`src/test/java/traffic/IntersectionTest.java` partitions adjustments into invalid, ordinary, exactly-at-limit and clamped. `src/test/java/traffic/RuleSemanticsTest.java` checks strict comparisons at equality and adjacent values and varies the history length. The current regressions in `PolicyParserTest` and `RuntimeConcurrencyRegressionTest` distinguish a corrupted rule from valid neighbors and a rejected event from a delivery counted as pending. Section 6 summarizes the test oracles.

Public return values and exceptions support black-box checks. Structural checks inspect synchronization and private state where the design itself is under test. The mutation runs show which regressions detected deliberately reintroduced defects.

**Selecting useful cases:** Values of 59, 60 and 61 seconds above the 30-second starting state distinguish below the limit, exactly at it and beyond it. For `HeavyQueue`, a candidate history of three queues at 21 is true, a queue at 20 breaks the match and two qualifying observations are insufficient. These test different input dimensions. A check at 20 detects an accidental change from strict greater-than to greater-than-or-equal. The test in `src/test/java/traffic/RuleSemanticsTest.java` asserts observable policy results:

```java
assertEquals(expected, fires("HeavyQueue", now));
```

A white-box structural test can detect a missing `synchronized` modifier even when a sampled stress run happens to return the expected value. A deliberately invalid receiver tests a specific assertion path. The 37 intersection and 58 rule-semantics cases passed. Partitions are a model of relevant behavior. Cases within a partition may still differ due to history or scheduling, which motivates the separate replay and lifecycle regressions.

## 2.4 Immutability & Defensive Copying

An immutable value cannot change after construction. Defensive copying prevents a caller from changing stored contents through an alias. Across workers, immutable telemetry and policies preserve the meaning of a queued event without requiring a lock around its value fields.

`src/main/java/traffic/model/TelemetryRecord.java` stores final fields and copies lane queues before validating the copied contents. Its getter may safely share that unmodifiable list. The sealed `Command` variants and the `EventLog` record retain only immutable components. The `Event.Reading` wrapper retains an immutable telemetry record. `Rule` copies its command list, and `ParseResult` copies rule and diagnostic lists. `Expr` nodes are immutable records containing immutable operands. Thus shallow collection copies suffice for these element types.

```java
List<Integer> copy = List.copyOf(laneQueues);
```

`TelemetryRecordTest.constructorMakesDefensiveCopy` changes the caller's list after construction. Other tests attempt writes to returned telemetry, graph and journal collections. `Intersection` and `SystemGrid` are live abstractions with intentional state changes. Section 3.2 specifies their exposure boundaries.

![Figure 2. All ten immutable implementations of Command](figures/command-hierarchy.svg)

Each dashed realization points to the sealed interface. Action types carry parameters the visitor can construct and the grid can dispatch. The diagram groups actions by layout only. See the [detailed diagram](uml.md#1-data-model-immutable-readings-commands-and-the-log).

**Alias reasoning:** A final list reference alone would still allow mutation through an alias to a mutable list. `List.copyOf` prevents that alias from changing the stored list, and the list elements are immutable `Integer` values. Copying costs time and storage proportional to the list length when a copy is needed. Sharing a safe immutable value across threads avoids repeated copies. The 22 telemetry and 12 command/journal test cases passed, including copy and snapshot checks.

## 2.5 Recursive Search Routing

Recursive search reduces a problem to smaller instances of the same problem. SmartTraffic finds a shortest path in an unweighted graph for priority green extensions and accident detours. `src/main/java/traffic/routing/RouteFinder.java` implements `shortestRoute()` and its private `search()`. `RoadNetwork.defaultCity()` defines seven undirected edges.

![Figure 3. The seven roads in the six-intersection demonstration network](figures/road-network.svg){width=57%}

The two rows are delivery zones, while vertical roads remain legal routing edges. The route finder can cross a zone boundary and can exclude a blocked node such as B1. See the [detailed diagram](uml.md#8-architecture-and-road-network).

```text
shortestRoute(start, goal, blocked):
    validate endpoints; return empty if either is blocked
    return search(start, goal, {start})

search(current, goal, onPath):
    if current = goal: return [current]
    best = empty
    for neighbour in sorted neighbours(current):
        if neighbour is blocked or onPath: continue
        add neighbour to onPath
        tail = search(neighbour, goal, onPath)
        remove neighbour from onPath
        keep [current] + tail if it is a shorter result
    return best
```

Arrival yields a singleton suffix. A dead end has no usable branch and yields empty. Each branch excludes visited vertices and blocked sites. Backtracking removes the child from the path so siblings may independently use it. Every permitted simple path is explored, and retaining the shortest candidate gives a shortest route. Equal lengths retain the first candidate in sorted traversal order.

For a graph of V vertices, the nonnegative measure V minus the current path length decreases by one per recursive call. Each loop examines a finite neighbor list, so the search terminates with call depth at most V. Exploration may be factorial in V on dense graphs because the number of simple paths can be factorial. If P counts visited path prefixes and Δ is maximum degree, a loose bound including path copying is O(P(Δ + V)), excluding assertion overhead. The path set and call stack each use O(V). Retained candidate lists across the stack can occupy O(V²), plus the blocked-set copy. Breadth-first search would be more economical on a larger unweighted graph.

`RoadNetworkAndRouteTest` verifies self routes, ties, blocked endpoints, a cycle with an unreachable goal and shortest lengths against a BFS oracle for all demo pairs. The default run detours around B1 using A1 → A2 → A3 → B3. The priority command uses that path at 07:06 and requests 30 extra green seconds per route intersection, clamped individually.

**Recursive step in source:** `RouteFinder.search()` maintains the set for the current branch and restores it before comparing the candidate with the best result.

```java
if (onPath.contains(next) || blocked.contains(next)) {
    // Skip cycles and blocked intersections.
    continue;
}
onPath.add(next);
Optional<List<String>> tail =
        search(network, next, goal, onPath, blocked);
onPath.remove(next);
```

Soundness follows because each recursive step contributes an adjacent, unblocked node that is absent from the prefix. For completeness, the loop visits the first edge of every admissible suffix and the recursive call finds its shortest continuation. The decrease in unvisited vertices makes the induction finite. Restoring `onPath` is essential to both the invariant and completeness. All 13 route and road-network cases passed, including the independent BFS oracle.

## 2.6 Bug Reproduction, Localization and Resolution

Four controlled mutations deliberately reintroduced defects to test whether the regression suite would detect them. The failure counts below come from the 216-test baseline suite.

::: {.mutation-table}

| Historical mutation | Failure count | Localization and resolution |
|---|---:|---|
| Remove same-time reading sort | 2 | Scenario ordering test and SensorLost log exposed a tick observing stale telemetry. Replay sorts and now waits for readings before ticks. |
| Remove old rule-owner predicate | 3 | Old owner-zone test and demo comparisons exposed extra firings. Current data rules react to relevant dependencies, use rule locks and apply the same-time suppression in section 4.3. |
| Remove synchronization from extendGreen | 2 | Stress test drifted from 50 to 10 in that run. Reflection detected the missing method modifier. The intersection monitor protects the update. |
| Stop catching AssertionError in the worker | 1 | Assertion injection led to an idle timeout. The worker now catches AssertionError, reports it and accounts for the delivery in finally. |

:::

An isolated invariant test set the green duration of a fresh intersection to 9 seconds using reflection. The representation invariant rejected the invalid duration. The assertion surfaced at `Intersection.id(Intersection.java:120)`, the entry `assert checkRep()`. This localized the violation to the green lower bound without altering the production clamp. Later regressions also cover shutdown accounting, callback shutdown, unsafe lexical recovery and numeric overflow. See the [bug log](bug-log.md) for exact failure excerpts and the [assertion transcript](evidence/current-assertions.txt) for the localized exception.

# 3. Phase 2 — Data Abstraction & Parsing

## 3.1 ADTs (Rep Invariants & Abs Functions)

An abstract data type specifies values and operations independently of its storage. The abstraction function (AF) maps a valid representation to its abstract value. The representation invariant (RI) states which concrete states belong to that mapping. SmartTraffic uses these contracts to reason about an intersection, its topology, city ownership and event history independently.

**Intersection:** `src/main/java/traffic/grid/Intersection.java` holds an immutable ID, green seconds, cycle, mode, walk count, last-seen instant and a private deque. **AF:** The tuple describes one junction's control state and ordered recent sensor history. **RI:** ID is nonblank, green is 10–90, walks are nonnegative, mode/cycle/lastSeen are nonnull, and at most ten nonnull readings belong to this ID in nondecreasing time. With readings, lastSeen equals the newest timestamp. `checkRep()` checks field bounds, scans the deque and verifies its final timestamp. `record()` and signal mutators and all instance getters assert entry and normal exit under the object monitor. Construction checks after initialization. Snapshot operations safely publish immutable readings. `IntersectionTest` and `CoreAdtInvariantTest` exercise these properties.

**RoadNetwork:** `src/main/java/traffic/grid/RoadNetwork.java` holds private final maps for adjacency and zone assignment. **AF:** The adjacency relation is an undirected graph and the zone map assigns each vertex to a worker region. **RI:** Both maps have the same node set with nonblank IDs and zones. Neighbors are sorted and distinct, refer to existing vertices, exclude the vertex itself and have reverse edges. `checkRep()` compares key sets and validates each neighbor list and reverse link. The constructor validates and normalizes inputs into unmodifiable copies. Instance methods check entry and normal exit. The static `defaultCity()` checks its constructed result, since a static method has no receiver. `RoadNetworkAndRouteTest` and `CoreAdtInvariantTest` cover input copying and invalid topology or zone values.

**SystemGrid:** `src/main/java/traffic/grid/SystemGrid.java` holds an immutable network and a private final, unmodifiable map to live `Intersection` values. **AF:** The network and its mapped junction states form the simulated city. **RI:** Topology and map are nonnull, the keys match the network nodes, and each nonnull junction has the same ID as its key. `checkRep()` compares the key sets and scans entries, obtaining each child's ID through its synchronized accessor. Construction makes one fresh state object per node, then asserts the invariant. Public instance boundaries include `network()`, `intersection()` and `apply()`, which wraps dispatch so each branch gets the same exit check. `CoreAdtInvariantTest` replaces the map with an empty map for localization and verifies intentional shared access separately.

**EventJournal:** `src/main/java/traffic/model/EventJournal.java` owns a private mutable list. **AF:** Its contents are the recorded outcomes in append order. **RI:** The list exists and has no null entry. `checkRep()` scans it. The constructor checks the empty list after initialization and each public instance method checks entry and normal exit under the journal monitor. `snapshot()` returns an unmodifiable copy of immutable entries. `CommandAndLogTest` checks snapshots and concurrent appends. `CoreAdtInvariantTest` injects a null into a fresh journal to exercise the guard.

```java
public Outcome apply(Command command) {
    assert checkRep();
    Outcome result = applyCommand(command);
    assert checkRep();
    return result;
}
```

Constructors establish state before checking it. Calls that throw do not have a normal exit. Appendix A lists the four private check implementations. They cover logical content. Whether a collection is unmodifiable is secured by construction and access control and tested separately.

![Figure 4. Core grid and journal domain model](figures/domain-model.svg)

The grid owns one live intersection per network node and refers to one immutable topology. Each intersection retains at most ten immutable readings. Journal entries form a separate history. Multiplicities reflect the modeled storage rather than the size of the default demo. See the [detailed diagram](uml.md#2-city-state-adts-and-routing).

**Abstraction versus validity:** The AF tells a reader what a valid deque means, while the RI rules out a deque ordered incorrectly or holding a record for another ID. Different concrete representations could implement the same abstract ordered history. The invariant gives each operation a local proof obligation: assuming a valid state at entry and applicable arguments, preserve validity on normal exit. The five core invariant tests passed, including controlled violations and a check of the intentional grid alias.

## 3.2 Prevention of Representation Exposure

Representation exposure occurs when a client obtains an alias that allows it to bypass an abstraction's operations and invariants. The design protects mutable storage and deliberately documents the one place where clients share an independently protected ADT.

`Intersection.recentReadings(int)` and `EventJournal.snapshot()` return unmodifiable snapshots. `RoadNetwork` keeps immutable map and list copies, and returns unmodifiable neighbor and node collections. `SystemGrid.intersection(String)` intentionally returns the live grid-owned `Intersection`, so authorized callers can use that object's own monitor-protected operations. The caller can change signal state through it. It cannot replace the junction, change its ID, mutate its history deque, or obtain the grid's map. This is a shared state handle with constrained operations rather than a detached snapshot.

`CoreAdtInvariantTest.systemGridReturnsAnOwnedLiveIntersectionAdtWithoutExposingItsMap` checks handle identity and observes a legal update. `IntersectionTest` checks that fields are private and public methods expose no deque. `RoadNetworkAndRouteTest` and `CommandAndLogTest` attempt collection modifications. State observed through several individually synchronized queries can change between calls.

**Snapshot boundary in source:** `EventJournal.snapshot()` performs its copy under the same lock used by `append()`.

```java
public synchronized List<EventLog> snapshot() {
    assert checkRep();
    List<EventLog> copy = List.copyOf(entries);
    assert checkRep();
    return copy;
}
```

An unmodifiable view of the live list would block callers from writing through that view but still reflect later appends. A copied list supplies a stable historical prefix. Conversely, a live intersection reference is useful for legal state operations and is documented as an alias in the grid contract. The snapshot tests passed, including checks that later updates do not change a prior snapshot. Copying a journal snapshot is linear in its current entry count.

## 3.3 ANTLR Grammar (.g4) Design

A grammar defines legal token and phrase structures. An external grammar lets operators express conditions and actions independently of Java. Maven's ANTLR plugin generates lexer, parser and visitor types from `src/main/antlr4/traffic/dsl/gen/TrafficPolicy.g4`.

```antlr
program : ruleDef+ EOF ;
ruleDef : 'rule' ID 'when' expr 'then' action (',' action)* ';' ;
expr    : 'not' expr                               # Not
        | expr 'and' expr                          # And
        | expr 'or' expr                           # Or
        | '(' expr ')'                             # Parens
        | METRIC '(' ID ')' CMP NUMBER
          ('for' NUMBER 'readings')?                # Compare
        | FLAG '(' ID ')'                          # Flag
        | 'time' 'between' TIME 'and' TIME           # TimeWindow
        ;
```

Labels on expression alternatives produce distinct visitor entry points. ANTLR's handling of these expression alternatives gives `not` higher precedence than `and`, then `or`. Parentheses override it. NUMBER allows decimal digits with an optional decimal fraction. Action arguments that require integers are constrained semantically. Comments and whitespace are skipped. `PolicyParserTest` verifies operator precedence, parentheses, all comparison symbols, action keywords and action ordering.

![Figure 5. Policy processing from source text to evaluation](figures/policy-pipeline.svg)

The lexer supplies tokens through the token stream. The parser builds grammar contexts, the visitor constructs rule values and the semantic pass returns accepted rules with diagnostics. The engine receives only the accepted rule list. See the [detailed diagram](uml.md#6-policy-parsing-and-ast-construction).

Grammar recognition defines legal shape. Valid shape can still have invalid meaning, so checking known junction IDs or converting a decimal to an action duration belongs to a later pass. `PolicyParserTest` has 41 passing cases, including neighbor recovery and precedence. Recovery is best effort when malformed input obscures a boundary. Section 3.5 describes the rejection rules.

## 3.4 AST Construction & Parse Tree Traversal

A parse tree mirrors grammar productions and includes syntax details. An abstract syntax tree keeps semantic structure needed for evaluation. `src/main/java/traffic/dsl/PolicyBuilder.java` extends the generated base visitor. `visitRuleDef()` visits a condition and ordered action children. `visitAnd()`, `visitOr()` and `visitNot()` recursively compose child expressions. `visitParens()` returns the child because precedence is already represented structurally. `visitCompare()` builds a typed metric comparison. Action visitors construct immutable variants of the sealed `Command` hierarchy.

![Figure 6. Abstract syntax tree for the shipped HeavyQueue rule](figures/heavyqueue-ast.svg){width=72%}

The rule contains one typed comparison and one action at index zero. Keyword tokens and delimiters are absent, and the reading count and numeric values now have types used by the evaluator. See the [AST class diagram](uml.md#3-the-little-language-ast) and the [editable HeavyQueue instance](uml.md#9-report-figures).

`src/main/java/traffic/dsl/Expr.java` defines Compare, FlagTest, TimeWindow, And, Or and Not. Leaf evaluation queries a `Context`. Compound nodes recursively evaluate smaller children and AND/OR short-circuit. `Rule.evaluate()` returns the stored immutable action list on a match or an empty list. `PolicyParserTest.shippedRulesHaveTheExpectedAst` checks structure, and `RuleSemanticsTest` checks observable meaning. The AST is restricted to the sealed node set and a deeply nested input can be limited by the Java call stack.

**Visitor construction in source:**

```java
public Rule visitRuleDef(TrafficPolicyParser.RuleDefContext ctx) {
    Expr when = (Expr) visit(ctx.expr());
    List<Command> then = new ArrayList<>();
    for (TrafficPolicyParser.ActionContext a : ctx.action()) {
        then.add((Command) visit(a));
    }
    return new Rule(ctx.ID().getText(), when, then);
}
```

The visitor traverses each action in parse order and creates a new rule with the resulting condition and commands. Parentheses are handled by the visitor through their already grouped child. Removing syntactic detail leaves a small semantic model, but adding a new condition requires updates to the grammar, visitor and AST. The shipped AST assertion checks that HeavyQueue has the exact comparison and ordered action pictured above.

## 3.5 Syntax and Semantic Error Handling

In `src/main/java/traffic/dsl/PolicyParser.java`, one listener collects lexer and parser messages with line and column. ANTLR recovery can continue across malformed rule boundaries. The parser skips trees with error nodes or recognition exceptions and checks their token spans for lexer errors. The span check prevents a discarded character from turning damaged text into an executable rule. The visitor and semantic pass reject non-finite thresholds, invalid reading counts, durations or clock times, unknown intersections when the parser receives a network, and duplicate names after the first accepted declaration. Errors with usable rule definitions include the rule name and line.

The recovery experiment reports a missing number, illegal lexer character and unknown ID, while valid rules on both sides load and fire. Severe malformed syntax can consume a boundary that ANTLR would need to recover. `PolicyParserTest` covers both parser and lexer recovery, duplicate names, semantic checks and threshold overflow. Section 6 records the actual experiment numbers.

# 4. Phase 3 — Concurrency & System Integration

## 4.1 Shared-Memory / Message-Passing Model

Message passing hands work to another thread through a queue. Shared memory lets cooperating threads read and update a common state with explicit synchronization. `src/main/java/traffic/engine/Agent.java` creates a `LinkedBlockingQueue<Event>` and one worker thread per zone. `submit()` sends a reading to its intersection's zone and broadcasts one delivery of each tick to each zone. `src/main/java/traffic/engine/ZoneAgentWorker.java` takes deliveries and invokes the handler. The queue preserves order within that zone. A zone is a delivery boundary, so policy effects can cross it.

Workers share the same `RuleEngine`, `SystemGrid` and `EventJournal`. The alternative of a single city lock would serialize unrelated junctions. The current design synchronizes mutable intersection operations and journal operations on their own monitors. JDK blocking-queue publication supplies a happens-before relation from actions before insertion to access after removal. Immutable readings and ticks keep their values after publication.

`AgentTest` checks routing, tick broadcast and concurrent producers. The latch-based `RuntimeConcurrencyRegressionTest.directAgentSubmissionsRunZoneWorkersAtTheSameTime` requires both worker callbacks to enter before either is released. It demonstrates overlap for direct submissions. `ScenarioReplayer.replay()` deliberately waits after each reading and after each timestamp's tick batch. Its reading steps are sequential in event order while tick deliveries can still overlap.

![Figure 7. Zone workers and shared runtime state](figures/worker-architecture.svg){width=78%}

Each inbox has its own consumer. The workers use the same engine, intersection objects and journal. Commands can cross zone boundaries, so queue ownership does not confer exclusive access to a zone’s junctions. See the [detailed diagram](uml.md#4-runtime-engine-and-threads).

**Queue delivery in source:**

```java
// Validate before accounting.
String zone = network.zoneOf(r.record().intersectionId());
pending.incrementAndGet();
queues.get(zone).add(event);
```

This branch validates the zone before publication. A tick takes the other branch and adds one delivery to each inbox. Message passing isolates the producer from how and when the handler runs. Shared memory makes a cross-zone condition possible, while requiring independent protection of mutable state. The overlap regression uses latches to establish that both callbacks entered under direct submission. The verified result concerns overlapping callbacks, while replay deliberately orders readings.

## 4.2 Thread Safety & Race Condition Proofs

Thread safety means the documented operations preserve their guarantees when invoked by multiple threads. The argument depends on the synchronization domain of each mutable representation and on which operations may be combined.

**Signal and history updates:** `Intersection.record()`, signal mutators, getters and checks run under the same monitor. For example, reading old green time, adding the duration, clamping and assigning the new value are one monitored operation. A second caller cannot update from the same uncommitted old state. Monitor release and subsequent acquisition make the update visible. The journal uses its own monitor for append and snapshot, so each snapshot is a consistent append prefix.

**Delivery accounting and idle detection:** The lifecycle monitor serializes start, submit and the close transition. Validation occurs before accepting work, and the atomic `pending` counter is incremented before queue publication. The owner of a delivery either takes it and decrements in the worker's `finally`, or removes it during shutdown with `poll()` and decrements as cancelled. Queue removal gives one owner. A tick counts once per recipient. Worker failures of type `RuntimeException` or `AssertionError` are reported, and the worker still performs delivery accounting.

```java
while (pending.get() > 0) {
    idle.await();
}
```

`Agent.awaitIdle()` uses this loop while holding `idleLock`. Await releases the lock atomically and reacquires it on wakeup. The decrement that observes zero acquires the same lock before signaling all waiters. A waiter either sees zero or releases the lock into a wait the signal can reach. The loop covers spurious wakeups and further submissions. Idle is an observation of zero pending work, so future submissions are possible.

**Shutdown and lock order:** `close()` marks closed, drains queued work and interrupts workers under the lifecycle monitor. It releases that monitor before joining threads. A worker callback cannot close its own agent and receives `IllegalStateException` before the transition. This prevents a callback joining itself or creating mutual waits among workers. An unresponsive custom callback can still delay external close. Grid methods acquire intersection monitors one at a time. Data evaluations take one rule lock and may call grid or journal operations. Those operations do not call back into the engine, and grid/journal calls finish without holding a second intersection monitor. The time-driven Agent path uses a single owner queue per rule, as described in section 4.3.

The structural synchronization tests complement stress tests because a particular schedule can hide a missing lock. `RuntimeConcurrencyRegressionTest` verifies pending-count recovery, queued cancellation, callback close rejection, monitor structure and overlapping callbacks. Latch and stress results do not cover every scheduling order. `ClearRoute` performs individually atomic operations, and clamped extend/shorten operations can produce different valid values depending on order.

**Atomicity and visibility:** Atomicity means the operation has a single observable effect with respect to competing operations on the same state. Visibility means one thread is guaranteed to see the effects of another through a happens-before edge. A race in read-modify-write could lose a green increment even if the value itself were safely visible. The intersection monitor covers the full operation. The agent uses a separate idle lock for wait and signal coordination, illustrated by the producer-side wait loop above. The nine runtime regressions passed. They include a demonstration that clamped conflicting updates can yield different valid states, so atomic commands do not imply a deterministic city-wide transaction.

## 4.3 DSL Execution Engine (Code as Data)

Code as data represents a policy as values interpreted by an engine. In SmartTraffic, operators change conditions and action parameters without editing Java. `RuleEngine.onReading()` ingests the record, creates a `GridContext` with the event time, and checks non-time-driven rules whose conditions depend on that junction. `RuleEngine.onTick(Instant, String)` checks only time-driven rules assigned to that zone. A condition containing silence or a time window is time-driven, even when it also contains telemetry comparisons. The owning zone comes from the rule's home intersection or the first zone if no usable home is named.

Each data-driven evaluation and command application for an individual rule is serialized under its per-rule lock. Time-driven rules are serialized in the Agent's owner queue. Direct concurrent calls to the public tick methods do not acquire the per-rule locks. Under the data-rule lock, a same-time non-owner trigger is skipped after an owner trigger has already succeeded. A relevant reading at a later timestamp can trigger the rule, including from a non-owner zone. This guard does not deduplicate every possible order of direct submissions.

`Rule.evaluate()` produces commands on truth. In private `RuleEngine.fire()`, each command is applied through `SystemGrid.apply()` and logged in `EventJournal.append()`. Within one evaluation commands follow source order. The rules are level-triggered, so matching evaluations can reissue commands. The engine uses live snapshots per query rather than a global immutable snapshot. `RuleEngineTest` verifies reading/tick selection, multi-zone dependencies and ordered actions. The changed-rule run in section 6 verifies execution of policy as data.

![Figure 8. Telemetry ingestion, rule evaluation and command logging](figures/telemetry-sequence.svg)

Read from top to bottom for one handled reading. The inbox hands the immutable event to the worker. Each eligible rule can issue zero or more commands. The command and journal arrows depict one emitted command, and the completion callback runs once for the delivery. See the [detailed diagram](uml.md#5-telemetry-delivery-and-action-application).

**Interpretation in source:** The following loop from `RuleEngine.fire()` is common to both event paths.

```java
List<Command> commands = rule.evaluate(ctx);
for (Command command : commands) {
    SystemGrid.Outcome outcome = grid.apply(command);
    EventLog entry = new EventLog(
            ctx.now(), rule.name(), command,
            outcome.effective(), outcome.text());
    journal.append(entry);
    produced.add(entry);
}
return !commands.isEmpty();
```

The engine runs the same loop for any accepted loaded policy. The condition and command values determine the behavior at runtime. `RuleEngineTest` verifies eligible-event selection and command order, while the archived threshold experiment changes the HeavyQueue result from one firing to zero without altering Java. The language supports the expression and action types defined in the AST. Cross-zone input snapshots remain live, and concurrent deliveries can interleave even when each command is applied safely.

# 5. Traffic Policy Rules and Operational Semantics

The following table describes the shipped `rules/traffic.rules` file. Strict comparisons exclude equality. History comparisons require all N newest observations to satisfy the comparison. Windows include the start and exclude the end, wrapping past midnight when the end precedes the start. Flags read the newest record and missing telemetry cannot satisfy a metric comparison requiring readings.

| Rule | Trigger and condition | Command |
|---|---|---|
| HeavyQueue | A1 queue > 20 for 3 readings | Extend A1 green 15 s |
| LightQueue | A1 queue < 5 for 5 readings | Shorten A1 green 10 s |
| Ambulance | A1 emergency flag | Give priority from A1 to B3 along a shortest clear route |
| SensorLost | Tick, B2 silent > 30 s | Mark B2 degraded |
| Accident | B1 accident flag | Advise detour A1 to B3, then alert |
| Gridlock | A3 speed < 10 and queue > 15 | Alert congestion |
| RushHour | Tick, 07:00–09:30 | Select long cycle at A1 |
| Pedestrian | A2 pedestrian flag | Add A2 walk phase |
| NightMode | Tick, 23:00–05:00 and B3 queue < 3 | Flash yellow at B3 |
| Spillover | A1 queue > 25 and B1 queue < 10 | Extend A1 green 10 s |
| WakeUp | Tick, 05:00–23:00 | Resume normal operation from flashing yellow at B3 |

```text
rule SensorLost when silence(B2) > 30 then markDegraded(B2);

rule NightMode when time between 23:00 and 05:00 and queue(B3) < 3
    then flashingYellow(B3);
```

A new B2 reading can restore degraded operation. A detour or alert reports an outcome without physically changing a signal. Emergency routing applies green extensions to the clear path. Green duration clamps and state-specific operations remain in Java even when the policy file changes. See the [DSL reference](rules.md) for the full rule catalog and syntax details.

# 6. Testing, Verification and Results

The [testing report](testing.md) maps all 13 test classes to the requirements and records input partitions, expected outcomes and per-class counts. The following examples show why the edge values were selected.

| Contract | Representative test points | Expected outcome |
|---|---|---|
| Green from 30 s | Add 59/60/61 s or subtract 19/20/21 s | 89/90/90 s and 11/10/10 s |
| Telemetry | Lanes 0 and 10,000 are valid. −1 and 10,001 are invalid. Speeds 0 and 200 are valid. | Reject out-of-range and non-finite inputs, and total queue overflow |
| Queue and silence thresholds | HeavyQueue 20/21, SensorLost 30/31 s | Strict > excludes equality |
| Reading count | 0/1/10/11 and two versus three qualifying HeavyQueue readings | Stored history accepts 1 through 10. HeavyQueue needs three. |
| Midnight window | 22:59, 23:00, 00:00, 04:59, 05:00 | With B3 queue under 3, false/true/true/true/false |
| Routing | Same endpoint, blocked endpoint, tie, isolated goal | Singleton, empty, first sorted shortest path, empty |
| Worker lifecycle | Submit before start, bad ID then valid work, queue cancellation, callback close | Reject invalid operations, account for deliveries and reach idle |

Black-box cases verify observable behavior at these boundaries. White-box cases inspect lock modifiers, exercise branches and isolate invariant failures. Runtime assertions are enabled during Maven testing and demo execution. The [assertion transcript](evidence/current-assertions.txt) records an `AssertionError` from a deliberately invalid intersection. The baseline suite contained 216 passing tests. Additional ADT, lifecycle, parser and model regressions brought the total to 235. The [bug log](bug-log.md) documents the four deliberate mutations.

The [experiment transcript](evidence/current-experiments.txt) records two edits made in temporary policy files. Raising HeavyQueue's threshold from 20 to 30 with N=3 kept 11 valid policies and changed HeavyQueue from 1 firing and 1 effective action to 0 and 0. The five-rule recovery input loaded two rules and reported three problems on lines 2, 3 and 4. The valid first and last rules fired. The lexer-corrupted rule contributed no command.

The [clean Maven run in `docs/evidence/current-tests.txt`](evidence/current-tests.txt) completed with the following result.

```text
Tests run: 235, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

# 7. System Demonstration and Results

`mvn -q compile exec:exec` starts the two-worker demo and loads the shipped policy and scenario. The demonstration processes 137 events and loads 11 rules without errors.

| Event time | Illustrative input or condition | Observed result |
|---|---|---|
| 07:01 | A1 lanes 8/8/10 and B1 lanes 2/2/2 | Spillover extended A1 green from 30 to 40 s |
| 07:02 | Three qualifying A1 readings and pedestrian demand at A2 | HeavyQueue extended A1 to 55 s. Pedestrian added a walk phase at A2. |
| 07:03 | Accident at B1 and B2 sensor silence | Detour A1 → A2 → A3 → B3. B2 was first marked degraded. |
| 07:06 | A1 emergency flag | Priority route A1 → A2 → A3 → B3 with a request for +30 s green at each junction |
| 23:30 and 05:10 | Night window, then daytime tick | B3 entered flashing yellow and later resumed normal mode |

The final green durations were A1 35 s, A2 60 s, A3 60 s, B1 30 s, B2 30 s and B3 60 s. A1 was on the long cycle and all junctions were in normal mode. The sequential and concurrent verbose output agreed from the command-log heading through the final state. The demo comparison tests repeat the shipped case 40 times. For direct worker overlap, the separate latch test in section 4.1 verifies simultaneous callbacks. The modified policy in section 6 demonstrates runtime interpretation using the same Java code. See the [demo evidence](evidence/current-experiments.txt).

# 8. Course Concepts and Their Application in SmartTraffic

The table connects Software Construction concepts to SmartTraffic’s design, implementation and tests. Sections 2–4 explain the principal concepts in detail.

::: {.syllabus-table}

| Software Construction Concept | Application Status | Application in SmartTraffic / Reason |
|---|---|---|
| Software design and modelling | Applied | The architecture separates telemetry acquisition, policy interpretation and command application. `Main` composes the parser, replayer, agent, grid and journal. |
| UML | Applied | The [class and sequence diagrams](uml.md) describe ownership, interfaces, dependencies and event delivery across subsystem boundaries. |
| Static checking | Applied | Java 17 checks assignments and method calls at compile time. Generics constrain values such as `List<Command>`, and sealed declarations restrict the permitted `Expr` and `Command` variants. |
| Runtime validation | Applied | `TelemetryRecord` checks lane values, speeds and totals that types alone cannot validate. `PolicyParser.parse()` rejects invalid policy syntax and semantics. |
| Test-first programming | Partially Applied | The baseline suite already existed. For subsequent bug fixes, failing regression tests were run before the corresponding implementation changes and rerun after the fixes. See [`docs/bug-log.md`](bug-log.md). |
| Black-box testing | Applied | `RuleSemanticsTest.heavyQueue()` checks firings for specified reading histories through observable results. |
| White-box testing | Applied | `CoreAdtInvariantTest` corrupts isolated objects through reflection, and `IntersectionTest` checks synchronization modifiers. |
| Equivalence partitioning and boundary-value analysis | Applied | `IntersectionTest` separates invalid, ordinary and clamped adjustments, then distinguishes 59, 60 and 61 seconds added to an initial 30 seconds. |
| Unit testing | Applied | JUnit 5 tests exercise components such as `TelemetryRecord`, `Intersection` and `RouteFinder`. The full suite also includes integration tests. |
| Designing specifications | Applied | The contract for `RouteFinder.shortestRoute()` describes the admissible endpoints, blocked vertices, shortest result and tie-break. |
| Preconditions and postconditions | Applied | `Intersection.extendGreen()` requires a positive duration and guarantees the clamped result and the previous value. |
| Declarative versus operational specifications | Applied | The green-time contract states a relationship between values. Widened arithmetic and assignment implement that relationship. |
| Defensive programming and preventive design | Applied | Constructors reject invalid input, immutable events prevent state changes after enqueueing, and overflow checks prevent invalid calculations from reaching the model. |
| Runtime assertions | Applied | ADT boundary checks detect internal invariant violations under `-ea`. Explicit exceptions validate public input independently of assertion settings. |
| Bug reproduction and localization | Applied | Four deliberate mutations produced eight test failures in total. The [assertion trace](evidence/current-assertions.txt) locates an invalid green-duration check at entry to `Intersection.id()`. |
| Root-cause analysis and bug resolution | Applied | An invalid reading could leave the idle counter positive because accounting preceded validation. `Agent.submit()` now validates the reading’s zone before incrementing the counter. |
| Regression testing | Applied | The pending-count regression checks that an invalid reading leaves idle detection and later submissions usable. The [bug log](bug-log.md) records additional regression cases. |
| Mutability, immutability and risks of mutation | Applied | Intersections and the journal hold changing state. Readings and commands are immutable. Monitors guard shared mutation, and snapshots prevent callers from changing internal collections. |
| Mutation and method contracts | Applied | `Intersection.record()` validates the reading before updating the history and last-seen time. Boundary checks enforce the receiver’s invariant around the update. |
| Defensive copying | Applied | `TelemetryRecord` detaches the lane list from caller-owned storage. `EventJournal.snapshot()` returns a stable unmodifiable copy. Tests cover both cases. |
| Recursive algorithms and recursive subproblems | Applied | `RouteFinder.search()` looks for a shortest suffix from the current vertex, excluding blocked vertices and vertices already on the path. |
| Recursive implementation, base cases and termination | Applied | The search returns a singleton at the goal and empty at a dead end. Each recursive call adds one vertex, decreasing the number of unvisited vertices. |
| Prevention of common recursion errors | Applied | A branch-local path excludes cycles. Backtracking removes the child before trying a sibling. `RoadNetworkAndRouteTest` checks cyclic inputs and shortest lengths against a breadth-first oracle. |
| Recursive data types | Applied | `Expr.And`, `Expr.Or` and `Expr.Not` contain smaller expressions. Metric comparisons, flag tests and time windows are leaves. |
| Abstraction and abstract data types | Applied | An `Intersection` exposes operations for signals and readings while hiding the deque and synchronization details. Its contract describes the observable junction state. |
| ADT implementation in Java | Applied | `RoadNetwork` and `EventJournal` use private fields, controlled public methods and unmodifiable values or snapshots. |
| Abstraction functions and representation invariants | Applied | The intersection’s abstraction function interprets valid fields as a junction and its recent history. Its representation invariant restricts concrete state, including green bounds and reading order. |
| ADT invariants and method contracts | Applied | A valid receiver and positive duration are assumptions for `extendGreen()`. Preserving the invariant and returning the specified clamped change are distinct obligations. |
| ADT testing and representation exposure prevention | Applied | `CoreAdtInvariantTest` checks invalid representations and the grid’s intentional live handle. Intersection and journal tests check that returned snapshots cannot corrupt their ADTs. |
| Regular expressions | Applied | `ScenarioReplayer.parseLine()` uses regex-based `String.split` for commas and the escaped vertical bar between lane counts. The policy language uses ANTLR parsing. |
| Grammars and ANTLR grammar design | Applied | `TrafficPolicy.g4` separates lexer tokens such as `NUMBER` from productions such as `ruleDef`. Labelled expression alternatives guide the visitor and establish precedence. |
| Parser generators and parser generation | Applied | Maven’s `antlr4-maven-plugin` generates Java lexer, parser and visitor sources from `TrafficPolicy.g4`. `PolicyParser` uses the generated classes. |
| Parse tree traversal and AST construction | Applied | `PolicyBuilder.visitRuleDef()` visits the condition and ordered action contexts, then constructs immutable `Rule`, `Expr` and `Command` values. `PolicyParserTest` checks the resulting AST. |
| Syntax and semantic error handling | Applied | The parser records syntax diagnostics and rejects damaged rules. Semantic checks reject cases such as duplicate names and unknown junction IDs. Recovery tests keep valid neighbors when the parser can resume. |
| Little languages and domain-specific language design | Applied | The external TrafficPolicy language expresses scheduling, congestion, emergency routing and sensor failure rules using a traffic-specific vocabulary. Eleven rules run in the simulation. |
| Representing code as data | Applied | `RuleEngine` interprets immutable condition and action values. Changing HeavyQueue’s threshold changes firing behavior without changing Java. |
| Concurrent programming and message passing | Applied | `Agent` routes readings to zone queues and broadcasts tick deliveries. A worker consumes each zone’s queue. |
| Shared-memory concurrency | Applied | The workers share the engine, grid and journal. They can read or change the same intersection through the grid even when processing different zone queues. |
| Race conditions and synchronization | Applied | Intersection monitors protect read-modify-write operations. Rule locks serialize data-driven evaluation of the same rule, and the idle condition coordinates waiting and signaling. Cross-zone command order can still affect valid outcomes. |
| Concurrent testing and debugging | Applied | Latches in `RuntimeConcurrencyRegressionTest` establish overlap between worker callbacks. Lifecycle regressions, structural checks and stress tests exercise specific races and sampled schedules. |

:::

# 9. Limitations and Future Work

The network and traffic are simulated. Route search enumerates simple paths and is practical for this grid. A larger unweighted city model could use breadth-first search. Signal policies are level-triggered and have no priority resolver, which can cause repeated commands.

Replay orders readings and batches ticks, and the shipped behavior has verified repeatability. Independent producers can expose mixed cross-zone readings. Tick batches and different rules can produce order-dependent results if commands conflict. Applying a route is a series of synchronized intersection operations. A consistent multi-junction snapshot or transactional command scheduler would require a stronger coordination design.

History is fixed at ten observations, and the parser uses ordinary ANTLR recovery, which can skip damaged input when a rule boundary is lost. The tests include sampled scheduling and malformed input cases. They do not establish numerical coverage or behavior under every schedule. An interruption-resistant custom handler can also delay shutdown.

# 10. Conclusion

SmartTraffic separates traffic policy from execution, applies immutable event and policy values to bounded live state, and uses two queue-driven workers to integrate sensing, decisions and actions. The implementation demonstrates the twelve technical topics through concrete Java contracts, grammar and AST traversal, recursive routing, monitor-protected updates and observable tests. All 235 tests pass. The invariant test, default simulation, threshold change and malformed-policy recovery exercise the main design boundaries.

# Appendix A. Private representation checks

::: {.report-appendix}

These excerpts are from the four ADTs described in section 3.1. The public boundary assertions call these private predicates.

### Intersection

```java
private boolean checkRep() {
    if (id == null || id.isBlank()) return false;
    if (greenSeconds < MIN_GREEN || greenSeconds > MAX_GREEN) return false;
    if (walkPhases < 0) return false;
    if (cycle == null || mode == null || lastSeen == null) return false;
    if (recent == null || recent.size() > WINDOW) return false;
    Instant previous = null;
    for (TelemetryRecord r : recent) {
        if (r == null) return false;
        if (!r.intersectionId().equals(id)) return false;
        if (previous != null && r.timestamp().isBefore(previous)) return false;
        previous = r.timestamp();
    }
    return recent.isEmpty() || lastSeen.equals(recent.getLast().timestamp());
}
```

### RoadNetwork

```java
private boolean checkRep() {
    if (adjacency == null || zones == null) return false;
    if (!adjacency.keySet().equals(zones.keySet())) return false;
    for (Map.Entry<String, List<String>> e : adjacency.entrySet()) {
        String u = e.getKey();
        if (u == null || u.isBlank() || e.getValue() == null) return false;
        String zone = zones.get(u);
        if (zone == null || zone.isBlank()) return false;
        String previous = null;
        for (String v : e.getValue()) {
            if (v == null || v.isBlank()) return false;
            if (v.equals(u)) return false;
            // Neighbours are sorted and distinct.
            if (previous != null && previous.compareTo(v) >= 0) return false;
            previous = v;
            List<String> back = adjacency.get(v);
            if (back == null || !back.contains(u)) return false;
        }
    }
    return true;
}
```

### SystemGrid

```java
private boolean checkRep() {
    if (network == null || intersections == null) return false;
    if (!intersections.keySet().equals(network.nodes())) return false;
    for (Map.Entry<String, Intersection> e : intersections.entrySet()) {
        if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null
                || !network.contains(e.getKey())
                || !e.getKey().equals(e.getValue().id())) return false;
    }
    return true;
}
```

### EventJournal

```java
private boolean checkRep() {
    if (entries == null) return false;
    for (EventLog e : entries) {
        if (e == null) return false;
    }
    return true;
}
```

:::
