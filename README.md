# Dua Timber Exporters: Daily Manifest Tally

Starter repository for the **Java Advanced** applied lab. Read the lab brief
alongside this repository; it explains the business, what you must deliver, and how
your work is assessed.

## What this is

This is the tally that reads the port's manifests, one per vessel, totals the weight loaded on each vessel and flags every container over its legal limit. It passes casual use, but under load it is unreliable: the totals are
sometimes wrong, now and then it crashes, and it leaks resources the longer it runs.
Your job is to work out why, fix it properly, and prove it is fixed, without changing
what it reports.

## Running it

You need JDK 21. No runtime dependencies; tests use JUnit 5 through Maven. The Maven Wrapper is
included, so Maven does not need to be installed. Sample data is already in `data/`. Run every
command from the repository root, because the program reads `data/` relative to it.

```bash
# compile and run the tests (Windows CMD/PowerShell: mvnw.cmd instead of ./mvnw)
./mvnw verify

# run the job once and print the vessel totals and overweight flags
java -cp target/classes com.amalitech.duatimber.BatchTally run

# runs the job many times and compares each result with the known correct answer
# (default 200 runs on 16 threads)
java -cp target/classes com.amalitech.duatimber.BatchTally stress
java -cp target/classes com.amalitech.duatimber.BatchTally stress 500 8     # runs, then threads

# regenerate the sample data (optional; rewrites data/ and the expected answer)
java -cp target/classes com.amalitech.duatimber.BatchTally generate
```

The original single-file program is preserved in history:
`git show 1db782c:src/main/java/BatchTally.java`.

Run `stress` first, before changing anything. It is your evidence: note how many runs
come out wrong, how many had a worker thread crash, and the count of log readers opened
and closed. Run it again after each fix.

## What to hand in

See the lab brief: DIAGNOSIS.md, committed before your first code change and using the
stress results as evidence; a corrected version that is right under load, with before and
after stress results; a short design rationale; and one improvement. You will talk
through your work in a live review.
