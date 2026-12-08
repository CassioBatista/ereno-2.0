package br.ufu.facom.ereno.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;

/**
 * Turns a validated RunSpec into the action configs the core already runs:
 * one create_benign and one create_attack_dataset, plus one attack JSON per
 * segment. Everything is written inside the run folder with absolute paths,
 * so a run never reads or writes the shared config/ or target/ trees and can
 * be replayed from its folder alone.
 *
 * With several IEDs, each IED gets its own create_benign and
 * create_attack_dataset (with only the attacks that target it) under
 * ieds/{NN}_{name}/, and a final merge_ied_datasets step joins the per-IED
 * datasets by GOOSE timestamp into output/, adding an iedId column. Each IED
 * is generated with its own seed ({@link #iedSeed}); the consistency features
 * are computed inside each IED's dataset, against that IED's previous
 * message, and are never recomputed after the merge. A run with one IED
 * keeps the original two steps and bytes.
 */
public final class RunPlanner {

    public static final class Step {
        public final String name;
        public final Path config;

        Step(String name, Path config) {
            this.name = name;
            this.config = config;
        }
    }

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private final Path electricalSourcesRoot;

    public RunPlanner(Path electricalSourcesRoot) {
        this.electricalSourcesRoot = electricalSourcesRoot.toAbsolutePath().normalize();
    }

    public List<Step> plan(RunSpec spec, Path runDir) throws IOException {
        List<RunSpec.Ied> ieds = spec.effectiveIeds();
        EventSchedulePlanner.Schedule schedule = null;
        if (EventSchedulePlanner.isShared(spec)) {
            schedule = EventSchedulePlanner.plan(spec, ieds, electricalSourcesRoot.resolve(spec.benign.electricalSources));
            write(runDir.resolve("schedule.json"), scheduleJson(spec, ieds, schedule));
        }
        if (ieds.size() == 1) return planOneIed(spec, ieds.get(0), schedule, runDir);
        return planSeveralIeds(spec, ieds, schedule, runDir);
    }

    /** O cronograma do IED i no formato de CreateBenignAction.Config.eventSchedule; null no modo legado. */
    private static JsonObject eventSchedule(EventSchedulePlanner.Schedule schedule, int i) {
        if (schedule == null) return null;
        JsonObject out = new JsonObject();
        out.add("faultSeconds", GSON.toJsonTree(schedule.faultSeconds));
        out.add("statusChanges", GSON.toJsonTree(schedule.statusChanges.get(i)));
        return out;
    }

    private static JsonObject scheduleJson(RunSpec spec, List<RunSpec.Ied> ieds, EventSchedulePlanner.Schedule schedule) {
        JsonObject root = new JsonObject();
        root.addProperty("mode", EventSchedulePlanner.SHARED);
        root.addProperty("baseSeed", spec.randomSeed);
        root.addProperty("faultProbability", spec.benign.faultProbability);
        root.addProperty("horizonSeconds", schedule.horizonSeconds);
        root.addProperty("faultInstant", "k + " + EventSchedulePlanner.FAULT_OFFSET_S + " s");
        // Só quando pedido (A3): sem clearingAnchor o schedule.json sai como antes.
        if (spec.benign.clearingAnchor != null) root.addProperty("clearingAnchor", spec.benign.clearingAnchor);
        // Só quando pedido (B): o religamento de cada falta, alinhado com faultSeconds.
        if (spec.benign.recloseDraw != null) root.addProperty("recloseDraw", spec.benign.recloseDraw);
        if (schedule.reclose != null) {
            JsonArray rec = new JsonArray();
            for (double[] r : schedule.reclose) {
                JsonObject o = new JsonObject();
                o.addProperty("deadTimeMs", Math.round(r[0] * 1e6) / 1e3);
                o.addProperty("closeMs", Math.round(r[1] * 1e6) / 1e3);
                rec.add(o);
            }
            root.add("reclose", rec);
        }
        root.addProperty("anchor", "breaker interruption at the fault clearing measured in the SV "
                + "(nominal times on breaker failure); see .claude/docs/iec61850-ied-reaction.md");
        root.add("substation", GSON.toJsonTree(schedule.substation));
        root.add("faultSeconds", GSON.toJsonTree(schedule.faultSeconds));
        root.add("breakerFailureSeconds", GSON.toJsonTree(schedule.breakerFailureSeconds));
        root.add("unclearedSources", GSON.toJsonTree(schedule.uncleared));
        JsonArray arr = new JsonArray();
        for (int i = 0; i < ieds.size(); i++) {
            JsonObject e = new JsonObject();
            e.addProperty("iedId", ieds.get(i).setupIED.iedName.trim());
            e.addProperty("role", schedule.roles.get(i));
            // Só quando pedido (A2): sem svSide o schedule.json sai como antes.
            if (ieds.get(i).svSide != null) e.addProperty("svSide", ieds.get(i).svSide);
            e.add("statusChanges", GSON.toJsonTree(schedule.statusChanges.get(i)));
            arr.add(e);
        }
        root.add("ieds", arr);
        return root;
    }

    private List<Step> planOneIed(RunSpec spec, RunSpec.Ied ied, EventSchedulePlanner.Schedule schedule,
                                  Path runDir) throws IOException {
        Path stepsDir = runDir.resolve("steps");
        Path attacksDir = stepsDir.resolve("attacks");
        Path benignDir = runDir.resolve("benign");
        Path outputDir = runDir.resolve("output");
        Files.createDirectories(attacksDir);

        List<Step> steps = new ArrayList<>();

        Path benignConfig = stepsDir.resolve("create_benign.json");
        write(benignConfig, benignAction(spec, ied, spec.randomSeed, benignDir, eventSchedule(schedule, 0)));
        steps.add(new Step("create_benign", benignConfig));

        Path attackConfig = stepsDir.resolve("create_attack_dataset.json");
        JsonObject oneIedAttack = attackAction(spec, allAttacks(spec), spec.randomSeed, benignDir, outputDir,
                outputFileName(spec), attacksDir);
        addEventTimeline(oneIedAttack, spec, allAttacks(spec), schedule, 0);
        write(attackConfig, oneIedAttack);
        steps.add(new Step("create_attack_dataset", attackConfig));

        return steps;
    }

    private List<Step> planSeveralIeds(RunSpec spec, List<RunSpec.Ied> ieds, EventSchedulePlanner.Schedule schedule,
                                       Path runDir) throws IOException {
        Path stepsDir = runDir.resolve("steps");
        String perIedFile = "dataset." + spec.output.format;
        List<Step> steps = new ArrayList<>();
        JsonArray inputs = new JsonArray();
        JsonArray summary = new JsonArray();

        for (int i = 0; i < ieds.size(); i++) {
            RunSpec.Ied ied = ieds.get(i);
            String name = ied.setupIED.iedName.trim();
            String folder = iedFolder(i, name);
            long seed = iedSeed(spec.randomSeed, i);
            Path iedDir = runDir.resolve("ieds").resolve(folder);
            Path iedSteps = stepsDir.resolve(folder);
            Path attacksDir = iedSteps.resolve("attacks");
            Path benignDir = iedDir.resolve("benign");
            Path outputDir = iedDir.resolve("output");
            Files.createDirectories(attacksDir);

            List<Integer> attacks = attacksOn(spec, name);

            Path benignConfig = iedSteps.resolve("create_benign.json");
            write(benignConfig, benignAction(spec, ied, seed, benignDir, eventSchedule(schedule, i)));
            steps.add(new Step("create_benign (" + name + ")", benignConfig));

            Path attackConfig = iedSteps.resolve("create_attack_dataset.json");
            JsonObject attackAction = attackAction(spec, attacks, seed, benignDir, outputDir, perIedFile, attacksDir);
            addEventTimeline(attackAction, spec, attacks, schedule, i);
            write(attackConfig, attackAction);
            steps.add(new Step("create_attack_dataset (" + name + ")", attackConfig));

            JsonObject in = new JsonObject();
            in.addProperty("iedId", name);
            in.addProperty("path", outputDir.resolve(perIedFile).toString());
            inputs.add(in);

            JsonObject entry = new JsonObject();
            entry.addProperty("iedId", name);
            entry.addProperty("randomSeed", seed);
            entry.addProperty("folder", "ieds/" + folder);
            JsonArray segments = new JsonArray();
            if (spec.datasetStructure.includeBenignSegment) segments.add("benign");
            for (com.google.gson.JsonElement seg : attackAction.getAsJsonArray("attackSegments")) {
                segments.add(seg.getAsJsonObject().get("name").getAsString());
            }
            entry.add("segments", segments);
            summary.add(entry);
        }

        JsonObject merge = new JsonObject();
        merge.addProperty("action", "merge_ied_datasets");
        merge.addProperty("description", "ERENO UI run: merge the per-IED datasets by GOOSE timestamp");
        merge.addProperty("format", spec.output.format);
        merge.addProperty("iedColumn", IED_COLUMN);
        merge.add("inputs", inputs);
        merge.addProperty("output", runDir.resolve("output").resolve(outputFileName(spec)).toString());
        Path mergeConfig = stepsDir.resolve("merge_ied_datasets.json");
        write(mergeConfig, merge);
        steps.add(new Step("merge_ied_datasets", mergeConfig));

        JsonObject iedsJson = new JsonObject();
        iedsJson.addProperty("baseSeed", spec.randomSeed);
        iedsJson.addProperty("seedDerivation", "IED 0 uses the base seed; IED i>0 uses "
                + "splitmix64(base + i * 0x9E3779B97F4A7C15) & (2^53 - 1)");
        iedsJson.addProperty("iedColumn", IED_COLUMN);
        iedsJson.addProperty("eventSchedule", schedule == null ? EventSchedulePlanner.INDEPENDENT
                : EventSchedulePlanner.SHARED);
        iedsJson.add("ieds", summary);
        write(runDir.resolve("ieds.json"), iedsJson);
        return steps;
    }

    /** Name of the column the merge adds; the per-IED datasets do not have it. */
    public static final String IED_COLUMN = "iedId";

    /**
     * Seed of the i-th IED. IED 0 keeps the run's seed, so its data is what a
     * one-IED run with that seed would generate; the others get a
     * splitmix64-mixed seed, kept below 2^53 so it survives any JSON number
     * round-trip and stays non-negative (it names the benign file).
     */
    public static long iedSeed(long base, int index) {
        if (index == 0) return base;
        long z = base + index * 0x9E3779B97F4A7C15L;
        z = (z ^ (z >>> 30)) * 0xBF58476D1CE4E5B9L;
        z = (z ^ (z >>> 27)) * 0x94D049BB133111EBL;
        z = z ^ (z >>> 31);
        return z & ((1L << 53) - 1);
    }

    static String iedFolder(int index, String name) {
        String s = slug(name);
        return String.format(Locale.ROOT, "%02d_%s", index + 1, s.isEmpty() ? "ied" : s);
    }

    private static List<Integer> allAttacks(RunSpec spec) {
        List<Integer> all = new ArrayList<>();
        for (int i = 0; i < spec.attacks.size(); i++) all.add(i);
        return all;
    }

    private static List<Integer> attacksOn(RunSpec spec, String iedName) {
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < spec.attacks.size(); i++) {
            List<String> targets = spec.attacks.get(i).targets;
            if (targets == null) continue;
            for (String t : targets) {
                if (t != null && t.trim().equals(iedName)) {
                    out.add(i);
                    break;
                }
            }
        }
        return out;
    }

    /** Name CreateBenignAction gives its ARFF output once the seed is set (see BenignDataManager). */
    public static String benignFileName(RunSpec spec) {
        return benignFileName(spec.randomSeed, spec);
    }

    static String benignFileName(long seed, RunSpec spec) {
        return seed + "_" + spec.benign.faultProbability + "%fault_benign_data.arff";
    }

    public static String outputFileName(RunSpec spec) {
        String base = slug(spec.name);
        if (base.isEmpty()) base = "dataset";
        return base + "." + spec.output.format;
    }

    private JsonObject benignAction(RunSpec spec, RunSpec.Ied ied, long seed, Path benignDir,
                                    JsonObject eventSchedule) {
        JsonObject root = new JsonObject();
        root.addProperty("action", "create_benign");
        root.addProperty("description", "ERENO UI run: benign traffic");

        JsonObject output = new JsonObject();
        output.addProperty("directory", benignDir.toString());
        JsonArray formats = new JsonArray();
        formats.add("arff");
        output.add("formats", formats);
        output.addProperty("enableTracking", false);
        root.add("output", output);

        JsonObject generation = new JsonObject();
        generation.addProperty("numberOfMessages", spec.benign.numberOfMessages);
        generation.addProperty("faultProbability", spec.benign.faultProbability);
        generation.addProperty("svStrategy", spec.benign.svStrategy);
        generation.addProperty("svSamplesPerGoose",
                spec.benign.svSamplesPerGoose == null ? 80 : spec.benign.svSamplesPerGoose);
        // Só quando pedido: sem svSide o step sai idêntico ao de antes.
        if (ied.svSide != null) generation.addProperty("svSide", ied.svSide);
        root.add("generation", generation);

        root.add("gooseFlow", GSON.toJsonTree(ied.gooseFlow));
        root.add("setupIED", GSON.toJsonTree(ied.setupIED));

        JsonObject sources = new JsonObject();
        sources.addProperty("directory", electricalSourcesRoot.resolve(spec.benign.electricalSources).toString());
        sources.addProperty("pattern", "SILVIO_*.out");
        root.add("electricalSources", sources);

        root.addProperty("randomSeed", seed);
        if (eventSchedule != null) root.add("eventSchedule", eventSchedule);
        return root;
    }

    private JsonObject attackAction(RunSpec spec, List<Integer> attackIndexes, long seed, Path benignDir,
                                    Path outputDir, String outputFile, Path attacksDir) throws IOException {
        JsonObject root = new JsonObject();
        root.addProperty("action", "create_attack_dataset");
        root.addProperty("description", "ERENO UI run: labelled attack dataset");

        JsonObject input = new JsonObject();
        input.addProperty("benignDataPath", benignDir.resolve(benignFileName(seed, spec)).toString());
        input.addProperty("verifyBenignData", true);
        input.addProperty("useLegacy", false);
        root.add("input", input);

        JsonObject output = new JsonObject();
        output.addProperty("directory", outputDir.toString());
        output.addProperty("filename", outputFile);
        output.addProperty("format", spec.output.format);
        output.addProperty("enableTracking", false);
        root.add("output", output);

        JsonObject structure = new JsonObject();
        structure.addProperty("messagesPerSegment", spec.datasetStructure.messagesPerSegment);
        structure.addProperty("benignMessagesPerSegment",
                spec.datasetStructure.benignMessagesPerSegment == null ? 0 : spec.datasetStructure.benignMessagesPerSegment);
        structure.addProperty("includeBenignSegment", spec.datasetStructure.includeBenignSegment);
        structure.addProperty("shuffleSegments", spec.datasetStructure.shuffleSegments);
        structure.addProperty("binaryClassification", spec.datasetStructure.binaryClassification);
        root.add("datasetStructure", structure);

        JsonArray segments = new JsonArray();
        Map<String, Integer> seen = new HashMap<>();
        for (int i : attackIndexes) {
            JsonObject cfg = spec.attacks.get(i).config.deepCopy();
            String type = cfg.get("attackType").getAsString().toLowerCase(Locale.ROOT);
            String base = AttackCatalog.ucFor(type) + "_" + type;
            int n = seen.merge(base, 1, Integer::sum);
            // The uc prefix is what labels the segment; the suffix only keeps names unique.
            String segmentName = n == 1 ? base : base + "_" + n;

            Path attackFile = attacksDir.resolve(String.format(Locale.ROOT, "%02d_%s.json", i + 1, segmentName));
            write(attackFile, cfg);

            JsonObject seg = new JsonObject();
            seg.addProperty("name", segmentName);
            seg.addProperty("enabled", true);
            seg.addProperty("attackConfig", attackFile.toString());
            segments.add(seg);
        }
        root.add("attackSegments", segments);
        root.addProperty("randomSeed", seed);
        return root;
    }

    /**
     * Mudança C: os eventos reais do IED i vão para o step de ataque só quando
     * o cronograma é compartilhado e algum ataque dele tem "timing"; fora
     * disso o step sai como antes.
     */
    private static void addEventTimeline(JsonObject attackAction, RunSpec spec, List<Integer> attackIndexes,
                                         EventSchedulePlanner.Schedule schedule, int iedIndex) {
        if (schedule == null) return;
        boolean timed = false;
        for (int a : attackIndexes) {
            JsonObject cfg = spec.attacks.get(a).config;
            if (cfg != null && cfg.has("timing")) timed = true;
        }
        if (!timed) return;
        JsonObject timeline = new JsonObject();
        timeline.add("faults", GSON.toJsonTree(schedule.faultWindows.get(iedIndex)));
        timeline.add("statusChanges", GSON.toJsonTree(schedule.statusChanges.get(iedIndex)));
        attackAction.add("eventTimeline", timeline);
    }

    static String slug(String s) {
        if (s == null) return "";
        String out = s.trim().toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", "_")
                .replaceAll("^_+|_+$", "");
        return out.length() > 60 ? out.substring(0, 60) : out;
    }

    private static void write(Path file, JsonObject json) throws IOException {
        Files.createDirectories(file.getParent());
        Files.write(file, GSON.toJson(json).getBytes(StandardCharsets.UTF_8));
    }
}
