import java.time.Duration;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;

import br.ufu.facom.ereno.attacks.uc03.devices.MasqueradeFakeFaultIED;
import br.ufu.facom.ereno.benign.uc00.devices.LegitimateProtectionIED;
import br.ufu.facom.ereno.config.ConfigLoader;
import br.ufu.facom.ereno.messages.Goose;

/**
 * Legacy uc03 (MasqueradeFakeFaultIED): the cap on ConfigLoader.gooseFlow.numberOfMessages made the
 * creator loop forever when the cap sat below the target (standalone attack JVM, static = 0).
 */
class LegacyMasqueradeFaultCapTest {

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

    private static MasqueradeFakeFaultIED attacker() {
        LegitimateProtectionIED victim = new LegitimateProtectionIED();
        for (int i = 0; i < 40; i++) {
            victim.addMessage(new Goose(0, 10, 1 + i, 1.0 * i + 0.01, 0.01, "normal"));
        }
        return new MasqueradeFakeFaultIED(victim);
    }

    @Test
    void capBelowTargetNoLongerHangs() {
        ConfigLoader.gooseFlow.numberOfMessages = 0;
        MasqueradeFakeFaultIED ied = attacker();
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> ied.run(50));
        assertTrue(ied.getMessages().size() >= 50, "size " + ied.getMessages().size());
    }

    @Test
    void capAtOrAboveTargetIsKept() {
        // Legacy behaviour where the loop ended: the list stops at numberOfMessages + 1, mid-burst.
        ConfigLoader.gooseFlow.numberOfMessages = 3;
        MasqueradeFakeFaultIED ied = attacker();
        assertTimeoutPreemptively(Duration.ofSeconds(20), () -> ied.run(4));
        assertEquals(4, ied.getMessages().size());
    }
}
