package traffic;

import traffic.dsl.ParseResult;
import traffic.dsl.PolicyParser;
import traffic.dsl.Rule;
import traffic.grid.RoadNetwork;
import traffic.grid.SystemGrid;

import java.io.IOException;
import java.nio.file.Files;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** Test fixtures that need the grid and the parser: a fresh city and the shipped rules. */
public final class Fixtures {
    private Fixtures() { }

    /** A fresh grid for the default city, watching since {@code start}. */
    public static SystemGrid grid(Instant start) {
        return new SystemGrid(RoadNetwork.defaultCity(), start);
    }

    /** All rules of the shipped rules file by name, in file order. Fails the test if the file has problems. */
    public static Map<String, Rule> shippedRules() throws IOException {
        ParseResult result = PolicyParser.parse(Files.readString(TestData.RULES_FILE), RoadNetwork.defaultCity().nodes());
        if (!result.ok()) {
            throw new AssertionError("rules file has problems: " + result.errors());
        }
        Map<String, Rule> byName = new LinkedHashMap<>();
        for (Rule r : result.rules()) {
            byName.put(r.name(), r);
        }
        return byName;
    }
}
