package br.ufu.facom.ereno.api;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

import br.ufu.facom.ereno.attacks.uc09.creator.OrientedGrayHoleCreatorC;

/**
 * Checks a RunSpec before it is queued, so a bad field is reported to the
 * client by name instead of failing minutes later inside a child process.
 * The core still re-checks what it reads; this is the friendly front door.
 */
public final class RunSpecValidator {

    public static final class FieldError {
        public final String field;
        public final String message;

        FieldError(String field, String message) {
            this.field = field;
            this.message = message;
        }
    }

    private static final Pattern MAC = Pattern.compile("^([0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}$");
    private static final Pattern HEX = Pattern.compile("^(0x|0X)?[0-9A-Fa-f]{1,8}$");
    private static final Pattern RESOLUTION = Pattern.compile("^res\\d+$");
    private static final Set<String> FORMATS = Set.of("csv", "arff");
    private static final Set<String> SV_STRATEGIES = Set.of("DECIMATED", "UPSTREAM_FAITHFUL");
    private static final Set<String> SV_SIDES = Set.of("local", "remote");

    // Mirrors ProgrammableCreatorC (uc11).
    private static final Set<String> PROG_OPS = Set.of("set", "add", "scale", "drop", "duplicate");
    private static final Set<String> PROG_FIELDS = Set.of(
            "cbStatus", "stNum", "sqNum", "gooseTimeAllowedtoLive", "confRev", "t", "timestamp");
    private static final Set<String> PROG_TIME_FIELDS = Set.of("t", "timestamp");
    private static final Set<String> PROG_CMPS = Set.of("always", "eq", "ne", "gt", "lt", "gte", "lte");

    static final int MAX_MESSAGES = 5_000_000;
    static final int MAX_IEDS = 16;

    /** Values written as-is into dataset rows (and ARFF nominals): no separators, quotes or spaces. */
    private static final Pattern ROW_TOKEN = Pattern.compile("^[^\\s,'\"{}%]+$");
    /** IED names become the iedId column; spaces are fine (quoted in ARFF), separators are not. */
    private static final Pattern IED_NAME = Pattern.compile("^[^,'\"{}%\\p{Cntrl}]{1,40}$");

    private final Path electricalSourcesRoot;

    public RunSpecValidator(Path electricalSourcesRoot) {
        this.electricalSourcesRoot = electricalSourcesRoot;
    }

    public List<FieldError> validate(RunSpec spec) {
        List<FieldError> errors = new ArrayList<>();
        if (spec == null) {
            errors.add(new FieldError("", "Empty run spec"));
            return errors;
        }
        if (spec.randomSeed == null) {
            errors.add(new FieldError("randomSeed", "Required, so the run can be reproduced"));
        }
        if (spec.name != null && spec.name.length() > 120) {
            errors.add(new FieldError("name", "At most 120 characters"));
        }

        if (spec.output == null || spec.output.format == null || !FORMATS.contains(spec.output.format)) {
            errors.add(new FieldError("output.format", "Must be csv or arff"));
        }

        validateBenign(spec.benign, errors);
        validateIeds(spec, errors);
        validateStructure(spec.datasetStructure, errors);
        validateAttacks(spec.attacks, errors);
        validateTargets(spec, errors);
        validateReactions(spec, errors);
        validateTiming(spec, errors);
        return errors;
    }

    /** Modos de "timing" (mudança C) de cada tipo de ataque que o aceita. */
    static final Map<String, Set<String>> TIMING_MODES = Map.of(
            "masquerade_fault", Set.of("during-fault", "outside-fault"),
            "masquerade_normal", Set.of("reclose", "lockout"));

    /** Mudança C: ataques sincronizados com os eventos reais do cronograma compartilhado. */
    private static void validateTiming(RunSpec spec, List<FieldError> errors) {
        if (spec.attacks == null) return;
        for (int i = 0; i < spec.attacks.size(); i++) {
            RunSpec.Attack a = spec.attacks.get(i);
            if (a == null || a.config == null || !a.config.has("timing")) continue;
            String p = "attacks[" + i + "].config.timing";
            String type = stringOrNull(a.config, "attackType");
            Set<String> modes = type == null ? null : TIMING_MODES.get(type.toLowerCase(java.util.Locale.ROOT));
            if (modes == null) {
                errors.add(new FieldError(p, "Only masquerade_fault and masquerade_normal accept timing"));
                continue;
            }
            if (!EventSchedulePlanner.isShared(spec)) {
                errors.add(new FieldError(p, "timing needs benign.eventSchedule = shared"));
            }
            if (!a.config.get("timing").isJsonObject()) {
                errors.add(new FieldError(p, "Must be an object"));
                continue;
            }
            JsonObject t = a.config.getAsJsonObject("timing");
            String mode = stringOrNull(t, "mode");
            if (mode == null || !modes.contains(mode)) {
                errors.add(new FieldError(p + ".mode", "Must be one of " + new java.util.TreeSet<>(modes)));
            }
            if (t.has("burst") && !(t.get("burst").isJsonPrimitive() && t.get("burst").getAsJsonPrimitive().isBoolean())) {
                errors.add(new FieldError(p + ".burst", "Must be true or false"));
            }
            if (t.has("marginMs") && (!isNumber(t.get("marginMs")) || t.get("marginMs").getAsDouble() < 0)) {
                errors.add(new FieldError(p + ".marginMs", "Must be a number >= 0"));
            }
            if ("lockout".equals(mode) && !targetsHaveRole(spec, a, "bus")) {
                // Só a proteção de barra trava o estado (depois de uma falha de disjuntor).
                errors.add(new FieldError(p + ".mode", "lockout needs a target IED with the bus role"));
            }
        }
    }

    private static boolean targetsHaveRole(RunSpec spec, RunSpec.Attack attack, String role) {
        List<RunSpec.Ied> ieds = spec.effectiveIeds();
        for (RunSpec.Ied ied : ieds) {
            if (ied == null || ied.reaction == null || !role.equals(ied.reaction.role)) continue;
            if (ieds.size() == 1) return true;
            if (attack.targets == null || ied.setupIED == null || ied.setupIED.iedName == null) continue;
            for (String t : attack.targets) {
                if (t != null && t.trim().equals(ied.setupIED.iedName.trim())) return true;
            }
        }
        return false;
    }

    /** Papéis e parâmetros do cronograma compartilhado; só valem com eventSchedule = shared. */
    private static void validateReactions(RunSpec spec, List<FieldError> errors) {
        if (spec.benign == null || !EventSchedulePlanner.isShared(spec)) return;
        params(errors, "benign.substation", ReactionModel.SUBSTATION, spec.benign.substation);
        List<RunSpec.Ied> ieds = spec.effectiveIeds();
        for (int i = 0; i < ieds.size(); i++) {
            RunSpec.Ied ied = ieds.get(i);
            if (ied == null || ied.reaction == null) continue;
            String p = spec.iedPath(i) + "reaction.";
            ReactionModel.Role role = ied.reaction.role == null ? null : ReactionModel.role(ied.reaction.role);
            if (role == null) {
                errors.add(new FieldError(p + "role", "Unknown role"));
                continue;
            }
            params(errors, p + "params", role.params, ied.reaction.params);
        }
    }

    /** Se o parâmetro da subestação, com os defaults, sorteia algo (min < max). */
    private static boolean varies(Map<String, double[]> given, String key) {
        double[] v = given == null ? null : given.get(key);
        if (v == null || v.length < 1) v = ReactionModel.substationParam(key).defaults;
        return v.length == 2 && v[0] < v[1];
    }

    private static void params(List<FieldError> errors, String path, List<ReactionModel.Param> defs,
                               Map<String, double[]> given) {
        if (given == null) return;
        for (Map.Entry<String, double[]> e : given.entrySet()) {
            String field = path + "." + e.getKey();
            ReactionModel.Param def = null;
            for (ReactionModel.Param d : defs) if (d.key.equals(e.getKey())) def = d;
            double[] v = e.getValue();
            if (def == null) {
                errors.add(new FieldError(field, "Unknown parameter"));
            } else if (v == null || v.length < 1 || v.length > 2 || (!def.range && v.length != 1 && v[0] != v[1])) {
                errors.add(new FieldError(field, def.range ? "Must be [min, max] or [value]" : "Must be [value]"));
            } else {
                double lo = v[0];
                double hi = v.length == 2 ? v[1] : v[0];
                if (Double.isNaN(lo) || Double.isNaN(hi) || lo < def.lower || hi > def.upper || lo > hi) {
                    errors.add(new FieldError(field, "Must stay within " + fmt(def.lower) + "-" + fmt(def.upper)
                            + " " + def.unit + ", with min <= max"));
                }
            }
        }
    }

    private static String fmt(double d) {
        return d == Math.rint(d) ? String.valueOf((long) d) : String.valueOf(d);
    }

    private static void validateIeds(RunSpec spec, List<FieldError> errors) {
        if (spec.ieds != null && spec.ieds.size() > MAX_IEDS) {
            errors.add(new FieldError("ieds", "At most " + MAX_IEDS + " IEDs"));
            return;
        }
        List<RunSpec.Ied> ieds = spec.effectiveIeds();
        for (int i = 0; i < ieds.size(); i++) {
            RunSpec.Ied ied = ieds.get(i);
            String p = spec.iedPath(i);
            if (ied == null) {
                errors.add(new FieldError("ieds[" + i + "]", "Required"));
                continue;
            }
            validateSetupIED(ied.setupIED, p, errors);
            validateGooseFlow(ied.gooseFlow, p, errors);
            if (ied.svSide != null && !SV_SIDES.contains(ied.svSide)) {
                errors.add(new FieldError(p + "svSide", "Must be local or remote"));
            }
        }
        if (ieds.size() > 1) validateDistinctIdentities(ieds, errors);
    }

    /**
     * A subscriber tells GOOSE streams apart by APPID, destination MAC and
     * gocbRef, and each IED has its own source MAC: with several IEDs, none of
     * these may repeat.
     */
    private static void validateDistinctIdentities(List<RunSpec.Ied> ieds, List<FieldError> errors) {
        Map<String, Integer> names = new LinkedHashMap<>();
        Map<String, Integer> gocbRefs = new LinkedHashMap<>();
        Map<String, Integer> goIds = new LinkedHashMap<>();
        Map<String, Integer> appIds = new LinkedHashMap<>();
        Map<String, Integer> dsts = new LinkedHashMap<>();
        Map<String, Integer> srcs = new LinkedHashMap<>();
        for (int i = 0; i < ieds.size(); i++) {
            RunSpec.Ied ied = ieds.get(i);
            if (ied == null) continue;
            String p = "ieds[" + i + "].";
            RunSpec.SetupIED s = ied.setupIED;
            RunSpec.GooseFlow g = ied.gooseFlow;
            if (s != null) {
                distinct(errors, names, i, p + "setupIED.iedName",
                        s.iedName == null ? null : s.iedName.trim().toLowerCase(), ieds, "IED name");
                distinct(errors, gocbRefs, i, p + "setupIED.gocbRef",
                        s.gocbRef == null ? null : s.gocbRef.trim(), ieds, "gocbRef");
            }
            if (g != null) {
                distinct(errors, goIds, i, p + "gooseFlow.goID", g.goID == null ? null : g.goID.trim(), ieds, "goID");
                distinct(errors, appIds, i, p + "gooseFlow.gooseAppid", hexKey(g.gooseAppid), ieds, "APPID");
                distinct(errors, dsts, i, p + "gooseFlow.ethDst", macKey(g.ethDst), ieds, "destination MAC");
                distinct(errors, srcs, i, p + "gooseFlow.ethSrc", macKey(g.ethSrc), ieds, "source MAC");
            }
        }
    }

    private static void distinct(List<FieldError> errors, Map<String, Integer> seen, int index, String field,
                                 String key, List<RunSpec.Ied> ieds, String what) {
        if (key == null || key.isEmpty()) return;
        Integer first = seen.putIfAbsent(key, index);
        if (first != null) {
            errors.add(new FieldError(field, "Same " + what + " as " + iedLabel(ieds, first)
                    + "; every IED needs its own"));
        }
    }

    private static String iedLabel(List<RunSpec.Ied> ieds, int i) {
        RunSpec.Ied ied = ieds.get(i);
        String name = ied != null && ied.setupIED != null ? ied.setupIED.iedName : null;
        return name == null || name.isBlank() ? "IED #" + (i + 1) : name.trim();
    }

    private static String hexKey(String v) {
        if (v == null || !HEX.matcher(v.trim()).matches()) return null;
        return Long.toString(Long.parseLong(v.trim().replaceFirst("^(0x|0X)", ""), 16));
    }

    private static String macKey(String v) {
        if (v == null || !MAC.matcher(v.trim()).matches()) return null;
        return v.trim().toLowerCase().replace('-', ':');
    }

    /** Every attack runs on IEDs of this run; with several IEDs each attack names at least one. */
    private static void validateTargets(RunSpec spec, List<FieldError> errors) {
        if (spec.attacks == null) return;
        List<RunSpec.Ied> ieds = spec.effectiveIeds();
        Set<String> known = new HashSet<>();
        for (RunSpec.Ied ied : ieds) {
            if (ied != null && ied.setupIED != null && ied.setupIED.iedName != null) {
                known.add(ied.setupIED.iedName.trim());
            }
        }
        Set<String> targeted = new HashSet<>();
        for (int i = 0; i < spec.attacks.size(); i++) {
            RunSpec.Attack a = spec.attacks.get(i);
            if (a == null) continue;
            String field = "attacks[" + i + "].targets";
            List<String> targets = a.targets == null ? List.of() : a.targets;
            if (targets.isEmpty()) {
                if (ieds.size() > 1) errors.add(new FieldError(field, "Choose at least one IED to attack"));
                else targeted.addAll(known);
                continue;
            }
            Set<String> seen = new HashSet<>();
            for (String t : targets) {
                String name = t == null ? "" : t.trim();
                if (!known.contains(name)) {
                    errors.add(new FieldError(field, "Unknown IED: " + name));
                } else if (!seen.add(name)) {
                    errors.add(new FieldError(field, "IED listed twice: " + name));
                }
            }
            targeted.addAll(seen);
        }
        boolean benign = spec.datasetStructure == null || spec.datasetStructure.includeBenignSegment;
        if (!benign && ieds.size() > 1) {
            for (int i = 0; i < ieds.size(); i++) {
                RunSpec.Ied ied = ieds.get(i);
                String name = ied != null && ied.setupIED != null && ied.setupIED.iedName != null
                        ? ied.setupIED.iedName.trim() : null;
                if (name != null && !targeted.contains(name)) {
                    errors.add(new FieldError("ieds[" + i + "]", name
                            + " is not attacked and the benign segment is off, so it would generate nothing"));
                }
            }
        }
    }

    private void validateBenign(RunSpec.Benign b, List<FieldError> errors) {
        if (b == null) {
            errors.add(new FieldError("benign", "Required"));
            return;
        }
        intRange(errors, "benign.numberOfMessages", b.numberOfMessages, 1, MAX_MESSAGES);
        intRange(errors, "benign.faultProbability", b.faultProbability, 0, 100);
        if (b.svStrategy == null || !SV_STRATEGIES.contains(b.svStrategy)) {
            errors.add(new FieldError("benign.svStrategy", "Must be DECIMATED or UPSTREAM_FAITHFUL"));
        }
        if ("DECIMATED".equals(b.svStrategy)) {
            intRange(errors, "benign.svSamplesPerGoose", b.svSamplesPerGoose, 80, 4763);
        }
        if (b.eventSchedule != null && !EventSchedulePlanner.MODES.contains(b.eventSchedule)) {
            errors.add(new FieldError("benign.eventSchedule", "Must be independent or shared"));
        }
        if (b.clearingAnchor != null) {
            if (!EventSchedulePlanner.ANCHORS.contains(b.clearingAnchor)) {
                errors.add(new FieldError("benign.clearingAnchor", "Must be shared or per-end"));
            } else if (EventSchedulePlanner.PER_END.equals(b.clearingAnchor)
                    && !EventSchedulePlanner.SHARED.equals(b.eventSchedule)) {
                // Sem cronograma compartilhado não há âncora: aceitar seria um no-op silencioso.
                errors.add(new FieldError("benign.clearingAnchor", "per-end needs eventSchedule = shared"));
            }
        }
        if (b.recloseDraw != null) {
            if (!EventSchedulePlanner.RECLOSE_DRAWS.contains(b.recloseDraw)) {
                errors.add(new FieldError("benign.recloseDraw", "Must be per-run or per-fault"));
            } else if (EventSchedulePlanner.PER_FAULT.equals(b.recloseDraw)) {
                if (!EventSchedulePlanner.SHARED.equals(b.eventSchedule)) {
                    errors.add(new FieldError("benign.recloseDraw", "per-fault needs eventSchedule = shared"));
                } else if (!varies(b.substation, "deadTimeMs") && !varies(b.substation, "closeMs")) {
                    // Com intervalo degenerado (o padrão é 500-500 ms) o sorteio por falta não muda nada.
                    errors.add(new FieldError("benign.recloseDraw",
                            "per-fault needs a substation.deadTimeMs or closeMs range with min < max"));
                }
            }
        }
        if (b.electricalSources == null || !RESOLUTION.matcher(b.electricalSources).matches()) {
            errors.add(new FieldError("benign.electricalSources", "Must be a folder name like res10"));
        } else if (!Files.isDirectory(electricalSourcesRoot.resolve(b.electricalSources))) {
            errors.add(new FieldError("benign.electricalSources",
                    "No folder electrical-sources/" + b.electricalSources));
        }
    }

    private static void validateSetupIED(RunSpec.SetupIED s, String p, List<FieldError> errors) {
        if (s == null) {
            errors.add(new FieldError(p + "setupIED", "Required"));
            return;
        }
        pattern(errors, p + "setupIED.iedName", s.iedName, IED_NAME,
                "At most 40 characters, without commas, quotes, braces or %");
        token(errors, p + "setupIED.gocbRef", s.gocbRef);
        token(errors, p + "setupIED.datSet", s.datSet);
        Double min = number(errors, p + "setupIED.minTime", s.minTime);
        Double max = number(errors, p + "setupIED.maxTime", s.maxTime);
        if (min != null && max != null && min > max) {
            errors.add(new FieldError(p + "setupIED.maxTime", "Must be >= minTime"));
        }
        number(errors, p + "setupIED.timestamp", s.timestamp);
        number(errors, p + "setupIED.stNum", s.stNum);
        number(errors, p + "setupIED.sqNum", s.sqNum);
    }

    private static void validateGooseFlow(RunSpec.GooseFlow g, String p, List<FieldError> errors) {
        if (g == null) {
            errors.add(new FieldError(p + "gooseFlow", "Required"));
            return;
        }
        token(errors, p + "gooseFlow.goID", g.goID);
        pattern(errors, p + "gooseFlow.ethSrc", g.ethSrc, MAC, "Must be a MAC address like 01:0c:cd:01:2f:80");
        pattern(errors, p + "gooseFlow.ethDst", g.ethDst, MAC, "Must be a MAC address like 01:0c:cd:01:2f:81");
        pattern(errors, p + "gooseFlow.ethType", g.ethType, HEX, "Must be hexadecimal, e.g. 0x88B8");
        pattern(errors, p + "gooseFlow.gooseAppid", g.gooseAppid, HEX, "Must be hexadecimal, e.g. 0x00003001");
        pattern(errors, p + "gooseFlow.TPID", g.TPID, HEX, "Must be hexadecimal, e.g. 0x8100");
    }

    private static void validateStructure(RunSpec.DatasetStructure d, List<FieldError> errors) {
        if (d == null) {
            errors.add(new FieldError("datasetStructure", "Required"));
            return;
        }
        intRange(errors, "datasetStructure.messagesPerSegment", d.messagesPerSegment, 1, MAX_MESSAGES);
        if (d.benignMessagesPerSegment != null) {
            intRange(errors, "datasetStructure.benignMessagesPerSegment", d.benignMessagesPerSegment, 0, MAX_MESSAGES);
        }
    }

    private static void validateAttacks(List<RunSpec.Attack> attacks, List<FieldError> errors) {
        if (attacks == null || attacks.isEmpty()) {
            errors.add(new FieldError("attacks", "Add at least one attack"));
            return;
        }
        for (int i = 0; i < attacks.size(); i++) {
            String base = "attacks[" + i + "]";
            RunSpec.Attack a = attacks.get(i);
            if (a == null || a.config == null) {
                errors.add(new FieldError(base + ".config", "Required"));
                continue;
            }
            JsonObject cfg = a.config;
            String type = stringOrNull(cfg, "attackType");
            if (type == null) {
                errors.add(new FieldError(base + ".config.attackType", "Required"));
                continue;
            }
            if (AttackCatalog.ucFor(type) == null) {
                errors.add(new FieldError(base + ".config.attackType", "Unknown attack type: " + type));
                continue;
            }
            checkRanges(cfg, base + ".config", errors);
            if ("programmable".equalsIgnoreCase(type)) {
                validateProgrammable(cfg, base + ".config", errors);
            }
            if ("oriented_grayhole".equalsIgnoreCase(type) || "oriented_greyhole".equalsIgnoreCase(type)) {
                validateOrientedGrayhole(cfg, base + ".config", errors);
            }
        }
    }

    /** Every {min, max} pair anywhere in the attack config must satisfy min <= max. */
    private static void checkRanges(JsonObject obj, String path, List<FieldError> errors) {
        if (obj.has("min") && obj.has("max") && isNumber(obj.get("min")) && isNumber(obj.get("max"))) {
            if (obj.get("min").getAsDouble() > obj.get("max").getAsDouble()) {
                errors.add(new FieldError(path + ".max", "Must be >= min"));
            }
        }
        for (Map.Entry<String, JsonElement> e : obj.entrySet()) {
            String childPath = path + "." + e.getKey();
            JsonElement v = e.getValue();
            if (v.isJsonObject()) {
                checkRanges(v.getAsJsonObject(), childPath, errors);
            } else if (isNumber(v) && e.getKey().toLowerCase().endsWith("prob") && v.getAsDouble() < 0) {
                errors.add(new FieldError(childPath, "Must be >= 0"));
            }
        }
    }

    private static void validateOrientedGrayhole(JsonObject cfg, String path, List<FieldError> errors) {
        String approach = stringOrNull(cfg, "approach");
        if (approach != null) {
            try {
                OrientedGrayHoleCreatorC.parseApproach(approach);
            } catch (IllegalArgumentException e) {
                errors.add(new FieldError(path + ".approach",
                        "Must be RANDOMIC_MESSAGE, RANDOMIC_BURST or DETERMINISTIC_BURST"));
            }
        }
        if (cfg.has("discardProb") && isNumber(cfg.get("discardProb"))) {
            double p = cfg.get("discardProb").getAsDouble();
            if (p < 0 || p > 100) {
                errors.add(new FieldError(path + ".discardProb", "Must be in [0, 1] (or a percentage up to 100)"));
            }
        }
        if (cfg.has("burstLen") && cfg.get("burstLen").isJsonObject()) {
            JsonObject b = cfg.getAsJsonObject("burstLen");
            if (b.has("min") && isNumber(b.get("min")) && b.get("min").getAsDouble() < 1) {
                errors.add(new FieldError(path + ".burstLen.min", "Must be >= 1"));
            }
        }
    }

    private static void validateProgrammable(JsonObject cfg, String path, List<FieldError> errors) {
        if (!cfg.has("rules") || !cfg.get("rules").isJsonObject() || cfg.getAsJsonObject("rules").size() == 0) {
            errors.add(new FieldError(path + ".rules", "Must be an object of rule slots, e.g. {\"r0\": {...}}"));
            return;
        }
        for (Map.Entry<String, JsonElement> slot : cfg.getAsJsonObject("rules").entrySet()) {
            String rp = path + ".rules." + slot.getKey();
            if (!slot.getValue().isJsonObject()) {
                errors.add(new FieldError(rp, "Must be an object"));
                continue;
            }
            JsonObject rule = slot.getValue().getAsJsonObject();
            String op = stringOrNull(rule, "op");
            if (op == null || !PROG_OPS.contains(op)) {
                errors.add(new FieldError(rp + ".op", "Must be one of " + sorted(PROG_OPS)));
                continue;
            }
            if (rule.has("fraction")) {
                if (!isNumber(rule.get("fraction"))
                        || rule.get("fraction").getAsDouble() < 0 || rule.get("fraction").getAsDouble() > 1) {
                    errors.add(new FieldError(rp + ".fraction", "Must be a number in [0, 1]"));
                }
            }
            boolean mutation = op.equals("set") || op.equals("add") || op.equals("scale");
            if (mutation) {
                String field = stringOrNull(rule, "field");
                if (field == null || !PROG_FIELDS.contains(field)) {
                    errors.add(new FieldError(rp + ".field", "Must be one of " + sorted(PROG_FIELDS)));
                } else if (PROG_TIME_FIELDS.contains(field) && !op.equals("add")) {
                    errors.add(new FieldError(rp + ".op", "Time fields (t, timestamp) only accept add"));
                }
                if (!rule.has("value") || !isNumber(rule.get("value"))) {
                    errors.add(new FieldError(rp + ".value", "Must be a number"));
                }
            }
            if (op.equals("duplicate")) {
                if (!rule.has("value") || !isNumber(rule.get("value"))
                        || rule.get("value").getAsDouble() < 1 || rule.get("value").getAsDouble() > 10) {
                    errors.add(new FieldError(rp + ".value", "Extra copies must be between 1 and 10"));
                }
            }
            if (rule.has("when")) {
                if (!rule.get("when").isJsonObject()) {
                    errors.add(new FieldError(rp + ".when", "Must be an object {field, cmp, value}"));
                    continue;
                }
                JsonObject when = rule.getAsJsonObject("when");
                String cmp = stringOrNull(when, "cmp");
                if (cmp == null) cmp = "always";
                if (!PROG_CMPS.contains(cmp)) {
                    errors.add(new FieldError(rp + ".when.cmp", "Must be one of " + sorted(PROG_CMPS)));
                } else if (!cmp.equals("always")) {
                    String wf = stringOrNull(when, "field");
                    if (wf == null || !PROG_FIELDS.contains(wf)) {
                        errors.add(new FieldError(rp + ".when.field", "Must be one of " + sorted(PROG_FIELDS)));
                    }
                    if (!when.has("value") || !isNumber(when.get("value"))) {
                        errors.add(new FieldError(rp + ".when.value", "Must be a number"));
                    }
                }
            }
        }
    }

    // --- helpers -------------------------------------------------------------

    private static void intRange(List<FieldError> errors, String field, Integer v, int min, int max) {
        if (v == null) {
            errors.add(new FieldError(field, "Required"));
        } else if (v < min || v > max) {
            errors.add(new FieldError(field, "Must be between " + min + " and " + max));
        }
    }

    private static Double number(List<FieldError> errors, String field, String v) {
        if (v == null || v.trim().isEmpty()) {
            errors.add(new FieldError(field, "Required"));
            return null;
        }
        try {
            return Double.parseDouble(v.trim());
        } catch (NumberFormatException e) {
            errors.add(new FieldError(field, "Must be a number"));
            return null;
        }
    }

    /** Required, and safe to write into a dataset row: no spaces, commas, quotes, braces or %. */
    private static void token(List<FieldError> errors, String field, String v) {
        pattern(errors, field, v, ROW_TOKEN, "No spaces, commas, quotes, braces or %");
    }

    private static void pattern(List<FieldError> errors, String field, String v, Pattern p, String message) {
        if (v == null || v.trim().isEmpty()) {
            errors.add(new FieldError(field, "Required"));
        } else if (!p.matcher(v.trim()).matches()) {
            errors.add(new FieldError(field, message));
        }
    }

    private static boolean isNumber(JsonElement e) {
        return e != null && e.isJsonPrimitive() && ((JsonPrimitive) e).isNumber();
    }

    private static String stringOrNull(JsonObject o, String key) {
        if (!o.has(key) || !o.get(key).isJsonPrimitive()) return null;
        return o.get(key).getAsString();
    }

    private static String sorted(Set<String> s) {
        String[] a = s.toArray(new String[0]);
        Arrays.sort(a);
        return String.join(", ", a);
    }

    /** Convenience for HTTP responses: {"errors": [{field, message}, ...]}. */
    public static Map<String, Object> toBody(List<FieldError> errors) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", "Invalid run spec");
        body.put("errors", errors);
        return body;
    }
}
