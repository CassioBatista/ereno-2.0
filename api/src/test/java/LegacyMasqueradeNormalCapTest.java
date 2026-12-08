import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.ufu.facom.ereno.SubstationNetwork;
import br.ufu.facom.ereno.attacks.uc04.devices.MasqueradeFakeNormalED;
import br.ufu.facom.ereno.config.ConfigLoader;
import br.ufu.facom.ereno.messages.Goose;

/**
 * Legacy uc04 (MasqueradeFakeNormalED): the cap on ConfigLoader.gooseFlow.numberOfMessages made the
 * creator loop forever when the cap sat below the target (standalone attack JVM, static = 0).
 */
class LegacyMasqueradeNormalCapTest {

    private int savedNumberOfMessages;

    @BeforeEach
    void save() {
        savedNumberOfMessages = ConfigLoader.gooseFlow.numberOfMessages;
        ConfigLoader.setSeed(3L);
    }

    @AfterEach
    void restore() {
        ConfigLoader.gooseFlow.numberOfMessages = savedNumberOfMessages;
    }

    private static MasqueradeFakeNormalED attacker() {
        SubstationNetwork network = new SubstationNetwork();
        for (int i = 0; i < 5; i++) {
            network.stationBusMessages.add(new Goose(1, 10 + i, 1, 2.0 * i + 0.5, 2.0 * i + 0.5, "normal"));
        }
        MasqueradeFakeNormalED ied = new MasqueradeFakeNormalED();
        ied.setSubstationNetwork(network);
        return ied;
    }

    @Test
    void capBelowTargetNoLongerHangs() {
        ConfigLoader.gooseFlow.numberOfMessages = 0;
        MasqueradeFakeNormalED ied = attacker();
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> ied.run(50));
        assertTrue(ied.getMessages().size() >= 50, "size " + ied.getMessages().size());
    }

    @Test
    void capAtOrAboveTargetIsKept() {
        // Legacy behaviour where the loop ended: the list stops at numberOfMessages + 1, mid-burst.
        ConfigLoader.gooseFlow.numberOfMessages = 3;
        MasqueradeFakeNormalED ied = attacker();
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> ied.run(4));
        assertEquals(4, ied.getMessages().size());
    }
}
