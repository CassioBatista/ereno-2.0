package br.ufu.facom.ereno.attacks.uc03.creator;

import br.ufu.facom.ereno.attacks.timing.EventTimeline;
import br.ufu.facom.ereno.config.AttackConfig;
import br.ufu.facom.ereno.config.ConfigLoader;
import br.ufu.facom.ereno.general.ProtectionIED;
import br.ufu.facom.ereno.benign.uc00.creator.MessageCreator;
import br.ufu.facom.ereno.dataExtractors.GSVDatasetWriter;
import br.ufu.facom.ereno.general.IED;
import br.ufu.facom.ereno.messages.Goose;

import java.util.ArrayList;
import java.util.List;
import java.util.logging.Logger;

import com.google.gson.JsonObject;

import static br.ufu.facom.ereno.general.IED.randomBetween;

/** Configurable masquerade fake fault creator (uc03) */
public class MasqueradeFakeFaultCreatorC implements MessageCreator {

    private static final int SV_PREFIX_COLUMNS = 19;
    private static final int ANALOG_FIRST = 1;
    private static final int ANALOG_LAST = 6;
    private static final int TRAP_FIRST = 13;
    private static final int TRAP_LAST = 18;

    private final ArrayList<Goose> legitimateMessages;
    private final AttackConfig config;

    public MasqueradeFakeFaultCreatorC(ArrayList<Goose> legitimateMessages, AttackConfig config) {
        this.legitimateMessages = legitimateMessages;
        this.config = config;
    }

    @Override
    public void generate(IED ied, int numInstances) {
        if (config.hasObject("timing")) {
            generateTimed(ied, numInstances);
            return;
        }
        // Resolve config knobs once
        double faultProbability = config.getNestedProb("fault", "prob", 0.6);
        int delayMin = config.getNestedRangeMinInt("fault", "durationMs", 50);
        int delayMax = config.getNestedRangeMaxInt("fault", "durationMs", 800);

        boolean hasCbStatus = config.getRaw().has("cbStatus");
        int cbStatusOnFault = config.getInt("cbStatus", 1);
        boolean incrementStNum = config.getBoolean("incrementStNumOnFault", true);
        String sqnumMode = config.getString("sqnumMode", "fast");
        int[] ttlMsValues = config.getIntArray("ttlMsValues", new int[0]);

        double analogDeltaMin = config.getNestedRangeMin("analog", "deltaAbs", 0.0);
        double analogDeltaMax = config.getNestedRangeMax("analog", "deltaAbs", 0.0);
        boolean perturbAnalog = config.hasObject("analog") && analogDeltaMax > 0.0;

        double trapMultMin = config.getNestedRangeMin("trapArea", "multiplier", 1.0);
        double trapMultMax = config.getNestedRangeMax("trapArea", "multiplier", 1.0);
        double trapSpikeProb = config.getNestedProb("trapArea", "spikeProb", 0.0);
        boolean perturbTrap = config.hasObject("trapArea") && (trapMultMax > 1.0 || trapSpikeProb > 0.0);

        int emitted = 0;
        int skipped = 0;
        for (int i = 0; i <= numInstances; i++) {
            int idx = randomBetween(0, legitimateMessages.size() - 1);
            Goose g = legitimateMessages.get(idx).copy();
            g.setLabel(GSVDatasetWriter.label[3]); // masquerade fake fault

            if (ConfigLoader.RNG.nextDouble() >= faultProbability) {
                skipped++;
                continue;
            }

            // 1) Network-delay component (already in original implementation).
            int delayMs = randomBetween(delayMin, delayMax);
            g.setTimestamp(g.getTimestamp() + (delayMs / 1000.0));

            // 2) Flip circuit-breaker status to the configured "fault" value
            //    so the row no longer matches the periodic cbStatus the
            //    benign IED publishes.
            if (hasCbStatus) {
                g.setCbStatus(cbStatusOnFault);
            }

            // 3) Bump stNum (an IEC 61850 status change) and reset sqNum so
            //    the burst that follows looks like a fresh state event.
            if (incrementStNum) {
                g.setStNum(g.getStNum() + 1);
                if ("fast".equalsIgnoreCase(sqnumMode)) {
                    g.setSqNum(0);
                } else {
                    g.setSqNum(g.getSqNum() + 1);
                }
                // The "t" field marks the timestamp of the last status
                // change; align it with the (delayed) message timestamp.
                g.setT(g.getTimestamp());
            }

            // 4) Pick a TTL value from the configured set, if any.
            if (ttlMsValues.length > 0) {
                int pick = ttlMsValues[randomBetween(0, ttlMsValues.length - 1)];
                g.setGooseTimeAllowedtoLive(pick);
            }

            // 5) Perturb the SV prefix (analog samples + trap-area sums) so
            //    the 19 leading dataset columns reflect the fake fault.
            String svPrefix = g.getSvPrefixCsv();
            if (svPrefix != null && (perturbAnalog || perturbTrap)) {
                String mutated = perturbSvPrefix(svPrefix,
                        perturbAnalog, analogDeltaMin, analogDeltaMax,
                        perturbTrap, trapMultMin, trapMultMax, trapSpikeProb);
                if (mutated != null) {
                    g.setSvPrefixCsv(mutated);
                }
            }

            ProtectionIED mf = (ProtectionIED) ied;
            mf.addMessage(g.copy());
            emitted++;
        }

        final int emittedFinal = emitted;
        final int skippedFinal = skipped;
        Logger.getLogger("MasqueradeFakeFaultCreatorC").info(
                () -> "Masquerade fake fault: emitted=" + emittedFinal
                        + " skipped(prob)=" + skippedFinal);
    }

    /**
     * Mudança C (opt-in, config "timing"): o fake fault sai num instante
     * escolhido em relação às faltas reais do cronograma compartilhado.
     * <ul>
     *   <li>{@code mode = "during-fault"}: dentro de uma falta real, como o SV
     *       da ponta deste IED a mostra; a linha carrega corrente de falta de
     *       verdade, o caso em que um conselheiro físico vetaria o alarme;</li>
     *   <li>{@code mode = "outside-fault"}: fora das faltas e dos estados de
     *       evento do próprio IED, com {@code marginMs} (padrão 100) de folga,
     *       em qualquer fase do segundo.</li>
     * </ul>
     * {@code burst = true} repete o evento com o backoff de um IED legítimo.
     * O estado publicado é o de evento (o inverso do estado normal, o da
     * primeira mensagem legítima), ou {@code cbStatus} se o config o fixar.
     * Os demais parâmetros do modo aleatório (fault.prob, durationMs, analog,
     * trapArea, incrementStNumOnFault, sqnumMode) não se aplicam aqui.
     */
    private void generateTimed(IED ied, int numInstances) {
        JsonObject timing = config.getObject("timing");
        String mode = timing.has("mode") ? timing.get("mode").getAsString() : "";
        boolean burst = timing.has("burst") && timing.get("burst").getAsBoolean();
        double margin = (timing.has("marginMs") ? timing.get("marginMs").getAsDouble() : 100.0) / 1000.0;

        EventTimeline timeline = EventTimeline.require("masquerade_fault");
        List<Goose> sorted = EventTimeline.sortedByTime(legitimateMessages);
        double from = sorted.get(0).getTimestamp();
        double to = sorted.get(sorted.size() - 1).getTimestamp();

        List<double[]> windows;
        switch (mode) {
            case "during-fault":
                windows = EventTimeline.clip(timeline.faultWindows(), from, to);
                break;
            case "outside-fault": {
                List<double[]> busy = new ArrayList<>(EventTimeline.widen(timeline.faultWindows(), margin));
                busy.addAll(EventTimeline.widen(timeline.finiteEventWindows(), margin));
                busy.addAll(EventTimeline.widen(timeline.latchedEventWindow(to), margin));
                windows = EventTimeline.complement(busy, from, to);
                break;
            }
            default:
                throw new IllegalArgumentException("masquerade_fault timing.mode must be during-fault or outside-fault, got \""
                        + mode + "\"");
        }
        if (windows.isEmpty()) {
            throw new IllegalStateException("masquerade_fault timing.mode = " + mode
                    + ": no such window inside the benign timeline [" + from + ", " + to + "] s");
        }

        int normal = sorted.get(0).getCbStatus();
        int cbStatus = config.getRaw().has("cbStatus") ? config.getInt("cbStatus", 1) : 1 - normal;
        int[] ttlMsValues = config.getIntArray("ttlMsValues", new int[0]);

        ProtectionIED attacker = (ProtectionIED) ied;
        int events = 0;
        while (attacker.getMessages().size() < numInstances) {
            double at = EventTimeline.sample(windows, ConfigLoader.RNG);
            Goose context = EventTimeline.lastBefore(sorted, at);
            int room = numInstances - attacker.getMessages().size();
            for (Goose g : EventTimeline.fakeEvent(attacker, context, at, cbStatus, burst,
                    GSVDatasetWriter.label[3], room)) {
                if (ttlMsValues.length > 0) {
                    g.setGooseTimeAllowedtoLive(ttlMsValues[randomBetween(0, ttlMsValues.length - 1)]);
                }
                attacker.addMessage(g);
            }
            events++;
        }
        final int eventsFinal = events;
        Logger.getLogger("MasqueradeFakeFaultCreatorC").info(() -> "Masquerade fake fault (timing " + mode
                + (burst ? ", burst" : "") + "): " + eventsFinal + " events, " + attacker.getMessages().size()
                + " messages in " + windows.size() + " windows");
    }

    /**
     * Mutate the analog and/or trap-area cells of an SV prefix CSV row.
     * Returns {@code null} if the prefix doesn't have the expected 19-column
     * shape (in which case the caller should keep the original).
     */
    static String perturbSvPrefix(String svPrefix,
                                  boolean perturbAnalog, double analogMin, double analogMax,
                                  boolean perturbTrap, double trapMin, double trapMax,
                                  double spikeProb) {
        String[] cells = svPrefix.split(",", -1);
        if (cells.length != SV_PREFIX_COLUMNS) {
            return null;
        }

        if (perturbAnalog) {
            for (int i = ANALOG_FIRST; i <= ANALOG_LAST; i++) {
                Double v = parseDoubleOrNull(cells[i]);
                if (v == null) continue;
                double delta = analogMin + (analogMax - analogMin) * ConfigLoader.RNG.nextDouble();
                if (ConfigLoader.RNG.nextDouble() < 0.5) delta = -delta;
                cells[i] = Double.toString(v + delta);
            }
        }

        if (perturbTrap) {
            for (int i = TRAP_FIRST; i <= TRAP_LAST; i++) {
                Double v = parseDoubleOrNull(cells[i]);
                if (v == null) continue;
                double mult = trapMin + (trapMax - trapMin) * ConfigLoader.RNG.nextDouble();
                double mutated = v * mult;
                if (ConfigLoader.RNG.nextDouble() < spikeProb) {
                    // Sign-flip the spike half the time so trap sums can
                    // swing either way around the periodic baseline.
                    mutated += (ConfigLoader.RNG.nextDouble() < 0.5 ? 1.0 : -1.0) * Math.abs(v) * trapMax;
                }
                cells[i] = Double.toString(mutated);
            }
        }

        return String.join(",", cells);
    }

    private static Double parseDoubleOrNull(String s) {
        try {
            return Double.parseDouble(s.trim());
        } catch (NumberFormatException | NullPointerException e) {
            return null;
        }
    }
}
