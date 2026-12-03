package com.amalitech.duatimber.tools;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.duatimber.ConsoleCapture;
import com.amalitech.duatimber.model.ManifestTally;
import com.amalitech.duatimber.tally.BatchTallier;
import com.amalitech.duatimber.tally.ManifestReader;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The generator must reproduce the committed sample data and its known answer. */
class DataGeneratorTest {

    private static final int EXPECTED_FILES = 150;
    private static final String EXPECTED_ANSWER = "191802923,251,251\n";

    @Test
    void generatesTheSampleDataAndItsKnownAnswer(@TempDir Path folder) throws Exception {
        String printed = generate(folder);

        ManifestTally tally = new BatchTallier(new ManifestReader(), 1).tally(folder);
        assertAll(
                () -> assertEquals(EXPECTED_FILES, countManifests(folder)),
                () -> assertEquals(EXPECTED_ANSWER,
                        Files.readString(folder.resolve("EXPECTED.txt"))),
                () -> assertEquals("Generated 150 files. Expected: grand total 191802923,"
                        + " overweight containers 251, 251 overweight flags.", printed.strip()),
                () -> assertEquals(191_802_923L, tally.grandTotalKg(),
                        "the generated manifests add up to the recorded answer"),
                () -> assertEquals(251, tally.overweightContainers()));
    }

    @Test
    void replacesOldManifestsButKeepsOtherFiles(@TempDir Path folder) throws Exception {
        Path staleManifest = Files.writeString(folder.resolve("VESSEL_999_manifest.log"), "old\n");
        Path notes = Files.writeString(folder.resolve("notes.txt"), "keep me\n");

        generate(folder);

        assertAll(
                () -> assertFalse(Files.exists(staleManifest), "old manifest deleted"),
                () -> assertTrue(Files.exists(notes), "non-manifest file kept"),
                () -> assertEquals(EXPECTED_FILES, countManifests(folder)));
    }

    @Test
    void createsTheDataFolderWhenItIsMissing(@TempDir Path parent) throws Exception {
        Path folder = parent.resolve("data");

        generate(folder);

        assertEquals(EXPECTED_FILES, countManifests(folder));
    }

    private static String generate(Path folder) throws IOException {
        try (ConsoleCapture console = new ConsoleCapture()) {
            new DataGenerator(folder).generate();
            return console.out();
        }
    }

    private static long countManifests(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(file -> file.toString().endsWith(".log")).count();
        }
    }
}
