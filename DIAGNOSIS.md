# Diagnosis: baseline observations

Recorded on 2026-12-03 against the untouched starter (commit `1db782c`), before any code change.
This is an observation list. Root causes are investigated separately.

## How the evidence was produced

Compiled with `javac --release 21 -d target/classes src/main/java/BatchTally.java`
(OpenJDK 25.0.5, 8 cores, Windows 11). The expected answer, from `data/EXPECTED.txt`, is
a grand total of **191,802,923 kg**, **251** overweight containers and **251** overweight flags.

| Command | Repetitions | Raw output in `docs/evidence/baseline/` |
|---|---|---|
| `java -cp target/classes BatchTally run` | 1 + 30 | `01-run-once.*`, `run-x30/` |
| `... BatchTally stress` (200 runs, 16 threads) | 3 | `10-`, `11-`, `12-stress-default-*.txt` |
| `... BatchTally stress 200 N` for N = 1, 2, 4, 64 | 1 each | `20-` to `23-stress-200xN.txt` |
| `... BatchTally stress 1000 16` | 1 | `30-stress-1000x16.txt` |
| `... BatchTally stress 3000 16`, JVM handle count sampled every second | 1 | `31-*` |
| `java -Xms6g -Xmx6g -Xmn5g ... stress 400 16`, handle count sampled every 250 ms | 1 | `32-*` |

## Stress harness results

| Threads | Runs | Wrong | Runs with a crashed worker | Correct | Readers opened / closed |
|---:|---:|---:|---:|---:|---|
| 1 | 200 | **0** | **0** | 200 | 30,000 / **0** |
| 2 | 200 | 198 | 4 | 2 | 30,000 / 0 |
| 4 | 200 | 200 | 8 | 0 | 30,000 / 0 |
| 16 (default, 3 repeats) | 200 each | 200, 200, 200 | 12, 9, 7 | 0 | 30,000 / 0 each |
| 64 | 200 | 200 | 7 | 0 | 30,000 / 0 |
| 16 | 1,000 | 996 | 25 | 4 | 150,000 / 0 |
| 16 | 3,000 | 2,988 | 69 | 12 | 450,000 / 0 |

## Observations

### Only with more than one thread, and the result changes from run to run

1. **Wrong totals.** With 1 thread, all 200 runs are correct. With 2 threads, 198 of 200 are wrong. With 4 or more threads, nearly every run is wrong. Across the 30 plain `run`s, no two outputs were the same: the grand total ranged from 130,680,314 to 186,660,744 kg (expected 191,802,923), and the overweight count from 227 to 248 (expected 251).
2. **More vessels than files.** From 150 manifest files, `run` reported anywhere from **149 to 169** vessels.
3. **Silently wrong results.** Of the 70 failing stress runs the harness printed in detail, **38 were wrong with no crash at all**. Example: `grand 191452495, overweight containers 251, overweight flags 238`. The overweight *count* was right while 13 *flags* were missing, so a clerk would see no sign of trouble.
4. **Worker threads crash** with `java.util.ConcurrentModificationException`, always at `BatchTally.addWarning(BatchTally.java:69)`, called from `processFile(BatchTally.java:58)`. This was the only exception type seen, and it occurred in every one of the 30 `run`s. In stress mode, between 7 and 12 of every 200 runs had a crash.
5. **A crash does not stop the program.** Every `run` still printed a report and **exited with code 0**, even when workers had crashed and the totals were wrong. Nothing tells the operator that the report is incomplete.
6. **The five example warnings differ on every run.** All 30 `run`s showed a different set of five. Open question: the code does not define which five the report should show.

### Every time, at every thread count

7. **Log readers are never closed.** Every stress run reports `closed: 0`, including the single-threaded run. Each tally opens 150 readers, one per file, and closes none.

### Builds up as more work is done

8. **Operating-system handles pile up.** During `stress 3000 16`, the JVM's Windows handle count went up and down between 548 and 3,842. With a large heap, so that the garbage collector ran only twice, it climbed from 91 to **22,058 within about 2 seconds** and began falling only after the first GC pause. Handles are released only when garbage is collected, not when a file is finished.
9. **Not reproduced on this machine:** an actual failure to open a manifest. Windows allowed tens of thousands of open handles. On a system with a lower open-file limit, the counts above would exceed it.

### About the test data (affects test coverage)

10. All 251 overweight containers in the sample data are **EXPORT**. Weights range from 16,000 to 26,599 kg, so no DOMESTIC container goes over its 28,000 kg limit, and no container is exactly at either limit. The domestic overweight branch is never exercised by the provided data.

## Preliminary suspicions (to be confirmed in the root-cause analysis)

These follow from reading the code alongside the evidence above. They are **not yet confirmed**.

- The tallies `totals` (`HashMap`), `overweightContainers` (`long`) and `warnings` (`ArrayList`) are shared by all pool threads with no synchronisation. Observations 1, 2, 3 and 4 appear only with more than one thread.
- `addWarning` loops over `warnings` while other threads add to it, which fits the crash site in observation 4.
- `processFile` opens a reader and never closes it, so closing is left to the garbage collector (observations 7 and 8).
- `tally` submits work with `execute`, and an exception inside a task goes only to the thread's uncaught-exception handler. The `IOException` catch prints a message and carries on. Neither failure reaches the caller (observation 5).
