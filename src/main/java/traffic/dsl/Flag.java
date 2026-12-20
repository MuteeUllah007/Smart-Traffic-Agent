package traffic.dsl;

import java.util.Locale;

/**
 * A yes/no condition a rule can test on an intersection. Enum constants and generated {@code values}/{@code valueOf}
 * methods follow Java enum contracts and are not separately specified here.
 */
public enum Flag {
    /** An emergency vehicle is approaching. */
    EMERGENCY,
    /** An accident is reported. */
    ACCIDENT,
    /** A pedestrian requested to cross. */
    PEDESTRIAN;

    /**
     * Parses a DSL flag keyword.
     * Requires: {@code keyword} is non-null. Effects: none.
     * @param keyword "emergency", "accident" or "pedestrian"
     * @return the matching flag
     * @throws NullPointerException if {@code keyword} is null
     * @throws IllegalArgumentException if the keyword names no flag
     */
    public static Flag fromKeyword(String keyword) {
        return valueOf(keyword.toUpperCase(Locale.ROOT));
    }
}
