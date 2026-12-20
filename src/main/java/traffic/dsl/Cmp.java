package traffic.dsl;

/**
 * A comparison operator of the little language: {@code > < >= <= == !=}. Constants and generated enum methods follow
 * Java enum contracts and are not separately specified.
 */
public enum Cmp {
    /** Greater than. */
    GT(">"),
    /** Less than. */
    LT("<"),
    /** Greater than or equal. */
    GE(">="),
    /** Less than or equal. */
    LE("<="),
    /** Equal. */
    EQ("=="),
    /** Not equal. */
    NE("!=");

    private final String symbol;

    /** @param symbol the operator as written in a rule */
    Cmp(String symbol) {
        this.symbol = symbol;
    }

    /**
     * Returns this operator's spelling.
     * Requires: this enum value is non-null.
     * Effects: none; returns an immutable string.
     * @return the operator as written in a rule, e.g. {@code ">="}
     */
    public String symbol() { return symbol; }

    /**
     * Applies the operator.
     * Requires: both operands are numeric values; NaN follows Java comparison semantics.
     * Effects: none.
     *
     * @param actual    the measured value (left side)
     * @param threshold the value written in the rule (right side)
     * @return {@code actual <op> threshold}
     */
    public boolean test(double actual, double threshold) {
        return switch (this) {
            case GT -> actual > threshold;
            case LT -> actual < threshold;
            case GE -> actual >= threshold;
            case LE -> actual <= threshold;
            case EQ -> actual == threshold;
            case NE -> actual != threshold;
        };
    }

    /**
     * Parses an operator symbol.
     * Requires: none; {@code null} is treated as an unknown symbol.
     * Effects: none.
     * @param symbol one of {@code > < >= <= == !=}
     * @return the matching operator
     * @throws IllegalArgumentException if the symbol is null or is not an operator
     */
    public static Cmp fromSymbol(String symbol) {
        for (Cmp c : values()) {
            if (c.symbol.equals(symbol)) return c;
        }
        throw new IllegalArgumentException("unknown comparison operator " + symbol);
    }
}
