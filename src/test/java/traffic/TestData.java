package traffic;

import traffic.model.TelemetryRecord;

import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;

/** Shared helpers for the tests: times, readings and file locations. Depends only on the model package. */
public final class TestData {
    public static final ZoneId ZONE = ZoneId.of("Asia/Karachi");
    public static final Path RULES_FILE = Path.of("rules/traffic.rules");
    public static final Path SCENARIO_FILE = Path.of("scenarios/demo.csv");

    private TestData() { }

    /** An instant on 5 Dec 2026 at the given local (UTC+05:00) time. */
    public static Instant at(int hour, int minute, int second) {
        return OffsetDateTime.parse(String.format("2026-12-05T%02d:%02d:%02d+05:00", hour, minute, second)).toInstant();
    }

    /** An instant on 5 Dec 2026 at the given local time plus extra seconds. */
    public static Instant at(int hour, int minute) { return at(hour, minute, 0); }

    public static TelemetryRecord reading(String id, int queue, double speed, Instant t) {
        return new TelemetryRecord(id, List.of(queue), speed, false, false, false, t);
    }

    public static TelemetryRecord reading(String id, int queue, double speed, boolean emergency, boolean accident,
                                          boolean pedestrian, Instant t) {
        return new TelemetryRecord(id, List.of(queue), speed, emergency, accident, pedestrian, t);
    }
}
