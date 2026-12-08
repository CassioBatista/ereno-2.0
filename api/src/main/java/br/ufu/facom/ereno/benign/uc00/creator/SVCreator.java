package br.ufu.facom.ereno.benign.uc00.creator;

import br.ufu.facom.ereno.general.IED;
import br.ufu.facom.ereno.benign.uc00.devices.MergingUnit;
import br.ufu.facom.ereno.messages.Sv;

import java.io.*;
import java.util.ArrayList;
import java.util.Scanner;
import java.util.StringTokenizer;
import java.util.logging.Logger;

public class SVCreator implements MessageCreator {

    /**
     * Ponta da linha em que a merging unit está (opt-in). Cada .out simula a
     * mesma linha vista das duas subestações; LOCAL é o que o ERENO sempre
     * publicou. Os nomes das colunas no dataset (isb*, vsb*) não mudam: eles
     * passam a significar "corrente e tensão da própria ponta".
     */
    public enum Side {
        /** Samambaia (sb): isbA-C, vsbA-C, colunas 1-3 e 7-9 do .out. */
        LOCAL(1, 2, 3, 7, 8, 9),
        /** Serra da Mesa (sm): ismA-C, vsmA-C, colunas 4-6 e 10-12 do .out. */
        REMOTE(4, 5, 6, 10, 11, 12);

        private final int[] cols;

        Side(int... cols) {
            this.cols = cols;
        }

        /** "local" ou "remote" (sem diferenciar maiúsculas); ausente = LOCAL. */
        public static Side parse(String value) {
            if (value == null || value.trim().isEmpty()) return LOCAL;
            switch (value.trim().toLowerCase(java.util.Locale.ROOT)) {
                case "local":
                    return LOCAL;
                case "remote":
                    return REMOTE;
                default:
                    throw new IllegalArgumentException("svSide must be \"local\" or \"remote\", got \"" + value + "\"");
            }
        }
    }

    private float offset = 0;
    private final String[] payloadFiles;
    private final int stride;
    private final Side side;
    private MergingUnit mu; // MU at the line end chosen by side (sb by default)
    String[] columnsTitle = {
            "Time",
            "isbA", "isbB", "isbC",  // Current substation Samambaia
            "ismA", "ismB", "ismC",  // Current substation Serra da mesa
            "vsbA", "vsbB", "vsbC",  // Voltage Samambaia
            "vsmA", "vsmB", "vsmC"}; // Voltage substation Serra da mesa

    public SVCreator(String[] payloadFiles) {
        this(payloadFiles, 1);
    }

    /**
     * @param stride keep every Nth row from the .out files; 1 = full 4763 sps
     *               fidelity (legacy), N > 1 = decimated waveform.
     */
    public SVCreator(String[] payloadFiles, int stride) {
        this(payloadFiles, stride, Side.LOCAL);
    }

    /** @param side ponta da linha cujas correntes e tensões o SV publica. */
    public SVCreator(String[] payloadFiles, int stride, Side side) {
        this.payloadFiles = payloadFiles;
        this.stride = Math.max(1, stride);
        this.side = side == null ? Side.LOCAL : side;
    }

    /** Amostra SV no instante {@code time} com os seis canais da ponta escolhida. */
    private Sv sample(float time, Float[] v) {
        int[] c = side.cols;
        return new Sv(time, v[c[0]], v[c[1]], v[c[2]], v[c[3]], v[c[4]], v[c[5]]);
    }

    @Override
    public void generate(IED ied, int numberOfSVMessages) {
        this.mu = (MergingUnit) ied;

        ArrayList<Float[]> allElectricalMeassures = parseElectricalMeasurementsFromCsv(payloadFiles, 1, columnsTitle);

        Logger.getLogger("SVCreator.generate()").info("Generating " + numberOfSVMessages
                + " SV messages (stride=" + stride + ").");
        Logger.getLogger("SVCreator.generate()").info(+allElectricalMeassures.size() + " lines available.");
        int countMessages = 0;
        while (mu.getMessages().size() < numberOfSVMessages) {
            for (int rowIdx = 0; rowIdx < allElectricalMeassures.size(); rowIdx += stride) {
                Float[] lines = allElectricalMeassures.get(rowIdx);
                countMessages = countMessages + 1;
                if (countMessages % 4763 == 0) {
                    offset = offset + 1;
                    Logger.getLogger(" ").info(+countMessages+" messages SV. Finished one electrical file: 4763 multiple: " + countMessages / 4763);
                }
                if (mu.getMessages().size() < numberOfSVMessages) {
                    mu.addMessage(sample(offset + lines[0], lines));
                } else {
                    Logger.getLogger("SVCreator.generate()").info(+mu.getMessages().size() + " SV messages generated.");
                    break;
                }
            }
            // After each full file pass, bump offset by the file's effective duration
            // so successive passes don't reuse identical timestamps. The legacy code
            // relied on the count%4763==0 increment, which only fires for stride=1.
            if (stride > 1 && mu.getMessages().size() < numberOfSVMessages) {
                offset = offset + 1;
            }
        }
    }

    /**
     * Modo cronograma (opt-in): um segundo de SV por segundo de GOOSE, com a
     * falta só nos segundos do cronograma compartilhado.
     *
     * Cada .out é uma simulação de 1 s: regime até 0,5 s, falta em 0,5 s,
     * eliminada por volta de 0,65 s. O segundo k usa o arquivo k mod n:
     * - em segundo com falta, o arquivo inteiro, exceto [0; 0,1), que é o
     *   transitório de partida da simulação (começa em zero);
     * - nos demais, regime permanente: toda amostra fora de [0,1; 0,5) é
     *   trocada pela amostra 0,4 s (24 ciclos a 60 Hz, 20 a 50 Hz) antes ou
     *   depois, então a forma de onda segue com fase contínua.
     * O instante de cada amostra é k + tempo da linha, sempre crescente; o
     * modo legado repetia [0; 1) por arquivo e voltava no tempo.
     *
     * Não usa o RNG: o mesmo cronograma dá o mesmo SV em toda JVM de IED,
     * que é o que acontece quando vários IEDs assinam a mesma merging unit.
     *
     * @param seconds      número de segundos a gerar (0 .. seconds-1)
     * @param faultSeconds segundos com falta, em qualquer ordem
     */
    public void generateScheduled(IED ied, int seconds, int[] faultSeconds) {
        this.mu = (MergingUnit) ied;
        java.util.Set<Integer> faults = new java.util.HashSet<>();
        for (int s : faultSeconds) faults.add(s);

        java.util.List<ArrayList<Float[]>> files = new ArrayList<>();
        for (String file : payloadFiles) {
            ArrayList<Float[]> rows = parseElectricalMeasurementsFromCsv(new String[]{file}, 1, columnsTitle);
            if (rows.size() < 2) {
                throw new IllegalStateException("Electrical source has fewer than 2 rows: " + file);
            }
            files.add(rows);
        }

        for (int k = 0; k < seconds; k++) {
            ArrayList<Float[]> rows = files.get(k % files.size());
            boolean fault = faults.contains(k);
            float base = rows.get(0)[0];
            double dt = rows.get(1)[0] - base;
            int shift = (int) Math.round(0.4 / dt);
            for (int i = 0; i < rows.size(); i += stride) {
                double rel = rows.get(i)[0] - base;
                int src = i;
                if (rel < 0.1) {
                    src = i + shift;
                } else if (!fault) {
                    while (rows.get(src)[0] - base >= 0.5 && src - shift >= 0) src -= shift;
                }
                Float[] v = rows.get(Math.min(src, rows.size() - 1));
                mu.addMessage(sample(k + (float) rel, v));
            }
        }
        Logger.getLogger("SVCreator.generateScheduled()").info(mu.getMessages().size()
                + " SV messages over " + seconds + " s, " + faults.size() + " fault seconds (stride=" + stride
                + ", side=" + side + ").");
    }

    protected ArrayList<Float[]> parseElectricalMeasurementsFromCsv(String[] files, int scale, String columns[]) {
        ArrayList<Float[]> formatedCSVFile = new ArrayList<>();

        for (String file : files) {
            try {
                File myObj = new File(file);
                try (Scanner myReader = new Scanner(myObj)) {
                    myReader.nextLine(); // Skip blank line
                    while (myReader.hasNextLine()) {
                        String data = myReader.nextLine();
                        if (data.length() > 1) {
                            while (data.charAt(0) == ' ') {
                                data = data.substring(1, data.length());
                            }

                            while (data.trim().contains("  ")) {
                                data = data.replace("  ", " ");
                            }

                            data = data.replace(" ", ",");

                            StringTokenizer stringTokenizer = new StringTokenizer(data, ",", true);
                            int t = 0;
                            Float[] tokenLine = new Float[columns.length];
                            while (stringTokenizer.hasMoreTokens()) {
                                t++;
                                String next = stringTokenizer.nextToken();
                                if (!next.contains(",")) {
                                    float feature = Float.valueOf(next) * scale;
                                    int column = ((t + 1) / 2) - 1;
                                    if (mu.getInitialTimestamp()>0) {
                                        if (columns[column].equalsIgnoreCase("Time")) {
                                            feature = feature + mu.getInitialTimestamp();
                                        }
                                    }
                                    tokenLine[column] = feature;
                                }
                            }
                            formatedCSVFile.add(tokenLine);
                        }
                    }
                }
            } catch (FileNotFoundException e) {
                System.out.println("Erro: " + e.getLocalizedMessage());
            }
        }
        return formatedCSVFile;
    }

}
