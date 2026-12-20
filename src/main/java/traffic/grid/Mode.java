package traffic.grid;

/**
 * Operating mode of an intersection. Constants and generated enum methods follow Java enum contracts and are not separately
 * specified.
 */
public enum Mode {
    /** Normal adaptive operation. */
    NORMAL,
    /** The sensor went silent; the intersection runs fixed timing until it is heard from again. */
    DEGRADED,
    /** Flashing yellow (e.g. night mode). */
    FLASHING_YELLOW
}
