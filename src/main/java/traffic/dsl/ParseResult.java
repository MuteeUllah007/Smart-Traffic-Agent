package traffic.dsl;

import java.util.List;

/**
 * Outcome of parsing a rules file: the rules that are valid and the problems found in the others.
 *
 * @param rules  the valid rules, in file order; unmodifiable copy
 * @param errors one message per problem, each starting with a line number; unmodifiable copy
 */
public record ParseResult(List<Rule> rules, List<String> errors) {
    /**
     * Stores unmodifiable copies of both lists.
     *
     * @param rules  the valid rules
     * @param errors the problems found
     * @throws NullPointerException if either list is null
     */
    public ParseResult {
        rules = List.copyOf(rules);
        errors = List.copyOf(errors);
    }

    /** @return true iff no problem was found */
    public boolean ok() { return errors.isEmpty(); }
}
