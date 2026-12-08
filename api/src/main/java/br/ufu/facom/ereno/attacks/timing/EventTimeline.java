package br.ufu.facom.ereno.attacks.timing;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import br.ufu.facom.ereno.general.ProtectionIED;
import br.ufu.facom.ereno.messages.Goose;

/**
 * Mudança C: os eventos reais que um ataque sincronizado usa para escolher o
 * instante. Vem do cronograma compartilhado (eventTimeline do
 * create_attack_dataset): as janelas de falta como o SV da ponta deste IED as
 * mostra, [k + 0,5 s; fim da falta], e as mudanças de estado do próprio IED.
 *
 * Os ataques só usam isto quando o config deles tem "timing"; sem ele nada
 * aqui é consultado e a geração é a de antes, byte a byte.
 */
public final class EventTimeline {

    private static EventTimeline current;

    /** Linha do tempo do create_attack_dataset em execução; null quando o config não traz uma. */
    public static void setCurrent(EventTimeline timeline) {
        current = timeline;
    }

    public static EventTimeline current() {
        return current;
    }

    /** A linha do tempo, ou erro explícito: um ataque sincronizado sem eventos não tem como escolher o instante. */
    public static EventTimeline require(String attack) {
        if (current == null) {
            throw new IllegalStateException(attack + ": \"timing\" needs an eventTimeline in the "
                    + "create_attack_dataset config, i.e. a run with benign.eventSchedule = shared");
        }
        return current;
    }

    private final List<double[]> faults;
    private final double[] statusChanges;

    /**
     * @param faults        [início, fim] de cada falta, em segundos absolutos
     * @param statusChanges instantes (crescentes) em que o IED alvo troca de
     *                      estado; pares [entra, sai] do estado de evento, e
     *                      uma troca sem par fica travada até o fim do run
     */
    public EventTimeline(double[][] faults, double[] statusChanges) {
        this.faults = new ArrayList<>();
        if (faults != null) {
            for (double[] f : faults) this.faults.add(new double[]{f[0], f[1]});
        }
        this.faults.sort(Comparator.comparingDouble(w -> w[0]));
        double[] s = statusChanges == null ? new double[0] : statusChanges.clone();
        Arrays.sort(s);
        this.statusChanges = s;
    }

    public List<double[]> faultWindows() {
        return copy(faults);
    }

    /** Intervalos [entra, sai] em que o IED publica o estado de evento e depois volta (religamento, reset). */
    public List<double[]> finiteEventWindows() {
        List<double[]> out = new ArrayList<>();
        for (int i = 0; i + 1 < statusChanges.length; i += 2) {
            out.add(new double[]{statusChanges[i], statusChanges[i + 1]});
        }
        return out;
    }

    /** O intervalo travado (troca sem par, p.ex. bloqueio da proteção de barra) até {@code end}; vazio se não há. */
    public List<double[]> latchedEventWindow(double end) {
        if (statusChanges.length % 2 == 0) return new ArrayList<>();
        List<double[]> out = new ArrayList<>();
        out.add(new double[]{statusChanges[statusChanges.length - 1], end});
        return out;
    }

    // --- operações sobre listas de intervalos --------------------------------------

    static List<double[]> copy(List<double[]> w) {
        List<double[]> out = new ArrayList<>();
        for (double[] x : w) out.add(new double[]{x[0], x[1]});
        return out;
    }

    /** Recorta cada intervalo a [from, to] e descarta os vazios. */
    public static List<double[]> clip(List<double[]> windows, double from, double to) {
        List<double[]> out = new ArrayList<>();
        for (double[] w : windows) {
            double a = Math.max(w[0], from);
            double b = Math.min(w[1], to);
            if (b > a) out.add(new double[]{a, b});
        }
        return out;
    }

    /** Alarga cada intervalo em {@code margin} dos dois lados. */
    public static List<double[]> widen(List<double[]> windows, double margin) {
        List<double[]> out = new ArrayList<>();
        for (double[] w : windows) out.add(new double[]{w[0] - margin, w[1] + margin});
        return out;
    }

    /** O que sobra de [from, to] fora de todos os intervalos {@code busy}. */
    public static List<double[]> complement(List<double[]> busy, double from, double to) {
        List<double[]> sorted = copy(busy);
        sorted.sort(Comparator.comparingDouble(w -> w[0]));
        List<double[]> out = new ArrayList<>();
        double cursor = from;
        for (double[] w : sorted) {
            if (w[1] <= cursor) continue;
            if (w[0] >= to) break;
            if (w[0] > cursor) out.add(new double[]{cursor, w[0]});
            cursor = Math.max(cursor, w[1]);
        }
        if (cursor < to) out.add(new double[]{cursor, to});
        return out;
    }

    /** Instante uniforme sobre a união dos intervalos (pesados pelo comprimento). */
    public static double sample(List<double[]> windows, Random rng) {
        double total = 0;
        for (double[] w : windows) total += w[1] - w[0];
        if (!(total > 0)) throw new IllegalStateException("no time window to place the attack in");
        double u = rng.nextDouble() * total;
        for (double[] w : windows) {
            double len = w[1] - w[0];
            if (u < len) return w[0] + u;
            u -= len;
        }
        double[] last = windows.get(windows.size() - 1);
        return last[1];
    }

    // --- mensagens -----------------------------------------------------------------

    /** Mensagens legítimas ordenadas por tempo, para achar o contexto de cada instante. */
    public static List<Goose> sortedByTime(List<Goose> legitimate) {
        List<Goose> out = new ArrayList<>(legitimate);
        out.sort(Comparator.comparingDouble(Goose::getTimestamp));
        return out;
    }

    /** A última mensagem legítima publicada até {@code at} (ou a primeira, se {@code at} vem antes de todas). */
    public static Goose lastBefore(List<Goose> sorted, double at) {
        int lo = 0, hi = sorted.size() - 1, best = 0;
        while (lo <= hi) {
            int mid = (lo + hi) >>> 1;
            if (sorted.get(mid).getTimestamp() <= at) {
                best = mid;
                lo = mid + 1;
            } else {
                hi = mid - 1;
            }
        }
        return sorted.get(best);
    }

    /**
     * Um evento falso no instante {@code at}, no formato de uma mudança de
     * estado legítima (GooseCreator.publishStateChange): stNum da última
     * mensagem legítima + 1, sqNum a partir de 1, t = at e, com
     * {@code burst}, as retransmissões do backoff do IED. Sem burst, só a
     * primeira mensagem. Para em {@code limit} mensagens.
     */
    public static List<Goose> fakeEvent(ProtectionIED ied, Goose context, double at, int cbStatus,
                                        boolean burst, String label, int limit) {
        List<Goose> out = new ArrayList<>();
        double[] intervals = burst
                ? ied.exponentialBackoff((long) ied.getMinTime(), ied.getMaxTime(), ied.getInitialBackoffInterval())
                : new double[]{0};
        int stNum = context.getStNum() + 1;
        int sqNum = 1;
        double timestamp = at;
        for (double interval : intervals) {
            if (out.size() >= limit) break;
            Goose g = new Goose(cbStatus, stNum, sqNum++, timestamp, at, label);
            g.setSvPrefixCsv(context.getSvPrefixCsv());
            out.add(g);
            timestamp += interval;
        }
        return Collections.unmodifiableList(out);
    }
}
