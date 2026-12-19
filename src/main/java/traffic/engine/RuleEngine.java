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
 * <p><b>Rule ownership.</b> Every rule is owned by exactly one zone: the zone of its home intersection
 * ({@link Rule#homeIntersection()}); a rule with no intersection at all belongs to the alphabetically first zone. Only
 * that zone's worker ever evaluates the rule. This guarantees that a rule is evaluated by one thread at a time, in a
 * well-defined order, and never fires twice for one instant because two zones noticed the same change.
 *
 * <p><b>When a rule is evaluated.</b>
 * <ul>
 *   <li><i>Data-driven</i> rules (no time window, no silence): when a reading arrives for an intersection the rule
 *       reads and that lies in the rule's zone.</li>
 *   <li><i>Time-driven</i> rules (time window or silence): on each clock tick.</li>
 * </ul>
 * A rule can read intersections of other zones; it then sees their newest reading <i>as processed so far</i>, which may
 * lag by one instant. Rules are <i>level-triggered</i>: while a condition stays true, each evaluation fires the rule
 * again, so commands are written to be safe to repeat (green time is clamped, modes are idempotent). Matching rules
 * run in file order.
 *
 * <p><b>Thread safety argument.</b> The engine is immutable after construction (final fields, unmodifiable lists). All
 * shared mutable state it touches lives in {@link SystemGrid} (thread-safe, see its argument) and
 * {@link EventJournal} (synchronized). So methods may be called from several threads at once (one per zone). A rule's
 * check-then-act is not atomic as a whole (a worker in another zone may change an intersection between the check and
 * the action); that is acceptable because each command is individually atomic and every command preserves every
 * invariant.
 */
public final class RuleEngine {
    private final List<Rule> rules;
    private final List<String> ownerZones;     // ownerZones.get(i) is the zone that owns rules.get(i)
    private final SystemGrid grid;
    private final EventJournal journal;
    private final ZoneId zone;

    /**
     * Requires all arguments non-null. Effects: an engine that evaluates {@code rules} against {@code grid},
     * logs to {@code journal} and reads clock times in {@code zone}.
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
    }

    /** @return the rules in evaluation order; unmodifiable */
    public List<Rule> rules() { return rules; }

    /**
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
     * Handles a sensor reading: stores it, evaluates the data-driven rules owned by the reading's zone that read its
     * intersection, applies and logs their commands.
     *
     * <p>Requires: {@code reading} is for an intersection of the grid and not older than that intersection's newest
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
            if (!rule.timeDriven() && ownerZones.get(i).equals(readingZone) && rule.dependsOn(reading.intersectionId())) {
                fire(rule, ctx, produced);
            }
        }
        return List.copyOf(produced);
    }

    /**
     * Handles a clock tick for one zone: evaluates the time-driven rules that zone owns at time {@code now}.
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

    private void fire(Rule rule, Context ctx, List<EventLog> produced) {
        for (Command command : rule.evaluate(ctx)) {
            SystemGrid.Outcome outcome = grid.apply(command);
            EventLog entry = new EventLog(ctx.now(), rule.name(), command, outcome.effective(), outcome.text());
            journal.append(entry);
            produced.add(entry);
        }
    }
}
