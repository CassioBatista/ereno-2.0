import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Comparator;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import br.ufu.facom.ereno.api.RunManager;
import br.ufu.facom.ereno.api.RunPlanner;
import br.ufu.facom.ereno.api.RunSpec;

/**
 * Pins the bytes of a one-IED run. The hashes were taken on 75f0f39, before
 * multi-IED support existed: a one-IED spec (the old shape, with top-level
 * setupIED/gooseFlow) must keep producing exactly the same dataset.
 */
public class SingleIedBaselineTest {

    static final String CSV_SHA256 = "05e57ee2fd3ec80ae0a74cf2136bc1594382bebf94494f9c726ceff87b77d828";
    static final String ARFF_SHA256 = "1847869f0bc82a8735da5cd1882fdaca70fd0df33c241e79e0b323e21dab8444";

    @Test
    void oneIedRunKeepsItsBytes() throws Exception {
        Path tmp = Files.createTempDirectory("runs-baseline");
        RunManager runs = new RunManager(tmp, Paths.get("").toAbsolutePath(),
                new RunPlanner(RunsApiTest.ELECTRICAL), RunManager.defaultChildCommand(), 1);
        try {
            assertEquals(CSV_SHA256, sha256(runs, spec("csv")), "csv bytes changed");
            assertEquals(ARFF_SHA256, sha256(runs, spec("arff")), "arff bytes changed");
        } finally {
            runs.shutdown();
            try (Stream<Path> w = Files.walk(tmp)) {
                w.sorted(Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
    }

    static RunSpec spec(String format) {
        JsonObject json = RunsApiTest.validSpec("baseline");
        json.getAsJsonObject("output").addProperty("format", format);
        json.getAsJsonArray("attacks").add(RunsApiTest.attack(RunsApiTest.readTemplate("uc08_grayhole")));
        return new Gson().fromJson(json, RunSpec.class);
    }

    static String sha256(RunManager runs, RunSpec spec) throws Exception {
        RunManager.RunStatus st = runs.submit(spec);
        long deadline = System.currentTimeMillis() + 180_000;
        while (runs.get(st.id).state == RunManager.State.QUEUED || runs.get(st.id).state == RunManager.State.RUNNING) {
            if (System.currentTimeMillis() > deadline) throw new AssertionError("run timed out");
            Thread.sleep(200);
        }
        RunManager.RunStatus done = runs.get(st.id);
        assertEquals(RunManager.State.SUCCEEDED, done.state, done.error + "\n" + runs.logTail(st.id, 4000));
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = Files.newInputStream(runs.runDir(st.id).resolve(done.outputFile))) {
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
