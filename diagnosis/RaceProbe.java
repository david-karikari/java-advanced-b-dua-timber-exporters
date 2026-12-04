import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Diagnostic probe for the original {@code BatchTally} (commit {@code 1db782c}). It runs the
 * original {@code tally()} unchanged, then inspects the shared map, counter and list it leaves
 * behind. The stress harness only says that a run was wrong; this says what was wrong inside.
 *
 * <p>It is in the default package because the original is, and it reads the original's
 * package-private fields. It is a diagnosis tool, not part of the corrected program, and Maven does
 * not build it. From the repository root:
 *
 * <pre>
 * mkdir -p target/original
 * git show 1db782c:src/main/java/BatchTally.java &gt; target/original/BatchTally.java
 * javac -d target/original/classes target/original/BatchTally.java diagnosis/RaceProbe.java
 * java -cp target/original/classes RaceProbe 300 16
 * </pre>
 */
public final class RaceProbe {

    private static final int MAX_RUNS_SHOWN = 12;

    private final Reference reference;
    private final AtomicInteger crashes = new AtomicInteger();
    private final Counts counts = new Counts();
    private int runsShown;

    private RaceProbe(Reference reference) {
        this.reference = reference;
    }

    /** Arguments: the number of runs, then the number of threads. */
    public static void main(String[] args) throws Exception {
        int runs = Integer.parseInt(args[0]);
        int threads = Integer.parseInt(args[1]);
        Reference reference = Reference.take();
        System.out.println("single-thread reference: " + reference.describe());
        new RaceProbe(reference).probe(runs, threads);
    }

    private void probe(int runs, int threads) throws Exception {
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> crashes.incrementAndGet());
        for (int run = 0; run < runs; run++) {
            RunFindings findings = tallyOnce(threads);
            counts.record(findings);
            show(run, findings);
        }
        System.out.println("--- " + runs + " runs on " + threads + " threads");
        counts.print();
    }

    private RunFindings tallyOnce(int threads) throws Exception {
        int crashesBefore = crashes.get();
        BatchTally job = new BatchTally();
        job.tally(threads);
        return new RunFindings(job, reference, crashes.get() > crashesBefore);
    }

    private void show(int run, RunFindings findings) {
        if (findings.wrong() && runsShown < MAX_RUNS_SHOWN) {
            runsShown++;
            System.out.println("run " + run + ": " + findings.describe());
        }
    }

    /** The correct state, taken from the original on one thread, where it has no races. */
    private record Reference(Map<String, Long> totals, long overweight, int flags) {

        static Reference take() throws Exception {
            BatchTally job = new BatchTally();
            job.tally(1);
            return new Reference(new HashMap<>(job.totals), job.overweightContainers,
                    job.warnings.size());
        }

        String describe() {
            return totals.size() + " vessels, " + overweight + " overweight, " + flags + " flags";
        }
    }

    /** What one multi-threaded run left in the shared map, counter and list. */
    private static final class RunFindings {

        private final List<String> keys = new ArrayList<>();
        private final Set<String> distinctKeys;
        private final int missingVessels;
        private final int undercounted;
        private final int nullFlags;
        private final long counter;
        private final int flags;
        private final boolean lostCounter;
        private final boolean lostFlag;
        private final boolean crashed;

        RunFindings(BatchTally job, Reference reference, boolean crashed) {
            job.totals.forEach((vessel, kg) -> keys.add(vessel));
            distinctKeys = new HashSet<>(keys);
            missingVessels = countMissing(reference.totals());
            undercounted = countUndercounted(job.totals, reference.totals());
            nullFlags = countNulls(job.warnings);
            counter = job.overweightContainers;
            flags = job.warnings.size();
            lostCounter = counter < reference.overweight();
            lostFlag = flags - nullFlags < reference.flags();
            this.crashed = crashed;
        }

        int duplicateKeys() {
            return keys.size() - distinctKeys.size();
        }

        int missingVessels() {
            return missingVessels;
        }

        int undercounted() {
            return undercounted;
        }

        int nullFlags() {
            return nullFlags;
        }

        boolean lostCounter() {
            return lostCounter;
        }

        boolean lostFlag() {
            return lostFlag;
        }

        boolean crashed() {
            return crashed;
        }

        boolean wrong() {
            return duplicateKeys() > 0 || missingVessels > 0 || undercounted > 0
                    || lostCounter || lostFlag || nullFlags > 0;
        }

        String describe() {
            return "map entries " + keys.size() + ", distinct vessels " + distinctKeys.size()
                    + ", duplicate keys " + duplicateKeys()
                    + ", missing vessels " + missingVessels
                    + ", undercounted entries " + undercounted
                    + ", overweight counter " + counter
                    + ", flags " + flags + " (null " + nullFlags + ")"
                    + (crashed ? ", worker crashed" : ", NO crash");
        }

        private int countMissing(Map<String, Long> expected) {
            int missing = 0;
            for (String vessel : expected.keySet()) {
                if (!distinctKeys.contains(vessel)) {
                    missing++;
                }
            }
            return missing;
        }

        private static int countUndercounted(Map<String, Long> actual,
                Map<String, Long> expected) {
            int below = 0;
            for (Map.Entry<String, Long> entry : actual.entrySet()) {
                if (entry.getValue() < expected.getOrDefault(entry.getKey(), 0L)) {
                    below++;
                }
            }
            return below;
        }

        private static int countNulls(List<String> warnings) {
            int nulls = 0;
            for (String flag : warnings) {
                if (flag == null) {
                    nulls++;
                }
            }
            return nulls;
        }
    }

    /** How many runs showed each kind of damage. */
    private static final class Counts {

        private int duplicateKeys;
        private int missingVessels;
        private int undercounted;
        private int lostCounter;
        private int lostCounterWithoutCrash;
        private int lostFlag;
        private int nullFlag;
        private int wrongWithoutCrash;

        void record(RunFindings findings) {
            duplicateKeys += oneIf(findings.duplicateKeys() > 0);
            missingVessels += oneIf(findings.missingVessels() > 0);
            undercounted += oneIf(findings.undercounted() > 0);
            lostCounter += oneIf(findings.lostCounter());
            lostCounterWithoutCrash += oneIf(findings.lostCounter() && !findings.crashed());
            lostFlag += oneIf(findings.lostFlag());
            nullFlag += oneIf(findings.nullFlags() > 0);
            wrongWithoutCrash += oneIf(findings.wrong() && !findings.crashed());
        }

        void print() {
            System.out.println("runs with duplicate vessel keys in the HashMap: " + duplicateKeys);
            System.out.println("runs with a vessel missing from the HashMap: " + missingVessels);
            System.out.println("runs with a vessel total below its true total: " + undercounted);
            System.out.println("runs where the overweight counter lost updates: " + lostCounter
                    + " (" + lostCounterWithoutCrash + " of them with no crash)");
            System.out.println("runs with fewer real flags than expected: " + lostFlag);
            System.out.println("runs with a null element in the warnings list: " + nullFlag);
            System.out.println("runs wrong in some way with NO worker crash: " + wrongWithoutCrash);
        }

        private static int oneIf(boolean condition) {
            return condition ? 1 : 0;
        }
    }
}
