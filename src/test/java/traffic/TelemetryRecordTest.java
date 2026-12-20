package traffic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import traffic.model.TelemetryRecord;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Black-box tests for TelemetryRecord, designed from the contract by equivalence partitioning and boundary values.
 * Partitions: id (valid / blank / null), lanes (valid / empty / null / contains null / out of range),
 * speed (valid / below 0 / above 200 / NaN), timestamp (valid / null).
 */
class TelemetryRecordTest {
    private static final Instant T = TestData.at(8, 0);

    private static TelemetryRecord make(String id, List<Integer> lanes, double speed, Instant t) {
        return new TelemetryRecord(id, lanes, speed, false, false, false, t);
    }

    @Test
    void validRecordExposesItsFields() {
        TelemetryRecord r = new TelemetryRecord("A1", List.of(3, 4, 5), 31.5, true, false, true, T);
        assertEquals("A1", r.intersectionId());
        assertEquals(List.of(3, 4, 5), r.laneQueues());
        assertEquals(12, r.queueLength());
        assertEquals(31.5, r.avgSpeedKmh());
        assertTrue(r.emergencyApproaching());
        assertFalse(r.accident());
        assertTrue(r.pedestrianRequest());
        assertEquals(T, r.timestamp());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", " ", "   "})
    void blankIdRejected(String id) {
        assertThrows(IllegalArgumentException.class, () -> make(id, List.of(1), 10, T));
    }

    @Test
    void nullArgumentsRejected() {
        assertThrows(NullPointerException.class, () -> make(null, List.of(1), 10, T));
        assertThrows(NullPointerException.class, () -> make("A1", null, 10, T));
        assertThrows(NullPointerException.class, () -> make("A1", List.of(1), 10, null));
        assertThrows(NullPointerException.class, () -> make("A1", Arrays.asList(1, null), 10, T));
    }

    @Test
    void emptyLaneListRejected() {
        assertThrows(IllegalArgumentException.class, () -> make("A1", List.of(), 10, T));
    }

    @ParameterizedTest
    @ValueSource(ints = {-1, -100, 10_001, Integer.MAX_VALUE})
    void laneQueueOutsideRangeRejected(int q) {
        assertThrows(IllegalArgumentException.class, () -> make("A1", List.of(q), 10, T));
    }

    @Test
    void laneQueueBoundariesAccepted() {
        assertEquals(0, make("A1", List.of(0), 10, T).queueLength());
        assertEquals(10_000, make("A1", List.of(10_000), 10, T).queueLength());
    }

    @Test
    void totalQueueMustFitItsIntegerRepresentation() {
        assertEquals(2_147_480_000,
                make("A1", Collections.nCopies(214_748, 10_000), 10, T).queueLength());
        assertThrows(IllegalArgumentException.class,
                () -> make("A1", Collections.nCopies(214_749, 10_000), 10, T));
    }

    @ParameterizedTest
    @ValueSource(doubles = {-0.1, -50, 200.1, 1000, Double.NaN, Double.POSITIVE_INFINITY})
    void speedOutsideRangeRejected(double speed) {
        assertThrows(IllegalArgumentException.class, () -> make("A1", List.of(1), speed, T));
    }

    @Test
    void speedBoundariesAccepted() {
        assertEquals(0.0, make("A1", List.of(1), 0, T).avgSpeedKmh());
        assertEquals(200.0, make("A1", List.of(1), 200, T).avgSpeedKmh());
    }

    @Test
    void constructorMakesDefensiveCopy() {
        List<Integer> lanes = new ArrayList<>(List.of(1, 2, 3));
        TelemetryRecord r = make("A1", lanes, 10, T);
        lanes.set(0, 99);
        lanes.add(5);
        assertEquals(List.of(1, 2, 3), r.laneQueues(), "later changes to the caller's list must not reach the record");
        assertEquals(6, r.queueLength());
    }

    @Test
    void returnedListCannotBeModified() {
        TelemetryRecord r = make("A1", List.of(1, 2), 10, T);
        List<Integer> out = r.laneQueues();
        assertThrows(UnsupportedOperationException.class, () -> out.add(7));
        assertThrows(UnsupportedOperationException.class, () -> out.set(0, 7));
        assertThrows(UnsupportedOperationException.class, out::clear);
        assertEquals(List.of(1, 2), r.laneQueues());
    }

    @Test
    void equalityIsByValue() {
        TelemetryRecord a = make("A1", List.of(1, 2), 10, T);
        TelemetryRecord b = make("A1", new ArrayList<>(List.of(1, 2)), 10, T);
        assertEquals(a, b);
        assertEquals(a.hashCode(), b.hashCode());
        assertNotEquals(a, make("A1", List.of(1, 3), 10, T));
        assertNotEquals(a, make("A2", List.of(1, 2), 10, T));
    }
}
