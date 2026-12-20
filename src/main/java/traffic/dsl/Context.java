package traffic.dsl;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/**
 * What a rule's condition can look at: the live state of the city at one moment.
 * (The evaluator depends only on this interface, so rules can be tested against a fake city.)
 */
public interface Context {
    /** Requires: this context is initialized. Effects: none.
     * @return the current event time; never null
     */
    Instant now();

    /** Requires: this context is initialized. Effects: none.
     * @return the time zone for time-window evaluation; never null
     */
    ZoneId zone();

    /**
     * Returns the newest measurements of one metric at one intersection.
     *
     * <p>Requires: {@code intersectionId} and {@code metric} are non-null; {@code n >= 1}. Effects: none; returns an
     * immutable snapshot: for QUEUE and SPEED, the values of the newest
     * {@code min(n, available)} readings, oldest first; for SILENCE, a single value, the seconds since the
     * sensor was last heard from. An unknown intersection has no values (empty list).
     *
     * @param intersectionId the intersection
     * @param metric         what to measure
     * @param n              how many readings are wanted at most
     * @return the values; unmodifiable
     * @throws NullPointerException if an object argument is null
     * @throws IllegalArgumentException if {@code n < 1}
     */
    List<Double> values(String intersectionId, Metric metric, int n);

    /**
     * Tests a flag in the newest reading.
     * Requires: {@code intersectionId} and {@code flag} are non-null. Effects: none.
     * @param intersectionId the intersection
     * @param flag           the condition to test
     * @return the flag's value in the newest reading; false if there is no reading or no such intersection
     * @throws NullPointerException if an object argument is null
     */
    boolean flag(String intersectionId, Flag flag);
}
