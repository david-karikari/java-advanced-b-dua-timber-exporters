package com.amalitech.duatimber;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;

/**
 * Writes the sample manifests and their known correct answer ({@code EXPECTED.txt}). The fixed
 * seed makes the data identical on every run, so the stress harness has a reliable answer.
 */
final class DataGenerator {

    private static final int FILES = 150;
    private static final int RECORDS_PER_FILE = 60;
    private static final long SEED = 42;
    private static final int MIN_WEIGHT_KG = 16_000;
    private static final int WEIGHT_RANGE_KG = 10_600;
    private static final String EXPECTED_FILE = "EXPECTED.txt";

    private final Path dataFolder;

    DataGenerator(Path dataFolder) {
        this.dataFolder = dataFolder;
    }

    void generate() throws IOException {
        Files.createDirectories(dataFolder);
        deleteManifests();
        Random random = new Random(SEED);
        Expectations expectations = new Expectations();
        for (int file = 1; file <= FILES; file++) {
            Files.writeString(dataFolder.resolve(vesselName(file) + "_manifest.log"),
                    manifestFor(file, random, expectations));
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

    private static String vesselName(int file) {
        return String.format("VESSEL_%03d", file);
    }

    private static String manifestFor(int file, Random random, Expectations expectations) {
        StringBuilder manifest = new StringBuilder();
        String vessel = vesselName(file);
        for (int line = 1; line <= RECORDS_PER_FILE; line++) {
            String container = String.format("DUA%03d-%02d", file, line);
            boolean export = random.nextBoolean();
            long weightKg = MIN_WEIGHT_KG + random.nextInt(WEIGHT_RANGE_KG);
            GeneratedRecord generated = new GeneratedRecord(vessel, container, export, weightKg);
            manifest.append(generated.toLine()).append('\n');
            expectations.add(generated);
        }
        return manifest.toString();
    }

    private record GeneratedRecord(String vessel, String container, boolean export, long weightKg) {

        String toLine() {
            return vessel + "," + container + (export ? ",EXPORT," : ",DOMESTIC,") + weightKg;
        }

        boolean isOverweight() {
            return weightKg > (export ? 26000 : 28000);
        }

        String flag() {
            return "Overweight: " + container + " on " + vessel + ", " + weightKg + " kg ("
                    + (export ? "export limit 26000" : "domestic limit 28000") + ")";
        }
    }

    private static final class Expectations {

        private long grandTotalKg;
        private long overweightContainers;
        private final Set<String> overweightFlags = new HashSet<>();

        void add(GeneratedRecord generated) {
            grandTotalKg += generated.weightKg();
            if (generated.isOverweight()) {
                overweightContainers++;
                overweightFlags.add(generated.flag());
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
