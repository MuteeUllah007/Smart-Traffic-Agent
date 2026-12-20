package traffic.demo;

import traffic.dsl.Rule;
import traffic.engine.RuleEngine;
import traffic.grid.Intersection;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;
import traffic.model.Command;
import traffic.model.EventJournal;
import traffic.model.TelemetryRecord;
import traffic.routing.RouteFinder;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;

final class DemoScenarios {
    private static final Instant START = Instant.parse("2026-01-01T12:00:00Z");
    private static final List<Scenario> SCENARIOS = List.of(
            new Scenario("Heavy queue", "A1", "Three consecutive readings over 20 cars extend the green signal.",
                    List.of(
                            reading(1, "A1", List.of(12, 11), 20, false),
                            reading(2, "A1", List.of(12, 11), 20, false),
                            reading(3, "A1", List.of(12, 11), 20, false))),
            new Scenario("Accident detour", "B1", "An accident closes B1 to route searches and produces a detour advisory.",
                    List.of(reading(1, "B1", List.of(7, 5), 0, true))),
            new Scenario("Silent sensor", "B2", "Clock ticks test when B2 switches to degraded mode after its last reading.",
                    List.of(
                            reading(0, "B2", List.of(3, 2), 30, false),
                            tick(30),
                            tick(31))));

    private DemoScenarios() {
    }

    static Map<String, Object> capture(RoadNetwork network, List<Rule> rules) {
        List<List<String>> roads = new ArrayList<>();
        for (String id : network.nodes()) {
            for (String neighbour : network.neighbours(id)) {
                if (id.compareTo(neighbour) < 0) {
                    roads.add(List.of(id, neighbour));
                }
            }
        }
        return Map.of("roads", roads, "scenarios",
                SCENARIOS.stream().map(scenario -> captureScenario(network, rules, scenario)).toList());
    }

    private static Map<String, Object> captureScenario(RoadNetwork network, List<Rule> rules, Scenario scenario) {
        SystemGrid grid = new SystemGrid(network, START);
        EventJournal journal = new EventJournal();
        RuleEngine engine = new RuleEngine(rules, grid, journal, ZoneOffset.UTC);
        List<Map<String, Object>> frames = new ArrayList<>();
        frames.add(snapshot(grid, journal, START));

        for (Step step : scenario.steps()) {
            Instant at = START.plusSeconds(step.seconds());
            step.apply().accept(engine, at);
            frames.add(snapshot(grid, journal, at));
        }
        return Map.of(
                "name", scenario.name(), "focus", scenario.focus(), "description", scenario.description(),
                "events", scenario.steps().stream().map(Step::describe).toList(),
                "frames", frames);
    }

    private static Map<String, Object> snapshot(SystemGrid grid, EventJournal journal, Instant now) {
        var logs = journal.snapshot();
        // The map uses the same route finder and blocked intersections as the advisory command.
        List<String> route = List.of();
        for (var log : logs) {
            if (log.command() instanceof Command.Reroute reroute) {
                route = RouteFinder.shortestRoute(grid.network(), reroute.from(), reroute.to(),
                        grid.blockedIntersections()).orElse(List.of());
            }
        }
        var intersections = grid.network().nodes().stream()
                .map(id -> describeIntersection(grid, grid.intersection(id), now)).toList();
        var events = logs.stream().map(log -> Map.of(
                "time", log.at().toString(), "rule", log.ruleName(),
                "command", log.command().describe(), "outcome", log.outcome(),
                "effective", log.effective(), "intersections", log.command().intersectionIds())).toList();
        return Map.of("time", now.toString(), "intersections", intersections, "journal", events, "route", route);
    }

    private static Map<String, Object> describeIntersection(SystemGrid grid, Intersection intersection, Instant now) {
        var reading = intersection.latest().map(data -> Map.of(
                "queue", data.queueLength(), "speed", data.avgSpeedKmh(),
                "emergency", data.emergencyApproaching(), "accident", data.accident(),
                "pedestrian", data.pedestrianRequest())).orElse(Map.of());
        return Map.of(
                "id", intersection.id(), "zone", grid.network().zoneOf(intersection.id()),
                "green", intersection.greenSeconds(), "mode", intersection.mode().name(),
                "cycle", intersection.cycle().name(), "walkPhases", intersection.walkPhases(),
                "silence", intersection.silenceSeconds(now), "reading", reading);
    }

    private static Step reading(int seconds, String id, List<Integer> queues, double speed, boolean accident) {
        int total = queues.stream().mapToInt(Integer::intValue).sum();
        String detail = id + " · " + total + " cars queued" + (accident ? " · accident reported" : "");
        return new Step(seconds, "Sensor reading", detail, (engine, at) ->
                engine.onReading(new TelemetryRecord(id, queues, speed, false, accident, false, at)));
    }

    private static Step tick(int seconds) {
        return new Step(seconds, "Clock tick", "All zones · " + seconds + " s since B2 last reported",
                (engine, at) -> engine.onTick(at));
    }

    private record Scenario(String name, String focus, String description, List<Step> steps) {
    }

    private record Step(int seconds, String trigger, String detail, BiConsumer<RuleEngine, Instant> apply) {
        Map<String, Object> describe() {
            return Map.of("time", START.plusSeconds(seconds).toString(), "trigger", trigger, "detail", detail);
        }
    }
}
