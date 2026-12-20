package traffic.dsl;

import traffic.dsl.gen.TrafficPolicyBaseVisitor;
import traffic.dsl.gen.TrafficPolicyParser;
import traffic.grid.Intersection;
import traffic.model.Command;
import traffic.model.Cycle;

import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;

/**
 * ANTLR visitor that turns a <i>parse tree</i> (the text structure) into the AST: {@link Rule},
 * {@link Expr} and {@link Command} objects. It is the bridge between "syntax" and "representation".
 *
 * <p>Semantic problems that the grammar cannot express (a negative duration, an empty time window, a
 * non-whole number of seconds) surface as IllegalArgumentException / DateTimeException from the AST
 * constructors; {@link PolicyParser} turns them into error messages with line numbers.
 */
final class PolicyBuilder extends TrafficPolicyBaseVisitor<Object> {

    /** Builds an immutable rule from a clean syntax node.
     * Requires: {@code ctx} is non-null and syntactically valid. Effects: none outside the returned value.
     * @param ctx rule parse node
     * @return immutable rule with action order preserved
     */
    @Override
    public Rule visitRuleDef(TrafficPolicyParser.RuleDefContext ctx) {
        Expr when = (Expr) visit(ctx.expr());
        List<Command> then = new ArrayList<>();
        for (TrafficPolicyParser.ActionContext a : ctx.action()) {
            then.add((Command) visit(a));
        }
        return new Rule(ctx.ID().getText(), when, then);
    }

    // ---- conditions -------------------------------------------------------------------------

    /** Builds a negation node. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx negation parse node
     * @return immutable expression
     */
    @Override
    public Expr visitNot(TrafficPolicyParser.NotContext ctx) {
        return new Expr.Not((Expr) visit(ctx.expr()));
    }

    /** Builds a conjunction. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx conjunction parse node
     * @return immutable expression
     */
    @Override
    public Expr visitAnd(TrafficPolicyParser.AndContext ctx) {
        return new Expr.And((Expr) visit(ctx.expr(0)), (Expr) visit(ctx.expr(1)));
    }

    /** Builds a disjunction. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx disjunction parse node
     * @return immutable expression
     */
    @Override
    public Expr visitOr(TrafficPolicyParser.OrContext ctx) {
        return new Expr.Or((Expr) visit(ctx.expr(0)), (Expr) visit(ctx.expr(1)));
    }

    /** Removes the grouping node while preserving its expression. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx parenthesized expression node
     * @return immutable expression
     */
    @Override
    public Expr visitParens(TrafficPolicyParser.ParensContext ctx) {
        return (Expr) visit(ctx.expr());
    }

    /** Builds a numeric comparison. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx comparison parse node
     * @return immutable comparison expression
     * @throws IllegalArgumentException if reading count is invalid
     */
    @Override
    public Expr visitCompare(TrafficPolicyParser.CompareContext ctx) {
        Metric metric = Metric.fromKeyword(ctx.METRIC().getText());
        Cmp cmp = Cmp.fromSymbol(ctx.CMP().getText());
        double threshold = Double.parseDouble(ctx.NUMBER(0).getText());
        int readings = 1;
        if (ctx.NUMBER().size() > 1) {
            readings = wholeNumber(ctx.NUMBER(1).getText());
            if (readings > Intersection.WINDOW) {
                throw new IllegalArgumentException("'for " + readings + " readings' can never hold: only the newest "
                        + Intersection.WINDOW + " readings are remembered");
            }
        }
        return new Expr.Compare(metric, ctx.ID().getText(), cmp, threshold, readings);
    }

    /** Builds a flag test. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx flag parse node
     * @return immutable flag expression
     */
    @Override
    public Expr visitFlag(TrafficPolicyParser.FlagContext ctx) {
        return new Expr.FlagTest(Flag.fromKeyword(ctx.FLAG().getText()), ctx.ID().getText());
    }

    /** Builds a time window. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx time-window parse node
     * @return immutable time-window expression
     * @throws java.time.DateTimeException if a time is invalid
     * @throws IllegalArgumentException if the window is empty
     */
    @Override
    public Expr visitTimeWindow(TrafficPolicyParser.TimeWindowContext ctx) {
        return new Expr.TimeWindow(LocalTime.parse(ctx.TIME(0).getText()), LocalTime.parse(ctx.TIME(1).getText()));
    }

    // ---- actions ----------------------------------------------------------------------------

    /** Builds an extend-green command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     * @throws IllegalArgumentException if seconds are not a positive whole number
     */
    @Override
    public Command visitExtendGreen(TrafficPolicyParser.ExtendGreenContext ctx) {
        return new Command.ExtendGreen(ctx.ID().getText(), wholeNumber(ctx.NUMBER().getText()));
    }

    /** Builds a shorten-green command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     * @throws IllegalArgumentException if seconds are not a positive whole number
     */
    @Override
    public Command visitShortenGreen(TrafficPolicyParser.ShortenGreenContext ctx) {
        return new Command.ShortenGreen(ctx.ID().getText(), wholeNumber(ctx.NUMBER().getText()));
    }

    /** Builds a route-clearing command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     */
    @Override
    public Command visitClearRoute(TrafficPolicyParser.ClearRouteContext ctx) {
        return new Command.ClearRoute(ctx.ID(0).getText(), ctx.ID(1).getText());
    }

    /** Builds a reroute command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     */
    @Override
    public Command visitReroute(TrafficPolicyParser.RerouteContext ctx) {
        return new Command.Reroute(ctx.ID(0).getText(), ctx.ID(1).getText());
    }

    /** Builds a degraded-mode command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     */
    @Override
    public Command visitMarkDegraded(TrafficPolicyParser.MarkDegradedContext ctx) {
        return new Command.MarkDegraded(ctx.ID().getText());
    }

    /** Builds a cycle-selection command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     */
    @Override
    public Command visitUseCycle(TrafficPolicyParser.UseCycleContext ctx) {
        return new Command.UseCycle(ctx.ID().getText(), Cycle.fromKeyword(ctx.CYCLE().getText()));
    }

    /** Builds a walk-phase command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     */
    @Override
    public Command visitAddWalkPhase(TrafficPolicyParser.AddWalkPhaseContext ctx) {
        return new Command.AddWalkPhase(ctx.ID().getText());
    }

    /** Builds a flashing-yellow command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     */
    @Override
    public Command visitFlashingYellow(TrafficPolicyParser.FlashingYellowContext ctx) {
        return new Command.FlashingYellow(ctx.ID().getText());
    }

    /** Builds a resume command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     */
    @Override
    public Command visitResume(TrafficPolicyParser.ResumeContext ctx) {
        return new Command.Resume(ctx.ID().getText());
    }

    /** Builds an alert command. Requires: context is non-null and syntactically valid. Effects: none outside the returned immutable value.
     * @param ctx action parse node
     * @return immutable command
     */
    @Override
    public Command visitAlert(TrafficPolicyParser.AlertContext ctx) {
        String quoted = ctx.STRING().getText();
        return new Command.Alert(quoted.substring(1, quoted.length() - 1));
    }

    // ---- helpers ----------------------------------------------------------------------------

    private static int wholeNumber(String text) {
        if (text.contains(".")) {
            throw new IllegalArgumentException("expected a whole number but found " + text);
        }
        return Integer.parseInt(text);
    }
}
