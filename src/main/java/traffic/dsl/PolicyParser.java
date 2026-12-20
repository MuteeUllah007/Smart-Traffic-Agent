package traffic.dsl;

import org.antlr.v4.runtime.BaseErrorListener;
import org.antlr.v4.runtime.CharStreams;
import org.antlr.v4.runtime.CommonTokenStream;
import org.antlr.v4.runtime.ParserRuleContext;
import org.antlr.v4.runtime.RecognitionException;
import org.antlr.v4.runtime.Recognizer;
import org.antlr.v4.runtime.tree.ErrorNode;
import org.antlr.v4.runtime.tree.ParseTree;
import traffic.dsl.gen.TrafficPolicyLexer;
import traffic.dsl.gen.TrafficPolicyParser;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.HashSet;

/**
 * Front door of the little language: text in, {@link ParseResult} out. It never throws for bad input.
 *
 * <p><b>Pipeline.</b> text &rarr; lexer (tokens) &rarr; parser (parse tree) &rarr; {@link PolicyBuilder}
 * visitor (AST) &rarr; semantic checks (unknown intersections, duplicate names).
 *
 * <p><b>Error recovery.</b> Lexer and parser errors are collected (not printed, not thrown). ANTLR's built-in
 * recovery resynchronises after a bad token, so later rules are usually still parsed; any rule whose
 * parse-tree contains an error is skipped, and every other rule is kept.
 */
public final class PolicyParser {
    private PolicyParser() { }

    /**
     * Parses rules text.
     *
     * <p>Requires: {@code source} non-null; a null known-id set disables intersection validation. Effects: returns every
     * rule free of syntax and semantic errors plus diagnostics; any rule span containing a lexer error is excluded.
     *
     * @param source             the text of a rules file
     * @param knownIntersections the intersection ids rules may mention, or {@code null} to skip that check
     * @return the valid rules and the problems found
     * @throws NullPointerException if {@code source} is null
     */
    public static ParseResult parse(String source, Set<String> knownIntersections) {
        List<String> errors = new ArrayList<>();
        Set<Integer> lexerErrorOffsets = new HashSet<>();
        ErrorCollector collector = new ErrorCollector(errors, lexerErrorOffsets);

        TrafficPolicyLexer lexer = new TrafficPolicyLexer(CharStreams.fromString(source));
        lexer.removeErrorListeners();
        lexer.addErrorListener(collector);
        TrafficPolicyParser parser = new TrafficPolicyParser(new CommonTokenStream(lexer));
        parser.removeErrorListeners();
        parser.addErrorListener(collector);

        TrafficPolicyParser.ProgramContext tree = parser.program();

        PolicyBuilder builder = new PolicyBuilder();
        List<Rule> rules = new ArrayList<>();
        Map<String, Integer> firstLine = new HashMap<>();
        for (TrafficPolicyParser.RuleDefContext ctx : tree.ruleDef()) {
            if (!isClean(ctx) || containsLexerError(ctx, lexerErrorOffsets)) {
                continue;                                   // its syntax error was already reported
            }
            int line = ctx.getStart().getLine();
            String name = ctx.ID().getText();
            Rule rule;
            try {
                rule = builder.visitRuleDef(ctx);
            } catch (RuntimeException e) {
                errors.add("line " + line + ": rule '" + name + "': " + e.getMessage());
                continue;
            }
            if (firstLine.containsKey(name)) {
                errors.add("line " + line + ": duplicate rule name '" + name + "' (first defined on line "
                        + firstLine.get(name) + ")");
                continue;
            }
            String unknown = firstUnknown(rule, knownIntersections);
            if (unknown != null) {
                errors.add("line " + line + ": rule '" + name + "': unknown intersection '" + unknown + "'");
                continue;
            }
            firstLine.put(name, line);
            rules.add(rule);
        }
        return new ParseResult(rules, errors);
    }

    /**
     * Parses without checking intersection ids. Requires: {@code source} non-null. Effects: returns valid rules and diagnostics;
     * rule order is preserved and returned collections are immutable.
     *
     * @param source the text of a rules file
     * @return the valid rules and the problems found
     * @throws NullPointerException if {@code source} is null
     */
    public static ParseResult parse(String source) {
        return parse(source, null);
    }

    private static String firstUnknown(Rule rule, Set<String> known) {
        if (known == null) {
            return null;
        }
        for (String id : rule.referencedIntersections()) {
            if (!known.contains(id)) return id;
        }
        return null;
    }

    /** True iff the subtree has no error node and no recognition exception. */
    private static boolean isClean(ParseTree tree) {
        if (tree instanceof ErrorNode) {
            return false;
        }
        if (tree instanceof ParserRuleContext p && p.exception != null) {
            return false;
        }
        for (int i = 0; i < tree.getChildCount(); i++) {
            if (!isClean(tree.getChild(i))) return false;
        }
        return true;
    }

    /** True iff a lexer error's source offset lies within this rule's token span. */
    private static boolean containsLexerError(TrafficPolicyParser.RuleDefContext rule, Set<Integer> offsets) {
        if (rule.getStart() == null || rule.getStop() == null) return false;
        int start = rule.getStart().getStartIndex();
        int stop = rule.getStop().getStopIndex();
        for (int offset : offsets) {
            if (offset >= start && offset <= stop) return true;
        }
        return false;
    }

    /** Collects ANTLR syntax errors into a list instead of printing them. */
    private static final class ErrorCollector extends BaseErrorListener {
        private final List<String> errors;
        private final Set<Integer> lexerErrorOffsets;

        ErrorCollector(List<String> errors, Set<Integer> lexerErrorOffsets) {
            this.errors = errors;
            this.lexerErrorOffsets = lexerErrorOffsets;
        }

        @Override
        /**
         * Collects an ANTLR diagnostic and, for lexer failures, records the offending source offset.
         * Requires: the recognizer and error list are initialized; the source coordinates are valid.
         * Effects: appends a line-and-column diagnostic and may mark a rule span invalid.
         * @param recognizer lexer or parser reporting the error
         * @param offendingSymbol offending token, if supplied
         * @param line one-based source line
         * @param charPositionInLine zero-based column
         * @param msg ANTLR diagnostic text
         * @param e recognition exception, if supplied
         */
        public void syntaxError(Recognizer<?, ?> recognizer, Object offendingSymbol, int line,
                                int charPositionInLine, String msg, RecognitionException e) {
            errors.add("line " + line + ":" + charPositionInLine + " syntax error: " + msg);
            if (recognizer instanceof TrafficPolicyLexer lexer) {
                lexerErrorOffsets.add(lexer.getCharIndex());
            }
        }
    }
}
