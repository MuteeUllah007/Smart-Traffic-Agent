package traffic.model;

import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * One immutable sensor reading from one intersection.
 *
 * <p><b>Immutability argument.</b> Every field is {@code private final}. The only mutable
 * type that could leak in is the list of lane queues; the constructor stores an
 * unmodifiable <i>copy</i> ({@link List#copyOf}), so (a) the caller keeping a reference to
 * its own list cannot change this record later, and (b) the getter can hand out the stored
 * list directly because it cannot be modified. There are no setters.
 */
public final class TelemetryRecord {
    /** Largest plausible average speed, km/h. */
    public static final double MAX_SPEED_KMH = 200.0;
    /** Largest accepted queue length for one lane (cars). */
    public static final int MAX_LANE_QUEUE = 10_000;

    private final String intersectionId;
    private final List<Integer> laneQueues;
    private final int queueLength;
    private final double avgSpeedKmh;
    private final boolean emergencyApproaching;
    private final boolean accident;
    private final boolean pedestrianRequest;
    private final Instant timestamp;

    /**
     * Creates a reading.
     *
     * <p>Requires: {@code intersectionId} is non-blank; {@code laneQueues} is non-empty and
     * every entry is in [0, {@value #MAX_LANE_QUEUE}] and their sum fits in an {@code int}; {@code avgSpeedKmh} is in
     * [0, {@value #MAX_SPEED_KMH}]; {@code timestamp} is non-null.
     * <br>Effects: creates a record whose lane queues equal {@code laneQueues} at the time of
     * the call, whose {@link #queueLength()} is the sum of those lanes, and which never changes.
     *
     * @param intersectionId       id of the intersection that produced the reading
     * @param laneQueues           cars waiting in each lane
     * @param avgSpeedKmh          average speed of passing vehicles, km/h
     * @param emergencyApproaching true if an emergency vehicle is approaching
     * @param accident             true if an accident is reported at this intersection
     * @param pedestrianRequest    true if a pedestrian pressed the crossing button
     * @param timestamp            when the reading was taken
     * @throws NullPointerException     if any reference argument (or a list element) is null
     * @throws IllegalArgumentException if a requirement above is violated or the total queue exceeds
     *                                  {@link Integer#MAX_VALUE}
     */
    public TelemetryRecord(String intersectionId, List<Integer> laneQueues, double avgSpeedKmh,
                           boolean emergencyApproaching, boolean accident, boolean pedestrianRequest,
                           Instant timestamp) {
        this.intersectionId = Checks.id(intersectionId, "intersectionId");
        Objects.requireNonNull(laneQueues, "laneQueues");
        Objects.requireNonNull(timestamp, "timestamp");
        List<Integer> copy = List.copyOf(laneQueues);       // defensive copy first, then validate the copy
        if (copy.isEmpty()) {
            throw new IllegalArgumentException("at least one lane is required");
        }
        int total = 0;
        for (int q : copy) {
            if (q < 0 || q > MAX_LANE_QUEUE) {
                throw new IllegalArgumentException("lane queue must be in [0, " + MAX_LANE_QUEUE + "], got " + q);
            }
            if (q > Integer.MAX_VALUE - total) {
                throw new IllegalArgumentException("total queue length exceeds " + Integer.MAX_VALUE);
            }
            total += q;
        }
        if (Double.isNaN(avgSpeedKmh) || avgSpeedKmh < 0 || avgSpeedKmh > MAX_SPEED_KMH) {
            throw new IllegalArgumentException("avgSpeedKmh must be in [0, " + MAX_SPEED_KMH + "], got " + avgSpeedKmh);
        }
        this.laneQueues = copy;
        this.queueLength = total;
        this.avgSpeedKmh = avgSpeedKmh;
        this.emergencyApproaching = emergencyApproaching;
        this.accident = accident;
        this.pedestrianRequest = pedestrianRequest;
        this.timestamp = timestamp;
    }

    /** Requires: this record was constructed. Effects: none.
     * @return the id of the intersection that produced this reading; never blank
     */
    public String intersectionId() { return intersectionId; }

    /** Requires: this record was constructed. Effects: none; returns an immutable list.
     * @return the cars waiting in each lane; never empty
     */
    public List<Integer> laneQueues() { return laneQueues; }

    /**
     * Requires: this record was successfully constructed.
     * Effects: none; this pure query does not mutate this record or expose mutable state.
     *
     * @return the total number of cars waiting, i.e. the sum of {@link #laneQueues()}, in [0, {@link Integer#MAX_VALUE}]
     */
    public int queueLength() { return queueLength; }

    /** Requires: this record was constructed. Effects: none.
     * @return average speed in km/h, within [0, {@value #MAX_SPEED_KMH}]
     */
    public double avgSpeedKmh() { return avgSpeedKmh; }

    /** Requires: this record was constructed. Effects: none.
     * @return true iff an emergency vehicle is approaching
     */
    public boolean emergencyApproaching() { return emergencyApproaching; }

    /** Requires: this record was constructed. Effects: none.
     * @return true iff an accident is reported
     */
    public boolean accident() { return accident; }

    /** Requires: this record was constructed. Effects: none.
     * @return true iff a pedestrian requested to cross
     */
    public boolean pedestrianRequest() { return pedestrianRequest; }

    /** Requires: this record was constructed. Effects: none.
     * @return when the reading was taken; never null
     */
    public Instant timestamp() { return timestamp; }

    /** Compares immutable sensor values.
     * Requires: any object reference, including null. Effects: none.
     * @param o object to compare
     * @return true iff all record components match
     */
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof TelemetryRecord r)) return false;
        return intersectionId.equals(r.intersectionId) && laneQueues.equals(r.laneQueues)
                && Double.compare(avgSpeedKmh, r.avgSpeedKmh) == 0
                && emergencyApproaching == r.emergencyApproaching && accident == r.accident
                && pedestrianRequest == r.pedestrianRequest && timestamp.equals(r.timestamp);
    }

    /** Requires: this record was constructed. Effects: none.
     * @return a hash consistent with {@link #equals(Object)}
     */
    @Override
    public int hashCode() {
        return Objects.hash(intersectionId, laneQueues, avgSpeedKmh, emergencyApproaching,
                accident, pedestrianRequest, timestamp);
    }

    /** Requires: this record was constructed. Effects: none.
     * @return a human-readable description of this reading
     */
    @Override
    public String toString() {
        return "TelemetryRecord[" + intersectionId + " queue=" + queueLength + " speed=" + avgSpeedKmh
                + (emergencyApproaching ? " EMERGENCY" : "") + (accident ? " ACCIDENT" : "")
                + (pedestrianRequest ? " PEDESTRIAN" : "") + " @" + timestamp + "]";
    }
}
