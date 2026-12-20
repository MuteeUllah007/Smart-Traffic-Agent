package traffic.model;

import java.util.List;
import java.util.Objects;

/**
 * An action the agent decides on. Every command is an immutable value.
 *
 * <p>The same objects serve two purposes: they are the <i>leaves of a rule's AST</i> (the
 * {@code then} part of a rule) and the <i>commands that are issued and logged</i> when the
 * rule fires.
 *
 * <p>Generated record accessors expose immutable scalar/string/enum components; generated record methods follow Java's
 * record contracts. Each canonical constructor validates its components. Design rule: there is
 * deliberately no command that can override a safety limit; all green-time changes are applied
 * through {@code Intersection}, which clamps them into its legal range.
 */
public sealed interface Command {

    /** Requires: this command is valid. Effects: none.
     * @return a short human-readable form, e.g. {@code extendGreen(A1, 15)}; never null
     */
    String describe();

    /** Requires: this command is valid. Effects: none; returns an immutable list.
     * @return referenced intersection ids in argument order; may be empty
     */
    List<String> intersectionIds();

    /** Keep the green phase longer. Requires: non-blank id and seconds &gt; 0. Effects: stores immutable values.
     * @param intersectionId target id
     * @param seconds positive requested increase
     */
    record ExtendGreen(String intersectionId, int seconds) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank and {@code seconds > 0}. Effects: stores immutable values.
         *
         * @param intersectionId the intersectionId
         * @param seconds the seconds
         * @throws NullPointerException     if {@code intersectionId} is null
         * @throws IllegalArgumentException if the id is blank or {@code seconds <= 0}
         */
        public ExtendGreen {
            Checks.id(intersectionId, "intersectionId");
            Checks.positive(seconds, "seconds");
        }
        /** {@inheritDoc} */
        @Override public String describe() { return "extendGreen(" + intersectionId + ", " + seconds + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Shorten the green phase. Requires: non-blank id and seconds &gt; 0. Effects: stores immutable values.
     * @param intersectionId target id
     * @param seconds positive requested decrease
     */
    record ShortenGreen(String intersectionId, int seconds) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank and {@code seconds > 0}. Effects: stores immutable values.
         *
         * @param intersectionId the intersectionId
         * @param seconds the seconds
         * @throws NullPointerException     if {@code intersectionId} is null
         * @throws IllegalArgumentException if the id is blank or {@code seconds <= 0}
         */
        public ShortenGreen {
            Checks.id(intersectionId, "intersectionId");
            Checks.positive(seconds, "seconds");
        }
        /** {@inheritDoc} */
        @Override public String describe() { return "shortenGreen(" + intersectionId + ", " + seconds + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Give priority along a shortest clear route.
     * @param from route start id
     * @param to route destination id
     */
    record ClearRoute(String from, String to) implements Command {
        /**
         * Requires: {@code from} and {@code to} non-blank. Effects: stores immutable ids.
         *
         * @param from the from
         * @param to the to
         * @throws NullPointerException     if an argument is null
         * @throws IllegalArgumentException if an argument is blank
         */
        public ClearRoute {
            Checks.id(from, "from");
            Checks.id(to, "to");
        }
        /** {@inheritDoc} */
        @Override public String describe() { return "clearRoute(" + from + ", " + to + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(from, to); }
    }

    /** Advise a detour that avoids blocked intersections.
     * @param from route start id
     * @param to route destination id
     */
    record Reroute(String from, String to) implements Command {
        /**
         * Requires: {@code from} and {@code to} non-blank. Effects: stores immutable ids.
         *
         * @param from the from
         * @param to the to
         * @throws NullPointerException     if an argument is null
         * @throws IllegalArgumentException if an argument is blank
         */
        public Reroute {
            Checks.id(from, "from");
            Checks.id(to, "to");
        }
        /** {@inheritDoc} */
        @Override public String describe() { return "reroute(" + from + ", " + to + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(from, to); }
    }

    /** Mark an intersection as degraded so it runs fixed timing.
     * @param intersectionId target id
     */
    record MarkDegraded(String intersectionId) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank. Effects: stores the immutable id.
         *
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public MarkDegraded { Checks.id(intersectionId, "intersectionId"); }
        /** {@inheritDoc} */
        @Override public String describe() { return "markDegraded(" + intersectionId + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Switch an intersection to a signal cycle.
     * @param intersectionId target id
     * @param cycle requested cycle
     */
    record UseCycle(String intersectionId, Cycle cycle) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank and {@code cycle} non-null. Effects: stores immutable values.
         *
         * @param intersectionId the intersectionId
         * @param cycle the cycle
         * @throws NullPointerException     if an argument is null
         * @throws IllegalArgumentException if the id is blank
         */
        public UseCycle {
            Checks.id(intersectionId, "intersectionId");
            Objects.requireNonNull(cycle, "cycle");
        }
        /** {@inheritDoc} */
        @Override public String describe() { return "useCycle(" + intersectionId + ", " + cycle.name().toLowerCase() + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Add a pedestrian walk phase.
     * @param intersectionId target id
     */
    record AddWalkPhase(String intersectionId) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank. Effects: stores the immutable id.
         *
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public AddWalkPhase { Checks.id(intersectionId, "intersectionId"); }
        /** {@inheritDoc} */
        @Override public String describe() { return "addWalkPhase(" + intersectionId + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Put an intersection into flashing-yellow mode.
     * @param intersectionId target id
     */
    record FlashingYellow(String intersectionId) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank. Effects: stores the immutable id.
         *
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public FlashingYellow { Checks.id(intersectionId, "intersectionId"); }
        /** {@inheritDoc} */
        @Override public String describe() { return "flashingYellow(" + intersectionId + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Return an intersection to normal operation.
     * @param intersectionId target id
     */
    record Resume(String intersectionId) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank. Effects: stores the immutable id.
         *
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public Resume { Checks.id(intersectionId, "intersectionId"); }
        /** {@inheritDoc} */
        @Override public String describe() { return "resume(" + intersectionId + ")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Raise an alert for the operators. Requires: a non-blank message. Effects: stores immutable text.
     * @param message alert text
     */
    record Alert(String message) implements Command {
        /**
         * Requires: {@code message} non-blank. Effects: stores immutable text.
         *
         * @param message the message
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public Alert { Checks.id(message, "message"); }
        /** {@inheritDoc} */
        @Override public String describe() { return "alert(\"" + message + "\")"; }
        /** {@inheritDoc} */
        @Override public List<String> intersectionIds() { return List.of(); }
    }
}
