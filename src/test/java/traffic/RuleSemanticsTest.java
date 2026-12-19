package traffic;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import traffic.dsl.Context;
import traffic.dsl.GridContext;
import traffic.dsl.Rule;
import traffic.grid.SystemGrid;
import traffic.model.Command;
import traffic.model.Cycle;

import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Evaluates each shipped rule against hand-made city states: one case where it fires, cases where it must not, and the
 * boundary values of every number and time in the rule. (The rules are loaded from rules/traffic.rules, so these tests
 * check exactly what ships.)
 */
class RuleSemanticsTest {
    private static final Instant START = TestData.at(6, 0);
    private Map<String, Rule> rules;
    private SystemGrid grid;

    @BeforeEach
    void setUp() throws Exception {
        rules = Fixtures.shippedRules();
        grid = Fixtures.grid(START);
    }

    private Context ctx(Instant now) { return new GridContext(grid, now, TestData.ZONE); }

    private List<Command> eval(String rule, Instant now) { return rules.get(rule).evaluate(ctx(now)); }

    private boolean fires(String rule, Instant now) { return !eval(rule, now).isEmpty(); }

    /** Feeds queue lengths for one intersection, one reading per minute starting at 08:00; returns the time of the last one. */
    private Instant feed(String id, String commaSeparatedQueues, double speed) {
        Instant t = TestData.at(8, 0);
        Instant last = t;
        for (String q : commaSeparatedQueues.split(",")) {
            last = t;
            grid.ingest(TestData.reading(id, Integer.parseInt(q.trim()), speed, t));
            t = t.plusSeconds(60);
        }
        return last;
    }

    // 1. HeavyQueue: queue(A1) > 20 for 3 readings ----------------------------------------------------------
    @ParameterizedTest(name = "A1 queues [{0}] -> fires: {1}")
    @CsvSource(delimiter = '|', value = {
            "21,21,21|true",        // exactly three readings above 20
            "20,21,21|false",       // 20 is not > 20 (boundary)
            "21,20,21|false",       // a dip breaks the run
            "21,21|false",          // only two readings so far
            "5,21,22,23|true",      // only the newest three count
            "21,22,19|false",       // newest reading is below
            "21,21,21,5|false"})    // the run ended
    void heavyQueue(String queues, boolean expected) {
        Instant now = feed("A1", queues, 30);
        assertEquals(expected, fires("HeavyQueue", now));
        if (expected) assertEquals(List.of(new Command.ExtendGreen("A1", 15)), eval("HeavyQueue", now));
    }

    // 2. LightQueue: queue(A1) < 5 for 5 readings ----------------------------------------------------------
    @ParameterizedTest(name = "A1 queues [{0}] -> fires: {1}")
    @CsvSource(delimiter = '|', value = {
            "4,4,4,4,4|true", "5,4,4,4,4|false", "4,4,4,4|false", "9,0,0,0,0,0|true", "4,4,4,4,6|false"})
    void lightQueue(String queues, boolean expected) {
        assertEquals(expected, fires("LightQueue", feed("A1", queues, 30)));
    }

    // 3. Ambulance / 8. Pedestrian / 5. Accident: flags ----------------------------------------------------
    @Test
    void flagRulesFollowTheNewestReading() {
        Instant t = TestData.at(8, 0);
        assertFalse(fires("Ambulance", t), "no reading yet means flag is false");
        grid.ingest(TestData.reading("A1", 1, 30, true, false, false, t));
        assertEquals(List.of(new Command.ClearRoute("A1", "B3")), eval("Ambulance", t));
        grid.ingest(TestData.reading("A1", 1, 30, false, false, false, t.plusSeconds(60)));
        assertFalse(fires("Ambulance", t.plusSeconds(60)), "flag cleared in the newest reading");

        grid.ingest(TestData.reading("A2", 1, 30, false, false, true, t));
        assertEquals(List.of(new Command.AddWalkPhase("A2")), eval("Pedestrian", t));

        grid.ingest(TestData.reading("B1", 1, 30, false, true, false, t));
        assertEquals(List.of(new Command.Reroute("A1", "B3"), new Command.Alert("Accident at B1 - detour issued")), eval("Accident", t));
    }

    // 4. SensorLost: silence(B2) > 30 --------------------------------------------------------------------
    @ParameterizedTest(name = "{0}s after start -> fires: {1}")
    @CsvSource({"0,false", "30,false", "31,true", "3600,true"})
    void sensorLostMeasuredFromStartWhenNoReadingEverArrived(long seconds, boolean expected) {
        assertEquals(expected, fires("SensorLost", START.plusSeconds(seconds)));
    }

    @ParameterizedTest(name = "reading at +10s, now +{0}s -> fires: {1}")
    @CsvSource({"20,false", "40,false", "41,true"})
    void sensorLostMeasuredFromTheLastReading(long seconds, boolean expected) {
        grid.ingest(TestData.reading("B2", 5, 30, START.plusSeconds(10)));
        assertEquals(expected, fires("SensorLost", START.plusSeconds(seconds)));
    }

    // 6. Gridlock: speed(A3) < 10 and queue(A3) > 15 --------------------------------------------------------
    @ParameterizedTest(name = "speed {0}, queue {1} -> fires: {2}")
    @CsvSource({"9.9,16,true", "10,16,false", "9.9,15,false", "0,10000,true", "35,40,false", "5,3,false"})
    void gridlockNeedsBothConditions(double speed, int queue, boolean expected) {
        grid.ingest(TestData.reading("A3", queue, speed, TestData.at(8, 0)));
        assertEquals(expected, fires("Gridlock", TestData.at(8, 0)));
    }

    // 7. RushHour: time between 07:00 and 09:30 -------------------------------------------------------------
    @ParameterizedTest(name = "{0}:{1}:{2} -> fires: {3}")
    @CsvSource({"6,59,59,false", "7,0,0,true", "8,15,0,true", "9,29,59,true", "9,30,0,false", "23,0,0,false", "0,0,0,false"})
    void rushHourWindowIsStartInclusiveEndExclusive(int h, int m, int s, boolean expected) {
        assertEquals(expected, fires("RushHour", TestData.at(h, m, s)));
        if (expected) assertEquals(List.of(new Command.UseCycle("A1", Cycle.LONG)), eval("RushHour", TestData.at(h, m, s)));
    }

    // 9. NightMode: time between 23:00 and 05:00 (wraps midnight) and queue(B3) < 3 ------------------------
    @ParameterizedTest(name = "{0}:{1} with B3 queue {2} -> fires: {3}")
    @CsvSource({"22,59,1,false", "23,0,1,true", "23,30,1,true", "0,0,1,true", "4,59,1,true", "5,0,1,false", "12,0,1,false",
            "23,30,3,false", "23,30,2,true", "23,30,0,true"})
    void nightModeWrapsPastMidnight(int h, int m, int queue, boolean expected) {
        grid.ingest(TestData.reading("B3", queue, 30, TestData.at(8, 0)));
        assertEquals(expected, fires("NightMode", TestData.at(h, m)));
    }

    @Test
    void nightModeDoesNotFireWithoutAnyB3Reading() {
        assertFalse(fires("NightMode", TestData.at(23, 30)), "no data means the queue condition is false");
    }

    // 10. Spillover: queue(A1) > 25 and queue(B1) < 10 ---------------------------------------------------------
    @ParameterizedTest(name = "A1 {0}, B1 {1} -> fires: {2}")
    @CsvSource({"26,9,true", "25,9,false", "26,10,false", "100,0,true", "0,0,false"})
    void spilloverComparesTwoIntersections(int a1, int b1, boolean expected) {
        Instant t = TestData.at(8, 0);
        grid.ingest(TestData.reading("A1", a1, 30, t));
        grid.ingest(TestData.reading("B1", b1, 30, t));
        assertEquals(expected, fires("Spillover", t));
    }

    @Test
    void spilloverIsFalseWhenOneIntersectionHasNoData() {
        grid.ingest(TestData.reading("A1", 50, 30, TestData.at(8, 0)));
        assertFalse(fires("Spillover", TestData.at(8, 0)));
    }

    // 11. WakeUp: time between 05:00 and 23:00 ----------------------------------------------------------------
    @ParameterizedTest(name = "{0}:{1} -> fires: {2}")
    @CsvSource({"4,59,false", "5,0,true", "12,0,true", "22,59,true", "23,0,false", "2,0,false"})
    void wakeUpIsTheDaytimeComplementOfNightMode(int h, int m, boolean expected) {
        assertEquals(expected, fires("WakeUp", TestData.at(h, m)));
    }

    // cross-checks -------------------------------------------------------------------------------------------
    @Test
    void nightAndWakeUpWindowsNeverOverlapAndCoverTheWholeDay() {
        grid.ingest(TestData.reading("B3", 0, 30, TestData.at(8, 0)));
        for (int h = 0; h < 24; h++) {
            for (int m = 0; m < 60; m += 15) {
                boolean night = fires("NightMode", TestData.at(h, m));
                boolean wake = fires("WakeUp", TestData.at(h, m));
                assertTrue(night ^ wake, "exactly one of NightMode / WakeUp holds at " + h + ":" + m);
            }
        }
    }

    @Test
    void unknownIntersectionNeverMatches() {
        Rule ghost = new Rule("Ghost", new traffic.dsl.Expr.Compare(traffic.dsl.Metric.QUEUE, "Z9", traffic.dsl.Cmp.GE, 0, 1),
                List.of(new Command.Alert("x")));
        assertTrue(ghost.evaluate(ctx(TestData.at(8, 0))).isEmpty());
        assertEquals(Arrays.asList("Z9"), List.copyOf(ghost.referencedIntersections()));
    }
}
