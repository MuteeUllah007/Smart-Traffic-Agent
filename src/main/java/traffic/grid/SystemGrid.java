package traffic.grid;

import traffic.model.Command;
import traffic.model.TelemetryRecord;
import traffic.routing.RouteFinder;

import java.time.Instant;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The shared repository of live state: one {@link Intersection} per node of the road network, and the
 * place where {@link Command}s are carried out.
 *
 * <pre>
 * Abstraction function: AF(network, intersections) = the whole city: its roads and the live state of
 *                       every intersection.
 * Rep invariant:        network is non-null; intersections is non-null, unmodifiable, and has exactly
 *                       one entry for each node of network; each key is a non-blank network node and
 *                       each value is non-null and has the same immutable id as its key.
 * Rep exposure safety:  the map is a private unmodifiable copy and is never returned. intersection(id)
 *                       intentionally returns the live mutable Intersection ADT owned by this grid,
 *                       not a representation container: callers may perform its documented atomic
 *                       operations, and the grid RI only depends on that object's immutable id.
 *                       RoadNetwork and all telemetry/command values are immutable.
 * Thread safety argument:
 *   the map is never modified after construction (safe publication through the final field), so lookups
 *   need no grid lock. Each invariant check reads a child's immutable id through the synchronized id()
 *   method. No grid lock is held while taking a child lock, and child methods never call the grid, so no
 *   lock cycle is possible. All mutable state lives inside Intersection objects, whose methods are atomic. No
 *   method here holds one Intersection's lock while acquiring another (each call touches one
 *   intersection at a time), so lock ordering cannot produce deadlock. A command that touches several
 *   intersections (ClearRoute) is a sequence of independently atomic steps, not one atomic unit; this is
 *   conflicting green-time changes are clamped but do not necessarily commute.
 * </pre>
 */
public final class SystemGrid {
    /** Seconds of extra green given to each intersection on an emergency route. */
    public static final int EMERGENCY_EXTENSION = 30;

    /**
     * The result of carrying out a command.
     *
     * @param effective false when the command changed nothing
     * @param text      what happened, in words
     *
     * <p>Requires: non-null text. Effects: generated accessors return immutable components.
     */
    public record Outcome(boolean effective, String text) {
        /**
         * Requires: {@code text} is non-null. Effects: stores immutable outcome values.
         *
         * @param effective false when the command changed nothing
         * @param text      what happened, in words
         * @throws NullPointerException if {@code text} is null
         */
        public Outcome {
            Objects.requireNonNull(text, "text");
        }
    }

    private final RoadNetwork network;
    private final Map<String, Intersection> intersections;

    /**
     * Creates the grid with one fresh intersection per node.
     *
     * <p>Requires: both arguments non-null. Effects: every intersection is in its initial state, with
     * silence measured from {@code startedAt}.
     *
     * @param network   the roads
     * @param startedAt the time the system started watching
     * @throws NullPointerException if an argument is null
     */
    public SystemGrid(RoadNetwork network, Instant startedAt) {
        this.network = Objects.requireNonNull(network, "network");
        Objects.requireNonNull(startedAt, "startedAt");
        Map<String, Intersection> map = new TreeMap<>();
        for (String id : network.nodes()) {
            map.put(id, new Intersection(id, startedAt));
        }
        this.intersections = Collections.unmodifiableMap(map);
        // Constructors have no usable receiver invariant to check at entry. Check after all fields
        // have been initialized; failed construction has no normally returned object to validate.
        assert checkRep();
    }

    private boolean checkRep() {
        if (network == null || intersections == null) return false;
        if (!intersections.keySet().equals(network.nodes())) return false;
        for (Map.Entry<String, Intersection> e : intersections.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null
                    || !network.contains(e.getKey()) || !e.getKey().equals(e.getValue().id())) return false;
        }
        return true;
    }

    /** Requires: this grid is valid. Effects: none.
     * @return the immutable road network
     */
    public RoadNetwork network() {
        assert checkRep();
        RoadNetwork result = network;
        assert checkRep();
        return result;
    }

    /** Tests whether an intersection is present; null is treated as absent.
     * Requires: none. Effects: none.
     * @param id an intersection id
     * @return true iff the grid has an intersection with that id
     */
    public boolean contains(String id) {
        assert checkRep();
        boolean result = id != null && intersections.containsKey(id);
        assert checkRep();
        return result;
    }

    /** Returns the live intersection owned by this grid.
     * Requires: {@code id} is non-null. Effects: none; the returned ADT is mutable and synchronized.
     * @param id an intersection id
     * @return the grid-owned live, thread-safe intersection with that id; callers may use its
     *         documented operations, while the grid's lookup map remains encapsulated
     * @throws IllegalArgumentException if there is no such intersection
     * @throws NullPointerException if {@code id} is null
     */
    public Intersection intersection(String id) {
        assert checkRep();
        Intersection i = intersections.get(id);
        if (i == null) {
            throw new IllegalArgumentException("unknown intersection " + id);
        }
        assert checkRep();
        return i;
    }

    /**
     * Routes a reading to its intersection.
     * Requires: reading is non-null and belongs to this network. Effects: updates that intersection's reading history.
     *
     * @param reading the reading
     * @throws NullPointerException     if {@code reading} is null
     * @throws IllegalArgumentException if the reading names an unknown intersection or is out of order
     */
    public void ingest(TelemetryRecord reading) {
        assert checkRep();
        Objects.requireNonNull(reading, "reading");
        intersection(reading.intersectionId()).record(reading);
        assert checkRep();
    }

    /** Finds intersections whose newest reading reports an accident.
     * Requires: this grid is valid. Effects: none; result is an immutable snapshot.
     * @return the intersections whose newest reading reports an accident (route searches avoid them);
     *         a sorted, unmodifiable snapshot
     */
    public Set<String> blockedIntersections() {
        assert checkRep();
        Set<String> blocked = new TreeSet<>();
        for (Intersection i : intersections.values()) {
            Optional<TelemetryRecord> latest = i.latest();
            if (latest.isPresent() && latest.get().accident()) {
                blocked.add(i.id());
            }
        }
        Set<String> result = Collections.unmodifiableSet(blocked);
        assert checkRep();
        return result;
    }

    /**
     * Carries out a command.
     *
     * <p>Requires: {@code command} is non-null and names only intersections of this grid.
     * <br>Effects: applies the command to the intersections it names (green changes are clamped by
     * {@link Intersection}); advisory commands (Reroute, Alert) change no state.
     *
     * @param command what to do
     * @return what happened, in words, and whether anything changed
     * @throws NullPointerException     if {@code command} is null
     * @throws IllegalArgumentException if the command names an unknown intersection
     */
    public Outcome apply(Command command) {
        assert checkRep();
        Outcome result = applyCommand(command);
        assert checkRep();
        return result;
    }

    /** Applies one command after the public boundary invariant check. */
    private Outcome applyCommand(Command command) {
        Objects.requireNonNull(command, "command");
        if (command instanceof Command.ExtendGreen c) {
            Intersection.GreenChange ch = intersection(c.intersectionId()).extendGreen(c.seconds());
            return new Outcome(ch.changed(), c.intersectionId() + " green " + ch.before() + "s -> " + ch.after()
                    + "s" + (ch.changed() ? "" : " (already at maximum)"));
        }
        if (command instanceof Command.ShortenGreen c) {
            Intersection.GreenChange ch = intersection(c.intersectionId()).shortenGreen(c.seconds());
            return new Outcome(ch.changed(), c.intersectionId() + " green " + ch.before() + "s -> " + ch.after()
                    + "s" + (ch.changed() ? "" : " (already at minimum)"));
        }
        if (command instanceof Command.ClearRoute c) {
            return clearRoute(c);
        }
        if (command instanceof Command.Reroute c) {
            return reroute(c);
        }
        if (command instanceof Command.MarkDegraded c) {
            boolean changed = intersection(c.intersectionId()).markDegraded();
            return new Outcome(changed, c.intersectionId() + (changed ? " marked degraded (fixed timing)" : " already degraded"));
        }
        if (command instanceof Command.UseCycle c) {
            boolean changed = intersection(c.intersectionId()).useCycle(c.cycle());
            return new Outcome(changed, c.intersectionId() + (changed ? " now runs the " + c.cycle() + " cycle"
                    : " already runs the " + c.cycle() + " cycle"));
        }
        if (command instanceof Command.AddWalkPhase c) {
            int n = intersection(c.intersectionId()).addWalkPhase();
            return new Outcome(true, c.intersectionId() + " walk phase added (total " + n + ")");
        }
        if (command instanceof Command.FlashingYellow c) {
            boolean changed = intersection(c.intersectionId()).flashingYellow();
            return new Outcome(changed, c.intersectionId() + (changed ? " now flashing yellow" : " already flashing yellow"));
        }
        if (command instanceof Command.Resume c) {
            boolean changed = intersection(c.intersectionId()).resumeNormal();
            return new Outcome(changed, c.intersectionId() + (changed ? " resumed normal operation" : " already operating normally"));
        }
        if (command instanceof Command.Alert c) {
            return new Outcome(true, "ALERT: " + c.message());
        }
        throw new IllegalStateException("unhandled command " + command);
    }

    private Outcome clearRoute(Command.ClearRoute c) {
        Optional<List<String>> route = RouteFinder.shortestRoute(network, c.from(), c.to(), blockedIntersections());
        if (route.isEmpty()) {
            return new Outcome(true, "no clear route from " + c.from() + " to " + c.to());
        }
        boolean changed = false;
        for (String id : route.get()) {
            changed |= intersection(id).extendGreen(EMERGENCY_EXTENSION).changed();
        }
        return new Outcome(changed, "priority route " + String.join(" -> ", route.get())
                + " (+" + EMERGENCY_EXTENSION + "s green each)");
    }

    private Outcome reroute(Command.Reroute c) {
        Set<String> blocked = blockedIntersections();
        Optional<List<String>> route = RouteFinder.shortestRoute(network, c.from(), c.to(), blocked);
        String avoiding = blocked.isEmpty() ? "" : " avoiding " + String.join(", ", blocked);
        if (route.isEmpty()) {
            return new Outcome(true, "no detour available from " + c.from() + " to " + c.to() + avoiding);
        }
        return new Outcome(true, "detour " + String.join(" -> ", route.get()) + avoiding);
    }

    /** Requires: this grid is valid. Effects: none.
     * @return a value description of the grid and its current intersections
     */
    @Override
    public String toString() {
        assert checkRep();
        String result = "SystemGrid[network=" + network + ", intersections=" + intersections.values() + "]";
        assert checkRep();
        return result;
    }
}
