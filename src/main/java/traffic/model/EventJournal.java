package traffic.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Thread-safe, append-only collection of {@link EventLog} entries.
 *
 * <pre>
 * Abstraction function: AF(entries) = the sequence of events logged so far, oldest first.
 * Rep invariant:        entries is non-null and contains no null element.
 * Rep exposure safety:  entries is private and never returned; snapshot() returns an
 *                       unmodifiable copy of immutable EventLog values. Appended entries and
 *                       their Command components are themselves immutable.
 * Thread safety:        every public method is synchronized on this, so appends are atomic
 *                       and a snapshot is always a consistent prefix of the history.
 * </pre>
 */
public final class EventJournal {
    private final List<EventLog> entries = new ArrayList<>();

    /** Creates an empty journal. Requires: none. Effects: creates an empty mutable journal.
     * Constructor checks the invariant after initialization; no initialized receiver exists for an entry check.
     */
    public EventJournal() {
        assert checkRep();
    }

    private boolean checkRep() {
        if (entries == null) return false;
        for (EventLog e : entries) {
            if (e == null) return false;
        }
        return true;
    }

    /**
     * Appends an entry.
     *
     * <p>Requires: {@code entry} is non-null. Effects: {@code entry} becomes the newest entry; older ones are unchanged.
     *
     * @param entry the entry to add
     * @throws NullPointerException if {@code entry} is null
     */
    public synchronized void append(EventLog entry) {
        assert checkRep();
        Objects.requireNonNull(entry, "entry");
        entries.add(entry);
        assert checkRep();
    }

    /** Requires: this journal is valid. Effects: none; returns a detached immutable snapshot.
     * @return all entries so far, oldest first; later appends do not affect it
     */
    public synchronized List<EventLog> snapshot() {
        assert checkRep();
        List<EventLog> copy = List.copyOf(entries);
        assert checkRep();
        return copy;
    }

    /** Requires: this journal is valid. Effects: none.
     * @return the number of entries logged so far; never negative
     */
    public synchronized int size() {
        assert checkRep();
        int n = entries.size();
        assert checkRep();
        return n;
    }

    /** Requires: this journal is valid. Effects: none.
     * @return a description containing the current entry count
     */
    @Override
    public synchronized String toString() {
        assert checkRep();
        String result = "EventJournal[size=" + entries.size() + "]";
        assert checkRep();
        return result;
    }
}
