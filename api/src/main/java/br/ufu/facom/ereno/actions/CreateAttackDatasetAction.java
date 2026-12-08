package br.ufu.facom.ereno.actions;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.logging.Logger;

import com.google.gson.Gson;
import com.google.gson.JsonObject;

import br.ufu.facom.ereno.SubstationNetwork;
import br.ufu.facom.ereno.attacks.uc01.devices.RandomReplayerIED;
import br.ufu.facom.ereno.attacks.uc01.devices.RandomReplayerIEDC;
import br.ufu.facom.ereno.attacks.uc02.devices.InverseReplayerIED;
import br.ufu.facom.ereno.attacks.uc02.devices.InverseReplayerIEDC;
import br.ufu.facom.ereno.attacks.uc03.devices.MasqueradeFakeFaultIED;
import br.ufu.facom.ereno.attacks.uc03.devices.MasqueradeFakeFaultIEDC;
import br.ufu.facom.ereno.attacks.timing.EventTimeline;
import br.ufu.facom.ereno.attacks.uc04.devices.MasqueradeFakeNormalED;
import br.ufu.facom.ereno.attacks.uc04.devices.MasqueradeFakeNormalIEDC;
import br.ufu.facom.ereno.attacks.uc05.devices.InjectorIED;
import br.ufu.facom.ereno.attacks.uc05.devices.InjectorIEDC;
import br.ufu.facom.ereno.attacks.uc06.devices.HighStNumInjectorIED;
import br.ufu.facom.ereno.attacks.uc06.devices.HighStNumInjectorIEDC;
import br.ufu.facom.ereno.attacks.uc07.devices.HighRateStNumInjectorIED;
import br.ufu.facom.ereno.attacks.uc07.devices.HighRateStNumInjectorIEDC;
import br.ufu.facom.ereno.attacks.uc08.devices.GrayHoleVictimIED;
import br.ufu.facom.ereno.attacks.uc08.devices.GrayHoleVictimIEDC;
import br.ufu.facom.ereno.attacks.uc09.devices.OrientedGrayHoleIEDC;
import br.ufu.facom.ereno.attacks.uc11.devices.ProgrammableIEDC;
import br.ufu.facom.ereno.attacks.uc10.devices.BackoffDelayedReplayIEDC;
import br.ufu.facom.ereno.attacks.uc10.devices.BatchDumpDelayedReplayIEDC;
import br.ufu.facom.ereno.attacks.uc10.devices.DelayedReplayIED;
import br.ufu.facom.ereno.attacks.uc10.devices.DelayedReplayIEDC;
import br.ufu.facom.ereno.attacks.uc10.devices.DoubleDropDelayedReplayIEDC;
import br.ufu.facom.ereno.benign.uc00.devices.LegitimateProtectionIED;
import br.ufu.facom.ereno.config.AttackConfig;
import br.ufu.facom.ereno.config.ConfigLoader;
import br.ufu.facom.ereno.dataExtractors.ARFFWritter;
import br.ufu.facom.ereno.dataExtractors.CSVWritter;
import br.ufu.facom.ereno.dataExtractors.DatasetWriter;
import static br.ufu.facom.ereno.dataExtractors.DatasetWriter.startWriting;
import static br.ufu.facom.ereno.dataExtractors.DatasetWriter.write;
import static br.ufu.facom.ereno.dataExtractors.DatasetWriter.writeGooseMessagesToFile;
import static br.ufu.facom.ereno.dataExtractors.GSVDatasetWriter.finishWriting;
import br.ufu.facom.ereno.general.ProtectionIED;
import br.ufu.facom.ereno.messages.EthernetFrame;
import br.ufu.facom.ereno.messages.Goose;
import br.ufu.facom.ereno.tracking.ExperimentTracker;
import br.ufu.facom.ereno.util.BenignDataManager;
import br.ufu.facom.ereno.util.Labels;

/**
 * Action handler for creating attack datasets.
 * 
 * This action:
 * 1. Loads benign data from file
 * 2. Generates attack segments based on configuration
 * 3. Combines segments into a unified attack dataset
 * 4. Outputs in ARFF or CSV format
 */
public class CreateAttackDatasetAction {
    
    private static final Logger LOGGER = Logger.getLogger(CreateAttackDatasetAction.class.getName());
    
    public static class Config {
        public String action;
        public InputConfig input;
        public OutputConfig output;
        public DatasetStructureConfig datasetStructure;
        public List<AttackSegmentConfig> attackSegments;
        // Semente determinística da geração. Quando presente, execute() a aplica
        // em ConfigLoader.RNG antes de gerar qualquer segmento, para que a mesma
        // config produza os mesmos bytes (Fase 2.0 do journal). Ausente => o
        // comportamento anterior (RNG semeada pelo relógio).
        public Long randomSeed;
        // Mudança C (opt-in): eventos reais do cronograma compartilhado, para
        // os ataques com "timing" escolherem o instante. Ausente => nenhum
        // ataque consulta isto e a geração é a de antes.
        public EventTimelineConfig eventTimeline;

        public static class EventTimelineConfig {
            /** [início, fim] (s) de cada falta, como o SV da ponta deste IED a mostra. */
            public double[][] faults = new double[0][];
            /** Instantes (s, crescentes) em que este IED troca de estado. */
            public double[] statusChanges = new double[0];
        }

        public static class InputConfig {
            public String benignDataPath;
            public boolean verifyBenignData = true;
            public boolean useLegacy = false; // If true, use old school (non-C) attack implementations
        }
        
        public static class OutputConfig {
            public String directory;
            public String filename;
            public String format = "arff";
            public boolean enableTracking = true;
            public String experimentId; // Optional: link to existing experiment
        }
        
        public static class DatasetStructureConfig {
            public int messagesPerSegment = 1000;
            // Optional override for the benign segment size; if 0/unset, falls back to messagesPerSegment.
            public int benignMessagesPerSegment = 0;
            public boolean includeBenignSegment = true;
            public boolean shuffleSegments = false;
            public boolean binaryClassification = false; // If true, map all attacks to "attack" label
        }
        
        public static class AttackSegmentConfig {
            public String name;
            public boolean enabled = true;
            public String attackConfig;
            public String description;
            // For attack combinations
            public List<String> attacks;
            public List<String> attackConfigs;
        }
    }
    
    public static void execute(String configPath) throws Exception {
        LOGGER.info(() -> "Starting CreateAttackDatasetAction with config: " + configPath);
        
        // Load configuration
        Config config = loadConfig(configPath);
        EventTimeline.setCurrent(config.eventTimeline == null ? null
                : new EventTimeline(config.eventTimeline.faults, config.eventTimeline.statusChanges));
        try {
            run(config, configPath);
        } finally {
            EventTimeline.setCurrent(null);
        }
    }

    private static void run(Config config, String configPath) throws Exception {

        // Semente determinística (Fase 2.0): aplicada antes de qualquer sorteio
        // dos creators. Sem ela, a mesma config gera bytes diferentes a cada
        // execução (medido no piloto E0) e a deriva vira ruído amostral.
        if (config.randomSeed != null) {
            ConfigLoader.setSeed(config.randomSeed);
            LOGGER.info(() -> "Semente determinística aplicada: " + config.randomSeed);
        }

        // Verify benign data exists
        if (config.input.verifyBenignData) {
            File benignFile = new File(config.input.benignDataPath);
            if (!benignFile.exists()) {
                throw new IOException("Benign data file not found: " + config.input.benignDataPath);
            }
            LOGGER.info(() -> "Verified benign data file exists: " + config.input.benignDataPath);
        }
        
        // Ensure output directory exists
        File outputDir = new File(config.output.directory);
        if (!outputDir.exists()) {
            outputDir.mkdirs();
            LOGGER.info(() -> "Created output directory: " + config.output.directory);
        }
        
        // Log attack implementation mode
        String attackMode = config.input.useLegacy ? "LEGACY (non-C)" : "CONFIGURABLE (C)";
        LOGGER.info(() -> "Attack implementation mode: " + attackMode);
        
        // Load benign data
        LOGGER.info(() -> "Loading benign data from: " + config.input.benignDataPath);
        LegitimateProtectionIED benignIED = BenignDataManager.loadBenignData(config.input.benignDataPath);
        LOGGER.info(() -> "Loaded " + benignIED.getNumberOfMessages() + " benign messages");

        // ProtectionIED.addMessage no longer caps on ConfigLoader.gooseFlow.numberOfMessages,
        // so no threshold-bump is needed here. The static stays at whatever
        // value the create_benign step set it to (or 0 in resume runs); the
        // attack creators bound their own loops.

        // Set up SubstationNetwork with benign messages for attack simulations
        SubstationNetwork network = new SubstationNetwork();
        network.stationBusMessages.addAll(benignIED.getMessages());
        benignIED.setSubstationNetwork(network);
        LOGGER.info(() -> "Initialized SubstationNetwork with " + network.stationBusMessages.size() + " messages");

        java.util.List<Goose> snapshotIndex = new ArrayList<>(benignIED.getMessages());
        long withPrefix = snapshotIndex.stream().filter(g -> g.getSvPrefixCsv() != null).count();
        if (withPrefix == 0) {
            throw new IOException(
                    "Loaded benign file has no SV columns attached (legacy 34-column format). "
                            + "Regenerate the benign dataset with the current create_benign action so each "
                            + "GOOSE row carries its 19 SV columns.");
        }
        LOGGER.info(() -> "SV snapshot index: " + withPrefix + " GOOSE carry prefixes (out of "
                + snapshotIndex.size() + " loaded).");

        ArrayList<EthernetFrame> svSidecar = BenignDataManager.loadSvSidecar(config.input.benignDataPath);
        boolean useSidecar = !svSidecar.isEmpty();
        if (useSidecar) {
            double maxGooseTs = 0.0;
            for (Goose g : benignIED.getMessages()) {
                if (g.getTimestamp() > maxGooseTs) maxGooseTs = g.getTimestamp();
            }
            double maxSvTs = 0.0;
            for (EthernetFrame f : svSidecar) {
                double t = ((br.ufu.facom.ereno.messages.Sv) f).getRawTime();
                if (t > maxSvTs) maxSvTs = t;
            }
            if (maxSvTs < maxGooseTs) {
                final double finalMaxSv = maxSvTs;
                final double finalMaxGoose = maxGooseTs;
                LOGGER.warning(() -> "SV sidecar covers only " + finalMaxSv
                        + " s but GOOSE timeline reaches " + finalMaxGoose
                        + " s; falling back to snapshot mode to avoid out-of-range correlations.");
                useSidecar = false;
                svSidecar = new ArrayList<>();
            }
        }
        if (useSidecar) {
            final int sidecarSize = svSidecar.size();
            LOGGER.info(() -> "Loaded " + sidecarSize
                    + " raw SV samples; using legacy SV-aware writer (full fidelity).");
        } else {
            LOGGER.info("Using snapshot mode (per-GOOSE 19-col prefixes).");
        }
        // useSidecar is captured below; declare a final mirror for lambdas.
        final boolean useSidecarFinal = useSidecar;

        // Prepare output file
        String outputPath = new File(config.output.directory, config.output.filename).getAbsolutePath();
        boolean csvMode = "csv".equalsIgnoreCase(config.output.format);
        // Overwrite any previous file with the same name; the legacy writers
        // append to existing files.
        File outFile = new File(outputPath);
        if (outFile.exists()) {
            outFile.delete();
        }

        DatasetWriter.setBinaryClassificationMode(config.datasetStructure.binaryClassification);
        
        // Collect all segments
        List<SegmentData> segments = new ArrayList<>();
        
        // Add benign segment if configured
        if (config.datasetStructure.includeBenignSegment) {
            int benignSize = config.datasetStructure.benignMessagesPerSegment > 0
                    ? config.datasetStructure.benignMessagesPerSegment
                    : config.datasetStructure.messagesPerSegment;
            SegmentData benignSegment = new SegmentData();
            benignSegment.name = "benign";
            benignSegment.messages = extractMessages(benignIED, benignSize);
            segments.add(benignSegment);
            LOGGER.info(() -> "Added benign segment with " + benignSegment.messages.size() + " messages");
        }
        
        // Generate attack segments
        for (Config.AttackSegmentConfig attackSegment : config.attackSegments) {
            if (!attackSegment.enabled) {
                LOGGER.info(() -> "Skipping disabled attack segment: " + attackSegment.name);
                continue;
            }
            
            // Check if this is a combination attack
            if (attackSegment.attacks != null && !attackSegment.attacks.isEmpty()) {
                // Handle attack combination
                LOGGER.info(() -> "Generating combination attack segment: " + attackSegment.name);
                SegmentData combinedSegment = generateCombinationSegment(
                    attackSegment, benignIED, config.datasetStructure.messagesPerSegment, config.input.useLegacy);
                segments.add(combinedSegment);
            } else {
                // Single attack
                LOGGER.info(() -> "Generating attack segment: " + attackSegment.name);
                SegmentData segment = generateAttackSegment(
                    attackSegment, benignIED, config.datasetStructure.messagesPerSegment, config.input.useLegacy);
                segments.add(segment);
            }
        }
        
        // Shuffle segments if configured
        if (config.datasetStructure.shuffleSegments) {
            Collections.shuffle(segments, ConfigLoader.RNG);
            LOGGER.info("Shuffled segment order");
        }
        
        PriorityQueue<EthernetFrame> stationBus = new PriorityQueue<>();
        int totalMessages = 0;
        for (SegmentData segment : segments) {
            LOGGER.info(() -> "Labelling segment '" + segment.name + "' with " + segment.messages.size() + " messages");

            // DEBUG: Check what labels messages have before processing
            if (config.datasetStructure.binaryClassification) {
                Map<String, Integer> labelCounts = new HashMap<>();
                for (Goose message : segment.messages) {
                    String label = message.getLabel();
                    labelCounts.put(label, labelCounts.getOrDefault(label, 0) + 1);
                }
                LOGGER.info(() -> "Segment '" + segment.name + "' original label distribution: " + labelCounts);
            }

            // Label messages based on configuration
            if (config.datasetStructure.binaryClassification) {
                // Binary classification: any non-"normal" label produced by
                // an attack creator becomes "attack".
                for (Goose message : segment.messages) {
                    String originalLabel = message.getLabel();
                    if (originalLabel != null && !originalLabel.equals("normal")) {
                        message.setLabel("attack");
                    } else {
                        message.setLabel("normal");
                    }
                }
            } else {
                // Multi-class mode: use segment-level labelling.
                String segmentLabel = getLabelForSegmentName(segment.name);
                for (Goose message : segment.messages) {
                    message.setLabel(segmentLabel);
                }
            }

            stationBus.addAll(segment.messages);
            totalMessages += segment.messages.size();
        }

        LOGGER.info(() -> "Writing 54-column attack dataset (" + stationBus.size()
                + " GOOSE rows, SV columns served from "
                + (useSidecarFinal ? "raw SV sidecar via legacy writer" : "attached snapshots") + ").");
        if (csvMode) {
            CSVWritter.startWriting(outputPath);
            if (useSidecarFinal) {
                CSVWritter.processDataset(stationBus, svSidecar);
            } else {
                CSVWritter.processDatasetWithAttachedSv(stationBus, snapshotIndex);
            }
            CSVWritter.finishWriting();
        } else {
            // Synchronise the ARFF header's class-attribute domain with the
            // labels that {@link #binaryClassification} will stamp on data
            // rows above. Without this, binary-mode rows carry "attack" but
            // the multiclass header rejects it as an undeclared nominal.
            ARFFWritter.setBinaryClassification(config.datasetStructure.binaryClassification);
            ARFFWritter.startWriting(outputPath);
            if (useSidecarFinal) {
                ARFFWritter.processDataset(stationBus, svSidecar);
            } else {
                ARFFWritter.processDatasetWithAttachedSv(stationBus, snapshotIndex);
            }
            ARFFWritter.finishWriting();
        }

        LOGGER.info(() -> "Attack dataset created successfully: " + outputPath);
        final int finalTotalMessages = totalMessages;
        final int finalSegmentSize = segments.size();
        LOGGER.info(() -> "Total messages: " + finalTotalMessages + " across " + finalSegmentSize + " segments");
        
        // Track dataset creation
        if (config.output.enableTracking) {
            trackDatasetCreation(config, outputPath, totalMessages, segments, configPath);
        }
    }
    
    private static void trackDatasetCreation(Config config, String outputPath, 
                                            int totalMessages, List<SegmentData> segments,
                                            String configPath) {
        try {
            ExperimentTracker tracker = new ExperimentTracker();
            
            // Determine experiment ID
            String experimentId = config.output.experimentId;
            if (experimentId == null || experimentId.isEmpty()) {
                // Create a new standalone experiment
                experimentId = tracker.startExperiment(
                    "attack_dataset_creation",
                    "Create attack dataset: " + config.output.filename,
                    configPath,
                    "Standalone attack dataset creation"
                );
            }
            
            // Collect attack types
            List<String> attackTypes = new ArrayList<>();
            for (Config.AttackSegmentConfig segment : config.attackSegments) {
                if (segment.enabled) {
                    if (segment.attacks != null && !segment.attacks.isEmpty()) {
                        attackTypes.addAll(segment.attacks);
                    } else {
                        attackTypes.add(segment.name);
                    }
                }
            }
            
            // Build dataset structure info
            Map<String, Object> structureInfo = new HashMap<>();
            structureInfo.put("messagesPerSegment", config.datasetStructure.messagesPerSegment);
            structureInfo.put("includeBenignSegment", config.datasetStructure.includeBenignSegment);
            structureInfo.put("shuffleSegments", config.datasetStructure.shuffleSegments);
            structureInfo.put("totalSegments", segments.size());
            structureInfo.put("segmentNames", segments.stream()
                .map(s -> s.name)
                .collect(java.util.stream.Collectors.toList()));
            
            // Get random seed from ConfigLoader if available
            String randomSeed = "unknown";
            try {
                if (ConfigLoader.RNG != null) {
                    randomSeed = "from_RNG";
                }
            } catch (Exception e) {
                // Random seed not available
            }
            
            // Track the dataset
            String datasetId = tracker.trackAttackDataset(
                experimentId,
                outputPath,
                configPath,
                String.join(", ", attackTypes),
                randomSeed,
                structureInfo,
                "Attack dataset with " + totalMessages + " messages"
            );
            
            LOGGER.info(() -> "Dataset tracked with ID: " + datasetId);
            
            // Complete experiment if we created it
            if (config.output.experimentId == null || config.output.experimentId.isEmpty()) {
                tracker.completeExperiment(experimentId);
            }
            
        } catch (Exception e) {
            LOGGER.warning(() -> "Failed to track dataset creation: " + e.getMessage());
            // Don't fail the action if tracking fails
        }
    }
    
    private static String getLabelForSegmentName(String segmentName) {
        // Map segment names to label values
        if (segmentName.equals("benign")) {
            return Labels.LABELS[0]; // "normal"
        } else if (segmentName.startsWith("uc01")) {
            return Labels.LABELS[1]; // "random_replay"
        } else if (segmentName.startsWith("uc02")) {
            return Labels.LABELS[2]; // "inverse_replay"
        } else if (segmentName.startsWith("uc03")) {
            return Labels.LABELS[3]; // "masquerade_fake_fault"
        } else if (segmentName.startsWith("uc04")) {
            return Labels.LABELS[4]; // "masquerade_fake_normal"
        } else if (segmentName.startsWith("uc05")) {
            return Labels.LABELS[5]; // "injection"
        } else if (segmentName.startsWith("uc06")) {
            return Labels.LABELS[6]; // "high_StNum"
        } else if (segmentName.startsWith("uc07")) {
            return Labels.LABELS[7]; // "poisoned_high_rate"
        } else if (segmentName.startsWith("uc08")) {
            return Labels.LABELS[8]; // "grayhole"
        } else if (segmentName.startsWith("uc09")) {
            return Labels.LABELS[11]; // "oriented_grayhole"
        } else if (segmentName.startsWith("uc10")) {
            return Labels.LABELS[9]; // "delayed_replay"
        } else if (segmentName.startsWith("uc11")) {
            return Labels.LABELS[10]; // "programmable"
        }
        return Labels.LABELS[0]; // default to "normal"
    }

    private static String getLabelForSegmentNameBinary(String segmentName) {
        // For binary classification: normal vs any attack
        if (segmentName.equals("benign")) {
            return Labels.BINARY_LABELS[0]; // "normal"
        } else {
            return Labels.BINARY_LABELS[1]; // "attack"
        }
    }

    private static Config loadConfig(String path) throws IOException {
        try (FileReader reader = new FileReader(path)) {
            Gson gson = new Gson();
            return gson.fromJson(reader, Config.class);
        }
    }
    
    public static SegmentData generateAttackSegment(
            Config.AttackSegmentConfig segmentConfig,
            LegitimateProtectionIED benignIED,
            int messagesPerSegment,
            boolean useLegacy) throws Exception {
        
        // Load attack-specific config
        AttackConfig attackConfig = loadAttackConfig(segmentConfig.attackConfig);
        
        // Extract attack type from config
        String attackType = attackConfig.getAttackType();
        
        // Create attack device based on type
        ProtectionIED attackIED = createAttackDevice(attackType, attackConfig, benignIED, useLegacy);
        
        // Set up network connection for attack device
        attackIED.setSubstationNetwork(benignIED.getSubstationNetwork());
        
        // Generate attack messages
        attackIED.run(messagesPerSegment);
        
        // Create segment
        SegmentData segment = new SegmentData();
        segment.name = segmentConfig.name;
        segment.messages = attackIED.copyMessages();
        
        LOGGER.info(() -> "Generated " + segment.messages.size() + " messages for attack: " + segmentConfig.name);
        
        return segment;
    }
    
    public static SegmentData generateCombinationSegment(
            Config.AttackSegmentConfig segmentConfig,
            LegitimateProtectionIED benignIED,
            int messagesPerSegment,
            boolean useLegacy) throws Exception {
        
        SegmentData combinedSegment = new SegmentData();
        combinedSegment.name = segmentConfig.name;
        combinedSegment.messages = new ArrayList<>();
        
        int messagesPerAttack = messagesPerSegment / segmentConfig.attacks.size();
        int remainder = messagesPerSegment % segmentConfig.attacks.size();
        
        // Generate messages for each attack in the combination
        for (int i = 0; i < segmentConfig.attacks.size(); i++) {
            String attackName = segmentConfig.attacks.get(i);
            String attackConfigPath = segmentConfig.attackConfigs.get(i);
            
            AttackConfig attackConfig = loadAttackConfig(attackConfigPath);
            String attackType = attackConfig.getAttackType();
            ProtectionIED attackIED = createAttackDevice(attackType, attackConfig, benignIED, useLegacy);
            
            // Add remainder to last attack
            int count = (i == segmentConfig.attacks.size() - 1) ? 
                messagesPerAttack + remainder : messagesPerAttack;
            
            attackIED.run(count);
            combinedSegment.messages.addAll(attackIED.copyMessages());
            
            LOGGER.info(() -> "Added " + count + " messages for attack '" + attackName + 
                "' in combination '" + segmentConfig.name + "'");
        }
        
        // Shuffle messages within the combination
        Collections.shuffle(combinedSegment.messages, ConfigLoader.RNG);
        
        return combinedSegment;
    }
    
    private static AttackConfig loadAttackConfig(String path) throws IOException {
        try (FileReader reader = new FileReader(path)) {
            Gson gson = new Gson();
            JsonObject json = gson.fromJson(reader, JsonObject.class);
            return new AttackConfig(json);
        }
    }
    
    private static ProtectionIED createAttackDevice(
            String attackType, 
            AttackConfig attackConfig,
            LegitimateProtectionIED benignIED,
            boolean useLegacy) throws Exception {
        
        switch (attackType.toLowerCase()) {
            case "random_replay":
                return useLegacy ? new RandomReplayerIED(benignIED) : new RandomReplayerIEDC(benignIED, attackConfig);
                
            case "inverse_replay":
                return useLegacy ? new InverseReplayerIED(benignIED) : new InverseReplayerIEDC(benignIED, attackConfig);
                
            case "masquerade_fault":
                if (useLegacy && attackConfig.hasObject("timing")) {
                    throw new IllegalArgumentException("masquerade_fault \"timing\" needs the configurable "
                            + "attacks (input.useLegacy = false)");
                }
                return useLegacy ? new MasqueradeFakeFaultIED(benignIED) : new MasqueradeFakeFaultIEDC(benignIED, attackConfig);
                
            case "masquerade_normal":
                // Mudança C: com "timing" o fake normal sai sincronizado com os eventos reais.
                if (attackConfig.hasObject("timing")) return new MasqueradeFakeNormalIEDC(benignIED, attackConfig);
                return new MasqueradeFakeNormalED();
                
            case "random_injection":
            case "injection":
                return useLegacy ? new InjectorIED(benignIED) : new InjectorIEDC(benignIED, attackConfig);
                
            case "high_stnum_injection":
                return useLegacy ? new HighStNumInjectorIED(benignIED) : new HighStNumInjectorIEDC(benignIED, attackConfig);
                
            case "flooding":
            case "high_rate_stnum_injection":
                return useLegacy ? new HighRateStNumInjectorIED(benignIED) : new HighRateStNumInjectorIEDC(benignIED, attackConfig);
                
            case "grayhole":
            case "greyhole":
                if (useLegacy) {
                    // Legacy version doesn't use config parameters
                    return new GrayHoleVictimIED(benignIED);
                } else {
                    // C variant uses config parameters from attack config file
                    return new GrayHoleVictimIEDC(benignIED, attackConfig);
                }
            case "oriented_grayhole":
            case "oriented_greyhole":
                // Ataque uc09 portado da dev-carlos já na forma configurável;
                // a versão legacy (parâmetros fixos) não foi trazida.
                return new OrientedGrayHoleIEDC(benignIED, attackConfig);
            case "delayed_replay":
                return useLegacy ? new DelayedReplayIED(benignIED) : new DelayedReplayIEDC(benignIED, attackConfig);
            case "delayed_replay_batch_dump":
                return new BatchDumpDelayedReplayIEDC(benignIED, attackConfig);
            case "delayed_replay_backoff":
                return new BackoffDelayedReplayIEDC(benignIED, attackConfig);
            case "delayed_replay_double_drop":
                return new DoubleDropDelayedReplayIEDC(benignIED, attackConfig);

            case "programmable":
                // Ataque programável (uc11): comportamento vem de regras
                // declarativas no config, não de uma classe por comportamento.
                // Sem variante legacy — nasceu configurável.
                return new ProgrammableIEDC(benignIED, attackConfig);

            default:
                throw new IllegalArgumentException("Unknown attack type: " + attackType);
        }
    }
    
    private static ArrayList<Goose> extractMessages(LegitimateProtectionIED ied, int count) {
        ArrayList<Goose> messages = ied.copyMessages();
        if (messages.size() > count) {
            return new ArrayList<>(messages.subList(0, count));
        }
        return messages;
    }
    
    public static class SegmentData {
        public String name;
        public ArrayList<Goose> messages;
    }
}
