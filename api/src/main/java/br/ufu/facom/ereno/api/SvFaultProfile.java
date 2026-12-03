package br.ufu.facom.ereno.api;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Mede, em cada simulação elétrica (.out de 1 s), quando a falta de 0,5 s é
 * eliminada, para o cronograma compartilhado ancorar a abertura do disjuntor
 * no que o SV mostra (decisão de 2026-12-03; ver
 * .claude/docs/iec61850-ied-reaction.md, §5.3, opção A).
 *
 * Critério: RMS de 1 ciclo (79 amostras de 0,21 ms ≈ 16,6 ms) do maior dos
 * seis canais de corrente; limiar = pré-falta + 25% de (pico − pré-falta);
 * fim da falta = última janela acima do limiar dentro de [0,5; 1). Medido em
 * 2026-12-03: res10 ≈ 0,56 s, res50 ≈ 0,64 s, res100 ≈ 0,65 s. Alguns
 * arquivos (r122–r132) mantêm a falta até o fim do segundo; para eles o
 * resultado é NaN e o planejador não sorteia falta nesses segundos.
 */
final class SvFaultProfile {

    /** Fim da falta depois disto conta como "não eliminada dentro da simulação". */
    static final double NOT_CLEARED_AFTER_S = 0.95;
    private static final int CYCLE_SAMPLES = 79;
    private static final Map<Path, double[]> CACHE = new ConcurrentHashMap<>();

    private SvFaultProfile() {
    }

    /** Fim da falta (s, relativo ao início do arquivo) de cada arquivo, na ordem dada; NaN se não eliminada. */
    static double[] clearingTimes(List<Path> files) throws IOException {
        double[] out = new double[files.size()];
        for (int i = 0; i < out.length; i++) out[i] = clearingTime(files.get(i));
        return out;
    }

    static double clearingTime(Path file) throws IOException {
        Path key = file.toAbsolutePath().normalize();
        double[] cached = CACHE.get(key);
        if (cached != null) return cached[0];
        double v = measure(key);
        CACHE.put(key, new double[]{v});
        return v;
    }

    private static double measure(Path file) throws IOException {
        List<double[]> rows = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(file, StandardCharsets.US_ASCII)) {
            String line;
            boolean first = true;
            while ((line = r.readLine()) != null) {
                if (first) { // a 1ª linha do .out é em branco (o SVCreator também pula)
                    first = false;
                    continue;
                }
                String s = line.trim();
                if (s.isEmpty()) continue;
                String[] tok = s.split("\\s+");
                if (tok.length < 7) continue;
                double[] row = new double[7];
                for (int c = 0; c < 7; c++) row[c] = Double.parseDouble(tok[c]);
                rows.add(row);
            }
        }
        int n = rows.size();
        if (n <= CYCLE_SAMPLES) return Double.NaN;
        double base = rows.get(0)[0];

        double[] sums = new double[7];
        double[] rms = new double[n];
        for (int i = 0; i < n; i++) {
            double[] row = rows.get(i);
            for (int c = 1; c <= 6; c++) {
                sums[c] += row[c] * row[c];
                if (i >= CYCLE_SAMPLES) {
                    double old = rows.get(i - CYCLE_SAMPLES)[c];
                    sums[c] -= old * old;
                }
            }
            if (i >= CYCLE_SAMPLES - 1) {
                double m = 0;
                for (int c = 1; c <= 6; c++) m = Math.max(m, Math.sqrt(Math.max(0, sums[c]) / CYCLE_SAMPLES));
                rms[i] = m;
            }
        }

        double pre = 0;
        double peak = 0;
        for (int i = CYCLE_SAMPLES - 1; i < n; i++) {
            double t = rows.get(i)[0] - base;
            if (t >= 0.2 && t < 0.5) pre = Math.max(pre, rms[i]);
            if (t >= 0.5 && t < 0.9) peak = Math.max(peak, rms[i]);
        }
        if (peak <= pre) return Double.NaN;
        double threshold = pre + 0.25 * (peak - pre);
        double clear = Double.NaN;
        for (int i = CYCLE_SAMPLES - 1; i < n; i++) {
            double t = rows.get(i)[0] - base;
            if (t >= 0.5 && rms[i] > threshold) clear = t;
        }
        return clear >= NOT_CLEARED_AFTER_S ? Double.NaN : clear;
    }
}
