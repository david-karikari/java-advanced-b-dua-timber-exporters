package com.amalitech.duatimber.tally;

import static org.junit.jupiter.api.Assertions.assertAll;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.amalitech.duatimber.model.ManifestException;
import com.amalitech.duatimber.model.ManifestTally;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * How {@link BatchTallier} chooses manifests and merges their tallies, using a fake
 * {@link ManifestSource} so the order in which tasks finish can be controlled.
 */
class BatchTallierMergeTest {

    private static final int THREADS = 4;
    private static final long WAIT_SECONDS = 10;

    @Test
    void resultsAreMergedInFileOrderEvenWhenTheFirstManifestFinishesLast(@TempDir Path folder)
            throws Exception {
        createFiles(folder, "VESSEL_001_manifest.log", "VESSEL_002_manifest.log");
        CountDownLatch lastFinished = new CountDownLatch(1);
        List<String> finishOrder = Collections.synchronizedList(new ArrayList<>());
        ManifestSource firstWaitsForLast = manifest -> {
            String name = manifest.getFileName().toString();
            if (name.startsWith("VESSEL_001")) {
                awaitOrFail(lastFinished);
            }
            finishOrder.add(name);
            if (name.startsWith("VESSEL_002")) {
                lastFinished.countDown();
            }
            return tallyNaming(name);
        };

        ManifestTally tally = new BatchTallier(firstWaitsForLast, THREADS).tally(folder);

        assertAll(
                () -> assertEquals(List.of("VESSEL_002_manifest.log", "VESSEL_001_manifest.log"),
                        finishOrder, "the second manifest really did finish first"),
                () -> assertEquals(
                        List.of("flag from VESSEL_001_manifest.log",
                                "flag from VESSEL_002_manifest.log"),
                        tally.overweightFlags(), "flags are still in file order"));
    }

    @Test
    void manifestsAreMergedByFileNameComparedCaseSensitively(@TempDir Path folder)
            throws Exception {
        createFiles(folder, "a_manifest.log", "B_manifest.log");
        ManifestSource namingSource = manifest -> tallyNaming(manifest.getFileName().toString());

        ManifestTally tally = new BatchTallier(namingSource, THREADS).tally(folder);

        assertEquals(List.of("flag from B_manifest.log", "flag from a_manifest.log"),
                tally.overweightFlags(), "upper-case B sorts before lower-case a on every OS");
    }

    @Test
    void onlyLogFilesAreReadAndEachExactlyOnce(@TempDir Path folder) throws Exception {
        createFiles(folder, "VESSEL_002_manifest.log", "VESSEL_001_manifest.log",
                "EXPECTED.txt", "notes.log.bak");
        List<String> read = Collections.synchronizedList(new ArrayList<>());
        ManifestSource recording = manifest -> {
            read.add(manifest.getFileName().toString());
            return ManifestTally.EMPTY;
        };

        new BatchTallier(recording, THREADS).tally(folder);

        assertEquals(List.of("VESSEL_001_manifest.log", "VESSEL_002_manifest.log"),
                read.stream().sorted().toList());
    }

    @Test
    void folderWithNoManifestsGivesAnEmptyTally(@TempDir Path folder) throws Exception {
        ManifestSource neverCalled = manifest -> {
            throw new AssertionError("no manifest should be read, but read " + manifest);
        };

        assertEquals(ManifestTally.EMPTY, new BatchTallier(neverCalled, THREADS).tally(folder));
    }

    @Test
    void failingSourceFailsTheTallyNamingTheManifestAndKeepingTheCause(@TempDir Path folder)
            throws IOException {
        createFiles(folder, "VESSEL_001_manifest.log", "VESSEL_002_manifest.log");
        IllegalStateException cause = new IllegalStateException("disk on fire");
        ManifestSource secondFails = manifest -> {
            if (manifest.getFileName().toString().startsWith("VESSEL_002")) {
                throw cause;
            }
            return ManifestTally.EMPTY;
        };
        BatchTallier tallier = new BatchTallier(secondFails, THREADS);

        ManifestException failure = assertThrows(ManifestException.class,
                () -> tallier.tally(folder));

        assertAll(
                () -> assertTrue(failure.getMessage().contains("VESSEL_002_manifest.log"),
                        failure.getMessage()),
                () -> assertSame(cause, failure.getCause()));
    }

    @Test
    void missingFolderFailsWithTheIoException(@TempDir Path folder) {
        BatchTallier tallier = new BatchTallier(manifest -> ManifestTally.EMPTY, THREADS);

        assertThrows(IOException.class, () -> tallier.tally(folder.resolve("no-such-folder")));
    }

    @Test
    void fewerThanOneThreadIsRejected() {
        IllegalArgumentException failure = assertThrows(IllegalArgumentException.class,
                () -> new BatchTallier(manifest -> ManifestTally.EMPTY, 0));

        assertEquals("threads must be at least 1, but was 0", failure.getMessage());
    }

    private static ManifestTally tallyNaming(String manifestName) {
        return new ManifestTally(Map.of(manifestName, 1L), 1,
                List.of("flag from " + manifestName));
    }

    private static void awaitOrFail(CountDownLatch latch) {
        try {
            if (!latch.await(WAIT_SECONDS, TimeUnit.SECONDS)) {
                throw new AssertionError("the other manifest never finished");
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("interrupted while waiting", interrupted);
        }
    }

    private static void createFiles(Path folder, String... names) throws IOException {
        for (String name : names) {
            Files.createFile(folder.resolve(name));
        }
    }
}
