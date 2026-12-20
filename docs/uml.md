# UML diagrams

The editable diagrams show selected members and relationships from the current source. Record components are private fields with generated public accessors. Static methods are marked with a trailing dollar sign in Mermaid.

## 1. Data model: immutable readings, commands and the log

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
classDiagram
    direction LR
    class TelemetryRecord {
        <<immutable>>
        -String intersectionId
        -List~Integer~ laneQueues
        -int queueLength
        +laneQueues() List~Integer~
        +intersectionId() String
        +timestamp() Instant
        -double avgSpeedKmh
        -boolean emergencyApproaching
        -boolean accident
        -boolean pedestrianRequest
        -Instant timestamp
        +queueLength() int
    }
    class Command {
        <<sealed interface>>
        +describe() String
        +intersectionIds() List~String~
    }
    class ExtendGreen {
        -String intersectionId
        -int seconds
    }
    class ShortenGreen {
        -String intersectionId
        -int seconds
    }
    class ClearRoute {
        -String from
        -String to
    }
    class Reroute {
        -String from
        -String to
    }
    class MarkDegraded {
        -String intersectionId
    }
    class UseCycle {
        -String intersectionId
        -Cycle cycle
    }
    class AddWalkPhase {
        -String intersectionId
    }
    class FlashingYellow {
        -String intersectionId
    }
    class Resume {
        -String intersectionId
    }
    class Alert {
        -String message
    }
    class EventLog {
        <<immutable record>>
        -Instant at
        -String ruleName
        -Command command
        -boolean effective
        -String outcome
        +format(ZoneId) String
    }
    class EventJournal {
        <<thread safe ADT>>
        +append(EventLog)
        +snapshot() List~EventLog~
        +size() int
        -List~EventLog~ entries
        -checkRep() boolean
    }
    Command <|.. ExtendGreen
    Command <|.. ShortenGreen
    Command <|.. ClearRoute
    Command <|.. Reroute
    Command <|.. MarkDegraded
    Command <|.. UseCycle
    Command <|.. AddWalkPhase
    Command <|.. FlashingYellow
    Command <|.. Resume
    Command <|.. Alert
    EventLog --> "1" Command
    EventJournal --> "0..*" EventLog : immutable entries
```

## 2. City state: ADTs and routing

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
classDiagram
    direction LR
    class RoadNetwork {
        <<immutable ADT>>
        +nodes() Set~String~
        +neighbours(String) List~String~
        +zoneOf(String) String
        +zones() Set~String~
        +defaultCity() RoadNetwork$
        -checkRep() boolean
    }
    class Intersection {
        <<thread safe ADT>>
        -String id
        -int greenSeconds
        -Cycle cycle
        -Mode mode
        -int walkPhases
        -Instant lastSeen
        -Deque~TelemetryRecord~ recent
        +record(TelemetryRecord)
        +extendGreen(int) GreenChange
        +shortenGreen(int) GreenChange
        +markDegraded() boolean
        +flashingYellow() boolean
        +resumeNormal() boolean
        +useCycle(Cycle) boolean
        +addWalkPhase() int
        +recentReadings(int) List~TelemetryRecord~
        +silenceSeconds(Instant) long
        -checkRep() boolean
    }
    class SystemGrid {
        <<ADT>>
        +ingest(TelemetryRecord)
        +apply(Command) Outcome
        +blockedIntersections() Set~String~
        +intersection(String) Intersection
        +network() RoadNetwork
        -checkRep() boolean
    }
    class RouteFinder {
        <<utility>>
        +shortestRoute(RoadNetwork, String, String, Set~String~) Optional$
        -search(RoadNetwork, String, String, Set, Set) Optional$
    }
    SystemGrid --> "1" RoadNetwork
    SystemGrid "1" *-- "0..*" Intersection : one per network node
    SystemGrid ..> RouteFinder : ClearRoute, Reroute
    Intersection --> "0..10" TelemetryRecord : recent
    SystemGrid ..> Command
```

## 3. The little language: AST

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
classDiagram
    direction TB
    class Rule {
        <<record>>
        -String name
        -Expr when
        -List~Command~ then
        +evaluate(Context) List~Command~
        +homeIntersection() Optional~String~
    }
    class Expr {
        <<sealed interface>>
        +eval(Context) boolean
        +intersections() Set~String~
        +timeDriven() boolean
    }
    class Compare {
        -Metric metric
        -String intersectionId
        -Cmp cmp
        -double threshold
        -int readings
    }
    class FlagTest {
        -Flag flag
        -String intersectionId
    }
    class TimeWindow {
        -LocalTime start
        -LocalTime end
    }
    class And {
        -Expr left
        -Expr right
    }
    class Or {
        -Expr left
        -Expr right
    }
    class Not {
        -Expr operand
    }
    class Context {
        <<interface>>
        +now() Instant
        +zone() ZoneId
        +values(String, Metric, int) List~Double~
        +flag(String, Flag) boolean
    }
    class GridContext {
        <<implements Context>>
    }
    class PolicyParser {
        +parse(String, Set~String~) ParseResult$
        +parse(String) ParseResult$
    }
    class PolicyBuilder {
        <<package-private visitor>>
        +visitRuleDef(RuleDefContext) Rule
        +visitCompare(CompareContext) Expr
    }
    class ParseResult {
        <<record>>
        +rules() List~Rule~
        +errors() List~String~
        +ok() boolean
    }
    TrafficPolicyBaseVisitor <|-- PolicyBuilder
    PolicyParser ..> TrafficPolicyLexer
    PolicyParser ..> TrafficPolicyParser
    PolicyParser ..> ParseResult
    ParseResult --> "0..*" Rule
    Rule --> "1" Expr
    Rule --> "1..*" Command
    Expr <|.. Compare
    Expr <|.. FlagTest
    Expr <|.. TimeWindow
    Expr <|.. And
    Expr <|.. Or
    Expr <|.. Not
    And --> "2" Expr
    Or --> "2" Expr
    Not --> "1" Expr
    Context <|.. GridContext
    GridContext ..> SystemGrid
    PolicyParser ..> PolicyBuilder
    PolicyBuilder ..> Rule : builds
    Expr ..> Context : eval
```

## 4. Runtime: engine and threads

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
classDiagram
    direction LR
    class Agent {
        -Map queues
        -List~Thread~ threads
        -ReentrantLock idleLock
        -Condition idle
        -eventDone()
        -AtomicInteger pending
        +start()
        +submit(Event)
        +awaitIdle()
        +errors() List~String~
        +close()
    }
    class ZoneAgentWorker {
        <<Runnable>>
        -String zone
        -BlockingQueue~Event~ inbox
        -EventHandler handler
        -Runnable afterEvent
        +run()
    }
    class EventHandler {
        <<functional interface>>
        +handle(Event, String)
        +forEngine(RuleEngine) EventHandler$
    }
    class RuleEngine {
        -List~Rule~ rules
        -List~String~ ownerZones
        -List~Object~ ruleLocks
        -fire(Rule, Context, List~EventLog~) boolean
        +onReading(TelemetryRecord) List~EventLog~
        +onTick(Instant, String) List~EventLog~
        +onTick(Instant) List~EventLog~
    }
    class Event {
        <<sealed interface>>
        +timestamp() Instant
    }
    class Reading {
        -TelemetryRecord record
    }
    class Tick {
        -Instant at
    }
    class ScenarioReplayer {
        +load(Path) List~Event~$
        +replay(List~Event~, Agent)$
    }
    Agent "1" *-- "0..*" Thread : one per zone after start
    Thread ..> ZoneAgentWorker : executes
    Agent "1" *-- "1..*" BlockingQueue : one inbox per zone
    ZoneAgentWorker --> "1" BlockingQueue : consumes
    ZoneAgentWorker ..> Agent : completion callback
    Reading --> "1" TelemetryRecord
    RuleEngine --> "0..*" Rule
    ZoneAgentWorker --> EventHandler
    EventHandler ..> RuleEngine : forEngine
    RuleEngine --> SystemGrid
    RuleEngine --> EventJournal
    Event <|.. Reading
    Event <|.. Tick
    ScenarioReplayer ..> Agent
    Agent ..> Event
```

## 5. Telemetry delivery and action application

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
sequenceDiagram
    participant R as ScenarioReplayer
    participant A as Agent
    participant Q as Zone inbox
    participant W as ZoneAgentWorker
    participant E as RuleEngine
    participant G as SystemGrid
    participant J as EventJournal
    R->>A: submit(Reading)
    A->>A: validate zone and increment pending
    A->>Q: add(event)
    W->>Q: take()
    Q-->>W: Reading
    W->>E: handler delegates to onReading(record)
    E->>G: ingest(record)
    loop Each relevant data-driven rule
        Note over E: Hold one rule lock while testing and applying
        E->>E: Rule.evaluate(GridContext)
        loop Each command on match
            E->>G: apply(command)
            G-->>E: Outcome
            E->>J: append(EventLog)
        end
    end
    W->>A: afterEvent callback decrements pending
    R->>A: awaitIdle() before next replay step
```

The call to awaitIdle may arrive before or after worker completion.

## 6. Policy parsing and AST construction

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
sequenceDiagram
    participant M as Main
    participant P as PolicyParser
    participant L as TrafficPolicyLexer
    participant T as TrafficPolicyParser
    participant V as PolicyBuilder
    M->>P: parse(source, knownIds)
    P->>L: create lexer and attach listener
    P->>T: program() over common token stream
    T->>L: request tokens via token stream
    T-->>P: ProgramContext
    loop Each clean rule without a lexer error in its span
        P->>V: visitRuleDef(context)
        V->>V: visit expression and ordered actions
        V-->>P: immutable Rule
        P->>P: check duplicate name and known IDs
    end
    P-->>M: ParseResult(valid rules, diagnostics)
```

## 7. Zone overlap and shutdown synchronization

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
sequenceDiagram
    participant P as Direct producer
    participant A as Agent
    participant W1 as ZoneA worker
    participant W2 as ZoneB worker
    participant G as Shared grid
    P->>A: submit(A1), submit(B1)
    par ZoneA inbox delivery
        W1->>G: ingest A1
        W1->>W1: evaluate relevant rules
        W1->>A: delivery finished
    and ZoneB inbox delivery
        W2->>G: ingest B1
        W2->>W2: evaluate relevant rules
        W2->>A: delivery finished
    end
    Note over W1,W2: Same data rule shares one lock; junction operations use their own monitors
    P->>A: close() from outside worker
    A->>A: close transition, cancel queued deliveries and interrupt
    Note over A: Lifecycle monitor released before joins
    A-->>P: returns after worker termination
```

## 8. Architecture and road network

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
flowchart LR
    Policy["Policy text"] --> Parser["PolicyParser and visitor"] --> Rules["Immutable rules"]
    CSV["Telemetry CSV"] --> Replay["ScenarioReplayer"] --> Agent
    Agent --> QueueA["ZoneA inbox"] --> WA["ZoneA worker"]
    Agent --> QueueB["ZoneB inbox"] --> WB["ZoneB worker"]
    WA --> Engine["Shared RuleEngine"]
    WB --> Engine
    Rules --> Engine
    Engine --> Grid["SystemGrid and intersections"]
    Engine --> Journal["EventJournal"]
    Grid --> Route["RouteFinder and RoadNetwork"]
```

```mermaid
%%{init: {"theme":"base","themeVariables":{"fontFamily":"Times New Roman, Liberation Serif, serif","primaryColor":"#ffffff","primaryTextColor":"#000000","primaryBorderColor":"#000000","lineColor":"#000000","secondaryColor":"#eeeeee","tertiaryColor":"#ffffff","actorBkg":"#eeeeee","actorBorder":"#000000","signalColor":"#000000","noteBkgColor":"#eeeeee"}}}%%
flowchart TB
    subgraph ZoneA
      direction LR
      A1 --- A2 --- A3
    end
    subgraph ZoneB
      direction LR
      B1 --- B2 --- B3
    end
    A1 --- B1
    A2 --- B2
    A3 --- B3
```


## 9. Report figures

The report embeds compact SVG views derived from the diagrams above. The Mermaid definitions in this document retain the more detailed relationships and operations.

- The architecture and road-network figures use section 8.
- The command hierarchy uses section 1, and the core grid and journal view combines sections 1 and 2.
- The policy pipeline uses section 6. The HeavyQueue instance below illustrates the abstract types from section 3.
- The worker architecture uses sections 4 and 8, and the telemetry sequence uses section 5.

```mermaid
flowchart TB
    R["Rule: HeavyQueue"] -->|when| C["Expr.Compare: QUEUE, A1, GT, 20.0, 3"]
    R -->|"then[0]"| A["Command.ExtendGreen: A1, 15 seconds"]
```
