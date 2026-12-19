package traffic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import traffic.dsl.Rule;
import traffic.engine.Agent;
import traffic.engine.Event;
import traffic.engine.RuleEngine;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;
import traffic.model.EventJournal;
import traffic.model.TelemetryRecord;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

/** Tests for the concurrent runtime: lifecycle, routing, error isolation and behaviour under parallel load. */
@Timeout(60)
class AgentTest {
    private static final Instant T0 = TestData.at(8, 0);
    private final RoadNetwork network = RoadNetwork.defaultCity();

    private record Rig(SystemGrid grid, EventJournal journal, Agent agent) { }

    private Rig rig() throws Exception {
        List<Rule> rules = List.copyOf(Fixtures.shippedRules().values());
        SystemGrid grid = new SystemGrid(network, T0);
        EventJournal journal = new EventJournal();
        Agent agent = new Agent(network, new RuleEngine(rules, grid, journal, TestData.ZONE));
        return new Rig(grid, journal, agent);
    }

    @Test
    void lifecycleIsEnforced() throws Exception {
        Rig r = rig();
        Event e = new Event.Tick(T0);
        assertThrows(IllegalStateException.class, () -> r.agent().submit(e), "not started yet");
        r.agent().start();
        assertThrows(IllegalStateException.class, () -> r.agent().start(), "cannot start twice");
        r.agent().close();
        r.agent().close();                                                       // closing twice is harmless
        assertThrows(IllegalStateException.class, () -> r.agent().submit(e), "already closed");
        assertThrows(NullPointerException.class, () -> new Agent(null, (RuleEngine) null));
    }

    @Test
    void awaitIdleReturnsImmediatelyWhenThereIsNoWork() throws Exception {
        try (Agent agent = rig().agent()) {
            agent.start();
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(5), agent::awaitIdle);
        }
    }

    @Test
    void readingsReachTheirIntersectionThroughTheOwningWorker() throws Exception {
        Rig r = rig();
        try (Agent agent = r.agent()) {
            agent.start();
            agent.submit(new Event.Reading(TestData.reading("A2", 7, 30, T0.plusSeconds(1))));
            agent.submit(new Event.Reading(TestData.reading("B3", 9, 30, T0.plusSeconds(1))));
            agent.awaitIdle();
            assertEquals(7, r.grid().intersection("A2").latest().orElseThrow().queueLength());
            assertEquals(9, r.grid().intersection("B3").latest().orElseThrow().queueLength());
            assertTrue(agent.errors().isEmpty(), agent.errors().toString());
        }
    }

    @Test
    void aTickIsHandledByEveryZoneButEachRuleSeesItOnce() throws Exception {
        Rig r = rig();
        try (Agent agent = r.agent()) {
            agent.start();
            agent.submit(new Event.Tick(TestData.at(7, 0)));
            agent.awaitIdle();
        }
        long rush = r.journal().snapshot().stream().filter(e -> e.ruleName().equals("RushHour")).count();
        long wake = r.journal().snapshot().stream().filter(e -> e.ruleName().equals("WakeUp")).count();
        assertEquals(1, rush);
        assertEquals(1, wake);
    }

    @Test
    void aBadEventIsReportedAndTheWorkerCarriesOn() throws Exception {
        Rig r = rig();
        try (Agent agent = r.agent()) {
            agent.start();
            agent.submit(new Event.Reading(TestData.reading("A1", 5, 30, T0.plusSeconds(10))));
            agent.awaitIdle();
            agent.submit(new Event.Reading(TestData.reading("A1", 5, 30, T0.plusSeconds(5))));    // out of order: rejected
            agent.submit(new Event.Reading(TestData.reading("A1", 6, 30, T0.plusSeconds(20))));   // still processed afterwards
            agent.awaitIdle();
            assertEquals(1, agent.errors().size(), agent.errors().toString());
            assertTrue(agent.errors().get(0).startsWith("ZoneA"));
            assertEquals(6, r.grid().intersection("A1").latest().orElseThrow().queueLength());
        }
    }

    /**
     * Regression for bug 4 (docs/bug-log.md): an AssertionError (a broken invariant caught by assert checkRep()) used to
     * kill the worker thread, leave its queue unserved and make awaitIdle() wait forever. Now it is reported and the worker
     * carries on.
     */
    @Test
    void anInvariantViolationIsReportedAndDoesNotKillTheWorkerOrHangTheAgent() throws Exception {
        java.util.List<String> handled = java.util.Collections.synchronizedList(new ArrayList<>());
        traffic.engine.EventHandler handler = (event, zone) -> {
            handled.add(zone + ":" + event.timestamp());
            if (event.timestamp().equals(T0.plusSeconds(2))) {
                throw new AssertionError("simulated broken invariant");
            }
        };
        try (Agent agent = new Agent(network, handler)) {
            agent.start();
            for (int k = 1; k <= 4; k++) {
                agent.submit(new Event.Reading(TestData.reading("A1", k, 30, T0.plusSeconds(k))));
            }
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(10), agent::awaitIdle);
            assertEquals(4, handled.size(), "events after the failing one must still be handled");
            assertEquals(1, agent.errors().size(), agent.errors().toString());
            assertTrue(agent.errors().get(0).contains("simulated broken invariant"));
        }
    }

    @Test
    void submittingAnUnknownIntersectionIsRejectedImmediately() throws Exception {
        try (Agent agent = rig().agent()) {
            agent.start();
            assertThrows(IllegalArgumentException.class,
                    () -> agent.submit(new Event.Reading(TestData.reading("Z9", 1, 1, T0))));
            assertThrows(NullPointerException.class, () -> agent.submit(null));
        }
    }

    /** Six producer threads (one per intersection) stream readings at the same time into two worker threads. */
    @Test
    void parallelProducersLoseNothing() throws Exception {
        Rig r = rig();
        int perIntersection = 500;
        try (Agent agent = r.agent()) {
            agent.start();
            ExecutorService producers = Executors.newFixedThreadPool(6);
            CountDownLatch go = new CountDownLatch(1);
            List<Future<?>> fs = new ArrayList<>();
            for (String id : network.nodes()) {
                fs.add(producers.submit(() -> {
                    go.await();
                    for (int k = 1; k <= perIntersection; k++) {
                        agent.submit(new Event.Reading(new TelemetryRecord(id, List.of(k % 40), 30, false, false, false, T0.plusSeconds(k))));
                    }
                    return null;
                }));
            }
            go.countDown();
            for (Future<?> f : fs) f.get(30, TimeUnit.SECONDS);
            producers.shutdown();
            agent.awaitIdle();
            assertTrue(agent.errors().isEmpty(), agent.errors().toString());
        }
        for (String id : network.nodes()) {
            assertEquals(T0.plusSeconds(perIntersection), r.grid().intersection(id).lastSeen(), id);
            assertEquals(perIntersection % 40, r.grid().intersection(id).latest().orElseThrow().queueLength(), id);
        }
        assertTrue(r.grid().intersection("A1").greenSeconds() >= 10 && r.grid().intersection("A1").greenSeconds() <= 90);
    }
}
