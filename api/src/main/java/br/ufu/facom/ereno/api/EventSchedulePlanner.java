package br.ufu.facom.ereno.api;

import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;

import br.ufu.facom.ereno.util.BenignDataManager;

/**
 * Cronograma de eventos compartilhado entre os IEDs de um run (etapa 2 do
 * multi-IED). Cada IED continua numa JVM separada; o que eles compartilham é
 * este cronograma, calculado uma vez aqui a partir da seed do run:
 *
 * - {@code faultSeconds}: segundos k em que há falta na linha. A simulação
 *   elétrica põe a falta em k + 0,5 s, então o SV de todos os IEDs mostra a
 *   falta nesses segundos e só neles. Segundos cujo arquivo de SV não elimina
 *   a falta dentro da simulação (SvFaultProfile) nunca recebem falta;
 * - {@code statusChanges} de cada IED: instantes em que ele publica um novo
 *   estado, conforme o papel dele ({@link ReactionModel}).
 */
public final class EventSchedulePlanner {

    public static final String INDEPENDENT = "independent";
    public static final String SHARED = "shared";
    public static final List<String> MODES = Arrays.asList(INDEPENDENT, SHARED);
    /** Âncora de cada IED no modo per-end (A3): o fim da falta que a própria ponta mostra. */
    public static final String PER_END = "per-end";
    public static final List<String> ANCHORS = Arrays.asList(SHARED, PER_END);
    /** Sorteio do religamento (B): um por run (padrão) ou um por falta. */
    public static final String PER_RUN = "per-run";
    public static final String PER_FAULT = "per-fault";
    public static final List<String> RECLOSE_DRAWS = Arrays.asList(PER_RUN, PER_FAULT);

    /** Instante da falta dentro do segundo da simulação elétrica. */
    static final double FAULT_OFFSET_S = 0.5;
    /** Tempo de processamento do IED legado (LegitimateProtectionIED.delayFromEvent). */
    static final double PROCESSING_DELAY_S = 0.00631;
    /** Volta ao estado anterior no IED legado (GooseCreator). */
    static final double RESET_AFTER_S = 0.1;
    /** Jitter máximo de rede do heartbeat no core (ProtectionIED / GooseCreator). */
    private static final double MAX_NETWORK_DELAY_S = 0.031;
    /** Sem falta nos primeiros segundos: o IED ainda não publicou a 1ª mensagem. */
    static final int FIRST_FAULT_SECOND = 2;
    /** Padrão de arquivos que o RunPlanner passa ao core. */
    static final String SOURCE_PATTERN = "SILVIO_*.out";

    private EventSchedulePlanner() {
    }

    public static boolean isShared(RunSpec spec) {
        return spec.benign != null && SHARED.equals(spec.benign.eventSchedule);
    }

    /** Cronograma pronto para ir nos configs de benign. */
    public static final class Schedule {
        public final int horizonSeconds;
        public final int[] faultSeconds;
        public final int[] breakerFailureSeconds;
        public final List<double[]> statusChanges;
        public final List<String> roles;
        public final Map<String, double[]> substation;
        public final List<String> uncleared;
        /** {tempo morto, fechamento} (s) de cada falta com recloseDraw = per-fault; null por run. */
        public double[][] reclose;
        /**
         * Por IED, [k + 0,5 s; fim] de cada falta, com o fim que a âncora dele
         * usa (ponta remota com svSide = remote; ponta local ou as duas pontas,
         * conforme clearingAnchor). É o que os ataques com "timing" recebem.
         */
        public List<double[][]> faultWindows;

        Schedule(int horizonSeconds, int[] faultSeconds, int[] breakerFailureSeconds, List<double[]> statusChanges,
                 List<String> roles, Map<String, double[]> substation, List<String> uncleared) {
            this.horizonSeconds = horizonSeconds;
            this.faultSeconds = faultSeconds;
            this.breakerFailureSeconds = breakerFailureSeconds;
            this.statusChanges = statusChanges;
            this.roles = roles;
            this.substation = substation;
            this.uncleared = uncleared;
        }
    }

    /**
     * @param electricalDir pasta da simulação elétrica do run (a mesma que vai
     *                      para o core), para medir o fim da falta de cada arquivo
     */
    public static Schedule plan(RunSpec spec, List<RunSpec.Ied> ieds, Path electricalDir) throws IOException {
        BenignDataManager.ElectricalSourcesConfig sources = new BenignDataManager.ElectricalSourcesConfig();
        sources.directory = electricalDir.toString();
        sources.pattern = SOURCE_PATTERN;
        List<Path> files = new ArrayList<>();
        for (String f : BenignDataManager.resolveElectricalSources(sources)) files.add(Paths.get(f));
        double[] clearing = SvFaultProfile.clearingTimes(files);
        List<String> uncleared = new ArrayList<>();
        for (int i = 0; i < clearing.length; i++) {
            if (Double.isNaN(clearing[i])) uncleared.add(files.get(i).getFileName().toString());
        }

        // A2: IEDs cuja merging unit mede a ponta remota ancoram no fim da falta dessa ponta.
        List<Boolean> remote = new ArrayList<>();
        boolean anyRemote = false;
        for (RunSpec.Ied ied : ieds) {
            boolean r = "remote".equals(ied.svSide);
            remote.add(r);
            anyRemote |= r;
        }
        double[] clearingRemote = anyRemote ? SvFaultProfile.clearingTimes(files, SvFaultProfile.REMOTE_END) : clearing;
        // A3: no modo per-end os IEDs locais ancoram no fim da falta da ponta local.
        double[] clearingLocal = PER_END.equals(spec.benign.clearingAnchor)
                ? SvFaultProfile.clearingTimes(files, SvFaultProfile.LOCAL_END) : clearing;

        Map<String, double[]> sub = ReactionModel.resolve(ReactionModel.SUBSTATION,
                spec.benign.substation);
        int horizon = horizonSeconds(spec, ieds);
        List<ReactionModel.Fault> faults = faults(spec.randomSeed, spec.benign.faultProbability,
                sub.get("breakerFailureProbability")[0], horizon, clearing, clearingLocal, clearingRemote);

        List<String> roles = new ArrayList<>();
        List<Map<String, double[]>> params = new ArrayList<>();
        for (RunSpec.Ied ied : ieds) {
            RunSpec.Reaction r = ied.reaction;
            String role = r == null || r.role == null ? ReactionModel.LEGACY : r.role;
            roles.add(role);
            params.add(ReactionModel.resolve(ReactionModel.role(role).params, r == null ? null : r.params));
        }
        // B: religamento sorteado por falta, de um gerador próprio (o principal não muda).
        double[][] reclose = PER_FAULT.equals(spec.benign.recloseDraw)
                ? ReactionModel.recloseDraws(faults.size(), sub,
                        new SplittableRandom(RunPlanner.iedSeed(spec.randomSeed ^ 0x5CED_0003L, 1)))
                : null;
        SplittableRandom reactionRng = new SplittableRandom(RunPlanner.iedSeed(spec.randomSeed ^ 0x5CED_0002L, 1));
        List<double[]> changes = ReactionModel.statusChanges(faults, roles, params, remote, reclose, sub, reactionRng);

        int[] faultSeconds = new int[faults.size()];
        List<Integer> bf = new ArrayList<>();
        for (int i = 0; i < faultSeconds.length; i++) {
            faultSeconds[i] = faults.get(i).second;
            if (faults.get(i).breakerFailure) bf.add(faults.get(i).second);
        }
        Schedule schedule = new Schedule(horizon, faultSeconds, bf.stream().mapToInt(Integer::intValue).toArray(),
                changes, roles, sub, uncleared);
        schedule.reclose = reclose;
        schedule.faultWindows = new ArrayList<>();
        for (int i = 0; i < ieds.size(); i++) {
            double[][] w = new double[faults.size()][];
            for (int j = 0; j < w.length; j++) {
                ReactionModel.Fault f = faults.get(j);
                double end = remote.get(i) ? f.clearingRemote : f.clearing;
                w[j] = new double[]{f.second + FAULT_OFFSET_S, f.second + end};
            }
            schedule.faultWindows.add(w);
        }
        return schedule;
    }

    /**
     * Segundos que o GOOSE pode cobrir: cada heartbeat avança no máximo
     * maxTime + 31 ms, e o IED mais lento define a duração. Faltas sorteadas
     * depois do fim do GOOSE ficam no cronograma mas não aparecem no dataset.
     */
    static int horizonSeconds(RunSpec spec, List<RunSpec.Ied> ieds) {
        long maxTimeMs = 0;
        for (RunSpec.Ied ied : ieds) {
            maxTimeMs = Math.max(maxTimeMs, Long.parseLong(ied.setupIED.maxTime.trim()));
        }
        double perMessage = maxTimeMs / 1000.0 + MAX_NETWORK_DELAY_S;
        return (int) Math.ceil(spec.benign.numberOfMessages * perMessage) + FIRST_FAULT_SECOND;
    }

    /**
     * Cada segundo tem falta com probabilidade faultProbability/100, e cada
     * falta tem falha de disjuntor com a probabilidade da subestação. O gerador
     * é próprio, derivado da seed do run (nunca o ConfigLoader.RNG, que é por
     * JVM de IED), e sempre consome os mesmos números por segundo, então mesma
     * seed dá o mesmo cronograma em qualquer máquina.
     */
    static List<ReactionModel.Fault> faults(long seed, int faultProbability, double breakerFailureProbability,
                                            int horizon, double[] clearing) {
        return faults(seed, faultProbability, breakerFailureProbability, horizon, clearing, clearing, clearing);
    }

    /**
     * @param clearingLocal  âncora dos IEDs locais, por arquivo: o próprio
     *                       {@code clearing} (padrão) ou só a ponta local (A3)
     * @param clearingRemote âncora dos IEDs remotos, por arquivo (A2)
     * Nenhuma das âncoras muda quais segundos têm falta, que segue o
     * {@code clearing} das duas pontas; âncora NaN cai no {@code clearing}.
     */
    static List<ReactionModel.Fault> faults(long seed, int faultProbability, double breakerFailureProbability,
                                            int horizon, double[] clearing, double[] clearingLocal,
                                            double[] clearingRemote) {
        SplittableRandom rng = new SplittableRandom(RunPlanner.iedSeed(seed ^ 0x5CED_0001L, 1));
        double p = faultProbability / 100.0;
        List<ReactionModel.Fault> out = new ArrayList<>();
        for (int k = FIRST_FAULT_SECOND; k < horizon; k++) {
            double fault = rng.nextDouble();
            double bf = rng.nextDouble();
            double clear = clearing[k % clearing.length];
            if (fault < p && !Double.isNaN(clear)) {
                double local = clearingLocal[k % clearingLocal.length];
                out.add(new ReactionModel.Fault(k, Double.isNaN(local) ? clear : local,
                        clearingRemote[k % clearingRemote.length], bf < breakerFailureProbability));
            }
        }
        return out;
    }
}
