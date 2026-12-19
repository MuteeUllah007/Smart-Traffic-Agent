package traffic.dsl;

import java.time.Instant;
import java.time.ZoneId;
import java.util.List;

/**
 * What a rule's condition can look at: the live state of the city at one moment.
 * (The evaluator depends only on this interface, so rules can be tested against a fake city.)
 */
public interface Context {
    /** @return the current event time; never null */
    Instant now();

    /** @return the time zone in which "time between HH:mm and HH:mm" is interpreted; never null */
    ZoneId zone();

    /**
     * Returns the newest measurements of one metric at one intersection.
     *
     * <p>Requires: {@code n >= 1}. Effects: for QUEUE and SPEED, the values of the newest
     * {@code min(n, available)} readings, oldest first; for SILENCE, a single value, the seconds since the
     * sensor was last heard from. An unknown intersection has no values (empty list).
     *
     * @param intersectionId the intersection
     * @param metric         what to measure
     * @param n              how many readings are wanted at most
     * @return the values; unmodifiable
     */
    List<Double> values(String intersectionId, Metric metric, int n);

    /**
     * @param intersectionId the intersection
     * @param flag           the condition to test
     * @return the flag's value in the newest reading; false if there is no reading or no such intersection
     */
    boolean flag(String intersectionId, Flag flag);
}
