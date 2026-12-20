package traffic.dsl;

import traffic.grid.Intersection;
import traffic.grid.SystemGrid;
import traffic.model.TelemetryRecord;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** A read-only {@link Context} backed by a live {@link SystemGrid}, evaluated at a given event time. */
public final class GridContext implements Context {
    private final SystemGrid grid;
    private final Instant now;
    private final ZoneId zone;

    /**
     * Requires: all arguments are non-null. Effects: retains the thread-safe grid and immutable time values; does not mutate them.
     *
     * @param grid the live city
     * @param now  the event time to evaluate at
     * @param zone the zone for time windows
     * @throws NullPointerException if an argument is null
     */
    public GridContext(SystemGrid grid, Instant now, ZoneId zone) {
        this.grid = Objects.requireNonNull(grid, "grid");
        this.now = Objects.requireNonNull(now, "now");
        this.zone = Objects.requireNonNull(zone, "zone");
    }

    /** Requires: this context was constructed. Effects: none.
     * @return the immutable event time
     */
    @Override public Instant now() { return now; }

    /** Requires: this context was constructed. Effects: none.
     * @return the immutable time zone
     */
    @Override public ZoneId zone() { return zone; }

    /**
     * Reads recent metric values.
     * Requires: id and metric non-null; {@code n >= 1}. Effects: none; result is an immutable snapshot.
     * @param intersectionId intersection to read
     * @param metric metric to read
     * @param n maximum readings requested
     * @return values in oldest-to-newest order, or empty for an unknown intersection
     * @throws NullPointerException if id or metric is null
     * @throws IllegalArgumentException if {@code n < 1}
     */
    @Override
    public List<Double> values(String intersectionId, Metric metric, int n) {
        // Requires: non-null id/metric and n >= 1. Effects: read-only immutable snapshot.
        Objects.requireNonNull(intersectionId, "intersectionId");
        Objects.requireNonNull(metric, "metric");
        if (n < 1) throw new IllegalArgumentException("n must be >= 1, got " + n);
        if (!grid.contains(intersectionId)) {
            return List.of();
        }
        Intersection i = grid.intersection(intersectionId);
        if (metric == Metric.SILENCE) {
            return List.of((double) i.silenceSeconds(now));
        }
        List<Double> out = new ArrayList<>();
        for (TelemetryRecord r : i.recentReadings(n)) {
            out.add(metric == Metric.QUEUE ? (double) r.queueLength() : r.avgSpeedKmh());
        }
        return List.copyOf(out);
    }

    /**
     * Reads a flag from the newest record.
     * Requires: id and flag non-null. Effects: none.
     * @param intersectionId intersection to read
     * @param flag flag to inspect
     * @return the newest flag value, or false if no record exists or the id is unknown
     * @throws NullPointerException if id or flag is null
     */
    @Override
    public boolean flag(String intersectionId, Flag flag) {
        // Requires: non-null id/flag. Effects: read-only query.
        Objects.requireNonNull(intersectionId, "intersectionId");
        Objects.requireNonNull(flag, "flag");
        if (!grid.contains(intersectionId)) {
            return false;
        }
        Optional<TelemetryRecord> latest = grid.intersection(intersectionId).latest();
        if (latest.isEmpty()) {
            return false;
        }
        TelemetryRecord r = latest.get();
        return switch (flag) {
            case EMERGENCY -> r.emergencyApproaching();
            case ACCIDENT -> r.accident();
            case PEDESTRIAN -> r.pedestrianRequest();
        };
    }
}
