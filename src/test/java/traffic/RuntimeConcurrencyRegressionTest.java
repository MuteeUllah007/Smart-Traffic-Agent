package traffic;

import org.junit.jupiter.api.Test;
import traffic.dsl.Expr;
import traffic.dsl.Metric;
import traffic.dsl.Cmp;
import traffic.dsl.Rule;
import traffic.engine.Agent;
import traffic.engine.Event;
import traffic.engine.EventHandler;
import traffic.engine.RuleEngine;
import traffic.engine.ScenarioReplayer;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;
import traffic.model.Command;
import traffic.model.EventJournal;
import traffic.model.TelemetryRecord;

import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.lang.reflect.Modifier;

import static org.junit.jupiter.api.Assertions.*;

/** Deterministic reproductions for agent lifecycle and cross-zone event ordering. */
class RuntimeConcurrencyRegressionTest {
    private static final Instant T0 = Instant.parse("2026-12-05T03:00:00Z");
    private static final RoadNetwork NETWORK = RoadNetwork.defaultCity();

    private static TelemetryRecord reading(String id, int queue) {
        return new TelemetryRecord(id, List.of(queue), 30, false, false, false, T0);
    }

    @Test
    void invalidReadingDoesNotPoisonAwaitIdleOrPreventLaterValidWork() throws Exception {
        CountDownLatch handled = new CountDownLatch(1);
        try (Agent agent = new Agent(NETWORK, (event, zone) -> handled.countDown())) {
            agent.start();
            assertThrows(IllegalArgumentException.class,
                    () -> agent.submit(new Event.Reading(reading("Z9", 1))));
            agent.submit(new Event.Reading(reading("A1", 2)));
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), agent::awaitIdle);
            assertTrue(handled.await(1, TimeUnit.SECONDS));
        }
    }

    @Test
    void closeAccountsForQueuedEventsAndAwaitIdleReturns() throws Exception {
        CountDownLatch firstEntered = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        EventHandler handler = (event, zone) -> {
            if (event instanceof Event.Reading r && r.record().intersectionId().equals("A1")) {
                firstEntered.countDown();
                try {
                    releaseFirst.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        };
        Agent agent = new Agent(NETWORK, handler);
        agent.start();
        agent.submit(new Event.Reading(reading("A1", 1)));
        assertTrue(firstEntered.await(1, TimeUnit.SECONDS));
        agent.submit(new Event.Reading(reading("A2", 2)));
        ExecutorService closer = Executors.newSingleThreadExecutor();
        try {
            Future<?> closing = closer.submit(agent::close);
            closing.get(3, TimeUnit.SECONDS);
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(1), agent::awaitIdle);
            assertThrows(IllegalStateException.class, () -> agent.submit(new Event.Tick(T0)));
        } finally {
            releaseFirst.countDown();
            closer.shutdownNow();
        }
    }

    @Test
    void closeDoesNotHoldLifecycleMonitorWhileWaitingForWorkers() throws Exception {
        assertFalse(Modifier.isSynchronized(Agent.class.getMethod("close").getModifiers()),
                "close must release the lifecycle monitor before joining workers");
    }

    @Test
    void workerCallbackCannotCloseItsOwnAgent() throws Exception {
        CountDownLatch workerCloseRejected = new CountDownLatch(1);
        CountDownLatch readingsHandled = new CountDownLatch(2);
        AtomicReference<Agent> reference = new AtomicReference<>();
        EventHandler handler = (event, zone) -> {
            if (event instanceof Event.Reading r && r.record().intersectionId().equals("A1")) {
                try {
                    reference.get().close();
                    throw new AssertionError("worker close should have been rejected");
                } catch (IllegalStateException expected) {
                    workerCloseRejected.countDown();
                }
            }
            if (event instanceof Event.Reading) readingsHandled.countDown();
        };
        Agent agent = new Agent(NETWORK, handler);
        reference.set(agent);
        try (agent) {
            agent.start();
            agent.submit(new Event.Reading(reading("A1", 1)));
            assertTrue(workerCloseRejected.await(1, TimeUnit.SECONDS));
            agent.submit(new Event.Reading(reading("B1", 1)));
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), agent::awaitIdle);
            assertEquals(0, readingsHandled.getCount());
        }
    }

    @Test
    void directAgentSubmissionsRunZoneWorkersAtTheSameTime() throws Exception {
        CountDownLatch bothWorkersEntered = new CountDownLatch(2);
        CountDownLatch releaseWorkers = new CountDownLatch(1);
        Set<String> workerNames = java.util.concurrent.ConcurrentHashMap.newKeySet();
        EventHandler handler = (event, zone) -> {
            if (event instanceof Event.Reading) {
                workerNames.add(Thread.currentThread().getName());
                bothWorkersEntered.countDown();
                try {
                    if (!releaseWorkers.await(2, TimeUnit.SECONDS)) {
                        throw new AssertionError("parallel worker release timed out");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError(e);
                }
            }
        };
        try (Agent agent = new Agent(NETWORK, handler)) {
            agent.start();
            agent.submit(new Event.Reading(reading("A1", 1)));
            agent.submit(new Event.Reading(reading("B1", 1)));
            try {
                assertTrue(bothWorkersEntered.await(1, TimeUnit.SECONDS),
                        "ZoneA and ZoneB handlers must overlap before either is released");
                assertEquals(Set.of("ZoneAgentWorker-ZoneA", "ZoneAgentWorker-ZoneB"), workerNames);
            } finally {
                releaseWorkers.countDown();
            }
            assertTimeoutPreemptively(java.time.Duration.ofSeconds(2), agent::awaitIdle);
        }
    }

    @Test
    void startSubmitAndCloseRaceHasOnlyDocumentedOutcomes() throws Exception {
        for (int attempt = 0; attempt < 40; attempt++) {
            Agent agent = new Agent(NETWORK, (event, zone) -> { });
            CyclicBarrier startTogether = new CyclicBarrier(3);
            ExecutorService racers = Executors.newFixedThreadPool(3);
            try {
                Future<?> starting = racers.submit(() -> {
                    startTogether.await();
                    try { agent.start(); } catch (IllegalStateException closedFirst) { /* documented close wins */ }
                    return null;
                });
                Future<?> submitting = racers.submit(() -> {
                    startTogether.await();
                    try { agent.submit(new Event.Reading(reading("A1", 1))); }
                    catch (IllegalStateException lifecycleWon) { /* not started yet or already closed */ }
                    return null;
                });
                Future<?> closing = racers.submit(() -> {
                    startTogether.await();
                    agent.close();
                    return null;
                });
                starting.get(3, TimeUnit.SECONDS);
                submitting.get(3, TimeUnit.SECONDS);
                closing.get(3, TimeUnit.SECONDS);
                assertTimeoutPreemptively(java.time.Duration.ofSeconds(1), agent::awaitIdle);
            } finally {
                agent.close();
                racers.shutdownNow();
            }
        }
    }

    @Test
    void replayDoesNotLetATickOvertakeAnotherZonesSameInstantReading() throws Exception {
        CountDownLatch zoneBReadingEntered = new CountDownLatch(1);
        CountDownLatch releaseZoneBReading = new CountDownLatch(1);
        CountDownLatch tickEntered = new CountDownLatch(1);
        boolean[] tickSawIncompleteRead = {false};
        EventHandler handler = (event, zone) -> {
            if (event instanceof Event.Reading r && r.record().intersectionId().equals("A1")) {
                try {
                    zoneBReadingEntered.await(1, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            } else if (event instanceof Event.Reading r && r.record().intersectionId().equals("B1")) {
                zoneBReadingEntered.countDown();
                try {
                    releaseZoneBReading.await();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            } else if (event instanceof Event.Tick) {
                tickSawIncompleteRead[0] = releaseZoneBReading.getCount() != 0;
                tickEntered.countDown();
                releaseZoneBReading.countDown();
            }
        };
        try (Agent agent = new Agent(NETWORK, handler)) {
            agent.start();
            ExecutorService replay = Executors.newSingleThreadExecutor();
            try {
                Future<?> run = replay.submit(() -> {
                    try {
                        ScenarioReplayer.replay(List.of(new Event.Reading(reading("A1", 1)),
                                new Event.Reading(reading("B1", 1)), new Event.Tick(T0)), agent);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new AssertionError(e);
                    }
                });
                assertTrue(zoneBReadingEntered.await(3, TimeUnit.SECONDS));
                // The bounded latch wait lets the old implementation expose the overtaking tick;
                // the corrected reading-phase barrier cannot submit that tick yet.
                tickEntered.await(3, TimeUnit.SECONDS);
                releaseZoneBReading.countDown();
                run.get(2, TimeUnit.SECONDS);
                assertEquals(0, tickEntered.getCount(), "the replayed tick must be handled");
                assertFalse(tickSawIncompleteRead[0], "tick ran before another zone finished ingesting its reading");
            } finally {
                releaseZoneBReading.countDown();
                replay.shutdownNow();
            }
        }
    }

    @Test
    void aRuleDependingOnBothZonesIsRecheckedWhenEitherDependencyChanges() {
        Expr condition = new Expr.And(
                new Expr.Compare(Metric.QUEUE, "A1", Cmp.GT, 0, 1),
                new Expr.Compare(Metric.QUEUE, "B1", Cmp.GT, 0, 1));
        Rule rule = new Rule("BothBusy", condition, List.of(new Command.Alert("both busy")));
        SystemGrid grid = new SystemGrid(NETWORK, T0);
        EventJournal journal = new EventJournal();
        RuleEngine engine = new RuleEngine(List.of(rule), grid, journal, TestData.ZONE);
        engine.onReading(reading("A1", 1));
        List<?> produced = engine.onReading(reading("B1", 1));
        assertEquals(1, produced.size(), "a B1 change must re-evaluate a rule that also reads A1");
        assertEquals(1, journal.size());
    }

    @Test
    void clampedGreenExtensionsAndShorteningsAreNotCommutative() {
        SystemGrid extendThenShorten = new SystemGrid(NETWORK, T0);
        SystemGrid shortenThenExtend = new SystemGrid(NETWORK, T0);
        extendThenShorten.intersection("A1").extendGreen(50); // 80
        extendThenShorten.intersection("A1").extendGreen(30); // clamp to 90
        extendThenShorten.intersection("A1").shortenGreen(30); // 60
        shortenThenExtend.intersection("A1").extendGreen(50); // 80
        shortenThenExtend.intersection("A1").shortenGreen(30); // 50
        shortenThenExtend.intersection("A1").extendGreen(30); // 80
        assertNotEquals(extendThenShorten.intersection("A1").greenSeconds(),
                shortenThenExtend.intersection("A1").greenSeconds());
    }
}
