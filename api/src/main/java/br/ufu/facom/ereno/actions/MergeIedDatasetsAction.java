package br.ufu.facom.ereno.actions;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.logging.Logger;
import java.util.regex.Pattern;

import com.google.gson.Gson;

/**
 * Junta os datasets gerados por IED (um create_benign + create_attack_dataset
 * por IED, cada um na sua JVM) num único CSV/ARFF ordenado pelo timestamp do
 * GOOSE, com uma coluna nova identificando o IED de cada linha.
 *
 * As features de consistência (stDiff, sqDiff, timestampDiff...) NÃO são
 * recalculadas: cada arquivo de entrada já as calculou contra a mensagem
 * anterior do mesmo IED (mesmo GoCB), que é o que um subscriber real compara.
 * Recalcular no arquivo unido compararia linhas de IEDs diferentes.
 *
 * O merge é um k-way merge estável: a menor GooseTimestamp sai primeiro,
 * empate vai para o IED de menor índice, e a ordem interna de cada arquivo é
 * preservada. Não sorteia nada, então não depende de seed.
 *
 * No ARFF, os atributos nominais (goID, gocbRef, ethSrc...) têm domínios fixos
 * no cabeçalho do ARFFWritter; os valores que os IEDs usam e não estão lá são
 * acrescentados ao domínio, senão o Weka rejeita o arquivo.
 *
 * Config:
 * <pre>
 * {"action": "merge_ied_datasets", "format": "csv", "iedColumn": "iedId",
 *  "inputs": [{"iedId": "IED01", "path": "..."}, ...], "output": "..."}
 * </pre>
 */
public final class MergeIedDatasetsAction {

    private static final Logger LOGGER = Logger.getLogger(MergeIedDatasetsAction.class.getName());

    static final String TIMESTAMP_COLUMN = "GooseTimestamp";
    static final String CLASS_COLUMN = "class";
    private static final Pattern ARFF_BARE = Pattern.compile("^[A-Za-z0-9_.:/$+-]+$");

    public static class Config {
        public String action;
        public String description;
        public String format;
        public String iedColumn = "iedId";
        public List<Input> inputs = new ArrayList<>();
        public String output;
    }

    public static class Input {
        public String iedId;
        public String path;

        public Input() {
        }

        public Input(String iedId, String path) {
            this.iedId = iedId;
            this.path = path;
        }
    }

    private MergeIedDatasetsAction() {
    }

    public static void execute(String configPath) throws IOException {
        Config config;
        try (BufferedReader r = Files.newBufferedReader(Paths.get(configPath), StandardCharsets.UTF_8)) {
            config = new Gson().fromJson(r, Config.class);
        }
        if (config == null || config.inputs == null || config.inputs.isEmpty() || config.output == null) {
            throw new IllegalArgumentException("merge_ied_datasets needs 'inputs' and 'output'");
        }
        String format = config.format != null ? config.format.toLowerCase(Locale.ROOT)
                : config.output.toLowerCase(Locale.ROOT).endsWith(".arff") ? "arff" : "csv";
        String column = config.iedColumn == null || config.iedColumn.isBlank() ? "iedId" : config.iedColumn.trim();
        merge(config.inputs, format, column, Paths.get(config.output));
    }

    public static void merge(List<Input> inputs, String format, String iedColumn, Path output) throws IOException {
        Set<String> ids = new LinkedHashSet<>();
        for (Input in : inputs) {
            if (in.iedId == null || in.iedId.isBlank() || in.path == null) {
                throw new IllegalArgumentException("Every input needs 'iedId' and 'path'");
            }
            if (!ids.add(in.iedId)) {
                throw new IllegalArgumentException("Duplicate iedId: " + in.iedId);
            }
        }
        if (output.getParent() != null) Files.createDirectories(output.getParent());
        LOGGER.info(() -> "Merging " + inputs.size() + " IED datasets (" + format + ") into " + output);
        long rows;
        if ("csv".equals(format)) {
            rows = mergeCsv(inputs, iedColumn, output);
        } else if ("arff".equals(format)) {
            rows = mergeArff(inputs, iedColumn, output);
        } else {
            throw new IllegalArgumentException("Unsupported format: " + format + " (csv or arff)");
        }
        final long total = rows;
        LOGGER.info(() -> "Merged " + total + " rows into " + output);
    }

    // --- CSV -----------------------------------------------------------------

    private static long mergeCsv(List<Input> inputs, String iedColumn, Path output) throws IOException {
        List<Source> sources = new ArrayList<>();
        try {
            String header = null;
            int tsIndex = -1;
            for (int i = 0; i < inputs.size(); i++) {
                BufferedReader r = Files.newBufferedReader(Paths.get(inputs.get(i).path), StandardCharsets.UTF_8);
                Source s = new Source(i, inputs.get(i).iedId, r);
                sources.add(s);
                String h = s.nextNonBlank();
                if (h == null) throw new IOException("Empty dataset: " + inputs.get(i).path);
                if (header == null) {
                    header = h;
                    List<String> cols = splitTrim(h);
                    tsIndex = cols.indexOf(TIMESTAMP_COLUMN);
                    if (tsIndex < 0) throw new IOException("No " + TIMESTAMP_COLUMN + " column in " + inputs.get(i).path);
                    if (!CLASS_COLUMN.equals(cols.get(cols.size() - 1))) {
                        throw new IOException("Last column must be '" + CLASS_COLUMN + "' in " + inputs.get(i).path);
                    }
                } else if (!header.equals(h)) {
                    throw new IOException("Header of " + inputs.get(i).path + " differs from " + inputs.get(0).path);
                }
            }
            for (Source s : sources) s.tsIndex = tsIndex;

            try (BufferedWriter w = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
                w.write(insertBeforeLast(header, iedColumn));
                w.write('\n');
                return kWayMerge(sources, w);
            }
        } finally {
            closeAll(sources);
        }
    }

    // --- ARFF ----------------------------------------------------------------

    private static final class Attribute {
        final String name;
        final int lineIndex;
        final Set<String> domain; // null when not nominal
        final Set<String> added = new LinkedHashSet<>();

        Attribute(String name, int lineIndex, Set<String> domain) {
            this.name = name;
            this.lineIndex = lineIndex;
            this.domain = domain;
        }
    }

    private static long mergeArff(List<Input> inputs, String iedColumn, Path output) throws IOException {
        // Cabeçalho: lido do primeiro arquivo, os outros têm de ser idênticos.
        List<String> headerLines = null;
        for (Input in : inputs) {
            List<String> h = readArffHeader(Paths.get(in.path));
            if (headerLines == null) headerLines = h;
            else if (!headerLines.equals(h)) {
                throw new IOException("ARFF header of " + in.path + " differs from " + inputs.get(0).path);
            }
        }
        List<Attribute> attrs = parseAttributes(headerLines);
        if (attrs.isEmpty() || !CLASS_COLUMN.equals(attrs.get(attrs.size() - 1).name)) {
            throw new IOException("Last ARFF attribute must be '" + CLASS_COLUMN + "'");
        }
        int tsIndex = -1;
        for (int i = 0; i < attrs.size(); i++) {
            if (TIMESTAMP_COLUMN.equals(attrs.get(i).name)) tsIndex = i;
        }
        if (tsIndex < 0) throw new IOException("No " + TIMESTAMP_COLUMN + " attribute");

        // 1ª passada: valores nominais fora do domínio declarado.
        for (Input in : inputs) {
            try (BufferedReader r = Files.newBufferedReader(Paths.get(in.path), StandardCharsets.UTF_8)) {
                skipArffHeader(r);
                String line;
                while ((line = r.readLine()) != null) {
                    if (isArffSkippable(line)) continue;
                    List<String> values = splitTrim(line);
                    if (values.size() != attrs.size()) {
                        throw new IOException("Row with " + values.size() + " values, expected " + attrs.size()
                                + " in " + in.path);
                    }
                    for (int i = 0; i < attrs.size(); i++) {
                        Attribute a = attrs.get(i);
                        if (a.domain == null) continue;
                        String v = unquote(values.get(i));
                        if (!"?".equals(v) && !a.domain.contains(v)) a.added.add(v);
                    }
                }
            }
        }

        List<String> outHeader = new ArrayList<>(headerLines);
        for (Attribute a : attrs) {
            if (a.domain == null || a.added.isEmpty()) continue;
            final Attribute attr = a;
            LOGGER.info(() -> "ARFF: extending domain of '" + attr.name + "' with " + attr.added);
            String line = outHeader.get(a.lineIndex);
            int close = line.lastIndexOf('}');
            StringBuilder extra = new StringBuilder();
            for (String v : a.added) {
                if (!a.domain.isEmpty() || extra.length() > 0) extra.append(", ");
                extra.append(arffValue(v));
            }
            outHeader.set(a.lineIndex, line.substring(0, close) + extra + line.substring(close));
        }
        StringBuilder iedAttr = new StringBuilder("@attribute ").append(arffValue(iedColumn)).append(" {");
        for (int i = 0; i < inputs.size(); i++) {
            if (i > 0) iedAttr.append(", ");
            iedAttr.append(arffValue(inputs.get(i).iedId));
        }
        iedAttr.append('}');
        outHeader.add(attrs.get(attrs.size() - 1).lineIndex, iedAttr.toString());

        // 2ª passada: merge.
        List<Source> sources = new ArrayList<>();
        try {
            for (int i = 0; i < inputs.size(); i++) {
                BufferedReader r = Files.newBufferedReader(Paths.get(inputs.get(i).path), StandardCharsets.UTF_8);
                Source s = new Source(i, inputs.get(i).iedId, r);
                sources.add(s);
                skipArffHeader(r);
                s.arff = true;
                s.tsIndex = tsIndex;
            }
            try (BufferedWriter w = Files.newBufferedWriter(output, StandardCharsets.UTF_8)) {
                for (String h : outHeader) {
                    w.write(h);
                    w.write('\n');
                }
                return kWayMerge(sources, w);
            }
        } finally {
            closeAll(sources);
        }
    }

    private static List<String> readArffHeader(Path file) throws IOException {
        List<String> lines = new ArrayList<>();
        try (BufferedReader r = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
            String line;
            while ((line = r.readLine()) != null) {
                lines.add(line);
                if (line.trim().toLowerCase(Locale.ROOT).startsWith("@data")) return lines;
            }
        }
        throw new IOException("No @data section in " + file);
    }

    private static void skipArffHeader(BufferedReader r) throws IOException {
        String line;
        while ((line = r.readLine()) != null) {
            if (line.trim().toLowerCase(Locale.ROOT).startsWith("@data")) return;
        }
        throw new IOException("No @data section");
    }

    private static List<Attribute> parseAttributes(List<String> header) {
        List<Attribute> attrs = new ArrayList<>();
        for (int i = 0; i < header.size(); i++) {
            String t = header.get(i).trim();
            if (!t.toLowerCase(Locale.ROOT).startsWith("@attribute")) continue;
            String rest = t.substring("@attribute".length()).trim();
            String name;
            String type;
            if (rest.startsWith("'") || rest.startsWith("\"")) {
                char q = rest.charAt(0);
                int end = rest.indexOf(q, 1);
                name = rest.substring(1, end);
                type = rest.substring(end + 1).trim();
            } else {
                int sp = indexOfWhitespace(rest);
                name = sp < 0 ? rest : rest.substring(0, sp);
                type = sp < 0 ? "" : rest.substring(sp).trim();
            }
            Set<String> domain = null;
            if (type.startsWith("{")) {
                domain = new LinkedHashSet<>();
                String inner = type.substring(1, type.lastIndexOf('}'));
                for (String v : splitTrim(inner)) {
                    if (!v.isEmpty()) domain.add(unquote(v));
                }
            }
            attrs.add(new Attribute(name, i, domain));
        }
        return attrs;
    }

    private static boolean isArffSkippable(String line) {
        String t = line.trim();
        return t.isEmpty() || t.startsWith("%");
    }

    // --- shared --------------------------------------------------------------

    /** Um arquivo de entrada sendo lido em ordem, com a linha corrente e seu timestamp. */
    private static final class Source {
        final int index;
        final String iedId;
        final BufferedReader reader;
        int tsIndex;
        boolean arff;
        String line;
        double ts;

        Source(int index, String iedId, BufferedReader reader) {
            this.index = index;
            this.iedId = iedId;
            this.reader = reader;
        }

        String nextNonBlank() throws IOException {
            String l;
            while ((l = reader.readLine()) != null) {
                if (arff ? !isArffSkippable(l) : !l.trim().isEmpty()) return l;
            }
            return null;
        }

        boolean advance() throws IOException {
            line = nextNonBlank();
            if (line == null) return false;
            List<String> v = splitTrim(line);
            if (tsIndex >= v.size()) throw new IOException("Row without " + TIMESTAMP_COLUMN + ": " + line);
            try {
                ts = Double.parseDouble(v.get(tsIndex));
            } catch (NumberFormatException e) {
                throw new IOException("Bad " + TIMESTAMP_COLUMN + " '" + v.get(tsIndex) + "' in row: " + line);
            }
            return true;
        }
    }

    private static long kWayMerge(List<Source> sources, BufferedWriter w) throws IOException {
        PriorityQueue<Source> heap = new PriorityQueue<>((a, b) -> {
            int c = Double.compare(a.ts, b.ts);
            return c != 0 ? c : Integer.compare(a.index, b.index);
        });
        for (Source s : sources) {
            if (s.advance()) heap.add(s);
        }
        long rows = 0;
        while (!heap.isEmpty()) {
            Source s = heap.poll();
            String out = s.arff
                    ? insertBeforeLast(s.line, arffValue(s.iedId))
                    : insertBeforeLast(s.line, s.iedId);
            w.write(out);
            w.write('\n');
            rows++;
            if (s.advance()) heap.add(s);
        }
        return rows;
    }

    /** Insere um campo antes do último (a classe), mantendo o resto da linha intacto. */
    static String insertBeforeLast(String line, String field) {
        int comma = line.lastIndexOf(',');
        if (comma < 0) throw new IllegalArgumentException("Row has a single column: " + line);
        return line.substring(0, comma) + "," + field + line.substring(comma);
    }

    static String arffValue(String v) {
        if (ARFF_BARE.matcher(v).matches()) return v;
        return "'" + v.replace("\\", "\\\\").replace("'", "\\'") + "'";
    }

    private static String unquote(String v) {
        if (v.length() >= 2 && (v.charAt(0) == '\'' || v.charAt(0) == '"') && v.charAt(v.length() - 1) == v.charAt(0)) {
            return v.substring(1, v.length() - 1).replace("\\'", "'").replace("\\\\", "\\");
        }
        return v;
    }

    private static List<String> splitTrim(String line) {
        List<String> out = new ArrayList<>();
        for (String p : line.split(",", -1)) out.add(p.trim());
        return out;
    }

    private static int indexOfWhitespace(String s) {
        for (int i = 0; i < s.length(); i++) {
            if (Character.isWhitespace(s.charAt(i))) return i;
        }
        return -1;
    }

    private static void closeAll(List<Source> sources) {
        for (Source s : sources) {
            try {
                s.reader.close();
            } catch (IOException ignored) {
                // leitura já terminou
            }
        }
    }
}
