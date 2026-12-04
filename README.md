# Dua Timber Exporters: Daily Manifest Tally

The tally reads the port's manifests, one file per vessel, totals the weight loaded on each vessel
and flags every container over its legal limit. The starter version passed casual use but was wrong
under load: totals changed from run to run, overweight containers went missing from the report,
worker threads crashed without stopping the program, and file handles piled up.

This repository holds the diagnosis, the corrected version and the evidence that it is fixed. The
report it prints is unchanged.

## Results at a glance

Measured on JDK 21, 8 cores, Windows 11. Expected answer: 150 vessels, 191,802,923 kg, 251 overweight
containers and 251 flags.

| | Original (`1db782c`) | Corrected (`main`) |
|---|---|---|
| `stress` 200 runs × 16 threads, 3 repeats | 200 wrong each time; 9 to 11 runs with a crashed worker | 0 wrong |
| `stress` 1000 runs × 16 threads | 999 wrong, 28 crashed | 0 wrong |
| `stress` 200 runs × 1 thread | 0 wrong | 0 wrong |
| Log readers opened / closed (200 runs) | 30,000 / **0** | 30,000 / 30,000 |
| Peak OS handles, large-heap stress run | 22,297 | 404 |
| `run` 30 times | 30 different reports; up to 169 vessels from 150 files | 30 byte-identical, correct reports |
| Malformed or unreadable manifest | Report printed anyway, exit code 0 | No report; error names file and line, then one line per cause; exit code 1 |
| Unknown consignment type (`TRANSHIPMENT`) | Record silently dropped | Tally fails, listing the valid types |
| Mistyped command (`strss`) | Report printed, exit code 0 | Usage error naming the word; nothing run; exit code 2 |
| Automated tests | none | 83, line and branch coverage 100%, gated at 100% |

Details: [TESTING_AND_EVIDENCE.md](TESTING_AND_EVIDENCE.md).

## Documents

| Document | What it covers |
|---|---|
| [DIAGNOSIS.md](DIAGNOSIS.md) | Baseline observations, committed before any code change |
| [ROOT_CAUSE_ANALYSIS.md](ROOT_CAUSE_ANALYSIS.md) | Defects D1 to D8, the probe evidence, and the most dangerous defect |
| [DESIGN_DECISIONS.md](DESIGN_DECISIONS.md) | How the corrected version is designed, the alternatives rejected, and SOLID |
| [TESTING_AND_EVIDENCE.md](TESTING_AND_EVIDENCE.md) | Before and after results, the test suite, coverage and the coverage gate |

## Running it

You need JDK 21. There are no runtime dependencies. The Maven Wrapper is included, so Maven does not
need to be installed. Run every command from the repository root, because the program reads `data/`
relative to it.

```bash
# build, run the 83 tests, write the coverage report and apply the 100% coverage gate
# (Windows CMD or PowerShell: mvnw.cmd instead of ./mvnw)
./mvnw verify

# print the daily report
java -cp target/classes com.amalitech.duatimber.BatchTally run

# run the tally many times and compare each result with data/EXPECTED.txt
java -cp target/classes com.amalitech.duatimber.BatchTally stress           # 200 runs, 16 threads
java -cp target/classes com.amalitech.duatimber.BatchTally stress 500 8     # runs, then threads

# regenerate the sample data (rewrites data/ and its expected answer)
java -cp target/classes com.amalitech.duatimber.BatchTally generate
```

Every command exits with code 0 on success. It exits with 1 when the work fails, for example when
`data/` is missing or a manifest cannot be read or parsed; the error names the file and lists each
cause on its own line. It exits with 2 when the arguments are invalid, such as an unknown command
(`strss`, `RUN`), `stress 0` or `stress ten`, and prints the usage line before doing any work.

**IntelliJ IDEA:** open the folder as a Maven project and set the project SDK to JDK 21. Run
`BatchTally` with the program argument `run`, `stress` or `generate`; the working directory must be
the repository root. The coverage gate runs only through Maven `verify`, not from the editor's test
buttons. The coverage report is at `target/site/jacoco/index.html`.

## Project layout

```
src/main/java/com/amalitech/duatimber/
  BatchTally            entry point: runs the chosen command and returns the exit code
  cli/                  the command line
    Command             run, stress, generate: each one's word, failure label and action
    CommandLine         parses the arguments before any work starts
    UsageException      the arguments are invalid (exit code 2)
  model/                the domain: what a manifest holds and what a tally is
    ConsignmentType     the weight rules: the only place limits live
    ManifestRecord      one manifest line: parse, validate, flag text
    ManifestTally       immutable result for one manifest or many
    ManifestException   a manifest could not be tallied
    CauseChain          prints an error's causes, one line each, without stack frames
  tally/                the processing: reading manifests and producing the report
    BatchTallier        reads every manifest concurrently, merges results in file order
    ManifestSource      interface: one manifest in, its complete tally out
    ManifestReader      ManifestSource for files on disk; closes every reader
    TallyReport         the report text, exactly as the original printed it
  tools/                support for checking the tally
    StressHarness       repeated runs compared with EXPECTED.txt; explains the first failure
    DataGenerator       the sample data and its known answer
src/test/java/com/amalitech/duatimber/   JUnit 5 tests, in the same packages as the classes they
                                         test, and the ConsoleCapture test helper
data/                                    150 sample manifests and EXPECTED.txt
diagnosis/RaceProbe.java                 the probe that inspected the original's shared state
                                         (not built by Maven; see ROOT_CAUSE_ANALYSIS.md)
```

The original single-file program is kept in the history:
`git show 1db782c:src/main/java/BatchTally.java`.

## Adding the transhipment type

Add one constant to `ConsignmentType`, for example `TRANSHIPMENT(<limit>, "transhipment")`. The
constructor makes the limit and the label mandatory, so the compiler rejects a constant with either
missing. Parsing, the overweight check and the flag text all go through the enum, so nothing else in
the tally changes. Until the constant exists, a manifest containing `TRANSHIPMENT` stops the tally with
an error instead of being skipped. `DataGenerator` needs a deliberate edit if transhipment records
should appear in the sample data.

The tests flag the change: one case of `ConsignmentTypeTest` expects `TRANSHIPMENT` to be rejected,
so it fails until it is updated (tried, then reverted). Update it and
add boundary cases for the new limit. A single new constant barely changes coverage, so the coverage
gate alone would not catch a missing test.
