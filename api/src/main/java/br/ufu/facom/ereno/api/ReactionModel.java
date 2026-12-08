package br.ufu.facom.ereno.api;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

/**
 * Como cada IED reage a uma falta do cronograma compartilhado. Cada IED
 * publica um único booleano (cbStatus), então cada papel escolhe UM sinal para
 * representar. Tempos e fontes: .claude/docs/iec61850-ied-reaction.md (§2 e
 * §5.3); números marcados [E] lá são estimativas sem fonte.
 *
 * Sequência de uma falta no segundo k (t0 = k + 0,5 s):
 * - sem falha de disjuntor: a interrupção t_int vem do SV (SvFaultProfile) e
 *   o trip é calculado de trás para a frente: trip = t_int − abertura do
 *   disjuntor − GOOSE (nunca antes de t0 + 13 ms). O BCU publica a abertura
 *   em t_int + debounce e o fechamento depois do tempo morto do religamento;
 * - com falha de disjuntor (sorteada por falta): os simuladores não têm esse
 *   caso, então os tempos são os nominais (trip em t0 + tripMs, falha de
 *   disjuntor em trip + bfTimerCycles, abertura dos adjacentes depois). O
 *   disjuntor da linha não abre (o BCU não muda), o religamento é bloqueado
 *   e a proteção de barra trava (lockout) até o fim do run. O SV, porém,
 *   continua mostrando a eliminação do arquivo.
 * Cada elo da cadeia recebe um jitter uniforme de ±jitterMs, e quem reage a
 * um GOOSE soma um processamento de 0 a 2×jitterMs a partir do instante real
 * da causa, então a ordem causal nunca se inverte. O papel "legacy" reproduz
 * o IED antigo (+6,31 ms e volta 100 ms depois) sem jitter.
 */
final class ReactionModel {

    /** Parâmetro numérico de um papel ou da subestação: intervalo [min, max] sorteado uniformemente. */
    static final class Param {
        final String key;
        final String label;
        final String unit;
        final double lower;
        final double upper;
        final double[] defaults;
        final boolean range;
        final String source;

        Param(String key, String label, String unit, double lower, double upper, double[] defaults,
              boolean range, String source) {
            this.key = key;
            this.label = label;
            this.unit = unit;
            this.lower = lower;
            this.upper = upper;
            this.defaults = defaults;
            this.range = range;
            this.source = source;
        }
    }

    static final class Role {
        final String id;
        final String label;
        final String signal;
        final String description;
        final List<Param> params;

        Role(String id, String label, String signal, String description, Param... params) {
            this.id = id;
            this.label = label;
            this.signal = signal;
            this.description = description;
            this.params = Collections.unmodifiableList(Arrays.asList(params));
        }
    }

    static final String LEGACY = "legacy";

    static final List<Role> ROLES = Collections.unmodifiableList(Arrays.asList(
            new Role(LEGACY, "Legacy IED", "status change",
                    "The original ERENO IED: new state 6.31 ms after the fault and back 100 ms later."),
            new Role("line-primary", "Line protection (local end)", "trip (PTRC)",
                    "Trips so that its breaker interrupts when the SV shows the fault cleared; drops 1-2 cycles after."),
            new Role("line-remote", "Line protection (remote end)", "trip (PTRC)",
                    "The other end of the line (87L or POTT): trips a channel delay after the local end.",
                    new Param("channelMs", "Channel delay", "ms", 0, 50, new double[]{0, 5}, true,
                            "87L jitter buffer 0.1-5 ms [S10b]; POTT channel time has no open source (~8 ms estimate)")),
            new Role("backup", "Backup / upstream protection", "start (pickup)",
                    "Picks up with the fault and resets without tripping once it is cleared.",
                    new Param("pickupMs", "Pickup time", "ms", 0, 100, new double[]{5, 17}, true,
                            "Estimate: under one cycle [E]")),
            new Role("breaker-failure", "Breaker failure (RBRF / 50BF)", "breaker-failure trip",
                    "Changes state only when the line breaker fails: trips the adjacent breakers after the BF timer."),
            new Role("bus", "Bus protection / lockout (87B / 86)", "bus trip, latched",
                    "Only on breaker failure: trips the bus and stays locked out until the end of the run."),
            new Role("bcu", "Bay control unit (XCBR)", "breaker open",
                    "Breaker position: opens when the SV shows the fault cleared, closes after the reclose dead time.",
                    new Param("debounceMs", "Auxiliary contact + debounce", "ms", 0, 50, new double[]{2, 10}, true,
                            "Estimate [E]")),
            new Role("recloser", "Autorecloser (RREC / 79)", "reclose in progress",
                    "Starts with the trip and ends when the breaker closes again; blocked by breaker failure.")
    ));

    /** Parâmetros da subestação, comuns a todos os IEDs. */
    static final List<Param> SUBSTATION = Collections.unmodifiableList(Arrays.asList(
            new Param("breakerFailureProbability", "Breaker failure per fault", "probability", 0, 1,
                    new double[]{0.02, 0.02}, false,
                    "No per-fault rate published; CIGRE gives ~0.3 major failures per 100 breaker-years [S9]. Oversampled on purpose [E]"),
            new Param("tripMs", "Nominal protection trip time", "ms", 5, 200, new double[]{13, 25}, true,
                    "Zone 1 / 87L operate time 13-25 ms [S1]; used on breaker failure"),
            new Param("breakerCycles", "Breaker interrupting time", "cycles", 1, 10, new double[]{2, 3}, true,
                    "2- and 3-cycle transmission breakers [S1][S7]"),
            new Param("gooseMs", "GOOSE transfer time", "ms", 0, 20, new double[]{2, 4}, true,
                    "1.9-4 ms on a light network [S1, Table III]"),
            new Param("resetMs", "Trip / start drop-off after clearing", "ms", 0, 200, new double[]{17, 33}, true,
                    "1-2 cycles, estimate [E]"),
            new Param("bfTimerCycles", "Breaker failure timer", "cycles", 2, 30, new double[]{8.5, 8.5}, true,
                    "Typically 6-12 cycles [S2]; 6.36-cycle worked example [S1]"),
            new Param("deadTimeMs", "Reclose dead time", "ms", 100, 5000, new double[]{500, 500}, true,
                    "500 kV: >= 25 cycles [S6, computed]; 500 ms in a Brazilian 500 kV study [S30]"),
            new Param("closeMs", "Breaker closing time", "ms", 0, 500, new double[]{80, 80}, true,
                    "No open source; estimate [E]"),
            new Param("jitterMs", "Per-IED jitter (±)", "ms", 0, 10, new double[]{2, 2}, false,
                    "Spread between relays and contacts ~1-3 ms [S1]; estimate [E]")
    ));

    static Role role(String id) {
        for (Role r : ROLES) if (r.id.equals(id)) return r;
        return null;
    }

    static Param substationParam(String key) {
        for (Param p : SUBSTATION) if (p.key.equals(key)) return p;
        return null;
    }

    /** Valores efetivos: o que veio no spec por cima dos defaults. */
    static Map<String, double[]> resolve(List<Param> defs, Map<String, double[]> given) {
        Map<String, double[]> out = new LinkedHashMap<>();
        for (Param p : defs) {
            double[] v = given == null ? null : given.get(p.key);
            out.put(p.key, v == null ? p.defaults.clone() : normalize(v));
        }
        return out;
    }

    static double[] normalize(double[] v) {
        return v.length == 1 ? new double[]{v[0], v[0]} : new double[]{v[0], v[1]};
    }

    // --- cronograma ------------------------------------------------------------------

    /** Uma falta do cronograma: o segundo, o fim medido no SV e se o disjuntor falhou. */
    static final class Fault {
        final int second;
        /** Âncora dos IEDs locais: fim da falta nas duas pontas (padrão) ou só na local (per-end, A3). */
        final double clearing;
        /** Fim da falta medido só na ponta remota: âncora dos IEDs com svSide = remote. */
        final double clearingRemote;
        final boolean breakerFailure;

        Fault(int second, double clearing, boolean breakerFailure) {
            this(second, clearing, clearing, breakerFailure);
        }

        Fault(int second, double clearing, double clearingRemote, boolean breakerFailure) {
            this.second = second;
            this.clearing = clearing;
            // Ponta remota sem eliminação mensurável: fica a âncora das duas pontas.
            this.clearingRemote = Double.isNaN(clearingRemote) ? clearing : clearingRemote;
            this.breakerFailure = breakerFailure;
        }
    }

    /** Menor tempo de trip da proteção, mesmo ancorando no SV [S1]. */
    private static final double MIN_TRIP_S = 0.013;

    /**
     * Instantes de mudança de estado de cada IED. Todos os sorteios saem de
     * {@code rng}, na ordem falta → IED, então o mesmo spec dá o mesmo
     * cronograma.
     */
    static List<double[]> statusChanges(List<Fault> faults, List<String> roles, List<Map<String, double[]>> params,
                                        Map<String, double[]> sub, SplittableRandom rng) {
        return statusChanges(faults, roles, params, null, sub, rng);
    }

    /**
     * @param remote por IED, se ele está na ponta remota da linha (svSide =
     *               remote); null = todos locais, como antes. O IED remoto
     *               ancora trip, fim da falta e religamento no
     *               {@link Fault#clearingRemote}, com os mesmos sorteios: o rng
     *               consome exatamente os mesmos números, então os IEDs locais
     *               ficam idênticos com ou sem IEDs remotos no run.
     */
    static List<double[]> statusChanges(List<Fault> faults, List<String> roles, List<Map<String, double[]>> params,
                                        List<Boolean> remote, Map<String, double[]> sub, SplittableRandom rng) {
        return statusChanges(faults, roles, params, remote, null, sub, rng);
    }

    /**
     * @param reclose por falta, {tempo morto, fechamento} em segundos (mudança
     *                B, recloseDraw = per-fault); null = um sorteio por run,
     *                como antes. O rng principal sorteia os valores do run
     *                mesmo quando {@code reclose} vem preenchido, então trips e
     *                jitters não mudam: só o religamento.
     */
    static List<double[]> statusChanges(List<Fault> faults, List<String> roles, List<Map<String, double[]>> params,
                                        List<Boolean> remote, double[][] reclose, Map<String, double[]> sub,
                                        SplittableRandom rng) {
        int n = roles.size();
        List<List<double[]>> pairs = new ArrayList<>();
        double[] lastOff = new double[n];
        boolean[] latched = new boolean[n];
        for (int i = 0; i < n; i++) {
            pairs.add(new ArrayList<>());
            lastOff[i] = Double.NEGATIVE_INFINITY;
        }
        double jitter = sub.get("jitterMs")[0] / 1000.0;
        double deadTime = draw(rng, sub.get("deadTimeMs")) / 1000.0;
        double close = draw(rng, sub.get("closeMs")) / 1000.0;

        for (int fi = 0; fi < faults.size(); fi++) {
            Fault f = faults.get(fi);
            double deadTimeF = reclose == null ? deadTime : reclose[fi][0];
            double closeF = reclose == null ? close : reclose[fi][1];
            double t0 = f.second + EventSchedulePlanner.FAULT_OFFSET_S;
            double breaker = draw(rng, sub.get("breakerCycles")) / 60.0;
            double goose = draw(rng, sub.get("gooseMs")) / 1000.0;
            double reset = draw(rng, sub.get("resetMs")) / 1000.0;
            double nominalTrip = draw(rng, sub.get("tripMs")) / 1000.0;
            double bfTimer = draw(rng, sub.get("bfTimerCycles")) / 60.0;

            // Instantes reais da cadeia. Quem reage a um GOOSE parte do instante
            // (já com jitter) em que a causa foi publicada, então a ordem causal
            // entre IEDs nunca se inverte; o jitter só espalha cada elo.
            double trip;
            if (f.breakerFailure) {
                trip = t0 + nominalTrip;
            } else {
                trip = Math.max(f.second + f.clearing - breaker - goose, t0 + MIN_TRIP_S);
            }
            double tripJitter = uniform(rng, -jitter, jitter);
            trip += tripJitter;
            double bfTrip = trip + bfTimer + uniform(rng, -jitter, jitter);
            // Fim da falta: o que o SV mostra, ou a abertura dos adjacentes na falha de disjuntor.
            double clearEnd = f.breakerFailure ? bfTrip + goose + breaker : f.second + f.clearing;
            double recloseJitter = uniform(rng, -jitter, jitter);
            double reclosed = clearEnd + deadTimeF + closeF + recloseJitter;

            // Ponta remota (A2): mesma cadeia ancorada no fim da falta que o SV
            // dela mostra. Na falha de disjuntor os tempos são nominais e o SV
            // não tem o caso, então as duas pontas ficam iguais.
            double tripRemote = trip;
            double clearEndRemote = clearEnd;
            double reclosedRemote = reclosed;
            if (!f.breakerFailure) {
                tripRemote = Math.max(f.second + f.clearingRemote - breaker - goose, t0 + MIN_TRIP_S) + tripJitter;
                clearEndRemote = f.second + f.clearingRemote;
                reclosedRemote = clearEndRemote + deadTimeF + closeF + recloseJitter;
            }

            for (int i = 0; i < n; i++) {
                String role = roles.get(i);
                Map<String, double[]> p = params.get(i);
                boolean atRemote = remote != null && Boolean.TRUE.equals(remote.get(i));
                double tripI = atRemote ? tripRemote : trip;
                double clearEndI = atRemote ? clearEndRemote : clearEnd;
                double reclosedI = atRemote ? reclosedRemote : reclosed;
                double on = Double.NaN;
                double off = Double.NaN;
                double dropOff = clearEndI + reset + uniform(rng, -jitter, jitter);
                double react = uniform(rng, 0, 2 * jitter); // processamento de quem assina um GOOSE
                switch (role) {
                    case LEGACY:
                        on = t0 + EventSchedulePlanner.PROCESSING_DELAY_S;
                        off = on + EventSchedulePlanner.RESET_AFTER_S;
                        break;
                    case "line-primary":
                        on = tripI;
                        off = dropOff;
                        break;
                    case "line-remote":
                        on = tripI + draw(rng, p.get("channelMs")) / 1000.0 + react;
                        off = dropOff;
                        break;
                    case "backup":
                        // pickup vem antes do trip da primária (§2.8 da pesquisa)
                        on = Math.min(t0 + draw(rng, p.get("pickupMs")) / 1000.0 + uniform(rng, -jitter, jitter),
                                tripI - 0.001);
                        off = dropOff;
                        break;
                    case "breaker-failure":
                        if (f.breakerFailure) {
                            on = bfTrip;
                            off = dropOff;
                        }
                        break;
                    case "bus":
                        if (f.breakerFailure && !latched[i]) {
                            on = bfTrip + goose + react;
                            off = Double.POSITIVE_INFINITY;
                        }
                        break;
                    case "bcu": {
                        double debounce = draw(rng, p.get("debounceMs")) / 1000.0;
                        if (!f.breakerFailure) {
                            on = clearEndI + debounce;
                            off = reclosedI;
                        }
                        break;
                    }
                    case "recloser":
                        on = tripI + goose + react;
                        off = f.breakerFailure ? bfTrip + goose + react : reclosedI;
                        break;
                    default:
                        throw new IllegalArgumentException("Unknown role " + role);
                }
                if (Double.isNaN(on) || latched[i]) continue;
                if (on <= lastOff[i] + 0.001 || off <= on + 0.001) continue;
                pairs.get(i).add(new double[]{on, off});
                lastOff[i] = off;
                if (Double.isInfinite(off)) latched[i] = true;
            }
        }

        List<double[]> out = new ArrayList<>();
        for (List<double[]> list : pairs) {
            List<Double> flat = new ArrayList<>();
            for (double[] pr : list) {
                flat.add(round(pr[0]));
                if (!Double.isInfinite(pr[1])) flat.add(round(pr[1]));
            }
            double[] arr = new double[flat.size()];
            for (int j = 0; j < arr.length; j++) arr[j] = flat.get(j);
            out.add(arr);
        }
        return out;
    }

    /**
     * Mudança B: {tempo morto, fechamento} (s) de cada falta, sorteados de um
     * gerador só deles, na ordem das faltas; o mesmo spec dá os mesmos valores.
     */
    static double[][] recloseDraws(int faults, Map<String, double[]> sub, SplittableRandom rng) {
        double[][] out = new double[faults][];
        for (int i = 0; i < faults; i++) {
            double dead = draw(rng, sub.get("deadTimeMs")) / 1000.0;
            double close = draw(rng, sub.get("closeMs")) / 1000.0;
            out[i] = new double[]{dead, close};
        }
        return out;
    }

    private static double draw(SplittableRandom rng, double[] range) {
        return uniform(rng, range[0], range[1]);
    }

    private static double uniform(SplittableRandom rng, double a, double b) {
        double u = rng.nextDouble(); // sempre consome, mesmo com a == b, para a sequência não depender dos valores
        return a + (b - a) * u;
    }

    /** Microssegundos bastam e deixam o JSON do cronograma legível. */
    private static double round(double t) {
        return Math.round(t * 1e6) / 1e6;
    }
}
