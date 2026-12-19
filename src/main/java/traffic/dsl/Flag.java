package traffic.dsl;

import java.util.Locale;

/** A yes/no condition a rule can test on an intersection. */
public enum Flag {
    /** An emergency vehicle is approaching. */
    EMERGENCY,
    /** An accident is reported. */
    ACCIDENT,
    /** A pedestrian requested to cross. */
    PEDESTRIAN;

    /**
     * @param keyword "emergency", "accident" or "pedestrian"
     * @return the matching flag
     * @throws IllegalArgumentException if the keyword names no flag
     */
    public static Flag fromKeyword(String keyword) {
        return valueOf(keyword.toUpperCase(Locale.ROOT));
    }
}
