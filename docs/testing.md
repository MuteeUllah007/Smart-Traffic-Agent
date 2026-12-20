# SmartTraffic testing evidence

The supplied [historical transcript](evidence/baseline-tests.txt) records 216 passing tests, four deliberately reintroduced faults, and a clean run after restoration. It is preserved locally. The [bug log](bug-log.md) quotes the relevant failure lines and identifies the historical test names. The evidence establishes the results of those reproductions. The chronology of the original fixes, defect discovery and test authoring is unverified.

The current results below come from the checked-out code at `c8a5d61` with documentation and evidence changes. Test counts include parameterized invocations. Black-box tests exercise observable contracts. White-box tests target implementation structure or inject private state. Integration tests can use either approach. No code coverage percentage was measured.

## Test class inventory

The actual counts are from the [current clean Maven run](evidence/current-tests.txt). Each row passed with zero failures, errors and skips. `Fixtures` and `TestData` supply inputs and have no separate test invocations.

| Test class | Requirement | Partitions and boundaries exercised | Expected behavior | Method | Actual |
|---|---|---|---|---|---|
| `IntersectionTest` | ADT state, bounds, safe snapshots, synchronization | Initial state, legal and illegal duration, exact and crossed clamps, empty and full history, fresh and out-of-order readings, mode transitions, concurrent readers and writers | Clamps, rejects invalid input, retains newest readings, preserves invariants and returns consistent snapshots | Mixed. API partitions, reflection, seeded operations and stress | 37 passed |
| `CoreAdtInvariantTest` | Runtime RI assertions, ownership and construction | Green 9, empty grid map, null journal element, blank ID and zone, null zone, live intersection handle | Three corrupted objects throw `AssertionError`; invalid network inputs are rejected; the live handle changes its own intersection safely | Mixed. Private state injection plus public contracts | 5 passed |
| `TelemetryRecordTest` | Immutable validated telemetry | Null and blank IDs, empty and invalid lists, lane and total limits, speed limits, null timestamp, mutable source and returned list | Valid values are preserved, invalid inputs rejected and mutable aliases prevented | Black-box | 22 passed |
| `CommandAndLogTest` | Immutable commands and logs, journal atomicity | Nonpositive versus positive seconds, null and blank names, cycle keywords, empty and populated journal, concurrent appends | Validated value semantics, readable format, detached snapshots, synchronized methods and preserved entries | Mixed. Public contracts and reflection | 12 passed |
| `RoadNetworkAndRouteTest` | Immutable graph, shortest recursive routing | Symmetric versus invalid roads, self-route, ties, blocked endpoints and paths, cycles and no route, unknown and null inputs | Stable shortest legal path confirmed against BFS for every demo pair, empty where unreachable, immutable results | Mixed. Public route oracle with cases targeting recursive base and backtrack paths | 13 passed |
| `PolicyParserTest` | DSL parsing, visitor, recovery and semantic validation | Valid and invalid tokens and rules, neighboring recovery, trailing junk, known and unknown IDs, duplicate names, numeric bounds, precedence and action order | Correct immutable AST and diagnostic locations, malformed rules excluded, all 11 shipped rules loaded | Black-box via parser results and AST structure | 41 passed |
| `RuleSemanticsTest` | Meaning of all 11 shipped rules | Matching and nonmatching flags, strict thresholds, missing data, short and sufficient history, ordinary and wrapping windows | Correct truth values and ordered actions for tested inputs | Black-box | 58 passed |
| `RuleEngineTest` | Dynamic interpretation, rule ownership, shared state | Owner and non-owner triggers, related and unrelated readings, tick versus reading, repeated effects, bad reading, route around accident | Correct evaluation and command log, one owner per time-driven rule, rejected bad readings | Black-box integration | 14 passed |
| `ScenarioReplayerTest` | Validated replay input and event-time order | Reading or tick, comments and headers, invalid CSV, equal or backward time | Stable readings-before-ticks ordering, line-specific diagnostics and shipped scenario loads | Black-box | 11 passed |
| `AgentTest` | Worker lifecycle, queue delivery and failure isolation | Idle or running, rejected lifecycle calls and unknown target, broadcast tick, runtime failure and injected assertion error, concurrent producers | Valid deliveries complete, failures reported and subsequent events handled | Mixed. Public lifecycle plus injected worker failure | 8 passed |
| `RuntimeConcurrencyRegressionTest` | Shutdown accounting, overlap and ordering | Invalid then valid submission, running shutdown with queued work, callback close, start/submit/close race, cross-zone dependency and tick barriers, conflicting commands | Rejection does not strand work, joins are outside the lifecycle monitor, both callbacks overlap, relevant changes re-evaluate, clamp order can change a valid result | Mixed. Latches and public outcomes plus structural reflection | 9 passed |
| `DemoDeterminismTest` | Shipped replay integration | Sequential reference versus 40 worker replays, silent versus reporting B2 | Matching sorted logs and one effective B2 degradation | Black-box integration | 2 passed |
| `MainSmokeTest` | CLI integration | Shipped inputs, sequential mode and mixed valid/invalid rules | Every shipped rule fires in the demo, summaries agree and valid rules still run under recovery | Black-box integration | 3 passed |

## Equivalence partitions and boundary values

The tables identify representative cases exercised in the current suite. An expected outcome in these tables is a test oracle for the listed inputs.

### Signal and telemetry

| Input or partition | Representative values | Expected behavior | Tests |
|---|---|---|---|
| Extend green from 30 s | 1, 59, 60, 61, `Integer.MAX_VALUE` s | 31, 89, 90, 90, 90 s | `IntersectionTest.extendGreenClampsAtMaximum` |
| Shorten green from 30 s | 1, 19, 20, 21, `Integer.MAX_VALUE` s | 29, 11, 10, 10, 10 s | `IntersectionTest.shortenGreenClampsAtMinimum` |
| Invalid adjustment or already clamped | 0, −1, `Integer.MIN_VALUE`; positive adjustment at corresponding limit | Illegal arguments rejected. At the limit the result reports no change | `IntersectionTest`, `CommandAndLogTest` |
| Cars waiting per lane | −1, 0, 10,000, 10,001 | Reject, accept, accept, reject | `TelemetryRecordTest` |
| Aggregate queue | 214,748 or 214,749 lanes at 10,000 each | First gives 2,147,480,000. Second exceeds `Integer.MAX_VALUE` and is rejected | `TelemetryRecordTest.totalQueueMustFitItsIntegerRepresentation` |
| Speed in km/h | −0.1, 0, 200, 200.1, NaN, positive infinity | Only 0 and 200 accepted in this set | `TelemetryRecordTest` |
| Recent observations | Count 0 or −1, or more than 10 readings stored | Reject nonpositive request. Keep the newest 10 observations and return them oldest first | `IntersectionTest` |

### Conditions, reading counts and time windows

| Input or partition | Representative values | Expected behavior | Tests |
|---|---|---|---|
| HeavyQueue | Two vs three qualifying readings at 21, a history with one value at 20, older irrelevant values | Three newest values strictly above 20 required | `RuleSemanticsTest.heavyQueue`, `RuleEngineTest` |
| LightQueue | Four vs five values at 4, a five-reading history including 5 | Five newest values strictly below 5 required | `RuleSemanticsTest.lightQueue` |
| Count syntax and capacity | 0, 1, 10, 11, 2.5, silence with count 3 | Accept 1 and 10 for queue. Reject nonpositive, beyond history, fractional and multi-reading silence | `PolicyParserTest` |
| SensorLost elapsed seconds | 0, 30, 31 from startup without a reading, plus cases relative to latest reading | True only above 30 seconds | `RuleSemanticsTest` |
| Gridlock compound condition | Speed 9.9 with queue 16, speed 10 with queue 16, speed 9.9 with queue 15 | True, false, false | `RuleSemanticsTest.gridlockNeedsBothConditions` |
| Spillover cross-zone | A1/B1 at 26/9, 25/9, 26/10, missing reading | True, false, false, false | `RuleSemanticsTest`, `RuntimeConcurrencyRegressionTest` |
| RushHour | 06:59:59, 07:00:00, 09:29:59, 09:30:00 | False, true, true, false | `RuleSemanticsTest.rushHourWindowIsStartInclusiveEndExclusive` |
| NightMode with low queue | 22:59, 23:00, 00:00, 04:59, 05:00 | False, true, true, true, false. Queue at 3 or no B3 data prevents firing | `RuleSemanticsTest` |
| WakeUp | 04:59, 05:00, 22:59, 23:00 | False, true, true, false | `RuleSemanticsTest` |
| Flags and grammar | Latest true, false or absent flag; mixed `not`, `and`, `or`; parentheses; multiple actions | Latest value governs. Negation precedes conjunction, then disjunction. Actions retain file order | `RuleSemanticsTest`, `PolicyParserTest` |

### Rejection, routing and workers

| Area | Representative partitions and boundaries | Expected behavior | Tests |
|---|---|---|---|
| Rejected model inputs | Null and blank ID, null/empty lane list or null element, null timestamp | Reject null references or elements with `NullPointerException`, blank ID or empty list with `IllegalArgumentException` | `TelemetryRecordTest`, `CommandAndLogTest` |
| Rejected DSL inputs | Missing operand or terminator, illegal `@` inside a rule, unknown ID, duplicate name, invalid clock or empty time window, zero or fractional duration, 400-digit threshold | Diagnose source lines, exclude affected rules and keep recoverable neighbors | `PolicyParserTest`, `MainSmokeTest` |
| Rejected scenario and lookup inputs | Invalid CSV, time reversal, unknown intersection, null route endpoints, invalid graph | Line-numbered CSV errors, unknown lookup and graph errors, null endpoints rejected | `ScenarioReplayerTest`, `RoadNetworkAndRouteTest` |
| Recursive route base and failure cases | From equals to, isolated target, blocked endpoint, cycle | One-node route when usable. Empty for unreachable or blocked. Terminates on tested cycle | `RoadNetworkAndRouteTest` |
| Recursive route choice | A1 to B3 with tied shortest paths or blocked A2/B1 | Sorted-neighbor tie-break and alternate shortest clear path | `RoadNetworkAndRouteTest` |
| Worker lifecycle | Before start, started, second start, closed, second close, zero and nonzero pending | Invalid lifecycle calls rejected; idle returns once pending work is zero; close can be repeated | `AgentTest`, `RuntimeConcurrencyRegressionTest` |
| Invalid and cancelled deliveries | Unknown Z9 then valid A1; queued work during close; worker callback attempts close | Invalid submission leaves no pending count, cancelled work is accounted for, callback close rejected | `RuntimeConcurrencyRegressionTest` |
| Delivery and failure isolation | One reading, tick for all zones, injected runtime exception or assertion failure, concurrent submissions | Correct routing and continued processing after reported failure. Both zone callbacks can enter before either is released | `AgentTest`, `RuntimeConcurrencyRegressionTest` |

## Requirements-to-evidence traceability

| Requirement | Evidence and status |
|---|---|
| Equivalence partitioning, boundary values and test classifications | Current clean suite and the tables above |
| Immutable data and representation exposure | Current telemetry, graph, journal and intersection tests. The grid deliberately shares its live synchronized intersection ADT while retaining ownership of the map |
| AF, RI and private `checkRep()` with assertions | Current `CoreAdtInvariantTest`, source and [assertion transcript](evidence/current-assertions.txt). Constructors check after initialization. The static network factory checks its result |
| Recursive routing, base cases and termination | Current graph/route tests and the [design proof](report.md#33-recursive-routing-and-its-termination). Exhaustive search is bounded by the finite simple paths of the graph |
| ANTLR grammar, custom visitor, recovery and dynamic interpretation | Current parser and rule tests plus the malformed and modified policy [demo runs](evidence/current-experiments.txt) |
| Worker threads, message passing, shared state and lifecycle | Current worker, engine, intersection and journal tests. The overlap test demonstrates concurrent callbacks under direct submission. Sampled scheduling results do not establish all interleavings |
| Bug reproduction and runtime localization | Four historical mutations with exact output in the [bug log](bug-log.md). Current isolated invariant probe localizes an actual assertion independently |
| CLI demonstration and comparisons | Current [demo transcript](evidence/current-experiments.txt) with default, sequential, concurrent, threshold and recovery runs |
| Javadoc, UML and architecture documentation | Source contracts and [UML](uml.md) are repository artifacts. This testing run did not regenerate Javadoc or re-audit every diagram |
| Git branches, atomic commits, PRs and peer reviews | Outside the scope of these test results. Peer review participation and review quality are unverified |

## Current experiments and assertion status

- The default Maven demo loaded 11 rules with zero problems and replayed 137 events. HeavyQueue fired once. A1 finished with 35 seconds of green.
- With verbose output, the concurrent and sequential command logs, summaries and final state compared equal. The comparison starts at the command-log heading because startup identifies the execution mode. It covers the shipped scenario, and the current test suite separately performs 40 replay comparisons.
- In a temporary rules copy, raising HeavyQueue's threshold from 20 to 30 while retaining three readings reduced its fired/effective counts from 1/1 to 0/0.
- In a five-rule temporary policy, the missing number, illegal lexer character and unknown intersection each produced a diagnostic. The first and last valid rules loaded and ran. The complete inputs and output are in [current-experiments.txt](evidence/current-experiments.txt).
- In a scratch copy, the real private `Intersection.checkRep()` detected green at 9 seconds. The test JVM and actual Maven demo JVM each reported assertions enabled for `Intersection`. The stack trace and exit status are in [current-assertions.txt](evidence/current-assertions.txt). The working-tree sources and shipped rules were not edited for these experiments.

The verified comparison describes the shipped replay. Independent direct producers can observe mixed cross-zone state, and conflicting clamped commands can produce different valid end states. The test suite samples concurrency schedules and does not measure coverage. The four historical mutations were preserved from the supplied transcript rather than repeated on a later implementation.
