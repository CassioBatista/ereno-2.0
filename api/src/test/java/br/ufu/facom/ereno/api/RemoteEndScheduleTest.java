package br.ufu.facom.ereno.api;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.ufu.facom.ereno.util.BenignDataManager;

/**
 * A2: in the shared schedule, an IED whose merging unit measures the remote
 * end (svSide = remote) anchors its trip, fault end and reclose on the fault
 * clearing that end shows; local IEDs do not change.
 */
public class RemoteEndScheduleTest {

    private static final Path RES10 = Paths.get("electrical-sources", "res10").toAbsolutePath();

    private static List<Map<String, double[]>> params(List<String> roles) {
        List<Map<String, double[]>> out = new ArrayList<>();
        for (String r : roles) out.add(ReactionModel.resolve(ReactionModel.role(r).params, null));
        return out;
    }

    private static List<double[]> changes(List<ReactionModel.Fault> faults, List<String> roles, List<Boolean> remote) {
        Map<String, double[]> sub = ReactionModel.resolve(ReactionModel.SUBSTATION, null);
        return ReactionModel.statusChanges(faults, roles, params(roles), remote, sub, new SplittableRandom(11));
    }

    @Test
    void allLocalIsTheOldModel() {
        List<ReactionModel.Fault> faults = Arrays.asList(
                new ReactionModel.Fault(3, 0.62, 0.55, false), new ReactionModel.Fault(9, 0.60, 0.56, false));
        List<String> roles = Arrays.asList("line-primary", "line-remote", "bcu", "recloser", "backup");
        Map<String, double[]> sub = ReactionModel.resolve(ReactionModel.SUBSTATION, null);
        List<double[]> old = ReactionModel.statusChanges(faults, roles, params(roles), sub, new SplittableRandom(11));
        List<double[]> none = changes(faults, roles, Arrays.asList(false, false, false, false, false));
        for (int i = 0; i < roles.size(); i++) assertArrayEquals(old.get(i), none.get(i), roles.get(i));
    }

    @Test
    void remoteIedAnchorsOnItsOwnEnd() {
        List<ReactionModel.Fault> faults = Arrays.asList(
                new ReactionModel.Fault(3, 0.62, 0.55, false), new ReactionModel.Fault(9, 0.60, 0.56, false));
        List<String> roles = Arrays.asList("line-primary", "line-primary", "bcu", "bcu");
        List<double[]> local = changes(faults, roles, Arrays.asList(false, false, false, false));
        List<double[]> mixed = changes(faults, roles, Arrays.asList(false, true, false, true));
        // The local IEDs are untouched: the rng draws the same numbers.
        assertArrayEquals(local.get(0), mixed.get(0));
        assertArrayEquals(local.get(2), mixed.get(2));
        double[] trip = mixed.get(1);
        double[] bcu = mixed.get(3);
        assertTrue(trip[0] > 3.5 && trip[0] < 3.55, "remote trip before its own clearing: " + trip[0]);
        assertTrue(trip[2] > 9.5 && trip[2] < 9.56, "remote trip before its own clearing: " + trip[2]);
        assertTrue(trip[0] < local.get(1)[0], "the remote end, which clears first, trips first");
        assertTrue(bcu[0] >= 3.55 && bcu[0] < local.get(3)[0], "breaker open after its own clearing: " + bcu[0]);
    }

    @Test
    void breakerFailureKeepsNominalTimesAtBothEnds() {
        List<ReactionModel.Fault> faults = Arrays.asList(new ReactionModel.Fault(3, 0.62, 0.55, true));
        List<String> roles = Arrays.asList("line-primary", "line-primary");
        List<double[]> mixed = changes(faults, roles, Arrays.asList(false, true));
        List<double[]> local = changes(faults, roles, Arrays.asList(false, false));
        assertArrayEquals(local.get(1), mixed.get(1));
    }

    /** Local line protection + local BCU, then the same two at the end given by {@code remoteSide}. */
    private static RunSpec spec(String remoteSide) {
        RunSpec spec = new RunSpec();
        spec.randomSeed = 7L;
        spec.benign.numberOfMessages = 400;
        spec.benign.faultProbability = 20;
        spec.benign.eventSchedule = EventSchedulePlanner.SHARED;
        String[] roles = {"line-primary", "bcu", "line-primary", "bcu"};
        for (int i = 0; i < roles.length; i++) {
            RunSpec.Ied ied = new RunSpec.Ied();
            ied.setupIED.iedName = "IED" + i;
            ied.setupIED.maxTime = "1000";
            ied.reaction.role = roles[i];
            if (i >= 2) ied.svSide = remoteSide;
            spec.ieds.add(ied);
        }
        return spec;
    }

    /** on − (k + clearing of that second's file) of every status change to "on" (even entries), in seconds. */
    private static double[] lagToClearing(double[] changes, double[] clearing) {
        double[] out = new double[(changes.length + 1) / 2];
        for (int j = 0; j < changes.length; j += 2) {
            int k = (int) Math.floor(changes[j]);
            out[j / 2] = changes[j] - (k + clearing[k % clearing.length]);
        }
        return out;
    }

    @Test
    void realSourcesRemoteEndFollowsItsOwnClearing() throws Exception {
        BenignDataManager.ElectricalSourcesConfig src = new BenignDataManager.ElectricalSourcesConfig();
        src.directory = RES10.toString();
        src.pattern = EventSchedulePlanner.SOURCE_PATTERN;
        List<Path> files = new ArrayList<>();
        for (String f : BenignDataManager.resolveElectricalSources(src)) files.add(Paths.get(f));
        double[] clearingRemote = SvFaultProfile.clearingTimes(files, SvFaultProfile.REMOTE_END);

        RunSpec before = spec(null);
        RunSpec after = spec("remote");
        EventSchedulePlanner.Schedule a = EventSchedulePlanner.plan(before, before.ieds, RES10);
        EventSchedulePlanner.Schedule b = EventSchedulePlanner.plan(after, after.ieds, RES10);

        assertArrayEquals(a.faultSeconds, b.faultSeconds);
        assertArrayEquals(a.statusChanges.get(0), b.statusChanges.get(0), "local line IED unchanged");
        assertArrayEquals(a.statusChanges.get(1), b.statusChanges.get(1), "local BCU unchanged");
        assertTrue(a.faultSeconds.length > 20, "enough faults: " + a.faultSeconds.length);

        // Trip: before the clearing its own end shows, with the shared anchor and with A2.
        for (double lag : lagToClearing(b.statusChanges.get(2), clearingRemote)) {
            assertTrue(lag < 0, "remote trip after its own clearing: " + lag);
        }
        // Breaker open (BCU): with A2 the debounce (2-10 ms) after its own clearing;
        // with the shared anchor it came tens of ms after the remote SV had cleared.
        int sharedLate = 0;
        for (double lag : lagToClearing(a.statusChanges.get(3), clearingRemote)) if (lag > 0.012) sharedLate++;
        assertTrue(sharedLate > 0, "the shared anchor reported the remote breaker open late");
        for (double lag : lagToClearing(b.statusChanges.get(3), clearingRemote)) {
            assertTrue(lag >= 0.002 - 1e-6 && lag <= 0.010 + 1e-6, "remote BCU lag " + lag);
        }
    }

    // --- A3: clearingAnchor = per-end ---------------------------------------------

    private static double[] clearing(int[] channels) throws Exception {
        BenignDataManager.ElectricalSourcesConfig src = new BenignDataManager.ElectricalSourcesConfig();
        src.directory = RES10.toString();
        src.pattern = EventSchedulePlanner.SOURCE_PATTERN;
        List<Path> files = new ArrayList<>();
        for (String f : BenignDataManager.resolveElectricalSources(src)) files.add(Paths.get(f));
        return SvFaultProfile.clearingTimes(files, channels);
    }

    private static RunSpec spec(String remoteSide, String anchor) {
        RunSpec spec = spec(remoteSide);
        spec.benign.clearingAnchor = anchor;
        return spec;
    }

    @Test
    void perEndLocalIedsFollowTheLocalClearing() throws Exception {
        double[] clearingLocal = clearing(SvFaultProfile.LOCAL_END);
        RunSpec shared = spec(null, null);
        RunSpec perEnd = spec(null, EventSchedulePlanner.PER_END);
        EventSchedulePlanner.Schedule a = EventSchedulePlanner.plan(shared, shared.ieds, RES10);
        EventSchedulePlanner.Schedule b = EventSchedulePlanner.plan(perEnd, perEnd.ieds, RES10);
        assertArrayEquals(a.faultSeconds, b.faultSeconds, "the anchor does not change which seconds have faults");

        // Shared anchor: the local BCU reports the breaker open while the local SV still has fault current.
        int early = 0;
        for (double lag : lagToClearing(a.statusChanges.get(1), clearingLocal)) if (lag < 0) early++;
        assertTrue(early > 0, "shared anchor: local breaker open before the local clearing");
        // Per-end: trip before, breaker open a debounce after the clearing the local SV shows.
        for (double lag : lagToClearing(b.statusChanges.get(0), clearingLocal)) {
            if (!Double.isNaN(lag)) assertTrue(lag < 0, "local trip after its own clearing: " + lag);
        }
        for (double lag : lagToClearing(b.statusChanges.get(1), clearingLocal)) {
            if (!Double.isNaN(lag)) assertTrue(lag >= 0.002 - 1e-6 && lag <= 0.010 + 1e-6, "local BCU lag " + lag);
        }
    }

    @Test
    void perEndLeavesRemoteIedsAsInA2() throws Exception {
        RunSpec a2 = spec("remote", null);
        RunSpec a3 = spec("remote", EventSchedulePlanner.PER_END);
        EventSchedulePlanner.Schedule a = EventSchedulePlanner.plan(a2, a2.ieds, RES10);
        EventSchedulePlanner.Schedule b = EventSchedulePlanner.plan(a3, a3.ieds, RES10);
        assertArrayEquals(a.statusChanges.get(2), b.statusChanges.get(2));
        assertArrayEquals(a.statusChanges.get(3), b.statusChanges.get(3));
    }

    @Test
    void validatorChecksClearingAnchor() {
        RunSpecValidator v = new RunSpecValidator(RES10.getParent());
        RunSpec spec = spec(null, EventSchedulePlanner.PER_END);
        assertTrue(fields(v.validate(spec)).stream().noneMatch("benign.clearingAnchor"::equals));
        spec.benign.clearingAnchor = "both";
        assertTrue(fields(v.validate(spec)).contains("benign.clearingAnchor"));
        spec.benign.clearingAnchor = EventSchedulePlanner.PER_END;
        spec.benign.eventSchedule = EventSchedulePlanner.INDEPENDENT;
        assertTrue(fields(v.validate(spec)).contains("benign.clearingAnchor"), "per-end needs the shared schedule");
    }

    private static List<String> fields(List<RunSpecValidator.FieldError> errors) {
        List<String> out = new ArrayList<>();
        for (RunSpecValidator.FieldError e : errors) out.add(e.field);
        return out;
    }
}
