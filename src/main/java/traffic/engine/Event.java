package traffic.engine;

import traffic.model.TelemetryRecord;

import java.time.Instant;
import java.util.Objects;

/**
 * Something the agent is told about: a sensor reading or a clock tick. Immutable.
 *
 * <p>The agent works in <i>event time</i>: the "current time" of every evaluation is the timestamp of the event
 * being processed, never the computer's clock. Generated record accessors return immutable values; canonical constructors
 * reject null components. This makes values safe to pass between workers.
 */
public sealed interface Event {

    /** Requires: this event was constructed. Effects: none.
     * @return the event time; never null
     */
    Instant timestamp();

    /** A sensor reading arrived. Requires: a non-null record. Effects: immutable event value.
     * @param record immutable sensor reading
     */
    record Reading(TelemetryRecord record) implements Event {
        /**
         * Requires: {@code record} non-null. Effects: stores the immutable reading reference.
         *
         * @param record the record
         * @throws NullPointerException     if the argument is null
         */
        public Reading { Objects.requireNonNull(record, "record"); }
        /** {@inheritDoc} */
        @Override public Instant timestamp() { return record.timestamp(); }
    }

    /** The clock advanced to {@code at}; time-driven rules are re-checked.
     * @param at event time
     */
    record Tick(Instant at) implements Event {
        /**
         * Requires: {@code at} non-null. Effects: stores the immutable event time.
         *
         * @param at the at
         * @throws NullPointerException     if the argument is null
         */
        public Tick { Objects.requireNonNull(at, "at"); }
        /** {@inheritDoc} */
        @Override public Instant timestamp() { return at; }
    }
}
