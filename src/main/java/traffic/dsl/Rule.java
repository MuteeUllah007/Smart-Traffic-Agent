package traffic.dsl;

import traffic.model.Command;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * One parsed rule: {@code rule <name> when <condition> then <commands>;}. Immutable.
 *
 * @param name rule name, non-blank
 * @param when the condition tree, non-null
 * @param then the commands issued when the condition holds, in order; a non-empty, unmodifiable copy
 */
public record Rule(String name, Expr when, List<Command> then) {
    /**
     * Requires: {@code name} non-blank, {@code when} non-null, {@code then} non-empty without null elements.
     * Effects: stores an unmodifiable copy of {@code then}.
     *
     * @param name the rule name
     * @param when the condition
     * @param then the commands, in order
     * @throws NullPointerException     if an argument or list element is null
     * @throws IllegalArgumentException if {@code name} is blank or {@code then} is empty
     */
    public Rule {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(when, "when");
        if (name.isBlank()) {
            throw new IllegalArgumentException("rule name must not be blank");
        }
        then = List.copyOf(then);
        if (then.isEmpty()) {
            throw new IllegalArgumentException("rule " + name + " needs at least one action");
        }
    }

    /**
     * Evaluates the rule.
     *
     * @param ctx the live state; non-null
     * @return the rule's commands if its condition holds in {@code ctx}, otherwise an empty list; unmodifiable
     */
    public List<Command> evaluate(Context ctx) {
        return when.eval(ctx) ? then : List.of();
    }

    /**
     * @param intersectionId an intersection id
     * @return true iff this rule's condition reads that intersection (so new data for it can change the outcome)
     */
    public boolean dependsOn(String intersectionId) {
        return when.intersections().contains(intersectionId);
    }

    /** @return true iff the condition depends on time (a time window or silence), so it must be re-checked on clock ticks */
    public boolean timeDriven() {
        return when.timeDriven();
    }

    /**
     * The rule's <i>home</i> intersection decides which zone's worker owns (evaluates) the rule: the alphabetically
     * first intersection its condition reads, or, if the condition reads none (a pure time window), the first
     * intersection named by its first command that names one.
     *
     * @return the home intersection, or empty if the rule names no intersection at all
     */
    public Optional<String> homeIntersection() {
        Set<String> read = when.intersections();
        if (!read.isEmpty()) {
            return Optional.of(read.iterator().next());           // the set is sorted
        }
        for (Command c : then) {
            if (!c.intersectionIds().isEmpty()) {
                return Optional.of(c.intersectionIds().get(0));
            }
        }
        return Optional.empty();
    }

    /** @return every intersection named in the condition or in the commands; sorted, unmodifiable */
    public Set<String> referencedIntersections() {
        Set<String> ids = new TreeSet<>(when.intersections());
        for (Command c : then) {
            ids.addAll(c.intersectionIds());
        }
        return Collections.unmodifiableSet(ids);
    }
}
