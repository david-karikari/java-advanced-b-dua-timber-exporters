# Testing and evidence

This document shows that the corrected tally is right under load, closes what it opens, fails
visibly, and still prints the original report. Every figure below comes from an actual run whose
output was saved. Nothing is estimated. The commands to reproduce them are at the end.

**Environment:** OpenJDK 21 (build 21+35-2513), 8 cores, Windows 11, Maven 3.9.16 through the Maven
Wrapper. The first baseline in [DIAGNOSIS.md](DIAGNOSIS.md) was taken on JDK 25 with `--release 21`;
it was repeated on JDK 21 so before and after use the same JVM.

**Expected answer** (`data/EXPECTED.txt`): 150 vessels, 191,802,923 kg, 251 overweight containers,
251 overweight flags.

**Versions compared:** "before" is the original program (`1db782c`). "After" is the final code
(`2f0850b`), measured in one session after the last code change: the stress runs, the resource
counts, the 30 `run`s and the failure cases in sections 1 to 4. The same measurements had been
taken earlier at `6bb84f2` with the same results, apart from the handle peak (394 then, 404 now).

## 1. Before and after under load

The stress harness runs the whole tally repeatedly and compares each result with the expected answer.

| Threads × runs | Before: wrong | Before: crashed | After: wrong | After: crashed |
|---|---:|---:|---:|---:|
| 1 × 200 | 0 | 0 | 0 | 0 |
| 2 × 200 | 193 | 3 | 0 | 0 |
| 4 × 200 | 200 | 5 | 0 | 0 |
| 16 × 200 | 200, 200, 200 (3 repeats) | 11, 9, 10 | 0 | 0 |
| 64 × 200 | 200 | 6 | 0 | 0 |
| 16 × 1,000 | 999 | 28 | 0 | 0 |

The same 0 wrong runs were measured at every thread count right after the concurrency fix
(`c9800ef`), and at 16 threads after each later round of code changes (`5cdcbce`, `5ad2c2a`,
`1e86a0f`, `6c37af2`, `9c7dd3c`, `4b9f0dc`).

Single-threaded runs were correct even before the fix. That rules out parsing and the business rules
as causes and points at shared state ([ROOT_CAUSE_ANALYSIS.md](ROOT_CAUSE_ANALYSIS.md)).

## 2. Resources

| Measure | Before | After |
|---|---|---|
| Log readers opened / closed, 200 runs (every thread count) | 30,000 / **0** | 30,000 / 30,000 |
| Log readers opened / closed, 1,000 runs | 150,000 / 0 | 150,000 / 150,000 |
| Peak Windows handle count, `stress 400 16` with a 6 GB heap (GC rarely runs) | **22,297** | **404** |

The large-heap run makes the leak visible: with the garbage collector held off, unclosed readers are
never released. Both runs used the same JVM flags (`-Xms6g -Xmx6g -Xmn5g`), with the Windows handle
count sampled every 250 ms. The "after" run also gave 400 correct runs out of 400, with 60,000
readers opened and 60,000 closed. The same measurement peaked at 420 right after the reader fix
(`7dfbaaa`) and at 394 at `6bb84f2`: a few hundred handles whatever the run, against tens of
thousands before.

## 3. Same report as the original

```
150 vessels loaded, 191802923 kg in total.
251 containers over their legal limit, for example:
  Overweight: DUA001-23 on VESSEL_001, 26334 kg (export limit 26000)
  Overweight: DUA001-27 on VESSEL_001, 26156 kg (export limit 26000)
  Overweight: DUA002-21 on VESSEL_002, 26596 kg (export limit 26000)
  Overweight: DUA002-47 on VESSEL_002, 26148 kg (export limit 26000)
  Overweight: DUA003-48 on VESSEL_003, 26496 kg (export limit 26000)
```

| | Before | After |
|---|---|---|
| Distinct outputs in 30 runs | 30 | 1 |
| Vessels reported | 149 to 169 | 150 |
| Exit code | 0, even after crashes | 0, with nothing on standard error |

**Proof that this is the original's report.** The original was compiled with one change, `tally(8)`
to `tally(1)` in its `run` command, so it runs single-threaded and correctly. Its report is
**byte-identical** to the one above. The corrected version's 30 runs are byte-identical to it too.

So the wording, numbers and layout are the original's. The original's multi-threaded runs picked a
different five example flags each time; the corrected version always shows the first five in
manifest order, which is what the single-threaded original shows
([DESIGN_DECISIONS.md](DESIGN_DECISIONS.md), decision 3).

The same comparison was made after earlier commits: 30 runs after `c9800ef` and `1e86a0f`, 10 after
`6c37af2`, `9c7dd3c` and `4b9f0dc`, and one after `5cdcbce` and `5ad2c2a`. Every run matched.

`generate` writes data identical to `data/` (all 151 files, checked with `diff -r`) and prints the
original message.

## 4. Failures are visible

Two broken copies of the data were used: one with weight `26x500` on line 7 of `VESSEL_042`, and one
where `VESSEL_151_manifest.log` is a folder and cannot be read. "Before" ran the original on the same
copies.

| Case | Before | After |
|---|---|---|
| Malformed weight | Report printed (164 vessels, wrong total), worker crash on stderr, exit 0 | No report, exit 1 (below) |
| Unreadable manifest | `could not read ...` printed, then a report of 153 vessels, exit 0 | No report, exit 1: `Tally failed: Could not tally manifest data\VESSEL_151_manifest.log`, then `caused by UncheckedIOException` and `caused by FileNotFoundException: ... (Access is denied)` |
| Unknown type `TRANSHIPMENT` | Record silently left out of totals and checks | Fails naming the file, line, type and valid types (unit test) |
| No `data/` folder | `NoSuchFileException` stack trace, exit 1 | `Tally failed: file or folder not found: data`, exit 1 |
| `stress many`, `stress 1 0` | Stack trace, exit 1 | The problem and a usage line, exit 2, nothing run |
| Mistyped command `strss` | Report printed, exit 0 | `Invalid arguments: unknown command "strss".` and a usage line, exit 2, nothing run |

The malformed-weight case, as printed on standard error:

```
Tally failed: Could not tally manifest data\VESSEL_042_manifest.log
  caused by ManifestException: Invalid record at line 7 of data\VESSEL_042_manifest.log: weight "26x500" is not a whole number of kilograms
  caused by IllegalArgumentException: weight "26x500" is not a whole number of kilograms
  caused by NumberFormatException: For input string: "26x500"
```

Run on the same broken data, the stress harness now says why its runs failed:

```
--- 20 runs on 16 threads: 20 wrong, 20 with a crashed worker, 0 correct
--- log readers opened: 3000, closed: 3000
--- first failure, run 0: Could not tally manifest data\VESSEL_042_manifest.log
  caused by ManifestException: Invalid record at line 7 of data\VESSEL_042_manifest.log: weight "26x500" ...
```

## 5. Test-driven order

1. **Red first** (`68bb3b0`): three regression tests against the original code, written before any
   fix. All three failed for the reasons in the diagnosis: readers never closed, wrong totals under
   16 threads (for example 151 vessels and 246 flags), and an `IOException` swallowed.
2. **Green, one defect at a time:** `7dfbaaa` (readers), `c9800ef` (races), `5cdcbce` (failures). Each
   commit made its test pass and was checked with the stress harness before the next began.
3. **Refactor with the tests and stress output unchanged** (`5ad2c2a`).
4. **Unknown types:** red tests for `TRANSHIPMENT` (nothing was thrown) and a missing field (an
   `ArrayIndexOutOfBoundsException`), then the fix (`1e86a0f`).
5. **After a code review:** the new file-ordering test failed against the old `sort(null)` before it
   passed with the explicit comparator (`9c7dd3c`).
6. **Unknown commands:** the test expecting `strss`, `report` and `RUN` to be usage errors failed
   against the old code, which printed the report, before it passed (`44f517d`).

Every commit after the coverage gate (`997e4c4` to `f88531c`) that changes more than documentation
was also built on its own from a clean copy: each one compiles, passes all its tests and meets the
coverage gate. Docs-only commits carry the same code as the commit before them.

## 6. The test suite

83 tests, all passing (`./mvnw verify`).

| Test class | Tests | What it proves |
|---|---:|---|
| `BatchTallierTest` | 4 | Real data: correct on 50 runs × 16 threads; every reader closed, also after a failure; a malformed file fails the tally naming the file and line |
| `BatchTallierMergeTest` | 7 | With a fake `ManifestSource`: file order kept even when the first file finishes last; file names sorted case-sensitively; only `*.log` read; empty folder; failure cause kept; missing folder; fewer than one thread rejected |
| `ManifestReaderTest` | 6 | Unreadable file, unknown type, missing field and blank line each fail naming file and line; an empty file gives an empty tally; CRLF line endings read like LF |
| `ManifestRecordTest` | 13 | Parse and write back; exact flag text for export and domestic; wrong field counts; non-numeric weights; trailing empty fields ignored, as in the original |
| `ConsignmentTypeTest` | 12 | Each limit at −1, 0 and +1 kg; limit wording; exact type codes only |
| `ManifestTallyTest` | 7 | Merging sums, keeps flag order, drops repeated flags but counts every container; immutability |
| `TallyReportTest` | 3 | Exact report text with 0, 5 and 7 flags |
| `StressHarnessTest` | 7 | Correct, wrong (each figure separately) and crashed runs; at most 10 run lines; the first failure and its causes, printed once |
| `DataGeneratorTest` | 3 | Generates the known answer; replaces old manifests; creates the folder |
| `BatchTallyTest` | 21 | Every command, the exact report, exit codes 0, 1 and 2, the process ended only on failure, argument defaults, three unknown commands rejected, the exact error lines for a bad manifest, a missing folder, a missing `EXPECTED.txt`, a failed `generate` and five invalid arguments |

The sample data has no domestic overweight container and no weight exactly at a limit
([DIAGNOSIS.md](DIAGNOSIS.md), observation 10), so `ConsignmentTypeTest` and `ManifestRecordTest` cover
those cases with fixed values.

The blank-line and trailing-comma tests record current behaviour that is still an open question for
operations (DESIGN_DECISIONS.md, section 2). If the rule changes, they change on purpose.

**About the expected answer.** `DataGenerator` uses the same `ConsignmentType` rules as the tally to
write `EXPECTED.txt`, so a wrong rule could make both agree. Two things guard against that: the
`EXPECTED.txt` and data came with the starter project and are unchanged since `1db782c`, and the
rule tests use literal values (28,000 / 26,000 kg) instead of asking the code.

## 7. Do the tests catch bugs?

High coverage only shows code ran. To check that the assertions matter, behaviour was changed on
purpose one change at a time, the tests were run, and the file was restored:

| Change introduced | Caught by |
|---|---|
| `weightKg > limitKg` changed to `>=` | `ConsignmentTypeTest` |
| Overweight counts not added when merging | `ManifestTallyTest` (3 tests), `BatchTallierTest` |
| 6 example flags instead of 5 | `TallyReportTest` |
| Results merged in reverse order | `BatchTallierMergeTest` |
| Closed readers not counted | `BatchTallierTest` (2 tests) |
| Trailing empty fields kept (`split(",", -1)`) | `ManifestRecordTest` |
| Blank lines skipped | `ManifestReaderTest` |
| A carriage return left on every line | `ManifestReaderTest` (4 tests, including the CRLF one) |
| Process ended on success instead of on failure | `BatchTallyTest` (3 tests); the `main` test also stopped the test JVM |

All nine were caught. Two earlier attempts at the carriage-return change did not compile and so
proved nothing; they were discarded, not counted. A full mutation-testing tool (PIT) was not run.

**Transhipment:** adding a `TRANSHIPMENT` constant to `ConsignmentType` makes one case of
`ConsignmentTypeTest` fail, because it expects `TRANSHIPMENT` to be rejected (tried, then reverted).
The tests therefore force a deliberate update when the type arrives.

## 8. Coverage and the coverage gate

JaCoCo, measured by `./mvnw verify` (report in `target/site/jacoco/index.html`):

| Counter | Covered |
|---|---:|
| Lines | 100% (299 of 299) |
| Branches | 100% (74 of 74) |
| Instructions | 100% (1,466 of 1,466) |

Every class is fully covered, as the AmaliTech standard (§9) requires. The last gap was
`System.exit` in `BatchTally.main`, which a test cannot run without stopping the test JVM. `main`
now hands the exit code to `exitOnFailure` together with `System::exit`. Tests pass an action that
records the code instead, so both paths are checked: exit codes 1 and 2 end the process, and 0 does
not. The real exit codes were also checked from the command line (section 4).

**The improvement: a coverage gate.** `pom.xml` runs JaCoCo's `check` goal in `verify`. The build
fails if line or branch coverage falls below 100% (`coverage.line.minimum`,
`coverage.branch.minimum`). The gate started at 98% and was raised once the last line could be
tested. It was shown to work when it was added (`69cd2b8`, 62 tests at the time):

| Run | Tests | Result |
|---|---:|---|
| Normal build | 62 pass | "All coverage checks have been met", success |
| Line level raised to 100% | 62 pass | "lines covered ratio is 0.99, but expected minimum is 1.00", failure |
| `DataGeneratorTest` and `StressHarnessTest` skipped | 53 pass | lines 0.92 and branches 0.78, below 0.98, failure |

The third row is the case the gate exists for: every remaining test passed, yet the build stopped
because code had become untested. At 100% it was checked again: with only the failed-run exit test
(its two cases) skipped, 81 tests passed but the build failed ("lines covered ratio is 0.99", "branches covered
ratio is 0.98", both below 1.00). The final build (83 tests) meets the gate.

## How to reproduce

```bash
./mvnw verify                                                        # tests, coverage, gate
java -cp target/classes com.amalitech.duatimber.BatchTally stress 1000 16
java -cp target/classes com.amalitech.duatimber.BatchTally run       # repeat and compare

# the original, for the "before" numbers
mkdir -p /tmp/original
git show 1db782c:src/main/java/BatchTally.java > /tmp/original/BatchTally.java
javac -d /tmp/original/classes /tmp/original/BatchTally.java
java -cp /tmp/original/classes BatchTally stress

# the original on one thread, for the report comparison: change tally(8) to tally(1) first
sed -i 's/tally(8)/tally(1)/' /tmp/original/BatchTally.java
javac -d /tmp/original/classes /tmp/original/BatchTally.java
java -cp /tmp/original/classes BatchTally run
```

Results depend on the machine. On a machine with fewer cores the original may fail less often, but
it fails, and a single wrong run is enough to show the defect. The corrected version should show
0 wrong everywhere.
