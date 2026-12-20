# SmartTraffic Agent system design

SmartTraffic Agent evaluates traffic policies against an in-memory road network. A caller supplies timestamped sensor readings and clock ticks. The engine evaluates the applicable rules, applies their commands to the simulated grid, and returns the resulting journal entries.

## System specification

```mermaid
flowchart TD
    City["City layout: intersections, roads, and zones"]
    Start["Simulation start time"]
    Policy["Traffic policy: conditions and actions"]
    ClockZone["Time zone for policy time windows"]
    Inputs["Caller: sensor readings and clock ticks"]

    City --> Grid["Initialize simulated grid"]
    Start --> Grid
    City -->|Known intersection IDs| Validate["Parse and validate policy"]
    Policy --> Validate
    Validate -->|Errors| Diagnostics["Report policy errors to caller"]
    Validate -->|Valid policy| Agent["Configured traffic agent"]
    Grid -->|Initial city state| Agent
    ClockZone --> Agent
    Inputs --> Agent

    Agent --> State["Updated grid: signal timing, modes, and walk phases"]
    Agent --> Journal["Event journal: applied commands and outcomes"]
```

The city layout defines where rules can read data and act. The policy defines when to act and which commands to issue. The caller supplies events after successful setup. Routing advisories and alerts appear in the journal alongside the outcomes of grid changes.

## Startup and policy loading

1. Create a `RoadNetwork` and a `SystemGrid` with a start time. `RoadNetwork.defaultCity()` provides six intersections across `ZoneA` and `ZoneB`.
2. Pass the text of [the policy file](../rules/traffic.rules) and `network.nodes()` to `PolicyParser.parse()`. Maven generates the lexer, parser, and visitor from [the ANTLR grammar](../src/main/antlr4/traffic/dsl/gen/TrafficPolicy.g4). `PolicyBuilder` turns the parse tree into `Rule`, `Expr`, and `Command` objects.
3. Check the returned `ParseResult`. It can contain valid rules alongside errors, such as duplicate rule names or unknown intersections. For a complete policy load, check `ok()` before constructing the `RuleEngine` with the rules, grid, `EventJournal`, and time zone.
4. Run `mvn -q compile exec:exec` to start `traffic.engine.Main` with [the demonstration scenario](../scenarios/demo.csv). The replayer submits readings and ticks through the agent. The sequential mode invokes the engine directly.

## UML class diagram

```mermaid
classDiagram
    class Context {
        <<interface>>
    }
    class Expr {
        <<interface>>
        +eval(Context ctx) boolean
    }
    class Command {
        <<interface>>
    }
    class RuleEngine {
        +onReading(TelemetryRecord reading) List~EventLog~
        +onTick(Instant now, String zoneName) List~EventLog~
    }
    class SystemGrid {
        +ingest(TelemetryRecord reading)
        +apply(Command command) Outcome
    }

    PolicyParser ..> PolicyBuilder : invokes
    PolicyBuilder ..> Rule : builds
    RuleEngine --> "0..*" Rule : evaluates
    RuleEngine ..> GridContext : creates per event
    RuleEngine --> SystemGrid : ingests and applies
    RuleEngine --> EventJournal : appends outcomes
    GridContext ..|> Context
    GridContext --> SystemGrid : reads live state
    Rule --> "1" Expr : condition
    Rule --> "1..*" Command : actions
    Expr ..> Context : queries
    SystemGrid --> "1" RoadNetwork : topology
    SystemGrid *-- "1..*" Intersection : live state
    Intersection --> "0..10" TelemetryRecord : recent readings
    SystemGrid ..> RouteFinder : requests a path
    RouteFinder ..> RoadNetwork : follows roads
    EventJournal --> "0..*" EventLog : stores
```

[`RoadNetwork`](../src/main/java/traffic/grid/RoadNetwork.java) is an immutable, undirected graph with a zone for each intersection. [`Intersection`](../src/main/java/traffic/grid/Intersection.java) holds mutable signal and sensor state. It starts with 30 seconds of green, clamps green time to 10–90 seconds, and retains up to ten readings. When a reading arrives, the intersection rejects timestamps older than its newest stored reading.

[`Rule`](../src/main/java/traffic/dsl/Rule.java) pairs one condition with one or more commands. The condition reads state through `Context`. The [`GridContext`](../src/main/java/traffic/dsl/GridContext.java) implementation exposes the latest sensor flags, recent queue and speed measurements, time since the last reading, and the event's time and time zone.

## UML sequence diagram

```mermaid
sequenceDiagram
    actor Caller
    participant Engine as RuleEngine
    participant Grid as SystemGrid
    participant Junction as Intersection
    participant Rule
    participant Context as GridContext
    participant Journal as EventJournal

    alt Sensor reading
        Caller->>Engine: onReading(reading)
        Engine->>Grid: ingest(reading)
        Grid->>Junction: record(reading)
        Note over Engine: Select data-driven rules whose conditions reference this intersection
    else Zone clock tick
        Caller->>Engine: onTick(now, zoneName)
        Note over Engine: Select time-driven rules owned by zoneName
    end

    loop Each selected rule in policy order
        Engine->>Rule: evaluate(context)
        Rule->>Context: Read condition inputs as needed
        opt Condition queries sensor state
            Context->>Grid: intersection(id)
            Grid-->>Context: intersection
            Context->>Junction: Read telemetry or silence duration
            Junction-->>Context: Sensor state
        end
        Context-->>Rule: Condition inputs
        Rule-->>Engine: Commands if the condition matches, or an empty list
        loop Each returned command
            Engine->>Grid: apply(command)
            Grid-->>Engine: Outcome with description and effective flag
            Engine->>Journal: append(EventLog)
        end
    end
    Engine-->>Caller: Event logs produced by this call
```

- **Reading rules.** `HeavyQueue` extends `A1` green time by 15 seconds when each of the last three readings reports a total queue over 20. The third qualifying reading can trigger the first command, and later readings can trigger it again while the condition holds.
- **Clock rules.** Any condition containing `silence(...)` or a time window is evaluated on ticks. Time windows use the engine's time zone and can cross midnight. `onTick(now)` visits all zones in order, applying the same logic as the per-zone overload.
- **Cross-zone rules.** A rule belongs to the zone of the alphabetically first intersection in its condition. If the condition names none, ownership comes from the first intersection named by an action, with the first zone as the fallback. `Spillover` reads both `A1` and `B1`. A reading from either intersection can trigger it. The engine suppresses a same-time non-owner trigger after the owner fires, and the condition reads the latest processed values.

## UML state diagram

```mermaid
stateDiagram-v2
    [*] --> NORMAL
    NORMAL --> DEGRADED : markDegraded
    FLASHING_YELLOW --> DEGRADED : markDegraded
    NORMAL --> FLASHING_YELLOW : flashingYellow
    DEGRADED --> FLASHING_YELLOW : flashingYellow
    DEGRADED --> NORMAL : accept sensor reading
    FLASHING_YELLOW --> NORMAL : resume
```

The diagram shows commands and readings that change the operating mode. Reapplying a command that sets the current mode leaves it as it is. `resume` changes only `FLASHING_YELLOW`. An accepted sensor reading automatically returns a `DEGRADED` intersection to `NORMAL`.

## Routing and shared state

[`SystemGrid`](../src/main/java/traffic/grid/SystemGrid.java) treats an intersection as blocked when its latest reading reports an accident. [`RouteFinder`](../src/main/java/traffic/routing/RouteFinder.java) recursively searches paths that avoid blocked and already visited intersections, choosing the route with the fewest road segments. Sorted neighbor order makes ties deterministic. The search can grow exponentially with network size.

`reroute(from, to)` records an advisory route or reports that none is available. `clearRoute(from, to)` attempts to add 30 seconds of green at every intersection on the chosen route, subject to the 90-second limit. For example, with `B1` blocked in the default city, the detour from `A1` to `B3` is `A1 → A2 → A3 → B3`.

Each `Intersection` synchronizes its mutable state, and `EventJournal` synchronizes appends and snapshots. The engine API supports callers that dispatch events to one worker per zone. Evaluation and command application happen in separate steps, so another zone can change the grid between them. A `clearRoute` command updates its intersections one at a time. Each logged event records the rule, timestamp, command, and outcome, including whether the operation was effective.
