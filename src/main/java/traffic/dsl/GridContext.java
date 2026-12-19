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

/** A {@link Context} backed by the live {@link SystemGrid}, as of a given event time. */
public final class GridContext implements Context {
    private final SystemGrid grid;
    private final Instant now;
    private final ZoneId zone;

    /**
     * Requires all arguments non-null. Effects: a view of {@code grid} as of {@code now}.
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

    @Override public Instant now() { return now; }

    @Override public ZoneId zone() { return zone; }

    @Override
    public List<Double> values(String intersectionId, Metric metric, int n) {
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

    @Override
    public boolean flag(String intersectionId, Flag flag) {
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
