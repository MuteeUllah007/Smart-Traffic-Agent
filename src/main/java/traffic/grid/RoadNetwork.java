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
 *   every intersection id and zone name is non-null and non-blank
 * Rep exposure safety:
 *   both maps and every list in them are private unmodifiable copies made in the constructor;
 *   returned sets are unmodifiable snapshots/views and all elements are immutable strings.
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
     * symmetric; no intersection neighbours itself; all intersection identifiers and zone names
     * are non-blank; {@code zoneOf} has exactly the same keys as {@code roads}.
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
            if (node.isBlank()) throw new IllegalArgumentException("intersection id must not be blank");
            Collection<String> supplied = Objects.requireNonNull(e.getValue(), "neighbours for " + node);
            TreeSet<String> sorted = new TreeSet<>();
            for (String neighbour : supplied) {
                Objects.requireNonNull(neighbour, "neighbour of " + node);
                if (neighbour.isBlank()) throw new IllegalArgumentException("neighbour id must not be blank");
                sorted.add(neighbour);
            }
            List<String> neighbours = List.copyOf(sorted);
            if (neighbours.contains(node)) {
                throw new IllegalArgumentException(node + " cannot be its own neighbour");
            }
            adj.put(node, neighbours);
        }
        Map<String, String> zoneCopy = new TreeMap<>();
        for (Map.Entry<String, String> e : zoneOf.entrySet()) {
            String node = Objects.requireNonNull(e.getKey(), "zone intersection id");
            String zone = Objects.requireNonNull(e.getValue(), "zone name for " + node);
            if (node.isBlank()) throw new IllegalArgumentException("intersection id must not be blank");
            if (zone.isBlank()) throw new IllegalArgumentException("zone name must not be blank");
            zoneCopy.put(node, zone);
        }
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
     * Creates the 2x3 demo city: intersections A1 A2 A3 (zone ZoneA) and B1 B2 B3 (zone ZoneB); roads between
     * horizontal neighbours (A1-A2, A2-A3, B1-B2, B2-B3) and vertical neighbours (A1-B1, A2-B2, A3-B3).
     * Requires: none. Effects: returns a fresh immutable network.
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
        RoadNetwork result = new RoadNetwork(roads, zoneOf);
        // Static factories have no receiver to check at entry; the constructor checks the result,
        // and this assertion documents/checks the factory's normal-return invariant.
        assert result.checkRep();
        return result;
    }

    private boolean checkRep() {
        if (adjacency == null || zones == null) return false;
        if (!adjacency.keySet().equals(zones.keySet())) return false;
        for (Map.Entry<String, List<String>> e : adjacency.entrySet()) {
            String u = e.getKey();
            if (u == null || u.isBlank() || e.getValue() == null) return false;
            String zone = zones.get(u);
            if (zone == null || zone.isBlank()) return false;
            String previous = null;
            for (String v : e.getValue()) {
                if (v == null || v.isBlank()) return false;
                if (v.equals(u)) return false;
                if (previous != null && previous.compareTo(v) >= 0) return false;   // sorted and distinct
                previous = v;
                List<String> back = adjacency.get(v);
                if (back == null || !back.contains(u)) return false;
            }
        }
        return true;
    }

    /** Requires: this network is valid. Effects: none.
     * @return all intersection ids in sorted order; unmodifiable
     */
    public Set<String> nodes() {
        assert checkRep();
        Set<String> result = Collections.unmodifiableSet(adjacency.keySet());
        assert checkRep();
        return result;
    }

    /** Tests membership; a null id is treated as absent.
     * Requires: none. Effects: none.
     * @param id an intersection id
     * @return true iff {@code id} is an intersection of this network
     */
    public boolean contains(String id) {
        assert checkRep();
        boolean result = id != null && adjacency.containsKey(id);
        assert checkRep();
        return result;
    }

    /**
     * Returns the intersections directly connected to {@code id}.
     *
     * Returns neighbours in sorted order.
     * Requires: {@code id} is non-null. Effects: none; returned list is immutable.
     * @param id an intersection of this network
     * @return its neighbours in sorted order; unmodifiable
     * @throws IllegalArgumentException if {@code id} is not in the network
     * @throws NullPointerException if {@code id} is null
     */
    public List<String> neighbours(String id) {
        assert checkRep();
        List<String> ns = adjacency.get(id);
        if (ns == null) {
            throw new IllegalArgumentException("unknown intersection " + id);
        }
        assert checkRep();
        return ns;
    }

    /**
     * Finds an intersection's zone.
     * Requires: {@code id} is non-null. Effects: none.
     * @param id an intersection of this network
     * @return the name of the zone it belongs to
     * @throws IllegalArgumentException if {@code id} is not in the network
     * @throws NullPointerException if {@code id} is null
     */
    public String zoneOf(String id) {
        assert checkRep();
        String z = zones.get(id);
        if (z == null) {
            throw new IllegalArgumentException("unknown intersection " + id);
        }
        assert checkRep();
        return z;
    }

    /** Requires: this network is valid. Effects: none.
     * @return the zone names in sorted order; unmodifiable snapshot
     */
    public Set<String> zones() {
        assert checkRep();
        Set<String> result = Collections.unmodifiableSet(new TreeSet<>(zones.values()));
        assert checkRep();
        return result;
    }

    /** Requires: this network is valid. Effects: none.
     * @return a value description of the immutable network
     */
    @Override
    public String toString() {
        assert checkRep();
        String result = "RoadNetwork[nodes=" + adjacency.keySet() + ", zones=" + zones + "]";
        assert checkRep();
        return result;
    }
}
