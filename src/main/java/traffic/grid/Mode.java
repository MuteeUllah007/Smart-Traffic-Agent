package traffic.grid;

/** Operating mode of an intersection. */
public enum Mode {
    /** Normal adaptive operation. */
    NORMAL,
    /** The sensor went silent; the intersection runs fixed timing until it is heard from again. */
    DEGRADED,
    /** Flashing yellow (e.g. night mode). */
    FLASHING_YELLOW
}
