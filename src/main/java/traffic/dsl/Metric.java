package traffic.dsl;

import java.util.Locale;

/**
 * A numeric measurement a rule can compare: queue length, average speed, or seconds of sensor silence. Enum constants
 * and generated {@code values}/{@code valueOf} methods follow Java enum contracts and are not separately specified.
 */
public enum Metric {
    /** Total cars waiting. */
    QUEUE,
    /** Average speed, km/h. */
    SPEED,
    /** Seconds since the sensor was last heard from. */
    SILENCE;

    /**
     * Parses a DSL metric keyword.
     * Requires: {@code keyword} is non-null. Effects: none.
     * @param keyword "queue", "speed" or "silence"
     * @return the matching metric
     * @throws NullPointerException if {@code keyword} is null
     * @throws IllegalArgumentException if the keyword names no metric
     */
    public static Metric fromKeyword(String keyword) {
        return valueOf(keyword.toUpperCase(Locale.ROOT));
    }
}
