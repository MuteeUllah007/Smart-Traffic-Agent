package traffic;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import traffic.dsl.Rule;
import traffic.engine.RuleEngine;
import traffic.grid.Intersection;
import traffic.grid.Mode;
import traffic.grid.SystemGrid;
import traffic.model.Command;
import traffic.model.Cycle;
import traffic.model.EventJournal;
import traffic.model.EventLog;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** Tests the sense-decide-act loop: which rules are evaluated when, and what the commands do to the grid. */
class RuleEngineTest {
    private static final Instant T0 = TestData.at(8, 0);
    private SystemGrid grid;
    private EventJournal journal;
    private RuleEngine engine;

    @BeforeEach
    void setUp() throws Exception {
        Map<String, Rule> rules = Fixtures.shippedRules();
        grid = Fixtures.grid(T0);
        journal = new EventJournal();
        engine = new RuleEngine(List.copyOf(rules.values()), grid, journal, TestData.ZONE);
    }

    private static Instant min(int n) { return T0.plusSeconds(60L * n); }

    private long count(String rule) { return journal.snapshot().stream().filter(e -> e.ruleName().equals(rule)).count(); }

    @Test
    void ruleOwnershipFollowsTheHomeIntersection() {
        assertEquals("ZoneA", engine.ownerZoneOf("HeavyQueue"));
        assertEquals("ZoneA", engine.ownerZoneOf("Spillover"), "reads A1 and B1; alphabetically first is A1");
        assertEquals("ZoneA", engine.ownerZoneOf("RushHour"), "no intersection in the condition; first action names A1");
        assertEquals("ZoneB", engine.ownerZoneOf("SensorLost"));
        assertEquals("ZoneB", engine.ownerZoneOf("Accident"));
        assertEquals("ZoneB", engine.ownerZoneOf("NightMode"));
        assertEquals("ZoneB", engine.ownerZoneOf("WakeUp"));
        assertThrows(IllegalArgumentException.class, () -> engine.ownerZoneOf("Nope"));
    }

    @Test
    void ruleWithoutAnyIntersectionBelongsToTheFirstZone() throws Exception {
        Rule noHome = traffic.dsl.PolicyParser.parse("rule Chime when time between 07:00 and 08:00 then alert(\"hi\");").rules().get(0);
        RuleEngine e = new RuleEngine(List.of(noHome), grid, new EventJournal(), TestData.ZONE);
        assertEquals("ZoneA", e.ownerZoneOf("Chime"));
    }

    @Test
    void heavyQueueFiresOnTheThirdReadingAndAppliesItsCommand() {
        engine.onReading(TestData.reading("A1", 21, 30, min(0)));
        engine.onReading(TestData.reading("A1", 22, 30, min(1)));
        assertEquals(0, count("HeavyQueue"));
        List<EventLog> third = engine.onReading(TestData.reading("A1", 23, 30, min(2)));
        assertEquals(1, third.stream().filter(e -> e.ruleName().equals("HeavyQueue")).count());
        assertEquals(30 + 15, grid.intersection("A1").greenSeconds());
        EventLog entry = third.stream().filter(e -> e.ruleName().equals("HeavyQueue")).findFirst().orElseThrow();
        assertEquals(new Command.ExtendGreen("A1", 15), entry.command());
        assertTrue(entry.effective());
        assertEquals(min(2), entry.at(), "event time, not wall-clock time");
    }

    @Test
    void aReadingOfAnUnrelatedIntersectionDoesNotRefireARule() {
        for (int k = 0; k < 3; k++) engine.onReading(TestData.reading("A1", 30, 30, min(k)));
        long before = count("HeavyQueue");
        engine.onReading(TestData.reading("A2", 3, 30, min(3)));
        engine.onReading(TestData.reading("A3", 3, 30, min(3)));
        assertEquals(before, count("HeavyQueue"), "HeavyQueue reads only A1");
    }

    @Test
    void crossZoneRuleIsReevaluatedWhenEitherReferencedIntersectionChanges() {
        engine.onReading(TestData.reading("B1", 5, 30, min(0)));
        engine.onReading(TestData.reading("A1", 30, 30, min(1)));
        assertEquals(1, count("Spillover"), "A1's reading (zone A, the owner) triggers it");
        engine.onReading(TestData.reading("B1", 4, 30, min(2)));
        assertEquals(2, count("Spillover"), "a later B1 dependency change must re-evaluate the rule");
    }

    @Test
    void timeDrivenRulesRunOnTicksOfTheirOwnerZoneOnly() {
        engine.onTick(TestData.at(7, 0), "ZoneB");
        assertEquals(0, count("RushHour"));
        engine.onTick(TestData.at(7, 0), "ZoneA");
        assertEquals(1, count("RushHour"));
        assertEquals(Cycle.LONG, grid.intersection("A1").cycle());
        engine.onTick(TestData.at(6, 59), "ZoneA");
        assertEquals(1, count("RushHour"), "outside the window");
    }

    @Test
    void tickForAllZonesRunsEveryTimeDrivenRuleExactlyOnce() {
        engine.onTick(TestData.at(7, 0));
        assertEquals(1, count("RushHour"));
        assertEquals(1, count("WakeUp"));
        assertEquals(0, count("NightMode"), "no B3 data");
    }

    @Test
    void timeAndDataConditionsAreCheckedOnTicksNotOnReadings() {
        // NightMode mixes a time window with queue(B3): it runs on ticks only, so one B3 reading and one tick give ONE firing.
        Instant night = TestData.at(23, 30);
        engine.onReading(TestData.reading("B3", 1, 30, night));
        assertEquals(0, count("NightMode"));
        engine.onTick(night);
        assertEquals(1, count("NightMode"));
        assertEquals(Mode.FLASHING_YELLOW, grid.intersection("B3").mode());
        engine.onTick(TestData.at(5, 10).plusSeconds(86_400));
        assertEquals(Mode.NORMAL, grid.intersection("B3").mode(), "WakeUp resumed normal operation");
    }

    @Test
    void sensorSilenceMarksDegradedAndANewReadingRecovers() {
        engine.onReading(TestData.reading("B2", 5, 30, min(0)));
        engine.onTick(min(0).plusSeconds(30), "ZoneB");
        assertEquals(Mode.NORMAL, grid.intersection("B2").mode(), "exactly 30s of silence is not more than 30");
        engine.onTick(min(0).plusSeconds(31), "ZoneB");
        assertEquals(Mode.DEGRADED, grid.intersection("B2").mode());
        engine.onReading(TestData.reading("B2", 5, 30, min(1)));
        assertEquals(Mode.NORMAL, grid.intersection("B2").mode());
    }

    @Test
    void ambulanceRouteAvoidsAccidentSites() {
        engine.onReading(TestData.reading("A2", 3, 30, false, true, false, min(0)));      // accident at A2
        List<EventLog> out = engine.onReading(TestData.reading("A1", 3, 30, true, false, false, min(1)));
        EventLog amb = out.stream().filter(e -> e.ruleName().equals("Ambulance")).findFirst().orElseThrow();
        assertTrue(amb.outcome().contains("A1 -> B1 -> B2 -> B3"), amb.outcome());
        for (String id : List.of("A1", "B1", "B2", "B3")) {
            assertEquals(Intersection.DEFAULT_GREEN + 30, grid.intersection(id).greenSeconds(), id);
        }
        assertEquals(Intersection.DEFAULT_GREEN, grid.intersection("A2").greenSeconds());
    }

    @Test
    void accidentRuleIssuesDetourAndAlertInOrder() {
        List<EventLog> out = engine.onReading(TestData.reading("B1", 3, 30, false, true, false, min(0)));
        List<EventLog> accident = out.stream().filter(e -> e.ruleName().equals("Accident")).toList();
        assertEquals(2, accident.size());
        assertTrue(accident.get(0).outcome().startsWith("detour A1 -> A2 -> A3 -> B3 avoiding B1"), accident.get(0).outcome());
        assertTrue(accident.get(1).outcome().startsWith("ALERT:"));
    }

    @Test
    void commandsThatChangeNothingAreLoggedAsNotEffective() {
        for (int k = 0; k < 20; k++) engine.onReading(TestData.reading("A1", 30, 30, min(k)));   // pushes green to the maximum
        assertEquals(Intersection.MAX_GREEN, grid.intersection("A1").greenSeconds());
        EventLog last = journal.snapshot().get(journal.size() - 1);
        assertFalse(last.effective());
        assertTrue(last.outcome().contains("already at maximum"));
    }

    @Test
    void badReadingsAreRejectedAndLeaveStateUnchanged() {
        engine.onReading(TestData.reading("A1", 3, 30, min(5)));
        assertThrows(IllegalArgumentException.class, () -> engine.onReading(TestData.reading("A1", 3, 30, min(4))));   // out of order
        assertThrows(IllegalArgumentException.class, () -> engine.onReading(TestData.reading("Z9", 3, 30, min(6))));   // unknown
        assertThrows(NullPointerException.class, () -> engine.onReading(null));
        assertEquals(min(5), grid.intersection("A1").lastSeen());
    }

    @Test
    void returnedEntriesEqualWhatWasJournalled() {
        List<EventLog> out = engine.onReading(TestData.reading("A2", 3, 30, false, false, true, min(0)));
        assertEquals(out, journal.snapshot());
        assertThrows(UnsupportedOperationException.class, () -> out.add(out.get(0)));
    }
}
