# UML diagrams

The diagrams are written in [Mermaid](https://mermaid.js.org/), which GitHub renders directly in the browser (and VS Code with a
Mermaid preview extension). For the report, take a screenshot of the rendered diagram or paste the code into <https://mermaid.live>
and export an image.

## 1. Data model: immutable readings, commands and the log

```mermaid
classDiagram
    direction LR
    class TelemetryRecord {
        <<immutable>>
        -String intersectionId
        -List~Integer~ laneQueues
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
        +String intersectionId
        +int seconds
    }
    class ShortenGreen {
        +String intersectionId
        +int seconds
    }
    class ClearRoute {
        +String from
        +String to
    }
    class Reroute {
        +String from
        +String to
    }
    class MarkDegraded {
        +String intersectionId
    }
    class UseCycle {
        +String intersectionId
        +Cycle cycle
    }
    class AddWalkPhase {
        +String intersectionId
    }
    class FlashingYellow {
        +String intersectionId
    }
    class Resume {
        +String intersectionId
    }
    class Alert {
        +String message
    }
    class EventLog {
        <<immutable record>>
        +Instant at
        +String ruleName
        +Command command
        +boolean effective
        +String outcome
        +format(ZoneId) String
    }
    class EventJournal {
        <<thread safe ADT>>
        +append(EventLog)
        +snapshot() List~EventLog~
        +size() int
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
    EventLog --> Command
    EventJournal o-- EventLog
```

## 2. City state: ADTs and routing

```mermaid
classDiagram
    direction LR
    class RoadNetwork {
        <<immutable ADT>>
        +nodes() Set~String~
        +neighbours(String) List~String~
        +zoneOf(String) String
        +zones() Set~String~
        +defaultCity() RoadNetwork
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
    }
    class RouteFinder {
        <<utility>>
        +shortestRoute(RoadNetwork, from, to, blocked) Optional~List~String~~
    }
    SystemGrid o-- RoadNetwork
    SystemGrid *-- Intersection : one per node
    SystemGrid ..> RouteFinder : ClearRoute, Reroute
    Intersection ..> TelemetryRecord
    SystemGrid ..> Command
```

## 3. The little language: AST

```mermaid
classDiagram
    direction TB
    class Rule {
        <<record>>
        +String name
        +Expr when
        +List~Command~ then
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
        +Metric metric
        +String intersectionId
        +Cmp cmp
        +double threshold
        +int readings
    }
    class FlagTest {
        +Flag flag
        +String intersectionId
    }
    class TimeWindow {
        +LocalTime start
        +LocalTime end
    }
    class And {
        +Expr left
        +Expr right
    }
    class Or {
        +Expr left
        +Expr right
    }
    class Not {
        +Expr operand
    }
    class Context {
        <<interface>>
        +now() Instant
        +values(String, Metric, int) List~Double~
        +flag(String, Flag) boolean
    }
    class GridContext {
        <<implements Context>>
    }
    class PolicyParser {
        +parse(String, Set~String~) ParseResult
    }
    class PolicyBuilder { <<ANTLR visitor>> }
    Rule o-- Expr
    Rule o-- Command
    Expr <|.. Compare
    Expr <|.. FlagTest
    Expr <|.. TimeWindow
    Expr <|.. And
    Expr <|.. Or
    Expr <|.. Not
    And o-- Expr
    Or o-- Expr
    Not o-- Expr
    Context <|.. GridContext
    GridContext ..> SystemGrid
    PolicyParser ..> PolicyBuilder
    PolicyBuilder ..> Rule : builds
    Expr ..> Context : eval
```

## 4. Runtime: engine and threads

```mermaid
classDiagram
    direction LR
    class Agent {
        -Map queues
        -AtomicInteger pending
        +start()
        +submit(Event)
        +awaitIdle()
        +errors() List~String~
        +close()
    }
    class ZoneAgentWorker {
        <<Runnable>>
        +run()
    }
    class EventHandler {
        <<functional interface>>
        +handle(Event, String zone)
    }
    class RuleEngine {
        -List~Rule~ rules
        +onReading(TelemetryRecord) List~EventLog~
        +onTick(Instant, String zone) List~EventLog~
    }
    class Event {
        <<sealed interface>>
    }
    class Reading {
        +TelemetryRecord record
    }
    class Tick {
        +Instant at
    }
    class ScenarioReplayer {
        +load(Path) List~Event~
        +replay(List~Event~, Agent)
    }
    Agent "1" *-- "zones" ZoneAgentWorker
    ZoneAgentWorker --> EventHandler
    EventHandler ..> RuleEngine : forEngine
    RuleEngine --> SystemGrid
    RuleEngine --> EventJournal
    Event <|.. Reading
    Event <|.. Tick
    ScenarioReplayer ..> Agent
    Agent ..> Event
```

## 5. Sequence: one reading travels through the system

```mermaid
sequenceDiagram
    participant R as ScenarioReplayer
    participant A as Agent
    participant W as ZoneAgentWorker
    participant E as RuleEngine
    participant G as SystemGrid
    participant J as EventJournal
    R->>A: submit(Reading)
    A->>W: queue.add(event)
    W->>E: onReading(record)
    E->>G: ingest(record)
    Note over E: pick the data-driven rules owned by this zone that read this intersection
    E->>E: rule.evaluate(context)
    E->>G: apply(command)
    G-->>E: Outcome(effective, text)
    E->>J: append(EventLog)
    W-->>A: event finished (pending decremented)
    R->>A: awaitIdle()
```
