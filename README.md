# SmartTraffic Agent

**Smart Cities & Transport** · SE-314 Software Construction semester project

SmartTraffic Agent simulates traffic management at six intersections in two zones. Fixed signal schedules cannot respond to a growing queue, a pedestrian request, an emergency vehicle, or a silent sensor. SmartTraffic uses timestamped observations and operator-written rules to decide when to adjust simulated signals, issue a route advisory, or report a problem.

The system is agentic because it operates a **sense–decide–act** loop. It reads telemetry, evaluates explicit policies against the current grid state, and automatically applies and logs commands when conditions match. All decisions follow the rules in the policy file.

## Contents

- [Key features](#key-features)
- [System architecture](#system-architecture)
- [Technology stack](#technology-stack)
- [Getting started](#getting-started)
- [Traffic Policy Language](#traffic-policy-language)
- [Software Construction concepts](#software-construction-concepts)
- [Testing and verification](#testing-and-verification)
- [Demonstration](#demonstration)
- [Repository structure](#repository-structure)
- [Documentation](#documentation)
- [Limitations](#limitations)
- [Authors](#authors)

## Key features

- **Telemetry ingestion:** Replay timestamped lane queues, average speeds, pedestrian requests, emergency and accident flags, and clock ticks.
- **Automated signal control:** Adjust green durations and cycles, add pedestrian walk phases, and switch to flashing yellow within the configured policy windows. Green durations stay between 10 and 90 seconds.
- **Congestion and sensor monitoring:** Act on recent queue and speed measurements. Detect sensor silence, switch the affected intersection to degraded operation, and recover on a new reading.
- **Emergency routes and detours:** Recursively find a shortest clear route that avoids blocked intersections. Emergency priority extends green time along that route. An accident policy can issue a detour advisory and an alert.
- **Policy parsing and interpretation:** Generate the lexer and parser with ANTLR, build an immutable AST, and interpret its conditions and commands at runtime. Report invalid rules and continue with valid rules that can be recovered.
- **Concurrent workers and state checks:** Run one worker per zone, synchronize updates to shared junction state and the journal, and check ADT representation invariants with assertions.

## System architecture

```mermaid
flowchart TD
    Policy["TrafficPolicy rules"] --> Parser["PolicyParser · ANTLR lexer and parser"]
    Parser --> Visitor["PolicyBuilder · immutable rule AST"]
    Scenario["Scenario CSV · readings and ticks"] --> Replay["ScenarioReplayer"]
    Replay --> Agent["Agent · per-zone queues"]
    Direct["Direct event producers"] --> Agent
    Agent --> A["ZoneA worker"]
    Agent --> B["ZoneB worker"]
    A --> Engine["RuleEngine"]
    B --> Engine
    Visitor --> Engine
    Engine -->|Ingest readings and apply commands| Grid["SystemGrid · intersection state"]
    Grid -->|Read telemetry through GridContext| Engine
    Grid -->|Search routes when needed| Routing["RouteFinder · RoadNetwork"]
    Engine -->|Append command outcomes| Journal["EventJournal"]
```

The replayer sends each reading to its intersection’s worker and broadcasts ticks to both zones. The engine records readings before evaluating the relevant data-driven rules. Each worker evaluates the time-driven rules it owns on ticks. Matching rules issue commands, and the engine records their outcomes in the journal.

**Ordered replay:** The default demo waits for work to finish after each reading and after each timestamp’s tick batch. This ensures same-time readings are processed before the ticks. The sequential mode runs the engine directly on the calling thread.

**Direct submissions:** Producers using `Agent.submit()` without replay barriers can have events processed simultaneously by different workers. Each zone queue preserves its delivery order. Individual intersection operations are synchronized, while cross-zone reads and commands can still interleave.

See the [UML diagrams](docs/uml.md) and [system design](docs/system-design.md) for class relationships, sequence diagrams, and synchronization boundaries.

## Technology stack

| Technology | Role |
|---|---|
| Java | JDK 17 or newer. Maven compiles with `maven.compiler.release=17`. |
| Apache Maven | Build and execution. Verified with Maven 3.6.3. The project does not pin a Maven distribution. |
| ANTLR 4.13.2 | Grammar-based lexer and parser generation, generated visitor interfaces, and runtime. |
| JUnit Jupiter 5.10.2 | Automated tests run by Maven Surefire 3.2.5. |

Dependency and plugin versions are defined in [pom.xml](pom.xml).

## Getting started

Install a JDK, Maven, and Git. Maven needs network access on the first build unless its dependencies and plugins are already cached.

```bash
git clone https://github.com/MuteeUllah007/Smart-Traffic-Agent.git
cd Smart-Traffic-Agent
java -version
mvn --version
```

Run the following commands from the repository root.

**Build:** Generate the ANTLR sources and compile the application.

```bash
mvn compile
```

**Default demonstration with zone workers:**

```bash
mvn -q compile exec:exec
```

**Sequential demonstration:**

```bash
mvn -q compile exec:exec \
  '-Dexec.args=-ea -classpath %classpath traffic.engine.Main rules/traffic.rules scenarios/demo.csv --sequential'
```

**Complete test suite:**

```bash
mvn clean test
```

The default demo enables Java assertions with `-ea`, and Surefire enables them for the tests. Keep `-ea` when using the explicit demo arguments above. Add `--verbose` to those arguments to include commands that did not change state.

## Traffic Policy Language

TrafficPolicy defines conditions and actions in text. Operators can change when a command fires without editing or recompiling Java source. These three rules are copied from [rules/traffic.rules](rules/traffic.rules).

```text
rule HeavyQueue when queue(A1) > 20 for 3 readings then extendGreen(A1, 15);
rule Ambulance when emergency(A1) then clearRoute(A1, B3);
rule SensorLost when silence(B2) > 30 then markDegraded(B2);
```

| Rule | Condition and action |
|---|---|
| `HeavyQueue` | If each of A1’s latest three readings has more than 20 queued vehicles, extend A1’s green by 15 seconds, up to the maximum. |
| `Ambulance` | If a reading flags an emergency at A1, find a shortest clear route to B3 and extend green time along it if a route exists. |
| `SensorLost` | On a clock tick, mark B2 degraded if it has reported no reading for more than 30 seconds. |

Copy the policy and scenario files, edit the copies, and pass their paths with `-Drules` and `-Dscenario`. This command uses the default paths explicitly so you can substitute your own.

```bash
mvn -q compile exec:exec -Drules=rules/traffic.rules -Dscenario=scenarios/demo.csv
```

Use [scenarios/demo.csv](scenarios/demo.csv) as the input template. Keep timestamps in nondecreasing order, separate lane counts with vertical bars, and use `timestamp,TICK` rows for clock events. The [DSL reference](docs/rules.md) describes the grammar, actions, and all 11 rules.

## Software Construction concepts

| Topic | Implementation |
|---|---|
| UML Diagrams & Architectural Specs | Class, sequence, and state diagrams describe the grid, policy pipeline, and worker interactions. |
| Defensive Contracts (Pre/Postconditions) | `Intersection.extendGreen()` specifies valid arguments and the clamped result. `TelemetryRecord` validates readings at construction. |
| Equivalence Partitioning & Test-First | `IntersectionTest` covers invalid, ordinary, and clamped durations. Subsequent bug fixes used failing regression tests before corrections. |
| Immutability & Defensive Copying | `TelemetryRecord`, `Command`, and `EventLog` are immutable. `TelemetryRecord` copies the lane list and `Rule` copies the action list. |
| Recursive Search Routing | `RouteFinder.shortestRoute()` explores legal paths recursively, backtracks, and selects the shortest path. |
| ADTs (Rep Invariants & Abs Functions) | `Intersection`, `RoadNetwork`, `SystemGrid`, and `EventJournal` document their abstractions and check representation invariants. |
| Prevention of Representation Exposure | Reading and journal snapshots are unmodifiable. `SystemGrid` shares live `Intersection` objects through their synchronized API and keeps its map private. |
| ANTLR Grammar (.g4) Design | `TrafficPolicy.g4` defines rule syntax, comparison operators, condition precedence, and actions. |
| AST Construction & Parse Tree Traversal | `PolicyBuilder.visitRuleDef()` visits the condition and actions and creates immutable `Rule`, `Expr`, and `Command` values. |
| Shared-Memory / Message-Passing Model | `Agent` delivers events through per-zone blocking queues. Workers share the grid and journal. |
| Thread Safety & Race Condition Proofs | Intersection monitors protect signal updates, per-rule locks serialize evaluation of the same data-driven rule, and idle signaling coordinates replay and shutdown. |
| DSL Execution Engine (Code as Data) | `RuleEngine` interprets parsed conditions and dispatches matching commands through `SystemGrid.apply()`. |

The [technical report](docs/report.md) explains the contracts, termination proof, parsing pipeline, and concurrency guarantees in detail.

## Testing and verification

The JUnit suite uses equivalence partitioning and boundary-value analysis, such as checking green changes below, at, and above the cap. Black-box tests check observable rule behavior. White-box tests inspect synchronization and deliberately violate invariants in isolated objects to verify that assertions catch them.

Regression tests cover event ordering, cross-zone triggers, malformed rules, and worker shutdown. Concurrency tests use latches to confirm that both zone callbacks can overlap and a barrier to exercise start, submit, and close races. The [bug log](docs/bug-log.md) records four deliberate fault reproductions. For example, removing same-time event sorting made a replay ordering test fail and caused B2 to be marked degraded repeatedly in the demo test. In a separate invariant test, the `AssertionError` stack trace identified the entry check in `Intersection.id()` after the test set an isolated intersection’s green duration below the minimum.

The clean Maven run completed successfully.

```text
Tests run: 235, Failures: 0, Errors: 0, Skipped: 0
```

See the [testing guide](docs/testing.md) for test classifications, boundaries, and results.

## Demonstration

Selected lines from `mvn -q compile exec:exec` show congestion relief at A1, a degraded sensor at B2, and the emergency route from A1 to B3.

```text
Rules: 11 loaded from rules/traffic.rules, 0 problem(s)
Scenario: 137 events from scenarios/demo.csv (one worker thread per zone: [ZoneA, ZoneB])

2026-12-05 07:02:00 [HeavyQueue] extendGreen(A1, 15) -> A1 green 40s -> 55s
2026-12-05 07:03:00 [SensorLost] markDegraded(B2) -> B2 marked degraded (fixed timing)
2026-12-05 07:06:00 [Ambulance] clearRoute(A1, B3) -> priority route A1 -> A2 -> A3 -> B3 (+30s green each)
```

Final green durations were A1 35 s, A2 60 s, A3 60 s, B1 30 s, B2 30 s, and B3 60 s. The sequential and worker-based runs of this scenario produced the same command log and final state.

## Repository structure

```text
.
├── pom.xml                                  Maven build
├── rules/traffic.rules                      TrafficPolicy rules
├── scenarios/demo.csv                       Demonstration events
├── src/
│   ├── main/
│   │   ├── antlr4/traffic/dsl/gen/TrafficPolicy.g4
│   │   └── java/traffic/
│   │       ├── dsl/                         Parser, visitor, and policy values
│   │       ├── engine/                      Replay, workers, and rule execution
│   │       ├── grid/                        Network and intersection state
│   │       ├── model/                       Telemetry, commands, and journal
│   │       └── routing/                     Recursive route search
│   └── test/java/traffic/                   JUnit tests
└── docs/                                    Report, diagrams, and verification
```

## Documentation

| Document | Contents |
|---|---|
| [Technical report](docs/report.md) | Design, implementation, correctness arguments, and results |
| [UML diagrams](docs/uml.md) | Class, architecture, and sequence diagrams |
| [System design](docs/system-design.md) | Components, state transitions, and event flow |
| [DSL reference](docs/rules.md) | Grammar, conditions, commands, and example policies |
| [Testing documentation](docs/testing.md) | Test partitions, boundary cases, and regression coverage |
| [Bug reproduction and localization log](docs/bug-log.md) | Fault reproductions, assertion localization, and fixes |
| Public verification evidence | [Maven tests](docs/evidence/current-tests.txt), [runtime assertions](docs/evidence/current-assertions.txt), and [demo experiments](docs/evidence/current-experiments.txt) |

## Limitations

The agent controls an in-memory simulation with scripted telemetry. The replay barriers order the shipped scenario, while concurrent direct submissions can observe different cross-zone snapshots or produce different valid command orders. A route extension updates intersections individually rather than as a single transaction. Recursive search enumerates simple paths and is intended for the small demonstration network.

## Authors

| Name | CMS |
|---|---|
| Mutee Ullah Akhtar | 507482 |
| Syed Abdul Momin Bukhari | 501993 |

**BESE15A** · SE-314 Software Construction · SEECS, NUST

**Instructor:** Dr. Sidra Sultana
