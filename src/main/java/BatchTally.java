import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

// Dua Timber Exporters: daily manifest tally.
// Reads the port's manifest files, one per vessel, totals the weight loaded on each
// vessel, and flags every container over its legal limit before the ship sails.
// Domestic and export consignments have different limits. It works in a quiet week.
// Run "stress" to see the trouble the clerks keep hitting.
public class BatchTally {

    static final int FILES = 150;
    static final int RECORDS_PER_FILE = 60;
    static final Path DATA = Paths.get("data");

    // Merged tallies. Only the thread that calls tally() writes them, after every task has finished.
    final Map<String, Long> totals = new HashMap<>();   // kilograms loaded per vessel
    long overweightContainers = 0;                                   // containers over their legal limit
    final List<String> warnings = new ArrayList<>();     // one flag per overweight container

    // One file's tally. Each task builds its own, so no task shares mutable state with another.
    record FileTally(Map<String, Long> totals, long overweightContainers, List<String> warnings) {
    }

    // Counts every log reader opened and closed. The stress mode reports them.
    static final AtomicInteger READERS_OPENED = new AtomicInteger();
    static final AtomicInteger READERS_CLOSED = new AtomicInteger();

    public static void main(String[] args) throws Exception {
        String cmd = args.length > 0 ? args[0] : "run";
        switch (cmd) {
            case "generate" -> generate();
            case "stress" -> stress(args.length > 1 ? Integer.parseInt(args[1]) : 200,
                                    args.length > 2 ? Integer.parseInt(args[2]) : 16);
            default -> runReport();
        }
    }

    // Read one log file into its own tally, using only local variables.
    FileTally processFile(Path f) {
        Map<String, Long> fileTotals = new HashMap<>();
        long fileOverweight = 0;
        List<String> fileWarnings = new ArrayList<>();
        try (BufferedReader r = openLog(f)) {
            String line;
            while ((line = r.readLine()) != null) {
                String[] p = line.split(",");
                String key = p[0];
                String id = p[1];
                String type = p[2];
                long value = Long.parseLong(p[3]);
                if (type.equals("DOMESTIC")) {
                    fileTotals.put(key, fileTotals.getOrDefault(key, 0L) + value);
                    if (value > 28000) {
                        fileOverweight = fileOverweight + 1;
                        fileWarnings.add("Overweight: " + id + " on " + key + ", " + value + " kg (domestic limit 28000)");
                    }
                } else if (type.equals("EXPORT")) {
                    fileTotals.put(key, fileTotals.getOrDefault(key, 0L) + value);
                    if (value > 26000) {
                        fileOverweight = fileOverweight + 1;
                        fileWarnings.add("Overweight: " + id + " on " + key + ", " + value + " kg (export limit 26000)");
                    }
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read manifest " + f, e);
        }
        return new FileTally(fileTotals, fileOverweight, fileWarnings);
    }

    // Add one file's tally to the merged tallies. Called only by the thread running tally().
    void merge(FileTally fileTally) {
        fileTally.totals().forEach((vessel, kg) -> totals.merge(vessel, kg, Long::sum));
        overweightContainers = overweightContainers + fileTally.overweightContainers();
        fileTally.warnings().forEach(this::addWarning);
    }

    void addWarning(String msg) {
        boolean seen = false;
        for (String w : warnings) {
            if (w.equals(msg)) { seen = true; break; }
        }
        if (!seen) warnings.add(msg);
    }

    long tally(int threads) throws IOException, InterruptedException {
        return tally(DATA, threads);
    }

    long tally(Path folder, int threads) throws IOException, InterruptedException {
        totals.clear(); overweightContainers = 0; warnings.clear();
        List<Path> files = listData(folder);
        List<Callable<FileTally>> tasks = new ArrayList<>();
        for (Path f : files) tasks.add(() -> processFile(f));
        List<Future<FileTally>> results;
        try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
            results = pool.invokeAll(tasks);
        }
        for (int i = 0; i < files.size(); i++) merge(resultOf(results.get(i), files.get(i)));
        long grand = 0;
        for (long v : totals.values()) grand += v;
        return grand;
    }

    // Returns a file's tally, or fails the whole tally naming the file, with the task's exception as the cause.
    static FileTally resultOf(Future<FileTally> result, Path file) throws InterruptedException {
        try {
            return result.get();
        } catch (ExecutionException failure) {
            throw new ManifestException("Could not tally manifest " + file, failure.getCause());
        }
    }

    static final class ManifestException extends RuntimeException {
        ManifestException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    // Prints the report only if every manifest was tallied; otherwise reports the failure and exits non-zero.
    static void runReport() throws Exception {
        try {
            new BatchTally().runOnce();
        } catch (ManifestException failure) {
            System.err.println("Tally failed: " + failure.getMessage());
            failure.printStackTrace();
            System.exit(1);
        }
    }

    void runOnce() throws Exception {
        long grand = tally(8);
        System.out.println(totals.size() + " vessels loaded, " + grand + " kg in total.");
        System.out.println(overweightContainers + " containers over their legal limit, for example:");
        warnings.stream().limit(5).forEach(w -> System.out.println("  " + w));
    }

    static BufferedReader openLog(Path f) throws IOException {
        READERS_OPENED.incrementAndGet();
        return new BufferedReader(new FileReader(f.toFile())) {
            @Override public void close() throws IOException {
                READERS_CLOSED.incrementAndGet();
                super.close();
            }
        };
    }

    static List<Path> listData(Path folder) throws IOException {
        List<Path> out = new ArrayList<>();
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(folder, "*.log")) {
            for (Path p : ds) out.add(p);
        }
        out.sort(Comparator.naturalOrder());
        return out;
    }

    // ---------------------------------------------------------------- generate
    static void generate() throws IOException {
        Files.createDirectories(DATA);
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(DATA, "*.log")) {
            for (Path p : ds) Files.delete(p);
        }
        Random rnd = new Random(42);
        long expectedGrand = 0, expectedScalar = 0;
        Set<String> expectedWarnings = new HashSet<>();
        for (int i = 0; i < FILES; i++) {
            StringBuilder sb = new StringBuilder();
            String vessel = String.format("VESSEL_%03d", i + 1);
            for (int j = 0; j < RECORDS_PER_FILE; j++) {
                String container = String.format("DUA%03d-%02d", i + 1, j + 1);
                boolean export = rnd.nextBoolean();
                long kg = 16000 + rnd.nextInt(10600);
                long limit = export ? 26000 : 28000;
                sb.append(vessel).append(',').append(container).append(export ? ",EXPORT," : ",DOMESTIC,").append(kg).append('\n');
                expectedGrand += kg;
                if (kg > limit) {
                    expectedScalar++;
                    expectedWarnings.add("Overweight: " + container + " on " + vessel + ", " + kg + " kg ("
                            + (export ? "export limit 26000" : "domestic limit 28000") + ")");
                }
            }
            Files.writeString(DATA.resolve(vessel + "_manifest.log"), sb.toString());
        }
        Files.writeString(DATA.resolve("EXPECTED.txt"),
                expectedGrand + "," + expectedScalar + "," + expectedWarnings.size() + "\n");
        System.out.println("Generated " + FILES + " files. Expected: grand total " + expectedGrand
                + ", overweight containers " + expectedScalar + ", " + expectedWarnings.size() + " overweight flags.");
    }

    // ---------------------------------------------------------------- stress
    static void stress(int runs, int threads) throws Exception {
        String[] e = Files.readString(DATA.resolve("EXPECTED.txt")).trim().split(",");
        long expGrand = Long.parseLong(e[0]), expScalar = Long.parseLong(e[1]);
        int expWarnings = Integer.parseInt(e[2]);
        AtomicInteger crashedWorkers = new AtomicInteger();
        Thread.setDefaultUncaughtExceptionHandler((t, ex) -> crashedWorkers.incrementAndGet());
        READERS_OPENED.set(0);
        READERS_CLOSED.set(0);
        int wrong = 0, crashedRuns = 0, shown = 0;
        for (int i = 0; i < runs; i++) {
            int before = crashedWorkers.get();
            BatchTally job = new BatchTally();
            long grand = 0;
            boolean failed = false;
            try {
                grand = job.tally(threads);
            } catch (ManifestException failure) {
                failed = true;
            }
            boolean crashed = failed || crashedWorkers.get() > before;
            boolean bad = failed || grand != expGrand || job.overweightContainers != expScalar || job.warnings.size() != expWarnings;
            if (crashed) crashedRuns++;
            if (bad) wrong++;
            if ((crashed || bad) && shown++ < 10) {
                System.out.println("run " + i + ": grand " + grand + " (expected " + expGrand + "), overweight containers "
                        + job.overweightContainers + " (expected " + expScalar + "), overweight flags " + job.warnings.size()
                        + " (expected " + expWarnings + ")" + (crashed ? ", a worker thread crashed" : ""));
            }
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads: " + wrong + " wrong, "
                + crashedRuns + " with a crashed worker, " + (runs - wrong) + " correct");
        System.out.println("--- log readers opened: " + READERS_OPENED.get() + ", closed: " + READERS_CLOSED.get());
    }
}
