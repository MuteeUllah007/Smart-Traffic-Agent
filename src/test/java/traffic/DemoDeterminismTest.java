package traffic;

import org.junit.jupiter.api.Test;
import traffic.dsl.ParseResult;
import traffic.dsl.PolicyParser;
import traffic.engine.Agent;
import traffic.engine.Event;
import traffic.engine.Main;
import traffic.engine.RuleEngine;
import traffic.engine.ScenarioReplayer;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;
import traffic.model.EventJournal;
import traffic.model.EventLog;

import java.io.IOException;
import java.nio.file.Files;
import java.util.Comparator;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Regression tests for the two concurrency bugs found while running the demo (see docs/bug-log.md):
 * (1) a clock tick evaluated before the readings of the same instant produced false "sensor silent" results;
 * (2) a cross-zone rule evaluated on another zone's stale data fired when it should not.
 * The concurrent run must give exactly the same log as the single-threaded run, every time.
 */
class DemoDeterminismTest {

    private static List<String> run(boolean concurrent) throws IOException, InterruptedException {
        RoadNetwork network = RoadNetwork.defaultCity();
        ParseResult parsed = PolicyParser.parse(Files.readString(TestData.RULES_FILE), network.nodes());
        List<Event> events = ScenarioReplayer.load(TestData.SCENARIO_FILE);
        SystemGrid grid = new SystemGrid(network, events.get(0).timestamp());
        EventJournal journal = new EventJournal();
        RuleEngine engine = new RuleEngine(parsed.rules(), grid, journal, Main.ZONE);
        if (concurrent) {
            try (Agent agent = new Agent(network, engine)) {
                agent.start();
                ScenarioReplayer.replay(events, agent);
                assertTrue(agent.errors().isEmpty(), "workers reported errors: " + agent.errors());
            }
        } else {
            ScenarioReplayer.replaySequentially(events, engine);
        }
        return journal.snapshot().stream()
                .sorted(Comparator.comparing(EventLog::at).thenComparing(EventLog::ruleName)
                        .thenComparing(l -> l.command().describe()))
                .map(l -> l.format(Main.ZONE))
                .toList();
    }

    @Test
    void concurrentRunEqualsSequentialRun() throws Exception {
        List<String> expected = run(false);
        assertTrue(expected.size() > 20, "scenario should produce a non-trivial log");
        for (int i = 0; i < 40; i++) {
            assertEquals(expected, run(true), "concurrent run #" + i + " differs from the sequential run");
        }
    }

    @Test
    void sensorLostFiresOnlyWhileB2IsReallySilent() throws Exception {
        List<String> log = run(false);
        List<String> sensorLost = log.stream().filter(l -> l.contains("[SensorLost]") && !l.contains("(no change)")).toList();
        assertEquals(1, sensorLost.size(), "B2 is silent only from 07:03 to 07:05, so it is marked degraded exactly once: " + sensorLost);
        assertTrue(sensorLost.get(0).startsWith("2026-12-05 07:03:00"), sensorLost.get(0));
    }
}
