package br.ufu.facom.ereno.api;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.google.gson.JsonObject;

/**
 * What a client (the ERENO UI) sends to POST /api/runs: everything needed to
 * generate one dataset, benign traffic first and the attack dataset on top.
 * Field names follow the core's action configs so the planner can copy them
 * across without renaming.
 */
public class RunSpec {

    public String name;
    /** Required: every run is reproducible from its spec. */
    public Long randomSeed;
    public Output output = new Output();
    public Benign benign = new Benign();
    /** One-IED shape (the original one): used only when {@link #ieds} is empty. */
    public SetupIED setupIED = new SetupIED();
    public GooseFlow gooseFlow = new GooseFlow();
    /**
     * The publishers of the run. Each IED is generated on its own (benign +
     * attacks in its own child JVMs, with a derived seed) and the per-IED
     * datasets are merged by GOOSE timestamp with an iedId column. Empty
     * means one IED described by the top-level setupIED/gooseFlow.
     */
    public List<Ied> ieds = new ArrayList<>();
    public DatasetStructure datasetStructure = new DatasetStructure();
    public List<Attack> attacks = new ArrayList<>();

    public static class Ied {
        public SetupIED setupIED = new SetupIED();
        public GooseFlow gooseFlow = new GooseFlow();
        /** How this IED reacts to the faults of a shared schedule; ignored when it is independent. */
        public Reaction reaction = new Reaction();
        /**
         * Which end of the line this IED's merging unit measures: "local"
         * (Samambaia, the original ERENO stream) or "remote" (Serra da Mesa,
         * the other end of the same simulated line). Absent means local and
         * leaves the generated configs unchanged. A one-IED run that needs the
         * remote end uses {@code ieds} with a single entry.
         */
        public String svSide;

        public Ied() {
        }

        public Ied(SetupIED setupIED, GooseFlow gooseFlow) {
            this.setupIED = setupIED;
            this.gooseFlow = gooseFlow;
        }
    }

    public static class Reaction {
        /** One of ReactionModel.ROLES; "legacy" reacts like the original IED. */
        public String role = "legacy";
        /** Role parameters as [min, max] (or [value]); absent keys take the role defaults. */
        public Map<String, double[]> params = new LinkedHashMap<>();
    }

    /** The IEDs this spec describes, whichever shape it uses. */
    public List<Ied> effectiveIeds() {
        if (ieds != null && !ieds.isEmpty()) return ieds;
        List<Ied> one = new ArrayList<>();
        one.add(new Ied(setupIED, gooseFlow));
        return one;
    }

    /** Validation paths of the i-th IED: "ieds[i]" or, in the one-IED shape, the top level. */
    public String iedPath(int i) {
        return ieds != null && !ieds.isEmpty() ? "ieds[" + i + "]." : "";
    }

    public static class Output {
        /** "csv" or "arff". */
        public String format = "csv";
    }

    public static class Benign {
        public Integer numberOfMessages;
        public Integer faultProbability;
        /** DECIMATED or UPSTREAM_FAITHFUL. */
        public String svStrategy = "DECIMATED";
        public Integer svSamplesPerGoose = 80;
        /** Folder name under electrical-sources/, e.g. "res10". */
        public String electricalSources = "res10";
        /**
         * "independent" (default): each IED draws its own faults, as before,
         * and the SV is the legacy stream. "shared": one fault schedule for
         * the whole substation, drawn from the run seed, drives every IED's
         * status changes and the SV, which then carries a fault only in the
         * scheduled seconds (see {@link EventSchedulePlanner}).
         */
        public String eventSchedule = "independent";
        /**
         * Which fault clearing the shared schedule anchors each IED on.
         * "shared" (default, also when absent): every local IED on the clearing
         * measured over both line ends, as before. "per-end": each IED on the
         * clearing its own merging unit shows (local end = Samambaia, remote =
         * Serra da Mesa), so a breaker is never reported open while its own SV
         * still carries fault current. Only with eventSchedule = "shared".
         */
        public String clearingAnchor;
        /**
         * How the reclose dead time and breaker closing time are drawn in the
         * shared schedule. "per-run" (default, also when absent): once for the
         * whole run, as before. "per-fault": once per fault, from a generator of
         * their own, so trips and jitters stay those of the per-run schedule and
         * only the reclose instants change. Needs eventSchedule = "shared" and a
         * substation.deadTimeMs (or closeMs) range with min < max.
         */
        public String recloseDraw;
        /** Substation parameters of the shared schedule, as [min, max]; absent keys take the defaults. */
        public Map<String, double[]> substation = new LinkedHashMap<>();
    }

    public static class SetupIED {
        public String iedName;
        public String gocbRef;
        public String datSet;
        public String minTime;
        public String maxTime;
        public String timestamp;
        public String stNum;
        public String sqNum;
    }

    public static class GooseFlow {
        public String goID;
        public String ethSrc;
        public String ethDst;
        public String ethType;
        public String gooseAppid;
        public String TPID;
        public boolean ndsCom;
        public boolean test;
        public boolean cbstatus;
    }

    public static class DatasetStructure {
        public Integer messagesPerSegment;
        public Integer benignMessagesPerSegment = 0;
        public boolean includeBenignSegment = true;
        public boolean shuffleSegments = false;
        public boolean binaryClassification = false;
    }

    public static class Attack {
        /** The full attack config, as in config/attacks/*.json (must carry attackType). */
        public JsonObject config;
        /**
         * iedName of the IEDs this attack runs on. May be empty when the run
         * has a single IED; with several IEDs at least one is required.
         */
        public List<String> targets = new ArrayList<>();
    }
}
