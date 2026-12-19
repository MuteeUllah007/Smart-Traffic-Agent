package traffic.model;

import java.util.Locale;

/** The signal cycle length an intersection runs: SHORT, NORMAL or LONG. */
public enum Cycle {
    /** Short cycle. */
    SHORT,
    /** Normal cycle. */
    NORMAL,
    /** Long cycle, e.g. for rush hour. */
    LONG;

    /**
     * Converts a DSL keyword ("short", "normal", "long") to a cycle.
     *
     * @param keyword the keyword, any letter case
     * @return the matching cycle
     * @throws IllegalArgumentException if the keyword names no cycle
     */
    public static Cycle fromKeyword(String keyword) {
        return valueOf(keyword.toUpperCase(Locale.ROOT));
    }
}
