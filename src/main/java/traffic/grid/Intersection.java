package traffic.grid;

import traffic.model.Cycle;
import traffic.model.TelemetryRecord;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Mutable, thread-safe abstract data type: one signalised intersection.
 *
 * <pre>
 * Abstraction function:
 *   AF(id, greenSeconds, cycle, mode, walkPhases, lastSeen, recent) =
 *     the intersection named id, whose main green phase lasts greenSeconds seconds, which runs
 *     signal cycle {@code cycle} in operating mode {@code mode}, which has served walkPhases
 *     pedestrian phases so far, whose sensor was last heard from at lastSeen, and whose most
 *     recent sensor readings (oldest first) are the elements of recent.
 *
 * Rep invariant:
 *   id is non-blank
 *   MIN_GREEN &lt;= greenSeconds &lt;= MAX_GREEN
 *   walkPhases &gt;= 0
 *   cycle, mode and lastSeen are non-null
 *   recent.size() &lt;= WINDOW
 *   every reading in recent belongs to this intersection and readings are in non-decreasing time order
 *   if recent is non-empty then lastSeen equals the timestamp of its newest reading
 *
 * Rep exposure safety:
 *   id is an immutable String; greenSeconds and walkPhases are primitives; cycle, mode and
 *   lastSeen are immutable values; recent is private and never returned - queries copy
 *   its (immutable) elements into a fresh unmodifiable list.
 *
 * Thread safety argument:
 *   all mutable state is private and every public instance method, including id() and
 *   toString(), is synchronized on this, so each
 *   method is atomic with respect to every other method. The invariant holds whenever the lock
 *   is free, so no thread can ever observe it broken. There are no other locks, hence no
 *   deadlock.
 * </pre>
 */
public final class Intersection {
    /** Shortest allowed green phase, seconds. */
    public static final int MIN_GREEN = 10;
    /** Longest allowed green phase, seconds. */
    public static final int MAX_GREEN = 90;
    /** Green phase of a new intersection, seconds. */
    public static final int DEFAULT_GREEN = 30;
    /** Number of recent readings remembered. */
    public static final int WINDOW = 10;

    /** The immutable result of a green-time change, measured atomically. Requires: any integer pair is permitted.
     * Effects: stores the two values without retaining mutable state.
     * @param before value before the operation
     * @param after value after the operation
     */
    public record GreenChange(int before, int after) {
        /** Requires: this result was constructed. Effects: none.
         * @return true iff the green time actually changed
         */
        public boolean changed() { return before != after; }
    }

    private final String id;
    private int greenSeconds = DEFAULT_GREEN;
    private Cycle cycle = Cycle.NORMAL;
    private Mode mode = Mode.NORMAL;
    private int walkPhases = 0;
    private Instant lastSeen;
    private final Deque<TelemetryRecord> recent = new ArrayDeque<>();

    /**
     * Creates an intersection in its initial state: default green, normal cycle and mode, no readings.
     *
     * <p>Requires: {@code id} non-blank, {@code since} non-null. Effects: a new intersection whose
     * "last heard from" time is {@code since} (the moment the system started watching it).
     *
     * @param id    the intersection id, e.g. "A1"
     * @param since the time from which silence is measured until the first reading arrives
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if {@code id} is blank
     */
    public Intersection(String id, Instant since) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(since, "since");
        if (id.isBlank()) {
            throw new IllegalArgumentException("id must not be blank");
        }
        this.id = id;
        this.lastSeen = since;
        assert checkRep();
    }

    private boolean checkRep() {
        if (id == null || id.isBlank()) return false;
        if (greenSeconds < MIN_GREEN || greenSeconds > MAX_GREEN) return false;
        if (walkPhases < 0) return false;
        if (cycle == null || mode == null || lastSeen == null) return false;
        if (recent == null || recent.size() > WINDOW) return false;
        Instant previous = null;
        for (TelemetryRecord r : recent) {
            if (r == null) return false;
            if (!r.intersectionId().equals(id)) return false;
            if (previous != null && r.timestamp().isBefore(previous)) return false;
            previous = r.timestamp();
        }
        return recent.isEmpty() || lastSeen.equals(recent.getLast().timestamp());
    }

    /** Requires: this intersection is valid. Effects: none.
     * @return the immutable intersection id; never blank
     */
    public synchronized String id() {
        assert checkRep();
        String result = id;
        assert checkRep();
        return result;
    }

    /**
     * Records a new sensor reading.
     *
     * <p>Requires: {@code reading} belongs to this intersection and is not older than the newest
     * reading already recorded.
     * <br>Effects: {@code reading} becomes the newest remembered reading (the oldest is forgotten if
     * more than {@value #WINDOW} would remain); the last-heard-from time becomes the reading's time;
     * a DEGRADED intersection returns to NORMAL (its sensor is back).
     *
     * @param reading the reading to record
     * @throws NullPointerException     if {@code reading} is null
     * @throws IllegalArgumentException if the reading is for another intersection or out of order
     */
    public synchronized void record(TelemetryRecord reading) {
        assert checkRep();
        Objects.requireNonNull(reading, "reading");
        if (!reading.intersectionId().equals(id)) {
            throw new IllegalArgumentException("reading for " + reading.intersectionId() + " given to " + id);
        }
        if (!recent.isEmpty() && reading.timestamp().isBefore(recent.getLast().timestamp())) {
            throw new IllegalArgumentException("out-of-order reading for " + id);
        }
        recent.addLast(reading);
        while (recent.size() > WINDOW) {
            recent.removeFirst();
        }
        lastSeen = reading.timestamp();
        if (mode == Mode.DEGRADED) {
            mode = Mode.NORMAL;
        }
        assert checkRep();
    }

    /**
     * Lengthens the green phase, never beyond {@value #MAX_GREEN} seconds.
     *
     * <p>Requires: {@code seconds > 0}. Effects: green becomes {@code min(old + seconds, MAX_GREEN)}.
     *
     * @param seconds how many seconds to add
     * @return the green time before and after, measured atomically
     * @throws IllegalArgumentException if {@code seconds <= 0}
     */
    public synchronized GreenChange extendGreen(int seconds) {
        assert checkRep();
        if (seconds <= 0) {
            throw new IllegalArgumentException("seconds must be > 0, got " + seconds);
        }
        int before = greenSeconds;
        greenSeconds = (int) Math.min((long) greenSeconds + seconds, MAX_GREEN);
        assert checkRep();
        return new GreenChange(before, greenSeconds);
    }

    /**
     * Shortens the green phase, never below {@value #MIN_GREEN} seconds.
     *
     * <p>Requires: {@code seconds > 0}. Effects: green becomes {@code max(old - seconds, MIN_GREEN)}.
     *
     * @param seconds how many seconds to remove
     * @return the green time before and after, measured atomically
     * @throws IllegalArgumentException if {@code seconds <= 0}
     */
    public synchronized GreenChange shortenGreen(int seconds) {
        assert checkRep();
        if (seconds <= 0) {
            throw new IllegalArgumentException("seconds must be > 0, got " + seconds);
        }
        int before = greenSeconds;
        greenSeconds = (int) Math.max((long) greenSeconds - seconds, MIN_GREEN);
        assert checkRep();
        return new GreenChange(before, greenSeconds);
    }

    /**
     * Marks the intersection degraded (sensor silent).
     * Requires: this intersection is valid. Effects: mode becomes DEGRADED.
     *
     * @return true iff the mode changed (false if it was already DEGRADED)
     */
    public synchronized boolean markDegraded() {
        assert checkRep();
        boolean changed = mode != Mode.DEGRADED;
        mode = Mode.DEGRADED;
        assert checkRep();
        return changed;
    }

    /**
     * Puts the intersection into flashing-yellow mode. Requires: this intersection is valid.
     * Effects: mode becomes FLASHING_YELLOW.
     *
     * @return true iff the mode changed
     */
    public synchronized boolean flashingYellow() {
        assert checkRep();
        boolean changed = mode != Mode.FLASHING_YELLOW;
        mode = Mode.FLASHING_YELLOW;
        assert checkRep();
        return changed;
    }

    /**
     * Ends flashing-yellow mode. Requires: this intersection is valid.
     * Effects: if the mode was FLASHING_YELLOW it becomes NORMAL;
     * any other mode is left alone (a DEGRADED intersection recovers only when its sensor is heard again).
     *
     * @return true iff the mode changed
     */
    public synchronized boolean resumeNormal() {
        assert checkRep();
        boolean changed = mode == Mode.FLASHING_YELLOW;
        if (changed) {
            mode = Mode.NORMAL;
        }
        assert checkRep();
        return changed;
    }

    /**
     * Switches the signal cycle. Requires: {@code newCycle} is non-null. Effects: cycle becomes {@code newCycle}.
     *
     * @param newCycle the cycle to run
     * @return true iff the cycle changed
     * @throws NullPointerException if {@code newCycle} is null
     */
    public synchronized boolean useCycle(Cycle newCycle) {
        assert checkRep();
        Objects.requireNonNull(newCycle, "newCycle");
        boolean changed = cycle != newCycle;
        cycle = newCycle;
        assert checkRep();
        return changed;
    }

    /**
     * Adds a pedestrian walk phase. Requires: this intersection is valid.
     * Effects: the walk-phase counter grows by one.
     *
     * @return the new number of walk phases served; at least 1
     */
    public synchronized int addWalkPhase() {
        assert checkRep();
        walkPhases++;
        assert checkRep();
        return walkPhases;
    }

    /** Requires: this intersection is valid. Effects: none.
     * @return the current green phase in seconds, within [{@value #MIN_GREEN}, {@value #MAX_GREEN}]
     */
    public synchronized int greenSeconds() {
        assert checkRep();
        int result = greenSeconds;
        assert checkRep();
        return result;
    }

    /** Requires: this intersection is valid. Effects: none.
     * @return the current signal cycle; never null
     */
    public synchronized Cycle cycle() {
        assert checkRep();
        Cycle result = cycle;
        assert checkRep();
        return result;
    }

    /** Requires: this intersection is valid. Effects: none.
     * @return the current operating mode; never null
     */
    public synchronized Mode mode() {
        assert checkRep();
        Mode result = mode;
        assert checkRep();
        return result;
    }

    /** Requires: this intersection is valid. Effects: none.
     * @return how many pedestrian walk phases have been served; never negative
     */
    public synchronized int walkPhases() {
        assert checkRep();
        int result = walkPhases;
        assert checkRep();
        return result;
    }

    /** Requires: this intersection is valid. Effects: none.
     * @return the time the sensor was last heard from (or the start time if never); never null
     */
    public synchronized Instant lastSeen() {
        assert checkRep();
        Instant result = lastSeen;
        assert checkRep();
        return result;
    }

    /** Requires: this intersection is valid. Effects: none.
     * @return the newest immutable reading, or empty if none has arrived yet
     */
    public synchronized Optional<TelemetryRecord> latest() {
        assert checkRep();
        Optional<TelemetryRecord> result = recent.isEmpty() ? Optional.empty() : Optional.of(recent.getLast());
        assert checkRep();
        return result;
    }

    /**
     * Returns the newest readings.
     *
     * <p>Requires: {@code n >= 1}. Effects: returns the {@code min(n, count)} newest readings, oldest
     * first, as an unmodifiable list that is a snapshot (later readings do not change it).
     *
     * @param n how many readings to return at most
     * @return the snapshot, possibly empty
     * @throws IllegalArgumentException if {@code n < 1}
     */
    public synchronized List<TelemetryRecord> recentReadings(int n) {
        assert checkRep();
        if (n < 1) {
            throw new IllegalArgumentException("n must be >= 1, got " + n);
        }
        int skip = Math.max(0, recent.size() - n);
        List<TelemetryRecord> out = new ArrayList<>(recent.size() - skip);
        int i = 0;
        for (TelemetryRecord r : recent) {
            if (i++ >= skip) out.add(r);
        }
        assert checkRep();
        return List.copyOf(out);
    }

    /**
     * Seconds of silence: how long since the sensor was last heard from, as of {@code now}.
     *
     * <p>Requires: {@code now} non-null. Effects: returns {@code max(0, seconds between lastSeen and now)}.
     *
     * @param now the reference time
     * @return whole seconds of silence, never negative
     * @throws NullPointerException if {@code now} is null
     */
    public synchronized long silenceSeconds(Instant now) {
        assert checkRep();
        Objects.requireNonNull(now, "now");
        long result = Math.max(0L, Duration.between(lastSeen, now).getSeconds());
        assert checkRep();
        return result;
    }

    /** Requires: this intersection is valid. Effects: none.
     * @return a value description of this intersection's current state
     */
    @Override
    public synchronized String toString() {
        assert checkRep();
        String result = id + "[green=" + greenSeconds + "s, cycle=" + cycle + ", mode=" + mode
                + ", walkPhases=" + walkPhases + "]";
        assert checkRep();
        return result;
    }
}
