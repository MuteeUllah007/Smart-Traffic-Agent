package traffic.dsl;

import java.util.Locale;

/** A numeric measurement a rule can compare: queue length, average speed, or seconds of sensor silence. */
public enum Metric {
    /** Total cars waiting. */
    QUEUE,
    /** Average speed, km/h. */
    SPEED,
    /** Seconds since the sensor was last heard from. */
    SILENCE;

    /**
     * @param keyword "queue", "speed" or "silence"
     * @return the matching metric
     * @throws IllegalArgumentException if the keyword names no metric
     */
    public static Metric fromKeyword(String keyword) {
        return valueOf(keyword.toUpperCase(Locale.ROOT));
    }
}
