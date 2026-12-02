import java.io.BufferedReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

import br.ufu.facom.ereno.api.RunManager;
import br.ufu.facom.ereno.api.RunPlanner;
import br.ufu.facom.ereno.api.RunSpec;
import br.ufu.facom.ereno.api.RunSpecValidator;
import weka.core.Instances;

/**
 * Runs with several IEDs: each IED is generated on its own and the datasets
 * are merged by GOOSE timestamp with an iedId column.
 */
public class MultiIedRunTest {

    private Path tmp;
    private RunManager runs;

    @BeforeEach
    void start() throws Exception {
        tmp = Files.createTempDirectory("runs-multi");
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

    // --- spec helpers --------------------------------------------------------------

    static JsonObject ied(int n) {
        String id = String.format("IED%02d", n);
        return JsonParser.parseString("{"
                + "\"setupIED\":{\"iedName\":\"" + id + "\",\"gocbRef\":\"" + id + "LD/LLN0$GO$gcb01\","
                + "  \"datSet\":\"" + id + "LD/LLN0$DS01\",\"minTime\":\"4\",\"maxTime\":\"1000\","
                + "  \"timestamp\":\"1\",\"stNum\":\"" + n + "\",\"sqNum\":\"1\"},"
                + "\"gooseFlow\":{\"goID\":\"" + id + "_GOOSE01\",\"ethSrc\":\"02:00:00:00:00:0" + n + "\","
                + "  \"ethDst\":\"01:0c:cd:01:00:0" + n + "\",\"ethType\":\"0x88B8\","
                + "  \"gooseAppid\":\"0x0000300" + n + "\",\"TPID\":\"0x8100\","
                + "  \"ndsCom\":false,\"test\":false,\"cbstatus\":false}}").getAsJsonObject();
    }

    static JsonObject attackOn(String template, String... targets) {
        JsonObject a = RunsApiTest.attack(RunsApiTest.readTemplate(template));
        JsonArray t = new JsonArray();
        for (String s : targets) t.add(s);
        a.add("targets", t);
        return a;
    }

    /** IED01 gets uc01, IED02 gets uc08. */
    static JsonObject twoIedSpec(String format) {
        JsonObject spec = RunsApiTest.validSpec("multi");
        spec.remove("setupIED");
        spec.remove("gooseFlow");
        spec.getAsJsonObject("output").addProperty("format", format);
        JsonArray ieds = new JsonArray();
        ieds.add(ied(1));
        ieds.add(ied(2));
        spec.add("ieds", ieds);
        JsonArray attacks = new JsonArray();
        attacks.add(attackOn("uc01_random_replay", "IED01"));
        attacks.add(attackOn("uc08_grayhole", "IED02"));
        spec.add("attacks", attacks);
        return spec;
    }

    static RunSpec parse(JsonObject json) {
        return new Gson().fromJson(json, RunSpec.class);
    }

    static Set<String> errorFields(JsonObject json) {
        return new RunSpecValidator(RunsApiTest.ELECTRICAL).validate(parse(json)).stream()
                .map(e -> e.field).collect(Collectors.toSet());
    }

    // --- validation ----------------------------------------------------------------

    @Test
    void validTwoIedSpecPasses() {
        assertEquals(Set.of(), errorFields(twoIedSpec("csv")));
    }

    @Test
    void repeatedIdentitiesAreRejectedOnTheLaterIed() {
        JsonObject spec = twoIedSpec("csv");
        JsonObject second = spec.getAsJsonArray("ieds").get(1).getAsJsonObject();
        JsonObject first = spec.getAsJsonArray("ieds").get(0).getAsJsonObject();
        second.add("gooseFlow", first.getAsJsonObject("gooseFlow").deepCopy());
        second.getAsJsonObject("setupIED").addProperty("gocbRef", "IED01LD/LLN0$GO$gcb01");
        // Same APPID written differently is still the same APPID.
        second.getAsJsonObject("gooseFlow").addProperty("gooseAppid", "0x3001");
        Set<String> fields = errorFields(spec);
        assertTrue(fields.containsAll(List.of(
                "ieds[1].setupIED.gocbRef", "ieds[1].gooseFlow.goID", "ieds[1].gooseFlow.gooseAppid",
                "ieds[1].gooseFlow.ethDst", "ieds[1].gooseFlow.ethSrc")), fields.toString());
        assertFalse(fields.stream().anyMatch(f -> f.startsWith("ieds[0]")), fields.toString());
    }

    @Test
    void attacksNeedKnownTargetsWhenThereAreSeveralIeds() {
        JsonObject spec = twoIedSpec("csv");
        spec.getAsJsonArray("attacks").get(0).getAsJsonObject().add("targets", new JsonArray());
        JsonArray unknown = new JsonArray();
        unknown.add("IED09");
        spec.getAsJsonArray("attacks").get(1).getAsJsonObject().add("targets", unknown);
        Set<String> fields = errorFields(spec);
        assertTrue(fields.containsAll(List.of("attacks[0].targets", "attacks[1].targets")), fields.toString());
    }

    @Test
    void anIedWithNothingToGenerateIsRejected() {
        JsonObject spec = twoIedSpec("csv");
        spec.getAsJsonObject("datasetStructure").addProperty("includeBenignSegment", false);
        spec.getAsJsonArray("attacks").get(1).getAsJsonObject().getAsJsonArray("targets").set(0,
                new com.google.gson.JsonPrimitive("IED01"));
        assertTrue(errorFields(spec).contains("ieds[1]"));
    }

    @Test
    void rowValuesMayNotCarrySeparators() {
        JsonObject spec = twoIedSpec("csv");
        spec.getAsJsonArray("ieds").get(0).getAsJsonObject().getAsJsonObject("gooseFlow")
                .addProperty("goID", "Int Lock,A");
        assertTrue(errorFields(spec).contains("ieds[0].gooseFlow.goID"));
    }

    @Test
    void firstIedKeepsTheBaseSeedAndTheOthersGetTheirOwn() {
        assertEquals(42L, RunPlanner.iedSeed(42L, 0));
        Set<Long> seeds = new HashSet<>();
        for (int i = 0; i < 16; i++) seeds.add(RunPlanner.iedSeed(42L, i));
        assertEquals(16, seeds.size());
        for (long s : seeds) assertTrue(s >= 0 && s < (1L << 53));
        assertEquals(RunPlanner.iedSeed(42L, 3), RunPlanner.iedSeed(42L, 3));
        assertNotEquals(RunPlanner.iedSeed(42L, 1), RunPlanner.iedSeed(43L, 1));
    }

    // --- generation ----------------------------------------------------------------

    @Test
    void mergesPerIedCsvByTimestampWithAnIedColumn() throws Exception {
        RunSpec spec = parse(twoIedSpec("csv"));
        RunManager.RunStatus done = run(spec);
        assertEquals(5, done.stepCount);
        Path runDir = runs.runDir(done.id);
        List<String> merged = lines(runDir.resolve(done.outputFile));

        List<String> header = Arrays.asList(merged.get(0).split(",", -1));
        assertEquals("class", header.get(header.size() - 1).trim());
        assertEquals("iedId", header.get(header.size() - 2).trim());
        int ts = header.indexOf("GooseTimestamp");
        int goId = header.indexOf("goID");
        int ied = header.size() - 2;

        Map<String, Set<String>> labelsByIed = new HashMap<>();
        double last = Double.NEGATIVE_INFINITY;
        for (String row : merged.subList(1, merged.size())) {
            String[] v = row.split(",", -1);
            String iedId = v[ied].trim();
            labelsByIed.computeIfAbsent(iedId, k -> new HashSet<>()).add(v[v.length - 1].trim());
            assertEquals(iedId + "_GOOSE01", v[goId].trim(), "goID must be the row's own IED");
            double t = Double.parseDouble(v[ts].trim());
            assertTrue(t >= last, "rows must be ordered by GooseTimestamp");
            last = t;
        }
        assertEquals(Set.of("normal", "random_replay"), labelsByIed.get("IED01"));
        assertEquals(Set.of("normal", "grayhole"), labelsByIed.get("IED02"));

        // The merge only adds the column: each IED's rows are its own dataset's rows, in order.
        for (String id : List.of("IED01", "IED02")) {
            String folder = id.equals("IED01") ? "01_ied01" : "02_ied02";
            List<String> own = lines(runDir.resolve("ieds/" + folder + "/output/dataset.csv"));
            List<String> fromMerged = new ArrayList<>();
            for (String row : merged.subList(1, merged.size())) {
                int lastComma = row.lastIndexOf(',');
                int idComma = row.lastIndexOf(',', lastComma - 1);
                if (row.substring(idComma + 1, lastComma).equals(id)) {
                    fromMerged.add(row.substring(0, idComma) + row.substring(lastComma));
                }
            }
            assertEquals(own.subList(1, own.size()), fromMerged, id);
        }

        JsonObject iedsJson = JsonParser.parseString(Files.readString(runDir.resolve("ieds.json"))).getAsJsonObject();
        assertEquals(42L, iedsJson.getAsJsonArray("ieds").get(0).getAsJsonObject().get("randomSeed").getAsLong());
        assertEquals(RunPlanner.iedSeed(42L, 1),
                iedsJson.getAsJsonArray("ieds").get(1).getAsJsonObject().get("randomSeed").getAsLong());

        // Same spec, same bytes.
        RunManager.RunStatus again = run(spec);
        assertEquals(Files.readString(runDir.resolve(done.outputFile)),
                Files.readString(runs.runDir(again.id).resolve(again.outputFile)));
    }

    @Test
    void firstIedIsWhatAOneIedRunWithTheSameSeedGenerates() throws Exception {
        RunManager.RunStatus multi = run(parse(twoIedSpec("csv")));

        JsonObject one = RunsApiTest.validSpec("one");
        one.remove("setupIED");
        one.remove("gooseFlow");
        JsonArray ieds = new JsonArray();
        ieds.add(ied(1));
        one.add("ieds", ieds);
        JsonArray attacks = new JsonArray();
        attacks.add(attackOn("uc01_random_replay", "IED01"));
        one.add("attacks", attacks);
        RunManager.RunStatus single = run(parse(one));
        assertEquals(2, single.stepCount, "one IED keeps the original two steps");

        assertEquals(Files.readString(runs.runDir(single.id).resolve(single.outputFile)),
                Files.readString(runs.runDir(multi.id).resolve("ieds/01_ied01/output/dataset.csv")));
    }

    @Test
    void mergedArffLoadsInWeka() throws Exception {
        RunManager.RunStatus done = run(parse(twoIedSpec("arff")));
        Path file = runs.runDir(done.id).resolve(done.outputFile);
        Instances data;
        try (BufferedReader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            data = new Instances(r);
        }
        assertEquals("class", data.attribute(data.numAttributes() - 1).name());
        assertEquals("iedId", data.attribute(data.numAttributes() - 2).name());
        assertTrue(data.attribute("goID").indexOfValue("IED02_GOOSE01") >= 0);
        assertTrue(data.attribute("ethDst").indexOfValue("01:0c:cd:01:00:02") >= 0);
        assertTrue(data.numInstances() > 0);
        Set<String> ieds = new HashSet<>();
        for (int i = 0; i < data.numInstances(); i++) ieds.add(data.instance(i).stringValue(data.numAttributes() - 2));
        assertEquals(Set.of("IED01", "IED02"), ieds);
    }

    // --- plumbing ------------------------------------------------------------------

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
