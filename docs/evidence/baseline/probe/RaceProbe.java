import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Diagnostic probe for the ORIGINAL BatchTally (commit 1db782c). It does not change BatchTally;
 * it runs the original tally() and inspects the shared state it leaves behind.
 *
 * <p>Usage (from the repository root, after compiling the original into target/classes):
 * <pre>
 * javac --release 21 -cp target/classes -d target/probe docs/evidence/baseline/probe/RaceProbe.java
 * java -cp target/classes;target/probe RaceProbe 200 16      (use ':' instead of ';' on Linux/macOS)
 * </pre>
 */
public class RaceProbe {

    public static void main(String[] args) throws Exception {
        int runs = Integer.parseInt(args[0]);
        int threads = Integer.parseInt(args[1]);

        BatchTally reference = new BatchTally();
        reference.tally(1);
        Map<String, Long> expectedTotals = new HashMap<>(reference.totals);
        long expectedOverweight = reference.overweightContainers;
        int expectedFlags = reference.warnings.size();
        System.out.println("single-thread reference: " + expectedTotals.size() + " vessels, "
                + expectedOverweight + " overweight, " + expectedFlags + " flags");

        AtomicInteger crashes = new AtomicInteger();
        Thread.setDefaultUncaughtExceptionHandler((thread, error) -> crashes.incrementAndGet());

        int runsWithDuplicateKeys = 0;
        int runsWithMissingVessels = 0;
        int runsWithUndercountedVessel = 0;
        int runsWithLostCounterUpdate = 0;
        int runsWithNullFlag = 0;
        int runsWithLostFlag = 0;
        int runsWrongWithoutCrash = 0;
        int lostCounterWithoutCrash = 0;
        int shown = 0;

        for (int run = 0; run < runs; run++) {
            int crashesBefore = crashes.get();
            BatchTally job = new BatchTally();
            job.tally(threads);
            boolean crashed = crashes.get() > crashesBefore;

            List<String> keys = new ArrayList<>();
            job.totals.forEach((vessel, kg) -> keys.add(vessel));
            Set<String> distinctKeys = new HashSet<>(keys);
            int duplicateKeys = keys.size() - distinctKeys.size();
            int missingVessels = 0;
            for (String vessel : expectedTotals.keySet()) {
                if (!distinctKeys.contains(vessel)) {
                    missingVessels++;
                }
            }
            int undercounted = 0;
            for (Map.Entry<String, Long> entry : job.totals.entrySet()) {
                if (entry.getValue() < expectedTotals.getOrDefault(entry.getKey(), 0L)) {
                    undercounted++;
                }
            }
            int nullFlags = 0;
            for (String flag : job.warnings) {
                if (flag == null) {
                    nullFlags++;
                }
            }
            boolean lostCounter = job.overweightContainers < expectedOverweight;
            boolean lostFlag = job.warnings.size() - nullFlags < expectedFlags;
            boolean wrong = duplicateKeys > 0 || missingVessels > 0 || undercounted > 0
                    || lostCounter || lostFlag || nullFlags > 0;

            if (duplicateKeys > 0) runsWithDuplicateKeys++;
            if (missingVessels > 0) runsWithMissingVessels++;
            if (undercounted > 0) runsWithUndercountedVessel++;
            if (lostCounter) runsWithLostCounterUpdate++;
            if (nullFlags > 0) runsWithNullFlag++;
            if (lostFlag) runsWithLostFlag++;
            if (wrong && !crashed) runsWrongWithoutCrash++;
            if (lostCounter && !crashed) lostCounterWithoutCrash++;

            if (wrong && shown++ < 12) {
                System.out.println("run " + run + ": map entries " + keys.size()
                        + ", distinct vessels " + distinctKeys.size()
                        + ", duplicate keys " + duplicateKeys
                        + ", missing vessels " + missingVessels
                        + ", undercounted entries " + undercounted
                        + ", overweight counter " + job.overweightContainers
                        + ", flags " + job.warnings.size() + " (null " + nullFlags + ")"
                        + (crashed ? ", worker crashed" : ", NO crash"));
            }
        }

        System.out.println("--- " + runs + " runs on " + threads + " threads");
        System.out.println("runs with duplicate vessel keys in the HashMap : " + runsWithDuplicateKeys);
        System.out.println("runs with a vessel missing from the HashMap    : " + runsWithMissingVessels);
        System.out.println("runs with a vessel total below its true total  : " + runsWithUndercountedVessel);
        System.out.println("runs where the overweight counter lost updates : " + runsWithLostCounterUpdate
                + " (" + lostCounterWithoutCrash + " of them with no crash)");
        System.out.println("runs with fewer real flags than expected       : " + runsWithLostFlag);
        System.out.println("runs with a null element in the warnings list  : " + runsWithNullFlag);
        System.out.println("runs wrong in some way with NO worker crash    : " + runsWrongWithoutCrash);
    }
}
