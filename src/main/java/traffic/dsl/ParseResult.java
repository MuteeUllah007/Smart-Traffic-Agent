package traffic.dsl;

import java.util.List;

/**
 * Outcome of parsing a rules file: the rules that are valid and the problems found in the others. The canonical
 * constructor stores immutable copies; generated accessors expose only those immutable lists. Requires: both lists
 * and their elements are non-null. Effects: no aliases to caller-owned list storage remain.
 *
 * @param rules  the valid rules, in file order; unmodifiable copy
 * @param errors one message per problem, each starting with a line number; unmodifiable copy
 */
public record ParseResult(List<Rule> rules, List<String> errors) {
    /**
     * Requires: both lists and all elements are non-null. Effects: stores unmodifiable defensive copies of both lists.
     *
     * @param rules  the valid rules
     * @param errors the problems found
     * @throws NullPointerException if either list is null
     */
    public ParseResult {
        rules = List.copyOf(rules);
        errors = List.copyOf(errors);
    }

    /** Requires: this result was constructed. Effects: none.
     * @return true iff no problem was found
     */
    public boolean ok() { return errors.isEmpty(); }
}
