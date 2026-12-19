package traffic.engine;

import traffic.model.TelemetryRecord;

import java.time.Instant;
import java.util.Objects;

/**
 * Something the agent is told about: a sensor reading or a clock tick. Immutable.
 *
 * <p>The agent works in <i>event time</i>: the "current time" of every evaluation is the timestamp of the event
 * being processed, never the computer's clock. That makes runs repeatable and lets tests and demos replay a whole
 * day in milliseconds.
 */
public sealed interface Event {

    /** @return the event time; never null */
    Instant timestamp();

    /** A sensor reading arrived. Requires a non-null record. */
    record Reading(TelemetryRecord record) implements Event {
        /**
         * Requires: {@code record} non-null.
         *
         * @param record the record
         * @throws NullPointerException     if the argument is null
         */
        public Reading { Objects.requireNonNull(record, "record"); }
        @Override public Instant timestamp() { return record.timestamp(); }
    }

    /** The clock advanced to {@code at}; time-driven rules (time windows, sensor silence) are re-checked. */
    record Tick(Instant at) implements Event {
        /**
         * Requires: {@code at} non-null.
         *
         * @param at the at
         * @throws NullPointerException     if the argument is null
         */
        public Tick { Objects.requireNonNull(at, "at"); }
        @Override public Instant timestamp() { return at; }
    }
}
