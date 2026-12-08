import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.ufu.facom.ereno.api.RunManager;
import br.ufu.facom.ereno.api.RunPlanner;
import br.ufu.facom.ereno.api.RunSpecValidator;

/**
 * Change C end to end: a shared-schedule run with a line protection, a BCU and
 * a bus protection, and the four synchronized attack modes. Each attack row
 * must fall where its mode says, relative to the real events.
 */
public class TimedAttackTest {

    private Path tmp;
    private RunManager runs;

    @BeforeEach
    void start() throws Exception {
        tmp = Files.createTempDirectory("runs-timed");
        runs = new RunManager(tmp, Paths.get("").toAbsolutePath(),
                new RunPlanner(RunsApiTest.ELECTRICAL), RunManager.defaultChildCommand(), 1);
    }

    @AfterEach
    void stop() throws Exception {
        runs.shutdown();
        try (Stream<Path> w = Files.walk(tmp)) {
            w.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
    }

    private static JsonObject iedWithRole(int n, String role) {
        JsonObject ied = MultiIedRunTest.ied(n);
        ied.add("reaction", JsonParser.parseString("{\"role\":\"" + role + "\"}"));
        return ied;
    }

    private static JsonObject timed(String template, String timing, String target) {
        JsonObject a = MultiIedRunTest.attackOn(template, target);
        a.getAsJsonObject("config").add("timing", JsonParser.parseString(timing));
        return a;
    }

    static JsonObject timedSpec() {
        JsonObject spec = RunsApiTest.validSpec("timed");
        spec.remove("setupIED");
        spec.remove("gooseFlow");
        JsonObject benign = spec.getAsJsonObject("benign");
        benign.addProperty("numberOfMessages", 1500);
        benign.addProperty("eventSchedule", "shared");
        benign.addProperty("clearingAnchor", "per-end");
        benign.add("substation", JsonParser.parseString("{\"breakerFailureProbability\":[0.3]}"));
        JsonArray ieds = new JsonArray();
        ieds.add(iedWithRole(1, "line-primary"));
        ieds.add(iedWithRole(2, "bcu"));
        ieds.add(iedWithRole(3, "bus"));
        spec.add("ieds", ieds);
        JsonObject structure = spec.getAsJsonObject("datasetStructure");
        structure.addProperty("messagesPerSegment", 100);
        structure.addProperty("benignMessagesPerSegment", 1500);
        JsonArray attacks = new JsonArray();
        attacks.add(timed("uc03_masquerade_fault", "{\"mode\":\"during-fault\",\"burst\":true}", "IED01"));
        attacks.add(timed("uc03_masquerade_fault", "{\"mode\":\"outside-fault\"}", "IED02"));
        attacks.add(timed("uc04_masquerade_normal", "{\"mode\":\"reclose\"}", "IED02"));
        attacks.add(timed("uc04_masquerade_normal", "{\"mode\":\"lockout\"}", "IED03"));
        spec.add("attacks", attacks);
        return spec;
    }

    @Test
    void validatorChecksTiming() {
        assertEquals(Set.of(), MultiIedRunTest.errorFields(timedSpec()));

        JsonObject spec = timedSpec();
        JsonObject first = spec.getAsJsonArray("attacks").get(0).getAsJsonObject().getAsJsonObject("config");
        first.add("timing", JsonParser.parseString("{\"mode\":\"reclose\",\"burst\":\"yes\",\"marginMs\":-1}"));
        Set<String> fields = MultiIedRunTest.errorFields(spec);
        assertTrue(fields.containsAll(List.of("attacks[0].config.timing.mode", "attacks[0].config.timing.burst",
                "attacks[0].config.timing.marginMs")), fields.toString());

        spec = timedSpec();
        spec.getAsJsonObject("benign").addProperty("eventSchedule", "independent");
        spec.getAsJsonObject("benign").remove("clearingAnchor");
        assertTrue(MultiIedRunTest.errorFields(spec).contains("attacks[0].config.timing"), "needs the shared schedule");

        spec = timedSpec();
        spec.getAsJsonArray("attacks").get(3).getAsJsonObject().add("targets", JsonParser.parseString("[\"IED02\"]"));
        assertTrue(MultiIedRunTest.errorFields(spec).contains("attacks[3].config.timing.mode"), "lockout needs a bus");

        spec = timedSpec();
        spec.getAsJsonArray("attacks").add(timed("uc01_random_replay", "{\"mode\":\"during-fault\"}", "IED01"));
        assertTrue(MultiIedRunTest.errorFields(spec).contains("attacks[4].config.timing"));
    }

    @Test
    void attacksLandWhereTheirModeSays() throws Exception {
        Path runDir = run(timedSpec());

        // IED01, fake fault during a real fault (with burst).
        Timeline t1 = timeline(runDir, "01_ied01");
        List<String[]> ff1 = rows(runDir, "01_ied01", "fake_fault");
        Csv c1 = csv(runDir, "01_ied01");
        int firsts = 0, retransmissions = 0;
        double duringCurrent = 0;
        for (String[] r : ff1) {
            double t = c1.d(r, "t");
            if (c1.d(r, "SqNum") == 1) {
                firsts++;
                assertTrue(inside(t1.faults, t, 1e-6), "during-fault event at " + t + " outside every fault");
                duringCurrent += Math.abs(c1.d(r, "isbA"));
            } else {
                retransmissions++;
            }
            assertTrue(c1.d(r, "GooseTimestamp") >= t - 1e-6);
        }
        assertTrue(firsts > 0 && retransmissions > 0, "burst: " + firsts + " events, " + retransmissions + " repeats");

        // IED02 (BCU), fake fault outside faults and outside its own event states; no burst.
        Timeline t2 = timeline(runDir, "02_ied02");
        Csv c2 = csv(runDir, "02_ied02");
        List<String[]> ff2 = rows(runDir, "02_ied02", "fake_fault");
        assertFalse(ff2.isEmpty());
        double outsideCurrent = 0;
        for (String[] r : ff2) {
            double t = c2.d(r, "t");
            assertEquals(1.0, c2.d(r, "SqNum"), "no burst");
            assertFalse(inside(t2.faults, t, 0.1 - 1e-6), "outside-fault event at " + t + " near a fault");
            assertFalse(inside(t2.pairs(), t, 0.1 - 1e-6), "outside-fault event at " + t + " near a BCU event");
            outsideCurrent += Math.abs(c2.d(r, "isbA"));
        }
        // The rows of the during-fault attack carry real fault current.
        assertTrue(duringCurrent / firsts > 3 * outsideCurrent / ff2.size(),
                "fault current " + duringCurrent / firsts + " vs " + outsideCurrent / ff2.size());
        // IED02 (BCU), fake normal inside the reclose dead time.
        List<String[]> fn2 = rows(runDir, "02_ied02", "fake_normal");
        assertFalse(fn2.isEmpty());
        for (String[] r : fn2) {
            assertEquals(0.0, c2.d(r, "cbStatus"), "fake normal publishes the normal state");
            if (c2.d(r, "SqNum") == 1) {
                double t = c2.d(r, "t");
                assertTrue(inside(t2.pairs(), t, 1e-6), "reclose event at " + t + " outside every dead time");
            }
        }

        // IED03 (bus), fake normal during the lockout.
        Timeline t3 = timeline(runDir, "03_ied03");
        assertEquals(1, t3.changes.length % 2, "the bus latched");
        double latch = t3.changes[t3.changes.length - 1];
        Csv c3 = csv(runDir, "03_ied03");
        List<String[]> fn3 = rows(runDir, "03_ied03", "fake_normal");
        assertFalse(fn3.isEmpty());
        for (String[] r : fn3) {
            assertEquals(0.0, c3.d(r, "cbStatus"));
            assertTrue(c3.d(r, "t") >= latch - 1e-6, "lockout event before the latch");
        }    }

    // --- plumbing ------------------------------------------------------------------

    private static boolean inside(List<double[]> windows, double t, double margin) {
        for (double[] w : windows) if (t >= w[0] - margin && t <= w[1] + margin) return true;
        return false;
    }

    private static final class Timeline {
        final List<double[]> faults = new ArrayList<>();
        double[] changes;

        List<double[]> pairs() {
            List<double[]> out = new ArrayList<>();
            for (int i = 0; i + 1 < changes.length; i += 2) out.add(new double[]{changes[i], changes[i + 1]});
            return out;
        }
    }

    private static Timeline timeline(Path runDir, String folder) throws Exception {
        JsonObject step = JsonParser.parseString(Files.readString(
                runDir.resolve("steps").resolve(folder).resolve("create_attack_dataset.json"))).getAsJsonObject();
        JsonObject tl = step.getAsJsonObject("eventTimeline");
        Timeline t = new Timeline();
        for (JsonElement f : tl.getAsJsonArray("faults")) {
            JsonArray a = f.getAsJsonArray();
            t.faults.add(new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble()});
        }
        JsonArray c = tl.getAsJsonArray("statusChanges");
        t.changes = new double[c.size()];
        for (int i = 0; i < c.size(); i++) t.changes[i] = c.get(i).getAsDouble();
        return t;
    }

    private static final class Csv {
        final List<String> header;
        final List<String[]> rows = new ArrayList<>();

        Csv(List<String> lines) {
            header = List.of(lines.get(0).split(","));
            for (String l : lines.subList(1, lines.size())) rows.add(l.split(","));
        }

        double d(String[] row, String column) {
            return Double.parseDouble(row[header.indexOf(column)]);
        }
    }

    private static Csv csv(Path runDir, String folder) throws Exception {
        Path p = runDir.resolve("ieds").resolve(folder).resolve("output").resolve("dataset.csv");
        return new Csv(Files.readAllLines(p, StandardCharsets.UTF_8).stream()
                .filter(l -> !l.isBlank()).collect(Collectors.toList()));
    }

    private static List<String[]> rows(Path runDir, String folder, String classContains) throws Exception {
        Csv c = csv(runDir, folder);
        int cls = c.header.indexOf("class");
        return c.rows.stream().filter(r -> r[cls].contains(classContains)).collect(Collectors.toList());
    }

    private Path run(JsonObject json) throws Exception {
        var spec = MultiIedRunTest.parse(json);
        assertEquals(List.of(), new RunSpecValidator(RunsApiTest.ELECTRICAL).validate(spec).stream()
                .map(e -> e.field + ": " + e.message).collect(Collectors.toList()));
        RunManager.RunStatus st = runs.submit(spec);
        long deadline = System.currentTimeMillis() + 600_000;
        while (runs.get(st.id).state == RunManager.State.QUEUED || runs.get(st.id).state == RunManager.State.RUNNING) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("run timed out");
            Thread.sleep(200);
        }
        RunManager.RunStatus done = runs.get(st.id);
        assertEquals(RunManager.State.SUCCEEDED, done.state, done.error + "\n" + runs.logTail(st.id, 4000));
        return runs.runDir(st.id);
    }
}
