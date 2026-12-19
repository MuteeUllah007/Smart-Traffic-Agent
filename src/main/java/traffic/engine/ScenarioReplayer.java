package traffic.engine;

import traffic.model.TelemetryRecord;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Plays a recorded scenario (a CSV file of simulated telemetry) into the {@link Agent}.
 *
 * <p>CSV format, one event per line; blank lines, lines starting with {@code #} and the header line are ignored:
 * <pre>
 *   timestamp,intersection,lanes,speed,emergency,accident,pedestrian
 *   2026-12-05T07:02:00+05:00,A1,8|7|9,34,0,0,0       (a sensor reading; lanes are separated by |)
 *   2026-12-05T07:02:00+05:00,TICK                    (a clock tick)
 * </pre>
 * Timestamps must be non-decreasing. Within one instant, readings are played before ticks.
 *
 * <p>{@link #replay} submits all events that share a timestamp, then waits until the agent is idle before moving on. The
 * zones therefore work in parallel <i>within</i> one instant, but the instants stay in order, which makes the demo
 * outcome deterministic.
 */
public final class ScenarioReplayer {
    private ScenarioReplayer() { }

    /**
     * Reads a scenario file.
     *
     * @param csv path of the file
     * @return the events in file order
     * @throws IOException              if the file cannot be read
     * @throws IllegalArgumentException if a line is malformed (the message names the line number) or time goes backwards
     */
    public static List<Event> load(Path csv) throws IOException {
        return parse(Files.readAllLines(csv));
    }

    /**
     * Parses scenario lines.
     *
     * @param lines the CSV lines
     * @return the events in order; unmodifiable
     * @throws NullPointerException     if {@code lines} is null
     * @throws IllegalArgumentException if a line is malformed or time goes backwards
     */
    public static List<Event> parse(List<String> lines) {
        Objects.requireNonNull(lines, "lines");
        List<Event> events = new ArrayList<>();
        Instant previous = null;
        for (int i = 0; i < lines.size(); i++) {
            String line = lines.get(i).trim();
            if (line.isEmpty() || line.startsWith("#") || line.startsWith("timestamp")) {
                continue;
            }
            Event event;
            try {
                event = parseLine(line);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException("scenario line " + (i + 1) + ": " + e.getMessage(), e);
            }
            if (previous != null && event.timestamp().isBefore(previous)) {
                throw new IllegalArgumentException("scenario line " + (i + 1) + ": time goes backwards");
            }
            previous = event.timestamp();
            events.add(event);
        }
        // A tick at time T must observe every reading with time T, so within one instant readings come first.
        // (List.sort is stable, so the file order of readings, and of ticks, is kept.)
        events.sort(Comparator.comparing(Event::timestamp).thenComparing(e -> e instanceof Event.Tick ? 1 : 0));
        return List.copyOf(events);
    }

    private static Event parseLine(String line) {
        String[] f = line.split(",", -1);
        Instant at = OffsetDateTime.parse(f[0].trim()).toInstant();
        String who = f[1].trim();
        if (f.length == 2 && who.equals("TICK")) {
            return new Event.Tick(at);
        }
        if (f.length != 7) {
            throw new IllegalArgumentException("expected 7 fields, found " + f.length);
        }
        List<Integer> lanes = new ArrayList<>();
        for (String lane : f[2].trim().split("\\|")) {
            lanes.add(Integer.parseInt(lane.trim()));
        }
        return new Event.Reading(new TelemetryRecord(who, lanes, Double.parseDouble(f[3].trim()),
                flag(f[4]), flag(f[5]), flag(f[6]), at));
    }

    private static boolean flag(String s) {
        String t = s.trim();
        if (t.equals("1") || t.equalsIgnoreCase("true")) return true;
        if (t.equals("0") || t.equalsIgnoreCase("false")) return false;
        throw new IllegalArgumentException("expected 0/1 but found '" + t + "'");
    }

    /**
     * Plays events into a running agent, waiting for it to go idle after each instant.
     *
     * <p>Requires: {@code agent} is started; {@code events} are in non-decreasing time order.
     *
     * @param events the events to play
     * @param agent  the running agent
     * @throws InterruptedException if interrupted while waiting for the agent
     */
    public static void replay(List<Event> events, Agent agent) throws InterruptedException {
        int i = 0;
        while (i < events.size()) {
            Instant instant = events.get(i).timestamp();
            while (i < events.size() && events.get(i).timestamp().equals(instant)) {
                agent.submit(events.get(i));
                i++;
            }
            agent.awaitIdle();
        }
    }

    /**
     * Plays events one after another on the calling thread, with no workers (the sequential baseline).
     *
     * @param events the events to play
     * @param engine the engine to feed
     */
    public static void replaySequentially(List<Event> events, RuleEngine engine) {
        for (Event e : events) {
            if (e instanceof Event.Reading r) {
                engine.onReading(r.record());
            } else if (e instanceof Event.Tick t) {
                engine.onTick(t.at());
            }
        }
    }
}
