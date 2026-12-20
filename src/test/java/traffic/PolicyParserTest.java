package traffic;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import traffic.dsl.Cmp;
import traffic.dsl.Expr;
import traffic.dsl.Flag;
import traffic.dsl.Metric;
import traffic.dsl.ParseResult;
import traffic.dsl.PolicyParser;
import traffic.dsl.Rule;
import traffic.dsl.GridContext;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;
import traffic.model.Command;
import traffic.model.Cycle;

import java.io.IOException;
import java.time.LocalTime;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

/** Tests for the grammar, the AST built by the visitor, semantic checks and syntax-error recovery. */
class PolicyParserTest {
    private static final Set<String> KNOWN = RoadNetwork.defaultCity().nodes();

    private static ParseResult parse(String text) { return PolicyParser.parse(text, KNOWN); }

    private static Rule single(String text) {
        ParseResult r = parse(text);
        assertTrue(r.ok(), "unexpected errors: " + r.errors());
        assertEquals(1, r.rules().size());
        return r.rules().get(0);
    }

    @Test
    void gridContextRejectsNullAndInvalidValueArguments() {
        GridContext context = new GridContext(new SystemGrid(RoadNetwork.defaultCity(), java.time.Instant.EPOCH),
                java.time.Instant.EPOCH, java.time.ZoneId.of("UTC"));
        assertThrows(NullPointerException.class, () -> context.values(null, Metric.QUEUE, 1));
        assertThrows(NullPointerException.class, () -> context.values("A1", null, 1));
        assertThrows(IllegalArgumentException.class, () -> context.values("A1", Metric.QUEUE, 0));
        assertThrows(NullPointerException.class, () -> context.flag(null, Flag.ACCIDENT));
        assertThrows(NullPointerException.class, () -> context.flag("A1", null));
    }

    // ---- the shipped rules ----------------------------------------------------------------------------

    @Test
    void shippedRulesFileParsesCompletely() throws IOException {
        Map<String, Rule> rules = Fixtures.shippedRules();
        assertEquals(List.of("HeavyQueue", "LightQueue", "Ambulance", "SensorLost", "Accident", "Gridlock",
                "RushHour", "Pedestrian", "NightMode", "Spillover", "WakeUp"), List.copyOf(rules.keySet()));
        assertTrue(rules.size() >= 10, "the assignment asks for at least 10 rules");
    }

    @Test
    void shippedRulesHaveTheExpectedAst() throws IOException {
        Map<String, Rule> rules = Fixtures.shippedRules();
        assertEquals(new Expr.Compare(Metric.QUEUE, "A1", Cmp.GT, 20, 3), rules.get("HeavyQueue").when());
        assertEquals(List.of(new Command.ExtendGreen("A1", 15)), rules.get("HeavyQueue").then());
        assertEquals(new Expr.FlagTest(Flag.EMERGENCY, "A1"), rules.get("Ambulance").when());
        assertEquals(List.of(new Command.ClearRoute("A1", "B3")), rules.get("Ambulance").then());
        assertEquals(new Expr.TimeWindow(LocalTime.of(7, 0), LocalTime.of(9, 30)), rules.get("RushHour").when());
        assertEquals(List.of(new Command.UseCycle("A1", Cycle.LONG)), rules.get("RushHour").then());
        assertEquals(new Expr.And(new Expr.TimeWindow(LocalTime.of(23, 0), LocalTime.of(5, 0)),
                new Expr.Compare(Metric.QUEUE, "B3", Cmp.LT, 3, 1)), rules.get("NightMode").when());
        assertEquals(2, rules.get("Accident").then().size(), "an accident issues a detour and an alert");
        assertEquals(new Command.Reroute("A1", "B3"), rules.get("Accident").then().get(0));
    }

    // ---- grammar features -------------------------------------------------------------------------------

    @ParameterizedTest
    @CsvSource({">,GT", "<,LT", ">=,GE", "<=,LE", "==,EQ", "!=,NE"})
    void everyComparisonOperatorParses(String symbol, Cmp expected) {
        Rule r = single("rule R when queue(A1) " + symbol + " 5 then alert(\"x\");");
        assertEquals(new Expr.Compare(Metric.QUEUE, "A1", expected, 5, 1), r.when());
    }

    @Test
    void decimalThresholdsAreAllowedForMetrics() {
        Rule r = single("rule R when speed(A1) < 10.5 then alert(\"slow\");");
        assertEquals(new Expr.Compare(Metric.SPEED, "A1", Cmp.LT, 10.5, 1), r.when());
    }

    @Test
    void notBindsTighterThanAndWhichBindsTighterThanOr() {
        Rule r = single("rule R when emergency(A1) or pedestrian(A1) and accident(A1) then alert(\"x\");");
        assertEquals(new Expr.Or(new Expr.FlagTest(Flag.EMERGENCY, "A1"),
                new Expr.And(new Expr.FlagTest(Flag.PEDESTRIAN, "A1"), new Expr.FlagTest(Flag.ACCIDENT, "A1"))), r.when());

        Rule n = single("rule R when not emergency(A1) and pedestrian(A1) then alert(\"x\");");
        assertEquals(new Expr.And(new Expr.Not(new Expr.FlagTest(Flag.EMERGENCY, "A1")),
                new Expr.FlagTest(Flag.PEDESTRIAN, "A1")), n.when());

        Rule p = single("rule R when (emergency(A1) or pedestrian(A1)) and accident(A1) then alert(\"x\");");
        assertEquals(new Expr.And(new Expr.Or(new Expr.FlagTest(Flag.EMERGENCY, "A1"),
                new Expr.FlagTest(Flag.PEDESTRIAN, "A1")), new Expr.FlagTest(Flag.ACCIDENT, "A1")), p.when());
    }

    @Test
    void actionOrderIsPreservedAndCommentsAndLayoutAreIgnored() {
        Rule r = single("""
                // a comment
                rule   Multi
                   when  accident(B1)   // trailing comment
                   then  extendGreen(A1, 5) ,
                         alert("two words"),
                         resume(B3) ;
                """);
        assertEquals(List.of(new Command.ExtendGreen("A1", 5), new Command.Alert("two words"), new Command.Resume("B3")), r.then());
    }

    @Test
    void everyActionKeywordParses() {
        String all = """
                rule R when emergency(A1) then extendGreen(A1, 1), shortenGreen(A1, 2), clearRoute(A1, B3),
                  reroute(A1, B3), markDegraded(B2), useCycle(A1, short), useCycle(A1, normal), addWalkPhase(A2),
                  flashingYellow(B3), resume(B3), alert("a");
                """;
        assertEquals(11, single(all).then().size());
    }

    // ---- syntax errors: reported, never thrown, nothing invalid is loaded -----------------------------------

    @ParameterizedTest
    @ValueSource(strings = {
            "",                                                            // nothing at all
            "rule R when queue(A1) > 5 extendGreen(A1, 5);",               // missing 'then'
            "rule R when queue(A1) > 5 then extendGreen(A1, 5)",           // missing ';'
            "rule R when queue(A1) > then extendGreen(A1, 5);",            // missing number
            "rule R when queue(A1) > 5 then explode(A1);",                 // unknown action
            "rule R when (queue(A1) > 5 then alert(\"x\");",               // unbalanced parenthesis
            "rule R when queue(A1) > 5 then alert(\"x);",                  // unterminated string
            "rule R when queue(A1) > 5 then alert(\"x\"); @@@",            // stray characters after a good rule
            "when queue(A1) > 5 then alert(\"x\");",                       // missing 'rule Name'
            "rule R when speed(A1) >> 5 then alert(\"x\");",               // not an operator
    })
    void malformedInputIsReportedNotThrown(String text) {
        ParseResult r = assertDoesNotThrow(() -> parse(text));
        assertFalse(r.errors().isEmpty(), "expected at least one error for: " + text);
        for (String e : r.errors()) {
            assertTrue(e.startsWith("line "), "error should start with a line number: " + e);
        }
    }

    @Test
    void parserRecoversAndKeepsRulesAroundABrokenOne() {
        ParseResult r = parse("""
                rule First when queue(A1) > 5 then extendGreen(A1, 5);
                rule Broken when queue(A1) > then extendGreen(A1, 5);
                rule Third when pedestrian(A2) then addWalkPhase(A2);
                """);
        assertEquals(List.of("First", "Third"), r.rules().stream().map(Rule::name).toList());
        assertFalse(r.errors().isEmpty());
        assertTrue(r.errors().get(0).startsWith("line 2"), "the error points at the broken rule: " + r.errors());
    }

    @Test
    void illegalLexerCharacterInvalidatesItsRuleButRecoveryKeepsLaterRules() {
        ParseResult r = parse("""
                rule First when queue(A1) > 1 then alert("first");
                rule Corrupted when queue(A1) > @5 then alert("must not execute");
                rule Later when pedestrian(A2) then addWalkPhase(A2);
                """);
        assertEquals(List.of("First", "Later"), r.rules().stream().map(Rule::name).toList());
        assertEquals(1, r.errors().size(), r.errors().toString());
        assertTrue(r.errors().get(0).startsWith("line 2:32"), r.errors().toString());
    }

    @Test
    void lexerErrorAfterRuleDoesNotInvalidateCompletedRule() {
        ParseResult r = parse("rule Safe when queue(A1) > 1 then alert(\"ok\"); @");
        assertEquals(List.of("Safe"), r.rules().stream().map(Rule::name).toList());
        assertTrue(r.errors().get(0).startsWith("line 1:"), r.errors().toString());
    }

    @Test
    void errorLineNumbersAreAccurate() {
        ParseResult r = parse("\n\n\nrule Bad when queue(A1) > then extendGreen(A1, 5);\n");
        assertTrue(r.errors().get(0).startsWith("line 4"), r.errors().toString());
    }

    @Test
    void nullSourceIsAProgrammingError() {
        assertThrows(NullPointerException.class, () -> PolicyParser.parse(null, KNOWN));
    }

    /** Robustness: whatever is thrown at the parser, it answers with a result and never an exception. */
    @Test
    void randomTokenSoupNeverCrashesTheParser() {
        String[] tokens = {"rule", "when", "then", "and", "or", "not", "queue", "speed", "silence", "emergency", "A1", "B3", "(",
                ")", ",", ";", ">", "<=", "==", "12", "3.5", "for", "readings", "time", "between", "07:00", "25:99",
                "extendGreen", "alert", "\"txt\"", "@", "//c\n", "long", "Z9"};
        Random rnd = new Random(7);
        for (int n = 0; n < 500; n++) {
            StringBuilder sb = new StringBuilder();
            for (int k = rnd.nextInt(25); k >= 0; k--) {
                sb.append(tokens[rnd.nextInt(tokens.length)]).append(' ');
            }
            String text = sb.toString();
            assertDoesNotThrow(() -> parse(text), "crashed on: " + text);
        }
    }

    // ---- semantic errors: grammar-valid but meaningless -------------------------------------------------------

    @Test
    void unknownIntersectionIsRejectedWithItsName() {
        ParseResult r = parse("rule R when queue(Z9) > 5 then extendGreen(A1, 5);");
        assertTrue(r.rules().isEmpty());
        assertTrue(r.errors().get(0).contains("Z9"), r.errors().toString());
        ParseResult r2 = parse("rule R when queue(A1) > 5 then extendGreen(Q7, 5);");
        assertTrue(r2.errors().get(0).contains("Q7"));
        assertTrue(PolicyParser.parse("rule R when queue(Z9) > 5 then extendGreen(A1, 5);").ok(), "no known-set means no check");
    }

    @Test
    void duplicateRuleNamesAreRejected() {
        ParseResult r = parse("""
                rule Same when pedestrian(A1) then addWalkPhase(A1);
                rule Same when pedestrian(A2) then addWalkPhase(A2);
                """);
        assertEquals(1, r.rules().size());
        assertTrue(r.errors().get(0).contains("duplicate rule name 'Same'") && r.errors().get(0).startsWith("line 2"), r.errors().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "rule R when queue(A1) > 5 for 0 readings then alert(\"x\");",          // N must be >= 1
            "rule R when queue(A1) > 5 for 11 readings then alert(\"x\");",         // more than the remembered window
            "rule R when queue(A1) > 5 for 2.5 readings then alert(\"x\");",        // not whole
            "rule R when silence(A1) > 5 for 3 readings then alert(\"x\");",        // silence has no history
            "rule R when queue(A1) > 5 then extendGreen(A1, 0);",                   // zero seconds
            "rule R when queue(A1) > 5 then extendGreen(A1, 2.5);",                 // fractional seconds
            "rule R when time between 07:00 and 07:00 then alert(\"x\");",          // empty window
            "rule R when time between 25:00 and 26:00 then alert(\"x\");",          // not a clock time
    })
    void semanticallyInvalidRulesAreRejectedWithALineNumber(String text) {
        ParseResult r = parse(text);
        assertTrue(r.rules().isEmpty(), "rule should not be loaded: " + text);
        assertEquals(1, r.errors().size(), r.errors().toString());
        assertTrue(r.errors().get(0).startsWith("line 1: rule 'R'"), r.errors().get(0));
    }

    @Test
    void nonFiniteNumericThresholdIsRejected() {
        String tooLarge = "9".repeat(400);
        ParseResult r = parse("rule Huge when speed(A1) > " + tooLarge + " then alert(\"x\");");
        assertTrue(r.rules().isEmpty(), "an overflowing numeric threshold must not enter the AST");
        assertEquals(1, r.errors().size(), r.errors().toString());
        assertTrue(r.errors().get(0).startsWith("line 1: rule 'Huge'"), r.errors().toString());
    }

    @Test
    void boundaryValuesOfForReadingsAreAccepted() {
        assertTrue(parse("rule R when queue(A1) > 5 for 1 readings then alert(\"x\");").ok());
        assertTrue(parse("rule R when queue(A1) > 5 for 10 readings then alert(\"x\");").ok());
    }
}
