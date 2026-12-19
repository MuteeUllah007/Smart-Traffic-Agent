package traffic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import traffic.model.Command;
import traffic.model.Cycle;
import traffic.model.EventJournal;
import traffic.model.EventLog;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

class CommandAndLogTest {

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void greenCommandsNeedPositiveSeconds(int seconds) {
        assertThrows(IllegalArgumentException.class, () -> new Command.ExtendGreen("A1", seconds));
        assertThrows(IllegalArgumentException.class, () -> new Command.ShortenGreen("A1", seconds));
    }

    @Test
    void boundarySecondsAccepted() {
        assertEquals("extendGreen(A1, 1)", new Command.ExtendGreen("A1", 1).describe());
        assertEquals("shortenGreen(B2, 2147483647)", new Command.ShortenGreen("B2", Integer.MAX_VALUE).describe());
    }

    @Test
    void blankOrNullNamesRejected() {
        assertThrows(IllegalArgumentException.class, () -> new Command.MarkDegraded(" "));
        assertThrows(NullPointerException.class, () -> new Command.Resume(null));
        assertThrows(IllegalArgumentException.class, () -> new Command.ClearRoute("A1", ""));
        assertThrows(IllegalArgumentException.class, () -> new Command.Alert(""));
        assertThrows(NullPointerException.class, () -> new Command.UseCycle("A1", null));
    }

    @Test
    void describeMatchesTheRuleSyntax() {
        assertEquals("useCycle(A1, long)", new Command.UseCycle("A1", Cycle.LONG).describe());
        assertEquals("reroute(A1, B3)", new Command.Reroute("A1", "B3").describe());
        assertEquals("alert(\"hi\")", new Command.Alert("hi").describe());
        assertEquals(List.of("A1", "B3"), new Command.ClearRoute("A1", "B3").intersectionIds());
        assertEquals(List.of(), new Command.Alert("hi").intersectionIds());
    }

    @Test
    void commandsAreValues() {
        assertEquals(new Command.ExtendGreen("A1", 5), new Command.ExtendGreen("A1", 5));
        assertNotEquals(new Command.ExtendGreen("A1", 5), new Command.ExtendGreen("A1", 6));
        assertThrows(UnsupportedOperationException.class, () -> new Command.ClearRoute("A1", "B3").intersectionIds().add("x"));
    }

    @Test
    void cycleKeywords() {
        assertEquals(Cycle.LONG, Cycle.fromKeyword("long"));
        assertEquals(Cycle.SHORT, Cycle.fromKeyword("SHORT"));
        assertThrows(IllegalArgumentException.class, () -> Cycle.fromKeyword("medium"));
    }

    @Test
    void eventLogValidatesAndFormats() {
        EventLog e = new EventLog(TestData.at(7, 4), "HeavyQueue", new Command.ExtendGreen("A1", 15), true, "A1 green 30s -> 45s");
        assertEquals("2026-12-05 07:04:00 [HeavyQueue] extendGreen(A1, 15) -> A1 green 30s -> 45s", e.format(TestData.ZONE));
        EventLog quiet = new EventLog(TestData.at(7, 4), "R", new Command.Resume("B3"), false, "already normal");
        assertTrue(quiet.format(TestData.ZONE).endsWith("(no change)"));
        assertThrows(NullPointerException.class, () -> new EventLog(null, "R", new Command.Resume("B3"), true, "x"));
        assertThrows(IllegalArgumentException.class, () -> new EventLog(TestData.at(7, 4), " ", new Command.Resume("B3"), true, "x"));
    }

    @Test
    void journalSnapshotIsACopyAndUnmodifiable() {
        EventJournal j = new EventJournal();
        EventLog a = new EventLog(TestData.at(7, 0), "R", new Command.Resume("B3"), true, "x");
        j.append(a);
        List<EventLog> snap = j.snapshot();
        j.append(a);
        assertEquals(1, snap.size(), "a snapshot must not change when more entries are appended");
        assertEquals(2, j.size());
        assertThrows(UnsupportedOperationException.class, () -> snap.add(a));
        assertThrows(NullPointerException.class, () -> j.append(null));
    }

    /** Deterministic check of the documented thread-safety argument: every public method of EventJournal is synchronized. */
    @Test
    void everyPublicJournalMethodIsSynchronized() {
        for (java.lang.reflect.Method m : EventJournal.class.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(m.getModifiers())) {
                assertTrue(java.lang.reflect.Modifier.isSynchronized(m.getModifiers()), m.getName() + " must be synchronized");
            }
        }
    }

    @Test
    void journalToleratesConcurrentAppends() throws Exception {
        EventJournal j = new EventJournal();
        int threads = 8, each = 1_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<java.util.concurrent.Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            futures.add(pool.submit(() -> {
                go.await();
                for (int i = 0; i < each; i++) {
                    j.append(new EventLog(TestData.at(7, 0), "R", new Command.Resume("B3"), true, "x"));
                }
                return null;
            }));
        }
        go.countDown();
        for (java.util.concurrent.Future<?> f : futures) f.get(30, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(threads * each, j.size(), "no append may be lost");
    }
}
