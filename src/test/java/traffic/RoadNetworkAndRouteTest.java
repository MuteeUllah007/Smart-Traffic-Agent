package traffic;

import org.junit.jupiter.api.Test;
import traffic.grid.RoadNetwork;
import traffic.routing.RouteFinder;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.jupiter.api.Assertions.*;

/** Tests for the RoadNetwork ADT and the recursive RouteFinder. */
class RoadNetworkAndRouteTest {
    private final RoadNetwork city = RoadNetwork.defaultCity();

    // ---- RoadNetwork ------------------------------------------------------------------------------------

    @Test
    void defaultCityShape() {
        assertEquals(List.of("A1", "A2", "A3", "B1", "B2", "B3"), List.copyOf(city.nodes()));
        assertEquals(List.of("A1", "A3", "B2"), city.neighbours("A2"));
        assertEquals(List.of("A2", "B1"), city.neighbours("A1"));
        assertEquals(List.of("ZoneA", "ZoneB"), List.copyOf(city.zones()));
        assertEquals("ZoneA", city.zoneOf("A3"));
        assertEquals("ZoneB", city.zoneOf("B1"));
    }

    @Test
    void roadsAreSymmetricAndHaveNoSelfLoops() {
        for (String u : city.nodes()) {
            assertFalse(city.neighbours(u).contains(u));
            for (String v : city.neighbours(u)) {
                assertTrue(city.neighbours(v).contains(u), u + "-" + v + " is not symmetric");
            }
        }
    }

    @Test
    void unknownIntersectionsAreRejected() {
        assertFalse(city.contains("Z9"));
        assertFalse(city.contains(null));
        assertThrows(IllegalArgumentException.class, () -> city.neighbours("Z9"));
        assertThrows(IllegalArgumentException.class, () -> city.zoneOf("Z9"));
    }

    @Test
    void invalidConstructionIsRejected() {
        Map<String, String> zones = Map.of("X", "Z", "Y", "Z");
        // asymmetric road
        assertThrows(IllegalArgumentException.class, () -> new RoadNetwork(Map.of("X", Set.of("Y"), "Y", Set.of()), zones));
        // self loop
        assertThrows(IllegalArgumentException.class, () -> new RoadNetwork(Map.of("X", Set.of("X"), "Y", Set.of()), zones));
        // neighbour that is not an intersection
        assertThrows(IllegalArgumentException.class, () -> new RoadNetwork(Map.of("X", Set.of("Q"), "Y", Set.of()), zones));
        // zones do not match nodes
        assertThrows(IllegalArgumentException.class, () -> new RoadNetwork(Map.of("X", Set.of(), "Y", Set.of()), Map.of("X", "Z")));
        assertThrows(NullPointerException.class, () -> new RoadNetwork(null, zones));
    }

    @Test
    void networkIsImmutableAndDefensivelyCopied() {
        Map<String, Set<String>> roads = new HashMap<>();
        roads.put("X", new HashSet<>(Set.of("Y")));
        roads.put("Y", new HashSet<>(Set.of("X")));
        Map<String, String> zones = new HashMap<>(Map.of("X", "Z", "Y", "Z"));
        RoadNetwork n = new RoadNetwork(roads, zones);
        roads.get("X").add("Y2");
        roads.put("Q", Set.of());
        zones.put("Q", "Z");
        assertEquals(List.of("X", "Y"), List.copyOf(n.nodes()), "later changes to the caller's maps must not reach the network");
        assertEquals(List.of("Y"), n.neighbours("X"));
        assertThrows(UnsupportedOperationException.class, () -> n.neighbours("X").add("Q"));
        assertThrows(UnsupportedOperationException.class, () -> n.nodes().add("Q"));
        assertThrows(UnsupportedOperationException.class, () -> n.zones().add("Q"));
    }

    // ---- RouteFinder ------------------------------------------------------------------------------------

    private static Optional<List<String>> route(RoadNetwork n, String from, String to, String... blocked) {
        return RouteFinder.shortestRoute(n, from, to, Set.of(blocked));
    }

    @Test
    void routeToSelfIsTheSingleIntersection() {
        assertEquals(List.of("A1"), route(city, "A1", "A1").orElseThrow());
    }

    @Test
    void shortestRouteWithTieBrokenByNeighbourOrder() {
        // three routes of 4 intersections exist; neighbours are explored in sorted order, so A2 then A3 is found first
        assertEquals(List.of("A1", "A2", "A3", "B3"), route(city, "A1", "B3").orElseThrow());
        assertEquals(List.of("A1", "A2", "B2"), route(city, "A1", "B2").orElseThrow());
    }

    @Test
    void blockedIntersectionsAreAvoided() {
        assertEquals(List.of("A1", "B1", "B2", "B3"), route(city, "A1", "B3", "A2").orElseThrow());
        assertEquals(List.of("A1", "A2", "A3", "B3"), route(city, "A1", "B3", "B1").orElseThrow());
    }

    @Test
    void noRouteWhenEveryExitIsBlockedOrEndpointIsBlocked() {
        assertTrue(route(city, "A1", "B3", "A2", "B1").isEmpty(), "both exits of A1 are blocked");
        assertTrue(route(city, "A1", "B3", "A1").isEmpty(), "start blocked");
        assertTrue(route(city, "A1", "B3", "B3").isEmpty(), "goal blocked");
    }

    @Test
    void invalidArgumentsRejected() {
        assertThrows(IllegalArgumentException.class, () -> route(city, "Z9", "A1"));
        assertThrows(IllegalArgumentException.class, () -> route(city, "A1", "Z9"));
        assertThrows(NullPointerException.class, () -> RouteFinder.shortestRoute(null, "A1", "A2", Set.of()));
        assertThrows(NullPointerException.class, () -> RouteFinder.shortestRoute(city, "A1", "A2", null));
        assertThrows(NullPointerException.class, () -> RouteFinder.shortestRoute(city, null, "A2", Set.of()));
        assertThrows(NullPointerException.class, () -> RouteFinder.shortestRoute(city, "A1", null, Set.of()));
    }

    @Test
    void resultIsUnmodifiable() {
        List<String> r = route(city, "A1", "B3").orElseThrow();
        assertThrows(UnsupportedOperationException.class, () -> r.add("X"));
    }

    /** A ring plus an unreachable island: the search must terminate (no endless loop around the ring) and answer "none". */
    @Test
    void terminatesOnCyclesAndUnreachableTargets() {
        Map<String, Set<String>> roads = new TreeMap<>();
        roads.put("R1", Set.of("R2", "R4"));
        roads.put("R2", Set.of("R1", "R3"));
        roads.put("R3", Set.of("R2", "R4"));
        roads.put("R4", Set.of("R3", "R1"));
        roads.put("ISLE", Set.of());
        Map<String, String> zones = new TreeMap<>();
        for (String k : roads.keySet()) zones.put(k, "Z");
        RoadNetwork ring = new RoadNetwork(roads, zones);
        assertTrue(RouteFinder.shortestRoute(ring, "R1", "ISLE", Set.of()).isEmpty());
        assertEquals(3, RouteFinder.shortestRoute(ring, "R1", "R3", Set.of()).orElseThrow().size());
    }

    /** Independent check: for every pair of intersections the route is valid and as short as a breadth-first search says. */
    @Test
    void routesAreValidAndShortestForAllPairs() {
        for (String from : city.nodes()) {
            for (String to : city.nodes()) {
                List<String> r = route(city, from, to).orElseThrow();
                assertEquals(from, r.get(0));
                assertEquals(to, r.get(r.size() - 1));
                assertEquals(r.size(), new HashSet<>(r).size(), "route repeats an intersection: " + r);
                for (int k = 1; k < r.size(); k++) {
                    assertTrue(city.neighbours(r.get(k - 1)).contains(r.get(k)), "not a road: " + r);
                }
                assertEquals(bfsDistance(from, to) + 1, r.size(), "not shortest for " + from + "->" + to);
            }
        }
    }

    private int bfsDistance(String from, String to) {
        Map<String, Integer> dist = new HashMap<>();
        Deque<String> queue = new ArrayDeque<>();
        dist.put(from, 0);
        queue.add(from);
        while (!queue.isEmpty()) {
            String u = queue.remove();
            for (String v : city.neighbours(u)) {
                if (!dist.containsKey(v)) {
                    dist.put(v, dist.get(u) + 1);
                    queue.add(v);
                }
            }
        }
        return dist.get(to);
    }
}
