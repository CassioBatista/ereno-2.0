package br.ufu.facom.ereno.attacks.uc04.creator;

import java.util.List;
import java.util.logging.Logger;

import com.google.gson.JsonObject;

import br.ufu.facom.ereno.attacks.timing.EventTimeline;
import br.ufu.facom.ereno.benign.uc00.creator.MessageCreator;
import br.ufu.facom.ereno.config.AttackConfig;
import br.ufu.facom.ereno.config.ConfigLoader;
import br.ufu.facom.ereno.general.IED;
import br.ufu.facom.ereno.general.ProtectionIED;
import br.ufu.facom.ereno.messages.Goose;

/**
 * Mudança C: fake normal sincronizado com os eventos reais do IED alvo
 * (config "timing", obrigatório nesta classe). O atacante publica o estado
 * normal (o da primeira mensagem legítima) enquanto o IED real está no estado
 * de evento:
 * <ul>
 *   <li>{@code mode = "reclose"}: dentro de um intervalo de evento que termina
 *       (para um BCU, o tempo morto entre a abertura e o religamento; para um
 *       religador, o religamento em curso);</li>
 *   <li>{@code mode = "lockout"}: dentro do estado travado até o fim do run
 *       (bloqueio da proteção de barra depois de uma falha de disjuntor).</li>
 * </ul>
 * {@code burst} (padrão true, como o uc04 original) repete o evento com o
 * backoff de um IED legítimo.
 */
public class MasqueradeFakeNormalCreatorC implements MessageCreator {

    private final List<Goose> legitimateMessages;
    private final AttackConfig config;
    private final String label;

    public MasqueradeFakeNormalCreatorC(List<Goose> legitimateMessages, AttackConfig config, String label) {
        this.legitimateMessages = legitimateMessages;
        this.config = config;
        this.label = label;
    }

    @Override
    public void generate(IED ied, int numInstances) {
        JsonObject timing = config.getObject("timing");
        if (timing == null) {
            throw new IllegalArgumentException("MasqueradeFakeNormalCreatorC needs a \"timing\" object");
        }
        String mode = timing.has("mode") ? timing.get("mode").getAsString() : "";
        boolean burst = !timing.has("burst") || timing.get("burst").getAsBoolean();

        EventTimeline timeline = EventTimeline.require("masquerade_normal");
        List<Goose> sorted = EventTimeline.sortedByTime(legitimateMessages);
        if (sorted.isEmpty()) {
            throw new IllegalStateException("masquerade_normal: no legitimate messages to take the context from");
        }
        double from = sorted.get(0).getTimestamp();
        double to = sorted.get(sorted.size() - 1).getTimestamp();

        List<double[]> windows;
        switch (mode) {
            case "reclose":
                windows = EventTimeline.clip(timeline.finiteEventWindows(), from, to);
                break;
            case "lockout":
                windows = EventTimeline.clip(timeline.latchedEventWindow(to), from, to);
                break;
            default:
                throw new IllegalArgumentException("masquerade_normal timing.mode must be reclose or lockout, got \""
                        + mode + "\"");
        }
        if (windows.isEmpty()) {
            throw new IllegalStateException("masquerade_normal timing.mode = " + mode + ": the target IED has no "
                    + ("lockout".equals(mode) ? "latched (lockout) state" : "event state that ends")
                    + " inside the benign timeline; check its reaction role");
        }

        int normal = sorted.get(0).getCbStatus();
        ProtectionIED attacker = (ProtectionIED) ied;
        int events = 0;
        while (attacker.getMessages().size() < numInstances) {
            double at = EventTimeline.sample(windows, ConfigLoader.RNG);
            Goose context = EventTimeline.lastBefore(sorted, at);
            int room = numInstances - attacker.getMessages().size();
            for (Goose g : EventTimeline.fakeEvent(attacker, context, at, normal, burst, label, room)) {
                attacker.addMessage(g);
            }
            events++;
        }
        final int eventsFinal = events;
        Logger.getLogger("MasqueradeFakeNormalCreatorC").info(() -> "Masquerade fake normal (timing " + mode
                + (burst ? ", burst" : "") + "): " + eventsFinal + " events, " + attacker.getMessages().size()
                + " messages in " + windows.size() + " windows");
    }
}
