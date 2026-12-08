package br.ufu.facom.ereno.api;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Change B: with recloseDraw = per-fault the reclose dead time and closing
 * time are drawn once per fault; everything else in the schedule stays as in
 * the per-run schedule.
 */
public class RecloseDrawTest {

    private static final Path RES10 = Paths.get("electrical-sources", "res10").toAbsolutePath();
    private static final String[] ROLES = {"line-primary", "bcu", "recloser", "backup"};

    private static RunSpec spec(String draw, double[] deadTimeMs) {
        RunSpec spec = new RunSpec();
        spec.randomSeed = 7L;
        spec.benign.numberOfMessages = 400;
        spec.benign.faultProbability = 10;
        spec.benign.eventSchedule = EventSchedulePlanner.SHARED;
        spec.benign.recloseDraw = draw;
        if (deadTimeMs != null) spec.benign.substation.put("deadTimeMs", deadTimeMs);
        for (int i = 0; i < ROLES.length; i++) {
            RunSpec.Ied ied = new RunSpec.Ied();
            ied.setupIED.iedName = "IED" + i;
            ied.setupIED.maxTime = "1000";
            ied.reaction.role = ROLES[i];
            spec.ieds.add(ied);
        }
        return spec;
    }

    private static EventSchedulePlanner.Schedule plan(RunSpec spec) throws Exception {
        return EventSchedulePlanner.plan(spec, spec.ieds, RES10);
    }

    /** off − on of every pair (open → closed for the BCU), in seconds. */
    private static double[] durations(double[] changes) {
        double[] out = new double[changes.length / 2];
        for (int j = 0; j + 1 < changes.length; j += 2) out[j / 2] = changes[j + 1] - changes[j];
        return out;
    }

    private static double span(double[] v) {
        double lo = Double.POSITIVE_INFINITY, hi = Double.NEGATIVE_INFINITY;
        for (double x : v) {
            lo = Math.min(lo, x);
            hi = Math.max(hi, x);
        }
        return hi - lo;
    }

    @Test
    void perRunIsTheDefault() throws Exception {
        EventSchedulePlanner.Schedule absent = plan(spec(null, new double[]{300, 1500}));
        EventSchedulePlanner.Schedule perRun = plan(spec(EventSchedulePlanner.PER_RUN, new double[]{300, 1500}));
        for (int i = 0; i < ROLES.length; i++) assertArrayEquals(absent.statusChanges.get(i), perRun.statusChanges.get(i));
        assertNull(perRun.reclose);
    }

    @Test
    void perFaultMovesOnlyTheReclose() throws Exception {
        double[] range = {300, 1500};
        EventSchedulePlanner.Schedule a = plan(spec(EventSchedulePlanner.PER_RUN, range));
        EventSchedulePlanner.Schedule b = plan(spec(EventSchedulePlanner.PER_FAULT, range));
        assertArrayEquals(a.faultSeconds, b.faultSeconds);
        assertTrue(a.faultSeconds.length > 10, "enough faults: " + a.faultSeconds.length);
        // Trip and pickup do not depend on the reclose.
        assertArrayEquals(a.statusChanges.get(0), b.statusChanges.get(0), "line protection unchanged");
        assertArrayEquals(a.statusChanges.get(3), b.statusChanges.get(3), "backup unchanged");

        assertNotNull(b.reclose);
        assertEquals(b.faultSeconds.length, b.reclose.length);
        double[] dead = new double[b.reclose.length];
        for (int i = 0; i < dead.length; i++) {
            dead[i] = b.reclose[i][0];
            assertTrue(dead[i] >= 0.3 && dead[i] <= 1.5, "dead time in range: " + dead[i]);
            assertEquals(0.08, b.reclose[i][1], 1e-12, "closeMs default stays 80 ms");
        }
        assertTrue(span(dead) > 0.5, "dead times spread over the range");

        // BCU open time: one value per run vs one per fault.
        assertTrue(span(durations(a.statusChanges.get(1))) < 0.02, "per-run: same open time in every fault");
        assertTrue(span(durations(b.statusChanges.get(1))) > 0.5, "per-fault: open time varies");
    }

    @Test
    void perFaultIsReproducible() throws Exception {
        double[] range = {300, 1500};
        EventSchedulePlanner.Schedule x = plan(spec(EventSchedulePlanner.PER_FAULT, range));
        EventSchedulePlanner.Schedule y = plan(spec(EventSchedulePlanner.PER_FAULT, range));
        for (int i = 0; i < x.reclose.length; i++) assertArrayEquals(x.reclose[i], y.reclose[i]);
        for (int i = 0; i < ROLES.length; i++) assertArrayEquals(x.statusChanges.get(i), y.statusChanges.get(i));
    }

    @Test
    void validatorChecksRecloseDraw() {
        RunSpecValidator v = new RunSpecValidator(RES10.getParent());
        assertFalse(fields(v.validate(spec(EventSchedulePlanner.PER_FAULT, new double[]{300, 1500})))
                .contains("benign.recloseDraw"));
        assertTrue(fields(v.validate(spec(EventSchedulePlanner.PER_FAULT, null))).contains("benign.recloseDraw"),
                "the default 500-500 ms range makes per-fault a no-op");
        assertTrue(fields(v.validate(spec("each", new double[]{300, 1500}))).contains("benign.recloseDraw"));
        RunSpec independent = spec(EventSchedulePlanner.PER_FAULT, new double[]{300, 1500});
        independent.benign.eventSchedule = EventSchedulePlanner.INDEPENDENT;
        assertTrue(fields(v.validate(independent)).contains("benign.recloseDraw"));
    }

    private static List<String> fields(List<RunSpecValidator.FieldError> errors) {
        List<String> out = new ArrayList<>();
        for (RunSpecValidator.FieldError e : errors) out.add(e.field);
        return out;
    }
}
