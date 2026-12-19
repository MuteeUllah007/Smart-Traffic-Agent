package traffic.grid;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Immutable abstract data type: the undirected road graph of the city plus the zone each
 * intersection belongs to.
 *
 * <pre>
 * Abstraction function:
 *   AF(adjacency, zones) = the road network in which there is a two-way road between u and v
 *   iff v is in adjacency[u], and in which intersection u belongs to zone zones[u].
 * Rep invariant:
 *   adjacency and zones have the same key set (the intersections)
 *   no intersection is its own neighbour
 *   roads are symmetric: v in adjacency[u] iff u in adjacency[v]
 *   every neighbour list is sorted and has no duplicates
 * Rep exposure safety:
 *   both maps and every list in them are unmodifiable copies made in the constructor; nothing
 *   mutable is ever returned.
 * Thread safety: immutable, hence safe to share between threads without locking.
 * </pre>
 */
public final class RoadNetwork {
    private final Map<String, List<String>> adjacency;
    private final Map<String, String> zones;

    /**
     * Builds a network.
     *
     * <p>Requires: every neighbour named in {@code roads} is itself a key of {@code roads}; roads are
     * symmetric; no intersection neighbours itself; {@code zoneOf} has exactly the same keys as {@code roads}.
     * <br>Effects: creates an immutable network equal to the arguments at the time of the call.
     *
     * @param roads  for each intersection, the intersections directly connected to it
     * @param zoneOf for each intersection, the name of its zone
     * @throws NullPointerException     if an argument or element is null
     * @throws IllegalArgumentException if a requirement above is violated
     */
    public RoadNetwork(Map<String, ? extends Collection<String>> roads, Map<String, String> zoneOf) {
        Objects.requireNonNull(roads, "roads");
        Objects.requireNonNull(zoneOf, "zoneOf");
        Map<String, List<String>> adj = new TreeMap<>();
        for (Map.Entry<String, ? extends Collection<String>> e : roads.entrySet()) {
            String node = Objects.requireNonNull(e.getKey(), "node");
            List<String> neighbours = List.copyOf(new TreeSet<>(e.getValue()));
            if (neighbours.contains(node)) {
                throw new IllegalArgumentException(node + " cannot be its own neighbour");
            }
            adj.put(node, neighbours);
        }
        Map<String, String> zoneCopy = new TreeMap<>(zoneOf);
        if (!adj.keySet().equals(zoneCopy.keySet())) {
            throw new IllegalArgumentException("every intersection needs exactly one zone");
        }
        for (Map.Entry<String, List<String>> e : adj.entrySet()) {
            for (String v : e.getValue()) {
                List<String> back = adj.get(v);
                if (back == null) {
                    throw new IllegalArgumentException("unknown neighbour " + v + " of " + e.getKey());
                }
                if (!back.contains(e.getKey())) {
                    throw new IllegalArgumentException("road " + e.getKey() + "-" + v + " is not symmetric");
                }
            }
        }
        this.adjacency = Collections.unmodifiableMap(adj);
        this.zones = Collections.unmodifiableMap(zoneCopy);
        assert checkRep();
    }

    /**
     * The 2x3 demo city: intersections A1 A2 A3 (zone ZoneA) and B1 B2 B3 (zone ZoneB); roads between
     * horizontal neighbours (A1-A2, A2-A3, B1-B2, B2-B3) and vertical neighbours (A1-B1, A2-B2, A3-B3).
     *
     * @return a new network
     */
    public static RoadNetwork defaultCity() {
        Map<String, Set<String>> roads = new TreeMap<>();
        String[][] edges = {{"A1", "A2"}, {"A2", "A3"}, {"B1", "B2"}, {"B2", "B3"},
                {"A1", "B1"}, {"A2", "B2"}, {"A3", "B3"}};
        for (String[] e : edges) {
            roads.computeIfAbsent(e[0], k -> new TreeSet<>()).add(e[1]);
            roads.computeIfAbsent(e[1], k -> new TreeSet<>()).add(e[0]);
        }
        Map<String, String> zoneOf = new TreeMap<>();
        for (String id : roads.keySet()) {
            zoneOf.put(id, id.startsWith("A") ? "ZoneA" : "ZoneB");
        }
        return new RoadNetwork(roads, zoneOf);
    }

    private boolean checkRep() {
        if (!adjacency.keySet().equals(zones.keySet())) return false;
        for (Map.Entry<String, List<String>> e : adjacency.entrySet()) {
            String u = e.getKey();
            String previous = null;
            for (String v : e.getValue()) {
                if (v.equals(u)) return false;
                if (previous != null && previous.compareTo(v) >= 0) return false;   // sorted and distinct
                previous = v;
                List<String> back = adjacency.get(v);
                if (back == null || !back.contains(u)) return false;
            }
        }
        return true;
    }

    /** @return all intersection ids in sorted order; unmodifiable */
    public Set<String> nodes() {
        assert checkRep();
        return Collections.unmodifiableSet(adjacency.keySet());
    }

    /**
     * @param id an intersection id
     * @return true iff {@code id} is an intersection of this network
     */
    public boolean contains(String id) {
        assert checkRep();
        return id != null && adjacency.containsKey(id);
    }

    /**
     * Returns the intersections directly connected to {@code id}.
     *
     * @param id an intersection of this network
     * @return its neighbours in sorted order; unmodifiable
     * @throws IllegalArgumentException if {@code id} is not in the network
     */
    public List<String> neighbours(String id) {
        assert checkRep();
        List<String> ns = adjacency.get(id);
        if (ns == null) {
            throw new IllegalArgumentException("unknown intersection " + id);
        }
        return ns;
    }

    /**
     * @param id an intersection of this network
     * @return the name of the zone it belongs to
     * @throws IllegalArgumentException if {@code id} is not in the network
     */
    public String zoneOf(String id) {
        assert checkRep();
        String z = zones.get(id);
        if (z == null) {
            throw new IllegalArgumentException("unknown intersection " + id);
        }
        return z;
    }

    /** @return the zone names in sorted order; unmodifiable */
    public Set<String> zones() {
        assert checkRep();
        return Collections.unmodifiableSet(new TreeSet<>(zones.values()));
    }
}
