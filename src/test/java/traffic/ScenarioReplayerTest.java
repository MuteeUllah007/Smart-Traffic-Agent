package traffic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import traffic.engine.Event;
import traffic.engine.ScenarioReplayer;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ScenarioReplayerTest {

    @Test
    void parsesReadingsTicksCommentsAndHeader() {
        List<Event> events = ScenarioReplayer.parse(List.of(
                "# comment",
                "timestamp,intersection,lanes,speed,emergency,accident,pedestrian",
                "",
                "2026-12-05T07:00:00+05:00,A1,8|7|9,34.5,1,0,1",
                "2026-12-05T07:01:00+05:00,TICK"));
        assertEquals(2, events.size());
        Event.Reading r = (Event.Reading) events.get(0);
        assertEquals(24, r.record().queueLength());
        assertEquals(34.5, r.record().avgSpeedKmh());
        assertTrue(r.record().emergencyApproaching());
        assertFalse(r.record().accident());
        assertTrue(r.record().pedestrianRequest());
        assertEquals(TestData.at(7, 1), events.get(1).timestamp());
    }

    @Test
    void withinOneInstantReadingsComeBeforeTicks() {
        // Regression for bug 1 (docs/bug-log.md): a tick listed first used to be processed before the readings of its own instant.
        List<Event> events = ScenarioReplayer.parse(List.of(
                "2026-12-05T07:00:00+05:00,TICK",
                "2026-12-05T07:00:00+05:00,B2,3,30,0,0,0",
                "2026-12-05T07:00:00+05:00,A1,3,30,0,0,0",
                "2026-12-05T07:01:00+05:00,TICK"));
        assertTrue(events.get(0) instanceof Event.Reading);
        assertTrue(events.get(1) instanceof Event.Reading);
        assertTrue(events.get(2) instanceof Event.Tick);
        assertEquals("B2", ((Event.Reading) events.get(0)).record().intersectionId(), "file order of readings is kept");
        assertEquals(TestData.at(7, 1), events.get(3).timestamp());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "garbage",
            "2026-12-05T07:00:00+05:00,A1,8,34,0,0",             // 6 fields
            "not-a-time,A1,8,34,0,0,0",
            "2026-12-05T07:00:00+05:00,A1,-4,34,0,0,0",          // negative lane
            "2026-12-05T07:00:00+05:00,A1,x,34,0,0,0",           // not a number
            "2026-12-05T07:00:00+05:00,A1,8,999,0,0,0",          // speed out of range
            "2026-12-05T07:00:00+05:00,A1,8,34,2,0,0"})          // flag must be 0/1
    void malformedLinesAreRejectedWithTheirLineNumber(String line) {
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, () -> ScenarioReplayer.parse(List.of("# c", line)));
        assertTrue(e.getMessage().startsWith("scenario line 2"), e.getMessage());
    }

    @Test
    void timeMustNotGoBackwards() {
        assertThrows(IllegalArgumentException.class, () -> ScenarioReplayer.parse(List.of(
                "2026-12-05T07:01:00+05:00,TICK", "2026-12-05T07:00:00+05:00,TICK")));
    }

    @Test
    void shippedScenarioLoads() throws Exception {
        List<Event> events = ScenarioReplayer.load(TestData.SCENARIO_FILE);
        assertEquals(137, events.size());
        assertThrows(UnsupportedOperationException.class, () -> events.add(events.get(0)));
    }
}
