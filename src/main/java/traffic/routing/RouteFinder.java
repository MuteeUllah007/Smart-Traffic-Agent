package traffic.routing;

import traffic.grid.RoadNetwork;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Recursive route search over a {@link RoadNetwork}.
 *
 * <p><b>The recursion.</b> {@code search(current, goal)} asks: "what is the shortest route from
 * {@code current} to {@code goal} that never revisits an intersection on the current path and never
 * enters a blocked intersection?" It answers by asking the same question from each neighbour.
 * <ul>
 *   <li><b>Base cases:</b> {@code current == goal} (route of one intersection); no usable neighbour
 *       (dead end, returns empty).</li>
 *   <li><b>Termination:</b> each recursive call is made from an intersection that is not yet on the
 *       path and adds it to the path; the path can never be longer than the number of intersections,
 *       so the recursion depth is bounded and every call returns.</li>
 *   <li><b>Cost:</b> it explores every simple path, which is exponential in general but trivial for
 *       the 6-intersection demo city. A production system would use Dijkstra's algorithm.</li>
 * </ul>
 */
public final class RouteFinder {
    private RouteFinder() { }

    /**
     * Finds a shortest route.
     *
     * <p>Requires: {@code from} and {@code to} are intersections of {@code network}.
     * <br>Effects: if {@code from} and {@code to} are not blocked and a route exists, returns a route
     * that starts at {@code from}, ends at {@code to}, moves only along roads, visits no intersection
     * twice, contains no blocked intersection and has the fewest intersections of all such routes; ties
     * are broken by exploring neighbours in sorted order. Otherwise returns empty.
     *
     * @param network the roads
     * @param from    where the route starts
     * @param to      where the route ends
     * @param blocked intersections that must not be used (e.g. accident sites)
     * @return the route, or empty if there is none; the list is unmodifiable
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if {@code from} or {@code to} is not in the network
     */
    public static Optional<List<String>> shortestRoute(RoadNetwork network, String from, String to,
                                                       Set<String> blocked) {
        Objects.requireNonNull(network, "network");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(blocked, "blocked");
        if (!network.contains(from)) {
            throw new IllegalArgumentException("unknown intersection " + from);
        }
        if (!network.contains(to)) {
            throw new IllegalArgumentException("unknown intersection " + to);
        }
        if (blocked.contains(from) || blocked.contains(to)) {
            return Optional.empty();
        }
        Set<String> onPath = new HashSet<>();
        onPath.add(from);
        return search(network, from, to, onPath, Set.copyOf(blocked)).map(List::copyOf);
    }

    private static Optional<List<String>> search(RoadNetwork network, String current, String goal,
                                                 Set<String> onPath, Set<String> blocked) {
        if (current.equals(goal)) {                                  // base case 1: arrived
            List<String> path = new ArrayList<>();
            path.add(current);
            return Optional.of(path);
        }
        List<String> best = null;
        for (String next : network.neighbours(current)) {
            if (onPath.contains(next) || blocked.contains(next)) {
                continue;                                            // would loop, or is closed
            }
            onPath.add(next);
            Optional<List<String>> tail = search(network, next, goal, onPath, blocked);   // recursive call
            onPath.remove(next);                                     // backtrack
            if (tail.isPresent() && (best == null || tail.get().size() + 1 < best.size())) {
                List<String> candidate = new ArrayList<>();
                candidate.add(current);
                candidate.addAll(tail.get());
                best = candidate;
            }
        }
        return Optional.ofNullable(best);                            // base case 2: dead end -> empty
    }
}
