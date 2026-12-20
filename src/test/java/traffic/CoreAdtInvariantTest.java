package traffic;

import org.junit.jupiter.api.Test;
import traffic.grid.Intersection;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;
import traffic.model.EventJournal;

import java.lang.reflect.Field;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** White-box checks for the core ADTs' method-boundary invariants and construction contracts. */
class CoreAdtInvariantTest {
    private static final Instant T0 = Instant.parse("2026-12-05T03:00:00Z");

    private static void setField(Object target, String name, Object value) throws Exception {
        Field field = target.getClass().getDeclaredField(name);
        field.setAccessible(true);
        field.set(target, value);
    }

    @Test
    void intersectionIdChecksTheInvariantUnderItsLock() throws Exception {
        Intersection intersection = new Intersection("A1", T0);
        setField(intersection, "greenSeconds", 9);
        assertThrows(AssertionError.class, intersection::id);
    }

    @Test
    void systemGridPublicGetterChecksItsInvariant() throws Exception {
        SystemGrid grid = new SystemGrid(RoadNetwork.defaultCity(), T0);
        setField(grid, "intersections", Map.of());
        assertThrows(AssertionError.class, grid::network);
    }

    @Test
    void systemGridReturnsAnOwnedLiveIntersectionAdtWithoutExposingItsMap() {
        SystemGrid grid = new SystemGrid(RoadNetwork.defaultCity(), T0);
        Intersection owned = grid.intersection("A1");
        assertSame(owned, grid.intersection("A1"));
        owned.extendGreen(1);
        assertEquals(31, grid.intersection("A1").greenSeconds());
        assertTrue(grid.contains("A1"));
        assertTrue(grid.toString().contains("A1[green=31s"));
    }

    @Test
    void journalGetterChecksItsInvariant() throws Exception {
        EventJournal journal = new EventJournal();
        Field entries = EventJournal.class.getDeclaredField("entries");
        entries.setAccessible(true);
        @SuppressWarnings("unchecked")
        List<Object> backing = (List<Object>) entries.get(journal);
        backing.add(null);
        assertThrows(AssertionError.class, journal::size);
    }

    @Test
    void roadNetworkRejectsBlankIdentifiersAndZoneNames() {
        assertThrows(IllegalArgumentException.class,
                () -> new RoadNetwork(Map.of(" ", Set.of()), Map.of(" ", "ZoneA")));
        assertThrows(IllegalArgumentException.class,
                () -> new RoadNetwork(Map.of("A1", Set.of()), Map.of("A1", " ")));
        assertThrows(NullPointerException.class,
                () -> new RoadNetwork(Map.of("A1", Set.of()), java.util.Collections.singletonMap("A1", null)));
    }
}
