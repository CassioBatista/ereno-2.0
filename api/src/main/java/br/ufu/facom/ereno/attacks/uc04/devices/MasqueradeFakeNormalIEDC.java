package br.ufu.facom.ereno.attacks.uc04.devices;

import br.ufu.facom.ereno.attacks.uc04.creator.MasqueradeFakeNormalCreatorC;
import br.ufu.facom.ereno.config.AttackConfig;
import br.ufu.facom.ereno.dataExtractors.DatasetWriter;
import br.ufu.facom.ereno.general.ProtectionIED;

/**
 * Mudança C: masquerade fake normal sincronizado com os eventos reais (uc04
 * com "timing"). Sem "timing" o create_attack_dataset continua usando
 * {@link MasqueradeFakeNormalED}, sem nenhuma mudança.
 */
public class MasqueradeFakeNormalIEDC extends ProtectionIED {

    private final ProtectionIED legitimateIED;
    private final AttackConfig attackConfig;

    public MasqueradeFakeNormalIEDC(ProtectionIED legitimate, AttackConfig config) {
        super(DatasetWriter.label[4]);
        this.legitimateIED = legitimate;
        this.attackConfig = config;
    }

    @Override
    public void run(int numberOfMessages) {
        messageCreator = new MasqueradeFakeNormalCreatorC(legitimateIED.copyMessages(), attackConfig, getLabel());
        messageCreator.generate(this, numberOfMessages);
    }
}
