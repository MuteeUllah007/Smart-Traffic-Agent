package traffic.engine;

import traffic.dsl.ParseResult;
import traffic.dsl.PolicyParser;
import traffic.dsl.Rule;
import traffic.grid.Intersection;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;
import traffic.model.EventJournal;
import traffic.model.EventLog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Command-line demo.
 *
 * <pre>
 *   java -ea -cp ... traffic.engine.Main &lt;rules-file&gt; &lt;scenario.csv&gt; [--verbose] [--sequential]
 * </pre>
 * Loads the rules (reporting any problems and carrying on with the valid ones), replays the scenario through the
 * concurrent agent (or on one thread with {@code --sequential}), then prints the command log, a per-rule summary and
 * the final state of every intersection. {@code --verbose} also prints commands that changed nothing.
 */
public final class Main {
    /** Time zone in which rules' clock times and printed times are interpreted. */
    public static final ZoneId ZONE = ZoneId.of("Asia/Karachi");

    private Main() { }

    /**
     * Runs the command-line demo.
     * Requires: {@code args} is non-null and includes a rules path and scenario path, with optional flags.
     * Effects: reads both inputs, runs the scenario, and writes summary output to standard streams.
     *
     * @param args rules file, scenario file, optional flags
     * @throws IOException if either input cannot be read
     * @throws InterruptedException if interrupted during concurrent replay
     * @throws NullPointerException if {@code args} is null
     */
    public static void main(String[] args) throws Exception {
        List<String> positional = new ArrayList<>();
        boolean verbose = false;
        boolean sequential = false;
        for (String a : args) {
            if (a.equals("--verbose")) verbose = true;
            else if (a.equals("--sequential")) sequential = true;
            else positional.add(a);
        }
        if (positional.size() != 2) {
            System.err.println("usage: Main <rules-file> <scenario.csv> [--verbose] [--sequential]");
            System.exit(2);
        }
        run(Path.of(positional.get(0)), Path.of(positional.get(1)), verbose, sequential);
    }

    static void run(Path rulesFile, Path scenarioFile, boolean verbose, boolean sequential)
            throws IOException, InterruptedException {
        RoadNetwork network = RoadNetwork.defaultCity();

        ParseResult parsed = PolicyParser.parse(Files.readString(rulesFile), network.nodes());
        System.out.println("SmartTraffic agent");
        System.out.println("Rules: " + parsed.rules().size() + " loaded from " + rulesFile
                + ", " + parsed.errors().size() + " problem(s)");
        for (String e : parsed.errors()) {
            System.out.println("  ! " + e);
        }

        List<Event> events = ScenarioReplayer.load(scenarioFile);
        if (events.isEmpty()) {
            System.out.println("Scenario has no events.");
            return;
        }
        System.out.println("Scenario: " + events.size() + " events from " + scenarioFile
                + (sequential ? " (sequential)" : " (one worker thread per zone: " + network.zones() + ")"));

        Instant start = events.get(0).timestamp();
        SystemGrid grid = new SystemGrid(network, start);
        EventJournal journal = new EventJournal();
        RuleEngine engine = new RuleEngine(parsed.rules(), grid, journal, ZONE);

        int workerErrors = 0;
        if (sequential) {
            ScenarioReplayer.replaySequentially(events, engine);
        } else {
            try (Agent agent = new Agent(network, engine)) {
                agent.start();
                ScenarioReplayer.replay(events, agent);
                for (String problem : agent.errors()) {
                    System.out.println("  ! worker error: " + problem);
                    workerErrors++;
                }
            }
        }

        List<EventLog> log = new ArrayList<>(journal.snapshot());
        // Within one instant the zones run in parallel, so sort for a stable, readable listing.
        log.sort(Comparator.comparing(EventLog::at).thenComparing(EventLog::ruleName)
                .thenComparing(l -> l.command().describe()));

        System.out.println();
        System.out.println("== Command log" + (verbose ? " (all)" : " (commands that changed something; --verbose shows all)") + " ==");
        for (EventLog l : log) {
            if (verbose || l.effective()) {
                System.out.println(l.format(ZONE));
            }
        }

        System.out.println();
        System.out.println("== Rule summary ==");
        Map<String, int[]> counts = new LinkedHashMap<>();
        for (Rule r : parsed.rules()) {
            counts.put(r.name(), new int[2]);
        }
        for (EventLog l : log) {
            int[] c = counts.get(l.ruleName());
            c[0]++;
            if (l.effective()) c[1]++;
        }
        System.out.printf("%-12s %8s %10s%n", "rule", "fired", "effective");
        for (Map.Entry<String, int[]> e : counts.entrySet()) {
            System.out.printf("%-12s %8d %10d%s%n", e.getKey(), e.getValue()[0], e.getValue()[1],
                    e.getValue()[0] == 0 ? "   <- never fired" : "");
        }

        System.out.println();
        System.out.println("== Final state ==");
        for (String id : network.nodes()) {
            System.out.println(grid.intersection(id));
        }
        System.out.println();
        System.out.println("Limits: green time is always kept within " + Intersection.MIN_GREEN + "-"
                + Intersection.MAX_GREEN + "s by Intersection.");
        if (workerErrors > 0) {
            System.out.println(workerErrors + " event(s) could not be handled - see 'worker error' lines above.");
            System.exit(1);
        }
    }
}
