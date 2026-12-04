package com.amalitech.duatimber.tools;

import com.amalitech.duatimber.model.ConsignmentType;
import com.amalitech.duatimber.model.ManifestRecord;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

/**
 * Writes the sample manifests and their known correct answer ({@code EXPECTED.txt}). The fixed
 * seed makes the data identical on every run, so the stress harness has a reliable answer.
 */
public final class DataGenerator {

    private static final int FILES = 150;
    private static final int RECORDS_PER_FILE = 60;
    private static final long SEED = 42;
    private static final int MIN_WEIGHT_KG = 16_000;
    private static final int WEIGHT_RANGE_KG = 10_600;
    /** The file, in the data folder, that holds the known correct answer. */
    static final String EXPECTED_FILE = "EXPECTED.txt";

    private final Path dataFolder;

    public DataGenerator(Path dataFolder) {
        this.dataFolder = dataFolder;
    }

    public void generate() throws IOException {
        Files.createDirectories(dataFolder);
        deleteManifests();
        Random random = new Random(SEED);
        Expectations expectations = new Expectations();
        for (int file = 1; file <= FILES; file++) {
            List<ManifestRecord> records = recordsFor(file, random);
            records.forEach(expectations::add);
            Files.writeString(dataFolder.resolve(vesselName(file) + "_manifest.log"),
                    textOf(records));
        }
        Files.writeString(dataFolder.resolve(EXPECTED_FILE), expectations.toFileLine());
        System.out.println("Generated " + FILES + " files. Expected: " + expectations.describe());
    }

    private void deleteManifests() throws IOException {
        try (DirectoryStream<Path> manifests = Files.newDirectoryStream(dataFolder, "*.log")) {
            for (Path manifest : manifests) {
                Files.delete(manifest);
            }
        }
    }

    private static List<ManifestRecord> recordsFor(int file, Random random) {
        List<ManifestRecord> records = new ArrayList<>();
        String vessel = vesselName(file);
        for (int line = 1; line <= RECORDS_PER_FILE; line++) {
            String container = String.format("DUA%03d-%02d", file, line);
            ConsignmentType type = random.nextBoolean()
                    ? ConsignmentType.EXPORT
                    : ConsignmentType.DOMESTIC;
            long weightKg = MIN_WEIGHT_KG + random.nextInt(WEIGHT_RANGE_KG);
            records.add(new ManifestRecord(vessel, container, type, weightKg));
        }
        return records;
    }

    private static String textOf(List<ManifestRecord> records) {
        StringBuilder manifest = new StringBuilder();
        for (ManifestRecord generated : records) {
            manifest.append(generated.toLine()).append('\n');
        }
        return manifest.toString();
    }

    private static String vesselName(int file) {
        return String.format("VESSEL_%03d", file);
    }

    private static final class Expectations {

        private long grandTotalKg;
        private long overweightContainers;
        private final Set<String> overweightFlags = new HashSet<>();

        void add(ManifestRecord generated) {
            grandTotalKg += generated.weightKg();
            if (generated.isOverweight()) {
                overweightContainers++;
                overweightFlags.add(generated.overweightFlag());
            }
        }

        String toFileLine() {
            return grandTotalKg + "," + overweightContainers + "," + overweightFlags.size() + "\n";
        }

        String describe() {
            return "grand total " + grandTotalKg + ", overweight containers " + overweightContainers
                    + ", " + overweightFlags.size() + " overweight flags.";
        }
    }
}
