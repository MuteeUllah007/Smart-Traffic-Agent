package traffic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import traffic.grid.Intersection;
import traffic.grid.Mode;
import traffic.model.Cycle;
import traffic.model.TelemetryRecord;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Random;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Tests for the Intersection ADT: black-box (partitions and boundaries of every method's contract),
 * white-box (rep invariant and rep exposure audit) and concurrency.
 */
class IntersectionTest {
    private static final Instant T0 = TestData.at(8, 0);

    private static Intersection fresh() { return new Intersection("A1", T0); }

    private static TelemetryRecord reading(int queue, Instant t) { return TestData.reading("A1", queue, 30, t); }

    private static boolean checkRep(Intersection i) throws Exception {
        Method m = Intersection.class.getDeclaredMethod("checkRep");
        m.setAccessible(true);
        return (boolean) m.invoke(i);
    }

    // ---- initial state --------------------------------------------------------------------------------

    @Test
    void initialState() throws Exception {
        Intersection i = fresh();
        assertEquals("A1", i.id());
        assertEquals(Intersection.DEFAULT_GREEN, i.greenSeconds());
        assertEquals(Cycle.NORMAL, i.cycle());
        assertEquals(Mode.NORMAL, i.mode());
        assertEquals(0, i.walkPhases());
        assertEquals(T0, i.lastSeen());
        assertTrue(i.latest().isEmpty());
        assertTrue(checkRep(i));
    }

    @Test
    void constructorRejectsBadArguments() {
        assertThrows(IllegalArgumentException.class, () -> new Intersection(" ", T0));
        assertThrows(NullPointerException.class, () -> new Intersection(null, T0));
        assertThrows(NullPointerException.class, () -> new Intersection("A1", null));
    }

    // ---- extendGreen / shortenGreen: partitions {invalid <= 0, normal, reaches limit exactly, beyond limit} ----

    @ParameterizedTest(name = "extendGreen({0}) from 30s gives {1}s")
    @CsvSource({"1,31", "10,40", "59,89", "60,90", "61,90", "1000,90", "2147483647,90"})
    void extendGreenClampsAtMaximum(int seconds, int expected) throws Exception {
        Intersection i = fresh();
        Intersection.GreenChange change = i.extendGreen(seconds);
        assertEquals(expected, i.greenSeconds());
        assertEquals(30, change.before());
        assertEquals(expected, change.after());
        assertTrue(checkRep(i));
    }

    @ParameterizedTest(name = "shortenGreen({0}) from 30s gives {1}s")
    @CsvSource({"1,29", "10,20", "19,11", "20,10", "21,10", "1000,10", "2147483647,10"})
    void shortenGreenClampsAtMinimum(int seconds, int expected) throws Exception {
        Intersection i = fresh();
        i.shortenGreen(seconds);
        assertEquals(expected, i.greenSeconds());
        assertTrue(checkRep(i));
    }

    @ParameterizedTest
    @ValueSource(ints = {0, -1, Integer.MIN_VALUE})
    void greenChangesRejectNonPositiveSeconds(int seconds) {
        Intersection i = fresh();
        assertThrows(IllegalArgumentException.class, () -> i.extendGreen(seconds));
        assertThrows(IllegalArgumentException.class, () -> i.shortenGreen(seconds));
        assertEquals(Intersection.DEFAULT_GREEN, i.greenSeconds(), "a rejected call must not change state");
    }

    @Test
    void changeAtLimitIsReportedAsNoChange() {
        Intersection i = fresh();
        i.extendGreen(1000);
        assertFalse(i.extendGreen(5).changed());
        i.shortenGreen(1000);
        assertFalse(i.shortenGreen(5).changed());
    }

    // ---- record ---------------------------------------------------------------------------------------

    @Test
    void recordUpdatesLatestAndLastSeen() {
        Intersection i = fresh();
        TelemetryRecord r = reading(5, T0.plusSeconds(10));
        i.record(r);
        assertEquals(r, i.latest().orElseThrow());
        assertEquals(T0.plusSeconds(10), i.lastSeen());
    }

    @Test
    void recordRejectsWrongIntersectionNullAndOutOfOrder() {
        Intersection i = fresh();
        assertThrows(IllegalArgumentException.class, () -> i.record(TestData.reading("B2", 1, 1, T0)));
        assertThrows(NullPointerException.class, () -> i.record(null));
        i.record(reading(1, T0.plusSeconds(10)));
        assertThrows(IllegalArgumentException.class, () -> i.record(reading(1, T0.plusSeconds(9))));
        i.record(reading(2, T0.plusSeconds(10)));       // equal timestamp is allowed
        assertEquals(2, i.recentReadings(10).size());
    }

    @Test
    void onlyTheNewestWindowReadingsAreKept() {
        Intersection i = fresh();
        for (int k = 0; k < Intersection.WINDOW + 2; k++) {
            i.record(reading(k, T0.plusSeconds(k)));
        }
        List<TelemetryRecord> all = i.recentReadings(100);
        assertEquals(Intersection.WINDOW, all.size());
        assertEquals(2, all.get(0).queueLength(), "the two oldest readings were forgotten");
        assertEquals(Intersection.WINDOW + 1, all.get(all.size() - 1).queueLength());
    }

    @Test
    void sensorComingBackRecoversDegradedButNotFlashingYellow() {
        Intersection i = fresh();
        i.markDegraded();
        i.record(reading(1, T0.plusSeconds(1)));
        assertEquals(Mode.NORMAL, i.mode());
        i.flashingYellow();
        i.record(reading(1, T0.plusSeconds(2)));
        assertEquals(Mode.FLASHING_YELLOW, i.mode());
    }

    // ---- recentReadings -------------------------------------------------------------------------------

    @ParameterizedTest
    @ValueSource(ints = {0, -1})
    void recentReadingsRejectsNonPositiveCount(int n) {
        assertThrows(IllegalArgumentException.class, () -> fresh().recentReadings(n));
    }

    @Test
    void recentReadingsReturnsNewestOldestFirst() {
        Intersection i = fresh();
        for (int k = 1; k <= 5; k++) i.record(reading(k, T0.plusSeconds(k)));
        List<TelemetryRecord> last3 = i.recentReadings(3);
        assertEquals(List.of(3, 4, 5), last3.stream().map(TelemetryRecord::queueLength).toList());
        assertEquals(5, i.recentReadings(99).size());
        assertEquals(1, i.recentReadings(1).size());
    }

    @Test
    void recentReadingsIsAnUnmodifiableSnapshot() {
        Intersection i = fresh();
        i.record(reading(1, T0.plusSeconds(1)));
        List<TelemetryRecord> snap = i.recentReadings(5);
        assertThrows(UnsupportedOperationException.class, snap::clear);
        assertThrows(UnsupportedOperationException.class, () -> snap.add(reading(9, T0.plusSeconds(9))));
        i.record(reading(2, T0.plusSeconds(2)));
        assertEquals(1, snap.size(), "a snapshot must not change when new readings arrive");
    }

    // ---- silence ----------------------------------------------------------------------------------------

    @Test
    void silenceIsMeasuredFromLastReadingOrStart() {
        Intersection i = fresh();
        assertEquals(0, i.silenceSeconds(T0));
        assertEquals(30, i.silenceSeconds(T0.plusSeconds(30)));
        assertEquals(0, i.silenceSeconds(T0.minusSeconds(5)), "never negative");
        i.record(reading(1, T0.plusSeconds(10)));
        assertEquals(30, i.silenceSeconds(T0.plusSeconds(40)));
        assertThrows(NullPointerException.class, () -> i.silenceSeconds(null));
    }

    // ---- modes, cycle, walk phases ------------------------------------------------------------------

    @Test
    void modeAndCycleChangesReportWhetherAnythingChanged() {
        Intersection i = fresh();
        assertTrue(i.markDegraded());
        assertFalse(i.markDegraded());
        assertTrue(i.flashingYellow());
        assertFalse(i.flashingYellow());
        assertTrue(i.resumeNormal());
        assertFalse(i.resumeNormal());
        assertTrue(i.useCycle(Cycle.LONG));
        assertFalse(i.useCycle(Cycle.LONG));
        assertThrows(NullPointerException.class, () -> i.useCycle(null));
        assertEquals(1, i.addWalkPhase());
        assertEquals(2, i.addWalkPhase());
    }

    @Test
    void resumeNormalDoesNotClearDegraded() {
        Intersection i = fresh();
        i.markDegraded();
        assertFalse(i.resumeNormal());
        assertEquals(Mode.DEGRADED, i.mode());
    }

    // ---- white-box: rep exposure audit ----------------------------------------------------------------

    @Test
    void allFieldsArePrivateAndNoPublicMethodReturnsTheInternalDeque() {
        for (Field f : Intersection.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers())) continue;
            assertTrue(Modifier.isPrivate(f.getModifiers()), "field " + f.getName() + " must be private");
        }
        for (Method m : Intersection.class.getMethods()) {
            assertFalse(Deque.class.isAssignableFrom(m.getReturnType()), m.getName() + " must not return the internal deque");
        }
    }

    @Test
    void mutatingReturnedValuesCannotBreakTheInvariant() throws Exception {
        Intersection i = fresh();
        for (int k = 0; k < 5; k++) i.record(reading(k, T0.plusSeconds(k)));
        List<TelemetryRecord> out = i.recentReadings(5);
        try {
            out.clear();
        } catch (UnsupportedOperationException expected) {
            // fine
        }
        assertEquals(5, i.recentReadings(5).size());
        assertTrue(checkRep(i));
    }

    // ---- white-box: the invariant survives any sequence of operations ----------------------------------

    @Test
    void invariantHoldsAfterRandomOperationSequences() throws Exception {
        Random rnd = new Random(42);
        Intersection i = fresh();
        Instant clock = T0;
        for (int step = 0; step < 5000; step++) {
            switch (rnd.nextInt(8)) {
                case 0 -> i.extendGreen(1 + rnd.nextInt(120));
                case 1 -> i.shortenGreen(1 + rnd.nextInt(120));
                case 2 -> { clock = clock.plusSeconds(rnd.nextInt(5)); i.record(reading(rnd.nextInt(60), clock)); }
                case 3 -> i.markDegraded();
                case 4 -> i.flashingYellow();
                case 5 -> i.resumeNormal();
                case 6 -> i.useCycle(Cycle.values()[rnd.nextInt(3)]);
                default -> i.addWalkPhase();
            }
            assertTrue(checkRep(i), "invariant broken at step " + step);
            assertTrue(i.greenSeconds() >= Intersection.MIN_GREEN && i.greenSeconds() <= Intersection.MAX_GREEN);
            assertTrue(i.recentReadings(1000).size() <= Intersection.WINDOW);
        }
    }

    // ---- concurrency ------------------------------------------------------------------------------------

    /**
     * Deterministic check of the documented thread-safety argument ("every public method is synchronized on this").
     * Stress tests can only find a missing lock by luck; this one finds it every time. Only id() is exempt: it returns a final field.
     */
    @Test
    void everyPublicMethodIsSynchronizedExceptTheFinalIdAccessor() {
        for (Method m : Intersection.class.getDeclaredMethods()) {
            if (Modifier.isPublic(m.getModifiers()) && !Modifier.isStatic(m.getModifiers()) && !m.getName().equals("id")) {
                assertTrue(Modifier.isSynchronized(m.getModifiers()), m.getName() + " must be synchronized");
            }
        }
    }

    /**
     * Race detector. Six threads each do 200,000 x (extend by 1, then shorten by 1) on one intersection that starts in the
     * middle of its range. Every interleaving of <i>atomic</i> operations nets to zero and can never touch a limit (the
     * value stays within 6 of the start), so the final green time MUST equal the start. If extendGreen/shortenGreen were
     * not atomic, two threads would sometimes read the same old value and one update would be lost, so the total would
     * drift away from the start. (An earlier version of this test used only 10 operations per thread; each thread
     * finished before the next started, no interleaving ever happened, and removing the lock went undetected. See
     * docs/bug-log.md, bug 3.)
     */
    @Test
    @Timeout(120)
    void concurrentGreenChangesAreNeverLost() throws Exception {
        Intersection i = fresh();
        i.extendGreen(20);                                   // start at 50, far from both limits
        int threads = 6, iterations = 200_000;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> fs = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            fs.add(pool.submit(() -> {
                ready.countDown();
                go.await();
                for (int k = 0; k < iterations; k++) {
                    i.extendGreen(1);
                    i.shortenGreen(1);
                }
                return null;
            }));
        }
        ready.await();
        go.countDown();
        for (Future<?> f : fs) f.get(100, TimeUnit.SECONDS);
        pool.shutdown();
        assertEquals(50, i.greenSeconds(), "green time drifted: an update was lost, so the methods are not atomic");
        assertTrue(checkRep(i));
    }

    /** One writer records readings while a reader keeps taking snapshots: no exception, every snapshot consistent. */
    @Test
    @Timeout(30)
    void readersSeeConsistentSnapshotsWhileWritersRecord() throws Exception {
        Intersection i = fresh();
        AtomicBoolean done = new AtomicBoolean(false);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Future<?> writer = pool.submit(() -> {
            for (int k = 0; k < 20_000; k++) i.record(reading(k % 50, T0.plusSeconds(k)));
            done.set(true);
        });
        Future<?> reader = pool.submit(() -> {
            while (!done.get()) {
                List<TelemetryRecord> snap = i.recentReadings(5);
                assertTrue(snap.size() <= 5);
                for (int k = 1; k < snap.size(); k++) {
                    assertFalse(snap.get(k).timestamp().isBefore(snap.get(k - 1).timestamp()), "snapshot out of order");
                }
            }
        });
        writer.get(25, TimeUnit.SECONDS);
        reader.get(25, TimeUnit.SECONDS);
        pool.shutdown();
        assertTrue(checkRep(i));
    }
}
