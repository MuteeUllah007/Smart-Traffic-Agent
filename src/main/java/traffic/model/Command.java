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
 * <p>Design rule (mirrors "the app informs, the admin decides" from the web project): there is
 * deliberately no command that can override a safety limit; all green-time changes are applied
 * through {@code Intersection}, which clamps them into its legal range.
 */
public sealed interface Command {

    /** @return a short human-readable form, e.g. {@code extendGreen(A1, 15)}; never null */
    String describe();

    /** @return the ids of the intersections this command refers to, in argument order; unmodifiable, may be empty */
    List<String> intersectionIds();

    /** Keep the green phase of an intersection longer. Requires non-blank id and seconds &gt; 0. */
    record ExtendGreen(String intersectionId, int seconds) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank and {@code seconds > 0}.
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
        @Override public String describe() { return "extendGreen(" + intersectionId + ", " + seconds + ")"; }
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Shorten the green phase of an intersection. Requires non-blank id and seconds &gt; 0. */
    record ShortenGreen(String intersectionId, int seconds) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank and {@code seconds > 0}.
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
        @Override public String describe() { return "shortenGreen(" + intersectionId + ", " + seconds + ")"; }
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Give priority along the shortest clear route from {@code from} to {@code to}. */
    record ClearRoute(String from, String to) implements Command {
        /**
         * Requires: {@code from} and {@code to} non-blank.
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
        @Override public String describe() { return "clearRoute(" + from + ", " + to + ")"; }
        @Override public List<String> intersectionIds() { return List.of(from, to); }
    }

    /** Advise a detour from {@code from} to {@code to} that avoids blocked intersections. */
    record Reroute(String from, String to) implements Command {
        /**
         * Requires: {@code from} and {@code to} non-blank.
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
        @Override public String describe() { return "reroute(" + from + ", " + to + ")"; }
        @Override public List<String> intersectionIds() { return List.of(from, to); }
    }

    /** Mark an intersection as degraded (its sensor went silent) so it runs fixed timing. */
    record MarkDegraded(String intersectionId) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank.
         *
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public MarkDegraded { Checks.id(intersectionId, "intersectionId"); }
        @Override public String describe() { return "markDegraded(" + intersectionId + ")"; }
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Switch an intersection to a signal cycle. */
    record UseCycle(String intersectionId, Cycle cycle) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank and {@code cycle} non-null.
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
        @Override public String describe() { return "useCycle(" + intersectionId + ", " + cycle.name().toLowerCase() + ")"; }
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Add a pedestrian walk phase at an intersection. */
    record AddWalkPhase(String intersectionId) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank.
         *
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public AddWalkPhase { Checks.id(intersectionId, "intersectionId"); }
        @Override public String describe() { return "addWalkPhase(" + intersectionId + ")"; }
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Put an intersection into flashing-yellow mode. */
    record FlashingYellow(String intersectionId) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank.
         *
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public FlashingYellow { Checks.id(intersectionId, "intersectionId"); }
        @Override public String describe() { return "flashingYellow(" + intersectionId + ")"; }
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Return an intersection from flashing-yellow to normal operation. */
    record Resume(String intersectionId) implements Command {
        /**
         * Requires: {@code intersectionId} non-blank.
         *
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public Resume { Checks.id(intersectionId, "intersectionId"); }
        @Override public String describe() { return "resume(" + intersectionId + ")"; }
        @Override public List<String> intersectionIds() { return List.of(intersectionId); }
    }

    /** Raise an alert for the operators. Requires a non-blank message. */
    record Alert(String message) implements Command {
        /**
         * Requires: {@code message} non-blank.
         *
         * @param message the message
         * @throws NullPointerException     if it is null
         * @throws IllegalArgumentException if it is blank
         */
        public Alert { Checks.id(message, "message"); }
        @Override public String describe() { return "alert(\"" + message + "\")"; }
        @Override public List<String> intersectionIds() { return List.of(); }
    }
}
