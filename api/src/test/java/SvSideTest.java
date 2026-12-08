import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.google.gson.JsonObject;

import br.ufu.facom.ereno.benign.uc00.creator.SVCreator;
import br.ufu.facom.ereno.benign.uc00.devices.MergingUnit;
import br.ufu.facom.ereno.messages.Sv;

/**
 * svSide (opt-in): a merging unit publishes the local end (sb, columns 1-3
 * and 7-9 of the .out) by default, or the remote end (sm, columns 4-6 and
 * 10-12) when asked.
 */
public class SvSideTest {

    /** A 13-column .out whose column c of row r holds 100 * c + r, so each value names its column. */
    private static Path syntheticOut(int rows) throws Exception {
        Path f = Files.createTempFile("svside", ".out");
        List<String> lines = new ArrayList<>();
        lines.add("");
        for (int r = 0; r < rows; r++) {
            StringBuilder sb = new StringBuilder(String.format(java.util.Locale.ROOT, "  %.4f", r * 0.001));
            for (int c = 1; c <= 12; c++) sb.append("  ").append(100 * c + r);
            lines.add(sb.toString());
        }
        Files.write(f, lines, StandardCharsets.US_ASCII);
        f.toFile().deleteOnExit();
        return f;
    }

    private static List<Sv> generate(SVCreator.Side side) throws Exception {
        MergingUnit mu = new MergingUnit(new String[]{syntheticOut(5).toString()});
        if (side != null) mu.setSide(side);
        mu.runWithStride(5, 1);
        return mu.getMessages();
    }

    @Test
    void defaultIsLocalEnd() throws Exception {
        Sv sv = generate(null).get(2);
        assertEquals(102f, sv.getiA());
        assertEquals(302f, sv.getiC());
        assertEquals(702f, sv.getvA());
        assertEquals(902f, sv.getvC());
    }

    @Test
    void remoteEndReadsSerraDaMesaColumns() throws Exception {
        List<Sv> local = generate(SVCreator.Side.LOCAL);
        List<Sv> remote = generate(SVCreator.Side.REMOTE);
        assertEquals(local.size(), remote.size());
        for (int r = 0; r < remote.size(); r++) {
            Sv sv = remote.get(r);
            assertEquals(local.get(r).getRawTime(), sv.getRawTime());
            assertEquals(400f + r, sv.getiA());
            assertEquals(500f + r, sv.getiB());
            assertEquals(600f + r, sv.getiC());
            assertEquals(1000f + r, sv.getvA());
            assertEquals(1100f + r, sv.getvB());
            assertEquals(1200f + r, sv.getvC());
        }
    }

    @Test
    void sideParsing() {
        assertEquals(SVCreator.Side.LOCAL, SVCreator.Side.parse(null));
        assertEquals(SVCreator.Side.LOCAL, SVCreator.Side.parse(" "));
        assertEquals(SVCreator.Side.REMOTE, SVCreator.Side.parse("Remote"));
        assertThrows(IllegalArgumentException.class, () -> SVCreator.Side.parse("far"));
    }

    @Test
    void plannerEmitsSvSideOnlyWhenAsked(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        JsonObject spec = MultiIedRunTest.twoIedSpec("csv");
        spec.getAsJsonArray("ieds").get(1).getAsJsonObject().addProperty("svSide", "remote");
        new br.ufu.facom.ereno.api.RunPlanner(RunsApiTest.ELECTRICAL).plan(MultiIedRunTest.parse(spec), dir);
        List<String> sides = new ArrayList<>();
        try (java.util.stream.Stream<Path> w = Files.walk(dir.resolve("steps"))) {
            w.filter(p -> p.getFileName().toString().equals("create_benign.json")).sorted().forEach(p -> {
                try {
                    JsonObject gen = com.google.gson.JsonParser.parseString(Files.readString(p))
                            .getAsJsonObject().getAsJsonObject("generation");
                    sides.add(gen.has("svSide") ? gen.get("svSide").getAsString() : "absent");
                } catch (java.io.IOException e) {
                    throw new java.io.UncheckedIOException(e);
                }
            });
        }
        assertEquals(List.of("absent", "remote"), sides);
    }

    @Test
    void validatorChecksSvSide() {
        JsonObject spec = MultiIedRunTest.twoIedSpec("csv");
        assertFalse(MultiIedRunTest.errorFields(spec).contains("ieds[1].svSide"));
        JsonObject second = spec.getAsJsonArray("ieds").get(1).getAsJsonObject();
        second.addProperty("svSide", "remote");
        assertFalse(MultiIedRunTest.errorFields(spec).contains("ieds[1].svSide"));
        second.addProperty("svSide", "far");
        assertTrue(MultiIedRunTest.errorFields(spec).contains("ieds[1].svSide"));
    }
}
