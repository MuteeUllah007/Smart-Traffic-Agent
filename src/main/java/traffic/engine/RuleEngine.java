package traffic.engine;

import traffic.dsl.Context;
import traffic.dsl.GridContext;
import traffic.dsl.Rule;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;
import traffic.model.Command;
import traffic.model.EventJournal;
import traffic.model.EventLog;
import traffic.model.TelemetryRecord;

import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * The agent's brain: <b>sense</b> (take in a reading), <b>decide</b> (evaluate the rules that could have changed) and
 * <b>act</b> (apply the resulting commands and log them).
 *
 * <p><b>Rule ownership.</b> Time-driven rules are owned by exactly one zone: the zone of their home intersection
 * ({@link Rule#homeIntersection()}); a rule with no intersection at all belongs to the alphabetically first zone.
 * Data-driven rules are re-evaluated when a reading changes any intersection in their condition, including a
 * non-owner zone. A per-rule lock prevents simultaneous evaluation of the same rule while allowing different rules
 * and zones to continue in parallel. Readings in a rule's owner zone remain distinct triggers (including for-N readings).
 * If an owner-zone reading already fired the rule at a timestamp, a non-owner reading at that same timestamp does not
 * fire it a second time. Direct concurrent producers can deliver the non-owner reading first; that case remains
 * processed-so-far and order-dependent.
 *
 * <p><b>When a rule is evaluated.</b>
 * <ul>
 *   <li><i>Data-driven</i> rules (no time window, no silence): when a reading arrives for any intersection the rule
 *       reads.</li>
 *   <li><i>Time-driven</i> rules (time window or silence): on each clock tick.</li>
 * </ul>
 * A rule can read intersections of other zones; it sees their newest reading <i>as processed so far</i>. Scenario replay
 * places a barrier before time ticks, so ticks see all same-time readings, but concurrent data-driven evaluations can
 * still observe different processing prefixes across zones. Rules are <i>level-triggered</i>: while a condition stays true, each evaluation fires the rule
 * again, so commands are written to be safe to repeat (green time is clamped, modes are idempotent). Matching rules
 * run in file order.
 *
 * <p><b>Thread safety argument.</b> Rules and ownership metadata are immutable after construction. Per-rule locks
 * serialize evaluation and command application for each data-driven rule; different rules can run concurrently. All
 * shared mutable state it touches lives in {@link SystemGrid} (thread-safe, see its argument) and
 * {@link EventJournal} (synchronized). So methods may be called from several threads at once (one per zone). A rule's
 * check-then-act is not atomic with unrelated rules, and commands from different rules may interleave. Each individual
 * intersection operation is atomic and preserves its invariant, but conflicting commands can produce order-dependent
 * valid states.
 */
public final class RuleEngine {
    private final List<Rule> rules;
    private final List<String> ownerZones;     // ownerZones.get(i) is the zone that owns rules.get(i)
    private final List<Object> ruleLocks;
    private final SystemGrid grid;
    private final EventJournal journal;
    private final ZoneId zone;
    private final Instant[] lastCrossZoneFireAt;
    private final String[] lastCrossZoneFireZone;

    /**
     * Creates an engine that evaluates the supplied rules against the live grid.
     * Requires: arguments and every rule are non-null. Effects: copies the ordered rule list, retains the shared grid and journal,
     * and creates per-rule evaluation locks and cross-zone firing bookkeeping.
     *
     * @param rules   the rules, in the order they are evaluated; copied
     * @param grid    the live city
     * @param journal where fired commands are logged
     * @param zone    time zone for "time between" conditions
     * @throws NullPointerException if an argument or rule is null
     */
    public RuleEngine(List<Rule> rules, SystemGrid grid, EventJournal journal, ZoneId zone) {
        this.rules = List.copyOf(rules);
        this.grid = Objects.requireNonNull(grid, "grid");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.zone = Objects.requireNonNull(zone, "zone");
        RoadNetwork network = grid.network();
        String firstZone = network.zones().iterator().next();
        List<String> owners = new ArrayList<>();
        for (Rule r : this.rules) {
            owners.add(r.homeIntersection().filter(network::contains).map(network::zoneOf).orElse(firstZone));
        }
        this.ownerZones = List.copyOf(owners);
        List<Object> locks = new ArrayList<>(this.rules.size());
        for (int i = 0; i < this.rules.size(); i++) locks.add(new Object());
        this.ruleLocks = List.copyOf(locks);
        this.lastCrossZoneFireAt = new Instant[this.rules.size()];
        this.lastCrossZoneFireZone = new String[this.rules.size()];
    }

    /** Requires: this engine is constructed. Effects: none; returns an immutable snapshot.
     * @return the rules in evaluation order
     */
    public List<Rule> rules() { return rules; }

    /** Finds the owner zone for a rule.
     * Requires: none; null or unknown names are rejected. Effects: none.
     * @param ruleName a rule's name
     * @return the zone that owns the rule
     * @throws IllegalArgumentException if no rule has that name
     */
    public String ownerZoneOf(String ruleName) {
        for (int i = 0; i < rules.size(); i++) {
            if (rules.get(i).name().equals(ruleName)) return ownerZones.get(i);
        }
        throw new IllegalArgumentException("unknown rule " + ruleName);
    }

    /**
     * Handles a sensor reading: stores it, evaluates the data-driven rules that read its intersection (including rules
 * whose home intersection belongs to another zone), then applies and logs their commands.
     *
     * <p>Requires: {@code reading} is non-null, belongs to the grid and is not older than that intersection's newest
     * reading. Effects: the grid contains the reading; every command of every triggered, matching rule has been
     * applied and logged.
     *
     * @param reading the new reading
     * @return the log entries produced, in order; unmodifiable
     * @throws NullPointerException     if {@code reading} is null
     * @throws IllegalArgumentException if the reading is for an unknown intersection or out of order
     */
    public List<EventLog> onReading(TelemetryRecord reading) {
        Objects.requireNonNull(reading, "reading");
        grid.ingest(reading);
        String readingZone = grid.network().zoneOf(reading.intersectionId());
        Context ctx = new GridContext(grid, reading.timestamp(), zone);
        List<EventLog> produced = new ArrayList<>();
        for (int i = 0; i < rules.size(); i++) {
            Rule rule = rules.get(i);
            if (!rule.timeDriven() && rule.dependsOn(reading.intersectionId())) {
                synchronized (ruleLocks.get(i)) {
                    // A multi-zone rule can be notified by both workers for different dependencies at the
                    // same event time. Preserve distinct same-zone readings (including for-N semantics), but
                    // do not fire a second time solely because another zone reported that same instant.
                    if (reading.timestamp().equals(lastCrossZoneFireAt[i])
                            && !readingZone.equals(ownerZones.get(i))
                            && ownerZones.get(i).equals(lastCrossZoneFireZone[i])) continue;
                    if (fire(rule, ctx, produced)) {
                        lastCrossZoneFireAt[i] = reading.timestamp();
                        lastCrossZoneFireZone[i] = readingZone;
                    }
                }
            }
        }
        return List.copyOf(produced);
    }

    /**
     * Handles a clock tick for one zone: evaluates the time-driven rules that zone owns at time {@code now}.
     * Requires: time and zone name are non-null. Effects: applies and logs matching owned rule commands.
     *
     * @param now      the event time; non-null
     * @param zoneName the zone whose rules to evaluate; non-null
     * @return the log entries produced, in order; unmodifiable
     * @throws NullPointerException if an argument is null
     */
    public List<EventLog> onTick(Instant now, String zoneName) {
        Objects.requireNonNull(now, "now");
        Objects.requireNonNull(zoneName, "zoneName");
        Context ctx = new GridContext(grid, now, zone);
        List<EventLog> produced = new ArrayList<>();
        for (int i = 0; i < rules.size(); i++) {
            Rule rule = rules.get(i);
            if (rule.timeDriven() && ownerZones.get(i).equals(zoneName)) {
                fire(rule, ctx, produced);
            }
        }
        return List.copyOf(produced);
    }

    /**
     * Handles a clock tick for every zone, one zone after another on the calling thread (used by sequential runs).
     * Requires: {@code now} is non-null. Effects: applies and logs matching time-driven rule commands.
     *
     * @param now the event time; non-null
     * @return the log entries produced, in order; unmodifiable
     * @throws NullPointerException if {@code now} is null
     */
    public List<EventLog> onTick(Instant now) {
        List<EventLog> produced = new ArrayList<>();
        for (String z : grid.network().zones()) {
            produced.addAll(onTick(now, z));
        }
        return List.copyOf(produced);
    }

    private boolean fire(Rule rule, Context ctx, List<EventLog> produced) {
        List<Command> commands = rule.evaluate(ctx);
        for (Command command : commands) {
            SystemGrid.Outcome outcome = grid.apply(command);
            EventLog entry = new EventLog(ctx.now(), rule.name(), command, outcome.effective(), outcome.text());
            journal.append(entry);
            produced.add(entry);
        }
        return !commands.isEmpty();
    }
}
