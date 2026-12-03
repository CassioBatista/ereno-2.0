/*
 * To change this license header, choose License Headers in Project Properties.
 * To change this template file, choose Tools | Templates
 * and open the template in the editor.
 */
package br.ufu.facom.ereno.benign.uc00.creator;

import java.util.logging.Level;
import java.util.logging.Logger;

import br.ufu.facom.ereno.dataExtractors.GSVDatasetWriter;
import br.ufu.facom.ereno.general.IED;
import br.ufu.facom.ereno.general.ProtectionIED;
import br.ufu.facom.ereno.messages.Goose;

/**
 * @author silvio
 */
public class GooseCreator implements MessageCreator {
    private ProtectionIED protectionIED;
    private Goose previousGoose;
    private final String label;
    private Goose seedMessage;

    public GooseCreator(String label) {
        this.label = label;
    }

    @Override
    public void generate(IED ied, int normalMessages) {
        this.protectionIED = (ProtectionIED) ied;
        int faultProbability = 5;

        // Generating the default seed message (it will not be written to dataset)
        generateSeedGoose();

        // Generate faults and normal randomly
        while (((ProtectionIED) ied).getMessages().size() < normalMessages) {
            System.out.println(((ProtectionIED) ied).getMessages().size() + " < " + normalMessages);
            int percentage = IED.randomBetween(1, 100); // decide whether it will be fault or normal
            if (!((ProtectionIED) ied).getMessages().isEmpty()) {
                if (percentage > faultProbability) {
                    generateNormalGoose();
                } else { // Generates fault and recovery events
                    generateFaultAndRecovery();
                }
            } else {
                // First message must be normal
                generateNormalGoose();
            }
        }
    }

    /**
     * Modo cronograma (opt-in): as mudanças de estado vêm de fora, em vez do
     * sorteio de 5% por mensagem de {@link #generate}. É o que permite vários
     * IEDs (cada um na sua JVM) mudarem de estado na mesma falta.
     *
     * {@code statusChanges} são os instantes absolutos, em segundos e em ordem
     * crescente, em que este IED publica o novo estado (já com o tempo de
     * processamento do IED). Entre mudanças sai o heartbeat de maxTime mais o
     * jitter de rede de sempre. Cada mudança alterna o cbStatus, incrementa o
     * stNum e dispara a rajada de {@code exponentialBackoff}; a rajada para na
     * próxima mudança, e o heartbeat recomeça a partir da última mensagem dela,
     * como no modo legado. Mudanças anteriores à última mensagem são ignoradas.
     */
    public void generateScheduled(IED ied, int normalMessages, double[] statusChanges) {
        this.protectionIED = (ProtectionIED) ied;
        generateSeedGoose();

        int next = 0;
        while (protectionIED.getMessages().size() < normalMessages) {
            double heartbeat = previousGoose.getTimestamp() + protectionIED.getMaxTime() / 1000 + getNetworkDelay();
            boolean started = !protectionIED.getMessages().isEmpty(); // a primeira mensagem é sempre normal
            if (started && next < statusChanges.length && statusChanges[next] < heartbeat) {
                double at = statusChanges[next++];
                if (at <= previousGoose.getTimestamp()) continue;
                double until = next < statusChanges.length ? statusChanges[next] : Double.POSITIVE_INFINITY;
                publishStateChange(at, until, normalMessages);
            } else {
                Goose periodicGoose = new Goose(
                        previousGoose.getCbStatus(),
                        previousGoose.getStNum(),
                        previousGoose.getSqNum() + 1,
                        heartbeat,
                        previousGoose.getT(),
                        this.label);
                protectionIED.addMessage(periodicGoose);
                previousGoose = periodicGoose.copy();
            }
        }
    }

    private void publishStateChange(double at, double until, int limit) {
        protectionIED.setInitialCbStatus(!protectionIED.isInitialCbStatus());
        protectionIED.setInitialStNum(protectionIED.getInitialStNum() + 1);

        double[] burstingIntervals = protectionIED.exponentialBackoff(
                (long) protectionIED.getMinTime(),
                protectionIED.getMaxTime(),
                protectionIED.getInitialBackoffInterval());

        int sqNum = 1;
        double timestamp = at;
        for (double interval : burstingIntervals) {
            if (timestamp >= until || protectionIED.getMessages().size() >= limit) break;
            Goose gm = new Goose(
                    protectionIED.toInt(protectionIED.isInitialCbStatus()),
                    protectionIED.getInitialStNum(),
                    sqNum++,
                    timestamp,
                    at,
                    label);
            protectionIED.addMessage(gm);
            previousGoose = gm;
            timestamp = timestamp + interval;
        }
    }

    private void generateFaultAndRecovery() {
        double lastPeriodicMessage = protectionIED.getMessages().get(protectionIED.getNumberOfMessages() - 1).getTimestamp();
        reportEventAt(((int) lastPeriodicMessage) + 0.5); // fault at middle of the second
        Logger.getLogger("ProtectionIED.run()").info(() -> "Reporting fault at " + (lastPeriodicMessage + 0.5));
        protectionIED.getMessages().remove(protectionIED.getNumberOfMessages() - 1); // need to remove the message after 100ms
        reportEventAt(((int) lastPeriodicMessage) + 0.6); // fault recovery 100ms later
        Logger.getLogger("ProtectionIED.run()").info(() -> "Reporting normal operation at " + (((int) lastPeriodicMessage) + 0.6));
    }

    private void generateNormalGoose() {
        if (previousGoose != null) {
            // Already exists some messages
            Goose periodicGoose = new Goose(
                    previousGoose.getCbStatus(),
                    previousGoose.getStNum(),
                    previousGoose.getSqNum() + 1,
                    previousGoose.getTimestamp() + protectionIED.getMaxTime() / 1000 + getNetworkDelay(),
                    previousGoose.getT(),
                    this.label);
            protectionIED.addMessage(periodicGoose);
            previousGoose = periodicGoose.copy();
        } else {
            throw new IllegalArgumentException("There must be a pseudo message. Please call generateSeedGoose() before.");
        }
    }

    private void generateSeedGoose() {
        System.out.println("protectionIED.isInitialCbStatus(): " + protectionIED.isInitialCbStatus());
        previousGoose = new Goose(
                protectionIED.toInt(protectionIED.isInitialCbStatus()),
                protectionIED.getInitialStNum(),
                protectionIED.getInitialSqNum() - 1,
                protectionIED.getFirstGooseTime() + protectionIED.getInitialTimestamp() - 1, // simulates a previous message timestamp
                protectionIED.getFirstGooseTime(),
                this.label);
        seedMessage = previousGoose.copy();
    }

    private double getNetworkDelay() {
        return IED.randomBetween(0.001, 0.031);
    }

    public void reportEventAt(double eventTimestamp) {
        if (GSVDatasetWriter.Debug.gooseMessages) {
            Logger.getLogger("GooseCreator").log(Level.INFO, () -> "Reporting an event at " + eventTimestamp + "!");
        }

        protectionIED.setFirstGooseTime(
                protectionIED.copyMessages().get(protectionIED.copyMessages().size() - 1).getTimestamp()
        );

        // Status change
        protectionIED.setInitialCbStatus(!protectionIED.isInitialCbStatus());
        protectionIED.setInitialStNum(protectionIED.getInitialStNum() + 1);

        int sqNum = 1;
        double t = eventTimestamp + protectionIED.getDelayFromEvent(); // new t
        double timestamp = t; // timestamp

        double[] burstingIntervals = protectionIED.exponentialBackoff(
                (long) protectionIED.getMinTime(),
                protectionIED.getMaxTime(),
                protectionIED.getInitialBackoffInterval());

        for (double interval : burstingIntervals) { // GOOSE BURST MODE
            Goose gm = new Goose(
                    protectionIED.toInt(protectionIED.isInitialCbStatus()), // current status
                    protectionIED.getInitialStNum(), // same stNum
                    sqNum++, // increase sqNum
                    timestamp, // current timestamp
                    t, // timestamp of last st change
                    label
            );

            timestamp = timestamp + interval;
            protectionIED.addMessage(gm);
            previousGoose = gm;
        }

//        System.out.println("ALREADY REPORTED");
    }

    public void removeMessagesAfterEvent(double eventTimestamp) {
        if (protectionIED.copyMessages().size() > 1) {
            double lastTimestamp = protectionIED.copyMessages().get(protectionIED.copyMessages().size() - 1).getTimestamp();
            if (lastTimestamp > eventTimestamp) {
                // Remove messages after the repported event
                protectionIED.getMessages().remove(protectionIED.copyMessages().size() - 1);
                removeMessagesAfterEvent(eventTimestamp);
            }
        } else {
            Logger.getLogger("NoGooseMessages").warning("There are no GOOSE messages.");
        }
    }

    public Goose getSeedMessage() {
        return this.seedMessage;
    }
}
