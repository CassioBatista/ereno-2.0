import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.ufu.facom.ereno.api.EventSchedulePlanner;
import br.ufu.facom.ereno.api.RunManager;
import br.ufu.facom.ereno.api.RunPlanner;
import br.ufu.facom.ereno.api.RunSpec;
import br.ufu.facom.ereno.api.RunSpecValidator;

/**
 * Cronograma de eventos compartilhado (benign.eventSchedule = "shared"): os
 * IEDs mudam de estado nas mesmas faltas e o SV só mostra falta nelas.
 */
public class EventScheduleTest {

    private Path tmp;
    private RunManager runs;

    @BeforeEach
    void start() throws Exception {
        tmp = Files.createTempDirectory("runs-schedule");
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

    static JsonObject sharedSpec() {
        JsonObject spec = MultiIedRunTest.twoIedSpec("csv");
        spec.getAsJsonObject("benign").addProperty("eventSchedule", "shared");
        spec.getAsJsonObject("benign").addProperty("numberOfMessages", 400);
        return spec;
    }

    @Test
    void unknownModeIsRejected() {
        JsonObject spec = sharedSpec();
        spec.getAsJsonObject("benign").addProperty("eventSchedule", "together");
        assertTrue(MultiIedRunTest.errorFields(spec).contains("benign.eventSchedule"));
        assertEquals(Set.of(), MultiIedRunTest.errorFields(sharedSpec()));
    }

    static final Path RES10 = RunsApiTest.ELECTRICAL.resolve("res10");

    /** Spec compartilhado com um IED por papel, na ordem dada. */
    static RunSpec withRoles(String... roles) {
        RunSpec spec = MultiIedRunTest.parse(sharedSpec());
        spec.ieds.clear();
        for (int i = 0; i < roles.length; i++) {
            RunSpec.Ied ied = MultiIedRunTest.parse(wrap(MultiIedRunTest.ied(i + 1))).ieds.get(0);
            ied.reaction.role = roles[i];
            spec.ieds.add(ied);
        }
        spec.benign.numberOfMessages = 2000;
        spec.benign.faultProbability = 20;
        return spec;
    }

    private static JsonObject wrap(JsonObject ied) {
        JsonObject spec = new JsonObject();
        JsonArray arr = new JsonArray();
        arr.add(ied);
        spec.add("ieds", arr);
        return spec;
    }

    @Test
    void rolesReactInCausalOrderAnchoredOnTheSvClearing() throws Exception {
        RunSpec spec = withRoles("line-primary", "line-remote", "backup", "bcu", "recloser", "breaker-failure", "bus");
        spec.benign.substation.put("breakerFailureProbability", new double[]{0});
        EventSchedulePlanner.Schedule s = EventSchedulePlanner.plan(spec, spec.effectiveIeds(), RES10);
        assertTrue(s.faultSeconds.length > 20);
        assertEquals(0, s.breakerFailureSeconds.length);
        double[] primary = s.statusChanges.get(0);
        double[] remote = s.statusChanges.get(1);
        double[] backup = s.statusChanges.get(2);
        double[] bcu = s.statusChanges.get(3);
        double[] recloser = s.statusChanges.get(4);
        assertEquals(0, s.statusChanges.get(5).length, "no breaker failure, no BF trip");
        assertEquals(0, s.statusChanges.get(6).length, "no breaker failure, no bus trip");
        for (double[] c : List.of(primary, remote, backup, bcu, recloser)) {
            assertEquals(2 * s.faultSeconds.length, c.length);
        }
        for (int f = 0; f < s.faultSeconds.length; f++) {
            double t0 = s.faultSeconds[f] + 0.5;
            double trip = primary[2 * f];
            double open = bcu[2 * f];
            // res10: a falta some do SV entre k + 0,55 e k + 0,6 s, e o trip é calculado a partir disso
            assertTrue(trip >= t0 + 0.009 && trip < t0 + 0.15, "trip at " + (trip - t0));
            assertTrue(open > trip + 0.02 && open < t0 + 0.2, "open at " + (open - t0));
            assertTrue(backup[2 * f] < trip, "backup picks up before the trip");
            assertTrue(remote[2 * f] >= trip - 0.004 && remote[2 * f] < trip + 0.01);
            assertTrue(recloser[2 * f] > trip - 0.004 && recloser[2 * f] < open);
            assertTrue(primary[2 * f + 1] > open - 0.004, "trip drops after the breaker opens");
            double closed = bcu[2 * f + 1];
            assertTrue(closed > open + 0.5 && closed < open + 0.62, "reclose after dead time + closing");
            assertEquals(closed, recloser[2 * f + 1], 0.0045);
        }
    }

    @Test
    void breakerFailureTripsTheBusAndLeavesTheBreakerClosed() throws Exception {
        RunSpec spec = withRoles("line-primary", "breaker-failure", "bus", "bcu", "recloser");
        spec.benign.substation.put("breakerFailureProbability", new double[]{1});
        EventSchedulePlanner.Schedule s = EventSchedulePlanner.plan(spec, spec.effectiveIeds(), RES10);
        assertEquals(s.faultSeconds.length, s.breakerFailureSeconds.length);
        double[] primary = s.statusChanges.get(0);
        double[] bf = s.statusChanges.get(1);
        assertEquals(1, s.statusChanges.get(2).length, "the bus latches once and never resets");
        assertEquals(0, s.statusChanges.get(3).length, "the failed breaker never changes position");
        double[] recloser = s.statusChanges.get(4);
        for (int f = 0; f < s.faultSeconds.length; f++) {
            double gap = bf[2 * f] - primary[2 * f];
            assertTrue(gap > 0.135 && gap < 0.15, "BF timer of 8.5 cycles, got " + gap);
            assertTrue(recloser[2 * f + 1] < bf[2 * f] + 0.01, "breaker failure blocks the reclose");
        }
        assertTrue(s.statusChanges.get(2)[0] > bf[0]);
    }

    @Test
    void unknownRolesAndOutOfRangeParametersAreRejected() {
        JsonObject spec = sharedSpec();
        JsonObject first = spec.getAsJsonArray("ieds").get(0).getAsJsonObject();
        first.add("reaction", JsonParser.parseString("{\"role\":\"wizard\"}"));
        JsonObject second = spec.getAsJsonArray("ieds").get(1).getAsJsonObject();
        second.add("reaction", JsonParser.parseString("{\"role\":\"bcu\",\"params\":{\"debounceMs\":[9,3],\"x\":[1]}}"));
        spec.getAsJsonObject("benign").add("substation",
                JsonParser.parseString("{\"breakerFailureProbability\":[0.1,0.2],\"deadTimeMs\":[50]}"));
        Set<String> fields = MultiIedRunTest.errorFields(spec);
        assertTrue(fields.containsAll(List.of("ieds[0].reaction.role", "ieds[1].reaction.params.debounceMs",
                "ieds[1].reaction.params.x", "benign.substation.breakerFailureProbability",
                "benign.substation.deadTimeMs")), fields.toString());
    }

    @Test
    void scheduleIsDeterministicAndTheSameForEveryIed() throws Exception {
        RunSpec spec = MultiIedRunTest.parse(sharedSpec());
        EventSchedulePlanner.Schedule a = EventSchedulePlanner.plan(spec, spec.effectiveIeds(), RES10);
        EventSchedulePlanner.Schedule b = EventSchedulePlanner.plan(spec, spec.effectiveIeds(), RES10);
        assertArrayEquals(a.faultSeconds, b.faultSeconds);
        assertTrue(a.faultSeconds.length > 0);
        for (int k : a.faultSeconds) assertTrue(k >= 2 && k < a.horizonSeconds);
        assertArrayEquals(a.statusChanges.get(0), a.statusChanges.get(1), 0.0);
        assertEquals(2 * a.faultSeconds.length, a.statusChanges.get(0).length);

        spec.randomSeed = 43L;
        assertFalse(Arrays.equals(a.faultSeconds,
                EventSchedulePlanner.plan(spec, spec.effectiveIeds(), RES10).faultSeconds));
    }

    @Test
    void iedsChangeStateTogetherAndTheSvFaultsOnlyInScheduledSeconds() throws Exception {
        RunManager.RunStatus done = run(MultiIedRunTest.parse(sharedSpec()));
        Path runDir = runs.runDir(done.id);
        JsonObject schedule = JsonParser.parseString(Files.readString(runDir.resolve("schedule.json"))).getAsJsonObject();
        Set<Integer> faults = new TreeSet<>();
        for (com.google.gson.JsonElement e : schedule.getAsJsonArray("faultSeconds")) faults.add(e.getAsInt());

        Path sv1 = sidecar(runDir.resolve("ieds/01_ied01/benign"));
        Path sv2 = sidecar(runDir.resolve("ieds/02_ied02/benign"));
        assertEquals(Files.readString(sv1), Files.readString(sv2), "both IEDs subscribe the same merging unit");

        // SV: tempo sempre crescente e corrente de falta só nos segundos do cronograma.
        double last = Double.NEGATIVE_INFINITY;
        double[] peak = new double[schedule.get("horizonSeconds").getAsInt() + 10];
        for (String row : lines(sv1).subList(1, lines(sv1).size())) {
            String[] v = row.split(",");
            double t = Double.parseDouble(v[0]);
            assertTrue(t >= last, "SV time must not go back");
            last = t;
            int k = (int) Math.floor(t);
            if (k < peak.length) peak[k] = Math.max(peak[k], Math.abs(Double.parseDouble(v[1])));
        }
        int covered = (int) Math.floor(last);
        double steady = 0;
        for (int k = 0; k < covered; k++) if (!faults.contains(k)) steady = Math.max(steady, peak[k]);
        int seen = 0;
        for (int k : faults) {
            if (k >= covered) continue;
            seen++;
            assertTrue(peak[k] > 5 * steady, "second " + k + " should carry the fault: " + peak[k] + " vs " + steady);
        }
        assertTrue(seen > 0, "the GOOSE span should hold at least one scheduled fault");

        // GOOSE: os dois IEDs publicam um novo estado nos mesmos instantes, logo depois de cada falta.
        List<Double> changes1 = stateChanges(runDir.resolve("ieds/01_ied01/benign"));
        List<Double> changes2 = stateChanges(runDir.resolve("ieds/02_ied02/benign"));
        assertEquals(changes1, changes2);
        assertFalse(changes1.isEmpty());
        for (double t : changes1) {
            int k = (int) Math.floor(t);
            assertTrue(faults.contains(k), "status change at " + t + " without a fault in second " + k);
        }
    }

    // --- plumbing ------------------------------------------------------------------

    /** Instantes (campo t) em que o stNum muda no benign ARFF de um IED. */
    private static List<Double> stateChanges(Path benignDir) throws Exception {
        Path arff;
        try (Stream<Path> s = Files.list(benignDir)) {
            arff = s.filter(p -> p.toString().endsWith(".arff")).findFirst().orElseThrow();
        }
        List<String> all = lines(arff);
        List<String> attrs = all.stream().filter(l -> l.startsWith("@attribute"))
                .map(l -> l.split("\\s+")[1]).collect(Collectors.toList());
        int st = attrs.indexOf("StNum");
        int tCol = attrs.indexOf("t");
        int data = all.indexOf("@data");
        List<Double> out = new ArrayList<>();
        String prev = null;
        for (String row : all.subList(data + 1, all.size())) {
            String[] v = row.split(",");
            if (prev != null && !prev.equals(v[st])) out.add(Double.parseDouble(v[tCol]));
            prev = v[st];
        }
        return out;
    }

    private static Path sidecar(Path benignDir) throws Exception {
        try (Stream<Path> s = Files.list(benignDir)) {
            return s.filter(p -> p.toString().endsWith(".sv.csv")).findFirst().orElseThrow();
        }
    }

    private RunManager.RunStatus run(RunSpec spec) throws Exception {
        assertEquals(List.of(), new RunSpecValidator(RunsApiTest.ELECTRICAL).validate(spec).stream()
                .map(e -> e.field + ": " + e.message).collect(Collectors.toList()));
        RunManager.RunStatus st = runs.submit(spec);
        long deadline = System.currentTimeMillis() + 300_000;
        while (runs.get(st.id).state == RunManager.State.QUEUED || runs.get(st.id).state == RunManager.State.RUNNING) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("run timed out");
            Thread.sleep(200);
        }
        RunManager.RunStatus done = runs.get(st.id);
        assertEquals(RunManager.State.SUCCEEDED, done.state, done.error + "\n" + runs.logTail(st.id, 4000));
        return done;
    }

    private static List<String> lines(Path p) throws Exception {
        return Files.readAllLines(p, StandardCharsets.UTF_8).stream()
                .filter(l -> !l.isBlank()).collect(Collectors.toList());
    }
}
