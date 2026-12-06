package traffic.dsl;

import java.time.LocalTime;
import java.util.Collections;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.List;

/**
 * The condition part of a rule, as an immutable tree (the AST).
 *
 * <p>{@code eval} is <b>recursive</b>: an And/Or/Not node evaluates its children by calling
 * {@code eval} on them. Base cases are the leaf nodes (Compare, FlagTest, TimeWindow), which answer
 * directly from the {@link Context}. It terminates because every call goes to a strictly smaller
 * subtree of a finite tree.
 */
public sealed interface Expr {

    /**
     * Decides whether the condition holds.
     *
     * @param ctx the live state to look at; non-null
     * @return true iff the condition holds in {@code ctx}
     */
    boolean eval(Context ctx);

    /** @return the intersections this condition reads; sorted, unmodifiable */
    Set<String> intersections();

    /** @return true iff the condition depends on the passing of time (a time window or sensor silence) */
    boolean timeDriven();

    /**
     * {@code metric(id) op threshold [for N readings]}. True iff the comparison held for each of the
     * newest {@code readings} readings; false if fewer than {@code readings} readings exist yet.
     * Requires non-null arguments, {@code readings >= 1}, and {@code readings == 1} for SILENCE.
     */
    record Compare(Metric metric, String intersectionId, Cmp cmp, double threshold, int readings) implements Expr {
        /**
         * Requires: all arguments non-null, {@code readings >= 1}, and {@code readings == 1} for SILENCE.
         *
         * @param metric the metric
         * @param intersectionId the intersectionId
         * @param cmp the cmp
         * @param threshold the threshold
         * @param readings the readings
         * @throws NullPointerException     if an argument is null
         * @throws IllegalArgumentException if {@code readings < 1}, or {@code readings != 1} for silence
         */
        public Compare {
            Objects.requireNonNull(metric, "metric");
            Objects.requireNonNull(intersectionId, "intersectionId");
            Objects.requireNonNull(cmp, "cmp");
            if (readings < 1) {
                throw new IllegalArgumentException("'for N readings' needs N >= 1, got " + readings);
            }
            if (metric == Metric.SILENCE && readings != 1) {
                throw new IllegalArgumentException("'for N readings' cannot be used with silence");
            }
        }

        @Override public boolean eval(Context ctx) {
            List<Double> values = ctx.values(intersectionId, metric, readings);
            if (values.size() < readings) {
                return false;
            }
            for (double v : values) {
                if (!cmp.test(v, threshold)) return false;
            }
            return true;
        }
        @Override public Set<String> intersections() { return Set.of(intersectionId); }
        @Override public boolean timeDriven() { return metric == Metric.SILENCE; }
    }

    /** {@code flag(id)}: true iff the newest reading of the intersection has the flag set. */
    record FlagTest(Flag flag, String intersectionId) implements Expr {
        /**
         * Requires: both arguments non-null.
         *
         * @param flag the flag
         * @param intersectionId the intersectionId
         * @throws NullPointerException     if an argument is null
         */
        public FlagTest {
            Objects.requireNonNull(flag, "flag");
            Objects.requireNonNull(intersectionId, "intersectionId");
        }
        @Override public boolean eval(Context ctx) { return ctx.flag(intersectionId, flag); }
        @Override public Set<String> intersections() { return Set.of(intersectionId); }
        @Override public boolean timeDriven() { return false; }
    }

    /**
     * {@code time between HH:mm and HH:mm}: true iff the local time is in [start, end). If {@code start}
     * is later than {@code end} the window wraps past midnight (e.g. 23:00 to 05:00).
     * Requires non-null arguments and {@code start != end}.
     */
    record TimeWindow(LocalTime start, LocalTime end) implements Expr {
        /**
         * Requires: both times non-null and different.
         *
         * @param start the start
         * @param end the end
         * @throws NullPointerException     if a time is null
         * @throws IllegalArgumentException if {@code start} equals {@code end}
         */
        public TimeWindow {
            Objects.requireNonNull(start, "start");
            Objects.requireNonNull(end, "end");
            if (start.equals(end)) {
                throw new IllegalArgumentException("empty time window " + start + " to " + end);
            }
        }
        @Override public boolean eval(Context ctx) {
            LocalTime t = ctx.now().atZone(ctx.zone()).toLocalTime();
            if (start.isBefore(end)) {
                return !t.isBefore(start) && t.isBefore(end);
            }
            return !t.isBefore(start) || t.isBefore(end);          // wraps midnight
        }
        @Override public Set<String> intersections() { return Set.of(); }
        @Override public boolean timeDriven() { return true; }
    }

    /** {@code left and right}: short-circuit conjunction. */
    record And(Expr left, Expr right) implements Expr {
        /**
         * Requires: both operands non-null.
         *
         * @param left the left
         * @param right the right
         * @throws NullPointerException     if an operand is null
         */
        public And {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
        @Override public boolean eval(Context ctx) { return left.eval(ctx) && right.eval(ctx); }
        @Override public Set<String> intersections() { return union(left, right); }
        @Override public boolean timeDriven() { return left.timeDriven() || right.timeDriven(); }
    }

    /** {@code left or right}: short-circuit disjunction. */
    record Or(Expr left, Expr right) implements Expr {
        /**
         * Requires: both operands non-null.
         *
         * @param left the left
         * @param right the right
         * @throws NullPointerException     if an operand is null
         */
        public Or {
            Objects.requireNonNull(left, "left");
            Objects.requireNonNull(right, "right");
        }
        @Override public boolean eval(Context ctx) { return left.eval(ctx) || right.eval(ctx); }
        @Override public Set<String> intersections() { return union(left, right); }
        @Override public boolean timeDriven() { return left.timeDriven() || right.timeDriven(); }
    }

    /** {@code not operand}. */
    record Not(Expr operand) implements Expr {
        /**
         * Requires: the operand non-null.
         *
         * @param operand the operand
         * @throws NullPointerException     if it is null
         */
        public Not { Objects.requireNonNull(operand, "operand"); }
        @Override public boolean eval(Context ctx) { return !operand.eval(ctx); }
        @Override public Set<String> intersections() { return operand.intersections(); }
        @Override public boolean timeDriven() { return operand.timeDriven(); }
    }

    private static Set<String> union(Expr a, Expr b) {
        Set<String> s = new TreeSet<>(a.intersections());
        s.addAll(b.intersections());
        return Collections.unmodifiableSet(s);
    }
}
