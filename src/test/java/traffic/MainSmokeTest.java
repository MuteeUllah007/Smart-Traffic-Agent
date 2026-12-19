package traffic;

import org.junit.jupiter.api.Test;
import traffic.engine.Main;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;

/** End-to-end: the demo program loads the shipped rules, runs the shipped scenario and every rule fires at least once. */
class MainSmokeTest {

    private static String run(String... args) throws Exception {
        PrintStream original = System.out;
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        System.setOut(new PrintStream(bytes, true, StandardCharsets.UTF_8));
        try {
            Main.main(args);
        } finally {
            System.setOut(original);
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }

    @Test
    void demoRunsAndEveryRuleFires() throws Exception {
        String out = run(TestData.RULES_FILE.toString(), TestData.SCENARIO_FILE.toString());
        assertTrue(out.contains("Rules: 11 loaded"), out);
        assertTrue(out.contains("0 problem(s)"), out);
        assertFalse(out.contains("never fired"), "every rule should fire in the demo scenario:\n" + out);
        assertFalse(out.contains("worker error"), out);
        assertTrue(out.contains("== Final state =="));
    }

    @Test
    void sequentialModeGivesTheSameRuleSummary() throws Exception {
        String concurrent = run(TestData.RULES_FILE.toString(), TestData.SCENARIO_FILE.toString());
        String sequential = run(TestData.RULES_FILE.toString(), TestData.SCENARIO_FILE.toString(), "--sequential");
        assertEquals(section(concurrent), section(sequential));
    }

    private static String section(String out) {
        int from = out.indexOf("== Command log");
        return out.substring(out.indexOf('\n', from));
    }

    @Test
    void brokenRulesFileIsReportedAndTheValidRulesStillRun() throws Exception {
        java.nio.file.Path tmp = java.nio.file.Files.createTempFile("rules", ".rules");
        java.nio.file.Files.writeString(tmp, """
                rule Good when pedestrian(A2) then addWalkPhase(A2);
                rule Bad when queue(A1) > then extendGreen(A1, 5);
                rule Unknown when queue(Z9) > 1 then alert("x");
                """);
        String out = run(tmp.toString(), TestData.SCENARIO_FILE.toString());
        assertTrue(out.contains("Rules: 1 loaded"), out);
        assertTrue(out.contains("! line 2"), out);
        assertTrue(out.contains("Z9"), out);
        assertTrue(out.contains("Pedestrian") || out.contains("Good"), out);
    }
}
