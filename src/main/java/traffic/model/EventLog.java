package traffic.model;

import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * One immutable entry in the agent's log: which rule fired, which command it produced and what
 * happened when the command was applied. (A strictly immutable DTO, as the brief requires.
 * The collection of entries is {@link EventJournal}.) The constructor validates components and generated accessors return
 * immutable values.
 *
 * @param at        event time at which the rule fired
 * @param ruleName  name of the rule that fired
 * @param command   the command it produced
 * @param effective false if the command changed nothing (e.g. green was already at its maximum)
 * @param outcome   human-readable description of what happened
 */
public record EventLog(Instant at, String ruleName, Command command, boolean effective, String outcome) {
    private static final DateTimeFormatter FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * Requires: all arguments are non-null and {@code ruleName} / {@code outcome} are non-blank. Effects: stores immutable values.
     *
     * @param at        when the rule fired
     * @param ruleName  the rule's name
     * @param command   the command it produced
     * @param effective whether the command changed anything
     * @param outcome   what happened
     * @throws NullPointerException     if an argument is null
     * @throws IllegalArgumentException if ruleName or outcome is blank
     */
    public EventLog {
        Objects.requireNonNull(at, "at");
        Checks.id(ruleName, "ruleName");
        Objects.requireNonNull(command, "command");
        Checks.id(outcome, "outcome");
    }

    /**
     * Formats this entry as one line of text.
     * Requires: {@code zone} is non-null. Effects: none.
     *
     * @param zone time zone used to display {@link #at()}; non-null
     * @return e.g. {@code 2026-12-05 07:04:00 [HeavyQueue] extendGreen(A1, 15) -> A1 green 30s -> 45s}
     * @throws NullPointerException if {@code zone} is null
     */
    public String format(ZoneId zone) {
        return FORMAT.format(at.atZone(zone)) + " [" + ruleName + "] " + command.describe()
                + " -> " + outcome + (effective ? "" : "  (no change)");
    }
}
