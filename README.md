# SmartTraffic Agent

A rule-driven **traffic-management agent** for a small city of six intersections, built for SE314 Software Construction
(semester project and Assignment 2).

The agent runs the classic loop **sense -> decide -> act**:

* **sense**: simulated sensor readings (queue lengths, speed, accident / emergency / pedestrian flags) stream in;
* **decide**: rules written by a person in a small **little language** (an ANTLR-based DSL) are evaluated against the live state;
* **act**: matching rules issue commands (longer green, emergency route, detour, alert, ...) which are applied to the city and logged.

One rule looks like this:

```
rule HeavyQueue when queue(A1) > 20 for 3 readings then extendGreen(A1, 15);
```

The shipped rules file has **11 rules**; see [docs/rules.md](docs/rules.md).

## Requirements

* Java 17 or newer (the code uses records, sealed interfaces and `instanceof` patterns)
* Maven 3.8+ (internet needed the first time, to download ANTLR and JUnit)
* Git

On Ubuntu: `sudo apt install openjdk-17-jdk maven git`

## Build, test, run

```bash
mvn test                              # generates the parser from the grammar, compiles, runs all tests
mvn -q compile exec:exec              # runs the demo (assertions on) with rules/traffic.rules and scenarios/demo.csv
mvn -q compile exec:exec -Drules=rules/traffic.rules -Dscenario=scenarios/demo.csv
```

If Maven gives you trouble, `scripts/dev-build.sh [test|run|all]` builds and tests without Maven using the Ubuntu packages
`openjdk-17-jdk antlr4 junit5 libantlr4-runtime-java`.

Demo options (when running `traffic.engine.Main` directly): `--verbose` also prints commands that changed nothing;
`--sequential` runs on one thread (the output must be identical).

## Project layout

```
rules/traffic.rules                   the 11 rules, in the little language
scenarios/demo.csv                    deterministic simulated telemetry (137 events across a morning, a night and the next morning)
src/main/antlr4/traffic/dsl/gen/      TrafficPolicy.g4  - the grammar
src/main/java/traffic/
    model/      immutable data: TelemetryRecord, Command (sealed), EventLog;  EventJournal (thread-safe log)
    grid/       ADTs: Intersection, RoadNetwork, SystemGrid
    routing/    RouteFinder - recursive shortest-route search
    dsl/        AST (Expr, Rule), evaluator context, ANTLR visitor (PolicyBuilder), PolicyParser with error recovery
    engine/     RuleEngine, Agent + ZoneAgentWorker (threads), ScenarioReplayer, Main
src/test/java/traffic/                216 JUnit 5 tests
docs/                                 report, rules reference, UML, bug log, Git workflow, viva preparation
```

## Design in one paragraph

Data that flows through the system (`TelemetryRecord`, `Command`, `EventLog`) is **immutable**. State lives in a few **ADTs**
(`Intersection`, `RoadNetwork`, `SystemGrid`) that document an abstraction function and rep invariant and verify the invariant
with `assert checkRep()` in every public method. Rules text is turned into an **AST** by an ANTLR visitor and evaluated
recursively. At run time one **worker thread per zone** takes events from its own queue (message passing) and applies commands
to the shared grid, whose intersections are individually thread-safe (shared memory). The agent works in **event time**, so a
whole day replays in milliseconds and runs are repeatable.

## Where to read next

1. [docs/report.md](docs/report.md): the design, the reasoning behind each concept, the proofs
2. [docs/rules.md](docs/rules.md): the language and the 11 rules
3. [docs/uml.md](docs/uml.md): class and sequence diagrams
4. [docs/bug-log.md](docs/bug-log.md): four bugs found, reproduced, localized and fixed
5. [docs/git-workflow.md](docs/git-workflow.md): how the repository is organised and how to review it
