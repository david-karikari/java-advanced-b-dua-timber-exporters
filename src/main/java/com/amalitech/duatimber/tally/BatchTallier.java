package com.amalitech.duatimber.tally;

import com.amalitech.duatimber.model.ManifestException;
import com.amalitech.duatimber.model.ManifestTally;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/**
 * Tallies every manifest in a folder concurrently. Each manifest is read by its own task into its
 * own {@link ManifestTally}; no task shares mutable state with another. Once every task has
 * finished, the results are merged on the calling thread in file order, so the outcome does not
 * depend on which task finished first. If any manifest fails, the whole tally fails.
 */
public final class BatchTallier {

    private static final String MANIFEST_PATTERN = "*.log";

    /**
     * Manifest order: by file name, compared case-sensitively, so the report lists the same example
     * flags on every operating system. ({@code Path}'s own ordering ignores case on Windows only.)
     */
    private static final Comparator<Path> BY_FILE_NAME =
            Comparator.comparing(manifest -> manifest.getFileName().toString());

    private final ManifestSource source;
    private final int threads;

    public BatchTallier(ManifestSource source, int threads) {
        if (threads < 1) {
            throw new IllegalArgumentException("threads must be at least 1, but was " + threads);
        }
        this.source = source;
        this.threads = threads;
    }

    public ManifestTally tally(Path folder) throws IOException, InterruptedException {
        List<Path> manifests = listManifests(folder);
        List<Future<ManifestTally>> results = readAll(manifests);
        ManifestTally total = ManifestTally.EMPTY;
        for (int i = 0; i < manifests.size(); i++) {
            total = total.plus(resultOf(results.get(i), manifests.get(i)));
        }
        return total;
    }

    private List<Future<ManifestTally>> readAll(List<Path> manifests) throws InterruptedException {
        List<Callable<ManifestTally>> tasks = new ArrayList<>();
        for (Path manifest : manifests) {
            tasks.add(() -> source.read(manifest));
        }
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            return pool.invokeAll(tasks);
        }
    }

    private static ManifestTally resultOf(Future<ManifestTally> result, Path manifest)
            throws InterruptedException {
        try {
            return result.get();
        } catch (ExecutionException failure) {
            throw new ManifestException("Could not tally manifest " + manifest, failure.getCause());
        }
    }

    private static List<Path> listManifests(Path folder) throws IOException {
        List<Path> manifests = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(folder, MANIFEST_PATTERN)) {
            for (Path entry : entries) {
                manifests.add(entry);
            }
        }
        manifests.sort(BY_FILE_NAME);
        return manifests;
    }
}
