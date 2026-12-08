import java.util.Arrays;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.ufu.facom.ereno.attacks.timing.EventTimeline;

/** Change C: the interval arithmetic the synchronized attacks rely on. */
public class EventTimelineTest {

    @Test
    void eventWindowsComeInPairsAndAnUnpairedChangeLatches() {
        EventTimeline t = new EventTimeline(new double[][]{{5.5, 5.56}, {2.5, 2.6}}, new double[]{2.55, 2.7, 5.6, 6.2, 9.0});
        assertArrayEquals(new double[]{2.5, 2.6}, t.faultWindows().get(0), "faults sorted by start");
        List<double[]> finite = t.finiteEventWindows();
        assertEquals(2, finite.size());
        assertArrayEquals(new double[]{5.6, 6.2}, finite.get(1));
        assertArrayEquals(new double[]{9.0, 20.0}, t.latchedEventWindow(20.0).get(0));
        assertTrue(new EventTimeline(null, new double[]{1, 2}).latchedEventWindow(20.0).isEmpty());
    }

    @Test
    void complementClipAndWiden() {
        List<double[]> busy = Arrays.asList(new double[]{3, 4}, new double[]{1, 2}, new double[]{3.5, 5});
        List<double[]> free = EventTimeline.complement(busy, 0, 10);
        assertEquals(3, free.size());
        assertArrayEquals(new double[]{0, 1}, free.get(0));
        assertArrayEquals(new double[]{2, 3}, free.get(1));
        assertArrayEquals(new double[]{5, 10}, free.get(2));
        assertTrue(EventTimeline.clip(busy, 0, 0.5).isEmpty(), "nothing in [0, 0.5]");
        List<double[]> clipped = EventTimeline.clip(busy, 3.2, 3.8);
        assertEquals(2, clipped.size());
        assertArrayEquals(new double[]{3.2, 3.8}, clipped.get(0));
        assertArrayEquals(new double[]{3.5, 3.8}, clipped.get(1));
        assertArrayEquals(new double[]{0.9, 2.1}, EventTimeline.widen(busy, 0.1).get(1), 1e-12);
    }

    @Test
    void sampleStaysInsideTheWindowsAndCoversThem() {
        List<double[]> w = Arrays.asList(new double[]{1, 1.1}, new double[]{5, 5.9});
        Random rng = new Random(1);
        int inSecond = 0;
        for (int i = 0; i < 10_000; i++) {
            double x = EventTimeline.sample(w, rng);
            assertTrue((x >= 1 && x < 1.1) || (x >= 5 && x < 5.9), "outside the windows: " + x);
            if (x >= 5) inSecond++;
        }
        // uniform over the union: 0.9 of 1.0 s falls in the second window
        assertEquals(0.9, inSecond / 10_000.0, 0.02);
        assertThrows(IllegalStateException.class, () -> EventTimeline.sample(List.of(), rng));
    }
}
