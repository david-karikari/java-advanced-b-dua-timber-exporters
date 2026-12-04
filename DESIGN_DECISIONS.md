# Design decisions

This document records how the corrected tally is designed and why. Each decision answers one or more
defects from [ROOT_CAUSE_ANALYSIS.md](ROOT_CAUSE_ANALYSIS.md) (D1 to D8).

> **Status:** implemented. The design was agreed before any code changed (`1a56fb0`, `113b72d`).
> Where the code differs from the first draft, this document now describes the code. The commits are
> listed under [Implementation order](#implementation-order), and the evidence is in
> [TESTING_AND_EVIDENCE.md](TESTING_AND_EVIDENCE.md).

## Goals and constraints

1. Correct totals, counts and flags under any number of threads (D1, D2, D3).
2. No resource leaks (D4).
3. No silent failures: a tally either completes fully or fails visibly (D5, D6, D7).
4. **The same report as the original**, whenever the original is correct.
5. A new consignment type (transhipment) can be added safely, with missed changes caught (D8).
6. Simple and maintainable: no frameworks, no abstractions without a present need (KISS, YAGNI).

## Decision summary

| # | Decision | Chosen | Rejected alternatives | Fixes |
|---|---|---|---|---|
| 1 | Concurrency model | **Confine and merge:** each file is a `Callable` returning its own immutable result; one thread merges the results in file order | Shared concurrent collections; sequential processing | D1, D2, D3, D5, D7 |
| 2 | Failure policy | **The whole tally fails:** no report, an error naming the file and cause, non-zero exit code | A partial report with a list of failed files | D5, D6 |
| 3 | Example warnings | **Manifest order:** file names sorted case-sensitively, then line order | Unspecified order; heaviest first | Deterministic output |
| 4 | Consignment rules | **`enum ConsignmentType`** holding the limit and label | Sealed interface with records; interface with a registry map | D8 |
| 5 | Structure | **`com.amalitech.duatimber` for the entry point, with `cli`, `model`, `tally` and `tools` packages below it; one small class per file** | Keeping a default-package launcher; one package for everything | Single responsibility |
| 6 | Stress harness | **Count an exception thrown by a run as a crashed, wrong run**; checks and output unchanged | Leaving the harness untouched | Honest evidence |
| 7 | Tests and coverage | **Maven with the Maven Wrapper, JUnit 5, JaCoCo** | `javac` with standalone jars | Measured test coverage |
| 8 | Dependency inversion | **`BatchTallier` depends on a `ManifestSource` interface**, with the file reader passed into its constructor | `BatchTallier` creating a concrete reader itself | Testability of D5 |
| 9 | The improvement | **A coverage gate:** `./mvnw verify` fails below 100% line or branch coverage (98% when first added) | Clearer command-line errors (added as well, section 9); listing every bad line; timing in `stress` | Keeps the fixes tested |

## Architecture

```mermaid
flowchart LR
    CLI["BatchTally<br/>main, exit code"] --> CL["CommandLine<br/>parses the arguments"]
    CLI --> C["Command<br/>run / stress / generate"]
    C --> T["BatchTallier"]
    C --> R["TallyReport"]
    C --> S["StressHarness"]
    C --> G["DataGenerator"]
    S --> T
    T -- "one Callable per file<br/>(fixed pool, N threads)" --> MS["ManifestSource (interface)"]
    M["ManifestReader"] -. implements .-> MS
    M -- "parses lines into" --> MR["ManifestRecord"]
    MR -- "type rule from" --> CT["ConsignmentType (enum)"]
    M -- "returns one immutable" --> MT["ManifestTally"]
    T -- "merges in file order into one" --> MT
    R -- "formats" --> MT
    G -- "limits and labels from" --> CT
```

| Class | Single responsibility |
|---|---|
| `BatchTally` | Entry point. `run(args, dataFolder)` has the arguments parsed, runs the chosen command, and turns the outcome into the exit code: 0, 1 when the data or files are at fault, 2 when the arguments are invalid. `main` only calls it and passes the code to `exitOnFailure`, which ends the process for a non-zero code. The exit action is passed in, so tests check it without stopping the JVM. |
| `Command` | An `enum` of the commands. Each constant holds the word that selects it, the label put in front of its failures, and its action, so a new command cannot be added without all three. An unknown word is a usage error. |
| `CommandLine` | An immutable `record` of the parsed arguments: the command and, for `stress`, the runs and threads (each a whole number of at least 1). Parsing finishes before any work starts. |
| `UsageException` | A checked exception for invalid arguments. It is never printed with a stack trace, because there is nothing to debug. |
| `CauseChain` | Prints why something failed as one line per cause (type and message), without stack frames. Used by `BatchTally` and `StressHarness`. |
| `BatchTallier` | Runs one task per manifest on a fixed thread pool, waits for **every** result, merges them in file order, and propagates the first failure with its file as context. Depends only on `ManifestSource`. |
| `ManifestSource` | An interface with a single method, `ManifestTally read(Path file)`: "turn one manifest into its tally". It is the abstraction `BatchTallier` depends on. |
| `ManifestReader` | Implements `ManifestSource` for files on disk. Reads **one** manifest inside try-with-resources. Adds the file and line number to any parsing failure. Counts readers opened and closed (an instance, not static state). |
| `ManifestRecord` | An immutable `record` for one line (vessel, container, type, weight). Parses and validates the line, rejecting a malformed one with an `IllegalArgumentException` that says what is wrong. |
| `ConsignmentType` | An `enum` holding each type's weight limit, label and overweight rule. **The only place the rules live.** |
| `ManifestTally` | An immutable `record`: vessel totals, the overweight count, and overweight flags in order. Can be merged with another. |
| `TallyReport` | Builds the exact report text from a `ManifestTally`, as a `String` that tests can check. |
| `StressHarness` | The existing `stress` mode, with unchanged checks and output, plus counting thrown runs and explaining the first failure (decision 6). |
| `DataGenerator` | The existing `generate` mode. It takes its limits and labels from `ConsignmentType`, and writes to a directory passed in rather than a hard-coded one. |

## 1. Concurrency: confine, then merge

**Three different jobs, three different tools.** An `ExecutorService` only *runs* tasks; it does not
make their data safe.

| Job | Tool |
|---|---|
| Running tasks | A fixed thread pool of N threads, so `stress <runs> <threads>` keeps its meaning. The pool is opened in try-with-resources, because `ExecutorService` is `AutoCloseable` since Java 19, so it is always shut down. |
| Protecting state | **Thread confinement:** each task builds its result from local variables and shares nothing mutable. There is nothing left to lock. |
| Completion and failure | `invokeAll` returns one `Future` per file after **all** tasks have finished. `Future.get()` returns the result or rethrows the task's failure. |

```java
// The shape of the idea, not final code
List<Callable<ManifestTally>> tasks = files.stream()
        .map(file -> (Callable<ManifestTally>) () -> reader.read(file))
        .toList();
try (ExecutorService pool = Executors.newFixedThreadPool(threads)) {
    List<Future<ManifestTally>> results = pool.invokeAll(tasks);   // waits for every task
    ManifestTally total = ManifestTally.EMPTY;
    for (int i = 0; i < results.size(); i++) {                     // file order
        total = total.plus(resultOf(results.get(i), files.get(i)));  // get() rethrows failures
    }
    return total;
}
```

**Why this is correct, and not just "less likely to fail":**

- **D1, D2, D3.** No two threads ever write the same object. Each task has its own map, counter and
  list. The merge happens on a single thread after the tasks have finished. Without shared mutable
  state, a race on that state is impossible.
- **Visibility.** The Java memory model guarantees that everything a task did happens-before
  `Future.get()` returns its result. The merging thread therefore sees each task's finished result.
- **D5.** A task's exception is captured in its `Future` and rethrown by `get()` as an
  `ExecutionException`. It cannot disappear into an uncaught-exception handler.
- **D7.** `invokeAll` waits until every task has finished. There is no timeout whose result gets
  ignored.
- **Deterministic output.** Merging in file order produces the same flag order as a correct
  single-threaded run, whatever order the threads finished in.

The only objects still shared between threads are thread-safe by construction: the immutable file
list, the `ConsignmentType` constants, the executor itself, and the reader's `AtomicInteger` counters.

**Alternatives rejected**

- *Shared concurrent collections* (`ConcurrentHashMap.merge`, `LongAdder`, a concurrent set). These
  can be made correct, but correctness then depends on every current and future line using them the
  right way. The `addWarning` check-then-act still needs care, and flag order stays random.
  Confinement removes the problem instead of guarding it.
- *Sequential processing.* Correct, and the simplest option, but it removes the harness's `threads`
  parameter and leaves the concurrency defects unexplained rather than fixed. The brief asks for "the
  right tool for the job".

## 2. Failure policy: complete or visibly failed

A tally is either **complete and correct**, or it **fails visibly**. A partial safety report is never
presented as complete.

- `ManifestReader` does not catch `IOException` to log it and carry on. An I/O failure becomes
  an `UncheckedIOException` naming the file. A malformed line becomes a `ManifestException` naming the
  file and line. In both, the **original exception is kept as the cause**.
- `BatchTallier` unwraps the `ExecutionException` from `Future.get()` and throws a
  `ManifestException` naming the file, with the task's exception as the cause. Results are checked in
  file order, so the failure reported is also deterministic.
- `InterruptedException` is never caught. It is declared and passed up to `main`, so an interrupted
  tally stops instead of reporting partial results.
- `BatchTally` catches the `ManifestException`, or an `IOException` such as a missing `data/` folder,
  prints **no report**, and exits with **code 1**, so scheduled jobs and operators can see that it
  failed. Standard error gets one line for the reason and one line per cause, without stack frames:

  ```
  Tally failed: Could not tally manifest data\VESSEL_042_manifest.log
    caused by ManifestException: Invalid record at line 7 of data\VESSEL_042_manifest.log: weight "26x500" is not a whole number of kilograms
    caused by IllegalArgumentException: weight "26x500" is not a whole number of kilograms
    caused by NumberFormatException: For input string: "26x500"
  ```

  Every cause's type and message are kept, which is what an operator needs to find the file and line;
  the JVM's stack frames are not. A programming error (any other exception) still ends the program
  with its full stack trace, because that is what a developer needs.
- Invalid arguments (an unknown command such as `strss`, `stress many`, `stress 1 0`) are a **usage
  error**: the problem and a usage line, no stack trace, exit **code 2**. Nothing is run.

**Behaviour change on invalid input only (deliberate).** Records that the original silently skipped
(an unknown type such as `TRANSHIPMENT` or `EXPORT ` with a trailing space), or that crashed a worker
(a missing field or a non-numeric weight), now fail the tally with a clear message. Valid manifests
produce exactly the original report.

**Business-rule questions, documented and not invented.** Each case below was run through both the
original (`1db782c`) and the corrected version. Rejecting or skipping any of them would be a new
business rule, so they are left for the operations lead to decide:

| Input | Original | Corrected | Question |
|---|---|---|---|
| Zero or negative weight (`-500`) | Accepted; lowers the total | Same | Should it be rejected? |
| The same container twice in a file | Weight and overweight count added twice; one flag shown | Same | Is a repeated container a data error? |
| Trailing comma or empty trailing fields (`…,27000,`) | Accepted: `String.split` drops trailing empty strings | Same | Should the line be rejected? |
| Empty vessel or container name | Accepted | Same | Should the line be rejected? |
| Empty manifest file | The vessel does not appear in the count | Same | Is an empty file an error? |
| Blank line inside a manifest | Worker crashed; the **rest of the file was silently lost** | The tally fails, naming the file and line | Should blank lines be skipped instead? |

The blank line is the only one whose behaviour changed, because the original lost data silently.

## 3. Report: exactly the original's text

The report keeps the original wording, labels and layout character for character:

```
150 vessels loaded, 191802923 kg in total.
251 containers over their legal limit, for example:
  Overweight: DUA001-23 on VESSEL_001, 26334 kg (export limit 26000)
  ...  (at most 5 lines)
```

Rules preserved from the original:

- The vessel count is the number of distinct vessels. The grand total is the sum of every record's
  weight.
- The overweight **count** goes up for every overweight record. Overweight **flags** are de-duplicated
  by their exact text. These can differ only if a manifest repeats a record, and the original
  behaves that way.
- A container is overweight only when its weight is **strictly greater** than the limit (`>`, not
  `>=`).
- The wording is unchanged, including "1 containers" and the "for example:" line when there are no
  flags.

**The only change:** the five example flags are the first five in **manifest order** (file names
sorted, then line order). The original printed five in an order that changed on every run. Manifest
order is what the original prints whenever it is correct: the original, changed only to tally on one
thread instead of eight, prints a report byte-identical to the corrected version's.

File names are compared as plain strings, so case-sensitively. The original sorted whole `Path`s,
which ignores case on Windows but not on Linux; the sample names are all `VESSEL_nnn`, so the order
is the same for them.

## 4. Consignment types: one `enum`, checked by the compiler

```java
enum ConsignmentType {
    DOMESTIC(28_000, "domestic"),
    EXPORT(26_000, "export");

    private final long limitKg;
    private final String label;
    ...
    boolean isOverweight(long weightKg) { return weightKg > limitKg; }
}
```

**How transhipment is added safely**

1. Add **one constant**, for example `TRANSHIPMENT(<limit>, "transhipment")`. The constructor requires
   a limit and a label, so the compiler will not accept a constant with either missing.
2. Parsing (`ConsignmentType.fromCode`), the overweight check and the warning text all go through the
   enum, so they pick up the new type with no further edits. `fromCode` is used instead of `valueOf`
   so that an unknown code fails with a message listing the valid types.
3. Any `switch` over `ConsignmentType` written *without* a `default` branch must handle every
   constant or it does not compile. This is the "caught, not silently missed" guarantee, and new
   switches over the type should keep to it.
4. Until the constant is added, a manifest containing `TRANSHIPMENT` **fails loudly** (decision 2)
   instead of being dropped, as it is today (D8).

**A known limit, stated honestly:** `DataGenerator` picks a type with `random.nextBoolean()` so that it
reproduces the provided sample data exactly. It will need a deliberate edit to generate transhipment
records, and the compiler cannot force that. It is test-data tooling, not the tally itself.

**Alternatives rejected**

- *A sealed interface with one record per type.* It gives the same compile-time exhaustiveness through
  pattern-matching `switch`, and is the natural next step **if** transhipment rules turn out to need
  more than a limit and a label. Building it now would be speculation (YAGNI) and more code.
- *An interface with a registry map.* Open for extension, but forgetting to register a new type is
  caught only at runtime.

## 5. Structure

- Packages under `com.amalitech.duatimber` (reversed domain, lower case), one top-level class per
  file, no wildcard imports, and braces on every block:

  | Package | Holds | Depends on |
  |---|---|---|
  | `com.amalitech.duatimber` | The entry point, `BatchTally`, kept here so the run command stays short | `cli`, `model` |
  | `.cli` | The command line: `Command`, `CommandLine`, `UsageException` | `model`, `tally`, `tools` |
  | `.model` | The domain: `ConsignmentType`, `ManifestRecord`, `ManifestTally`, `ManifestException`, `CauseChain` | nothing |
  | `.tally` | The processing: `BatchTallier`, `ManifestSource`, `ManifestReader`, `TallyReport` | `model` |
  | `.tools` | Checking the tally: `StressHarness`, `DataGenerator` | `model`, `tally` |

  Dependencies point one way only, so there is no package cycle. `CauseChain` sits in `model`
  beside `ManifestException`, because both `BatchTally` and `StressHarness` use it; in the command-line
  package it would make `tools` depend back on it.
- Command-line usage keeps the same modes and arguments under the new class name:
  `java -cp target/classes com.amalitech.duatimber.BatchTally run | stress [runs] [threads] | generate`.
  One deliberate difference: the original treated any word it did not know as `run`, so a mistyped
  command printed the report and exited 0. It is now a usage error with exit code 2.
- The original single file is removed from the working tree. It stays in the history at
  `git show 1db782c:src/main/java/BatchTally.java`.

## 6. Stress harness

The checks (grand total, overweight count, number of flags) and the output lines stay identical, so
results from before and after the fix can be compared line for line. The one change: a run whose
`tally()` **throws** is counted as crashed and wrong. Without that change, failures that are no
longer sent to the uncaught-exception handler would be invisible, and the "after" evidence would
overstate success.

When at least one run failed, the harness also prints the **first** failure after the summary, with
one line per cause, so it says *why* runs failed and not only how many. When every run is correct,
nothing is added, so before and after outputs still compare line for line.

## 7. Dependency inversion and SOLID principles

The final structure (implementation step 6) is checked against each principle. Steps 3 to 5 fix the
defects inside the original single class on purpose, so each fix's effect shows up separately in the
stress evidence. The code is not expected to meet SOLID until step 6.

| Principle | How the design meets it |
|---|---|
| **S**ingle responsibility | Each class has one reason to change: the weight rules (`ConsignmentType`), parsing a line (`ManifestRecord`), reading a file (`ManifestReader`), concurrency and merging (`BatchTallier`), report text (`TallyReport`), the stress harness and the data generator. On the command line, parsing the arguments (`CommandLine`), what each command does (`Command`) and the exit code (`BatchTally`) are also separate. The original single class had all of these. |
| **O**pen-closed | `BatchTallier`, `ManifestReader`, `ManifestRecord` and `TallyReport` do not change when a consignment type is added. The one edit is a new `ConsignmentType` constant, which the compiler checks. A class per type would also need a registry to map `TRANSHIPMENT` to the class, and a forgotten registration would be caught only at runtime (decision 4). Likewise, a new command is one `Command` constant, and the compiler requires its word, failure label and action. |
| **L**iskov substitution | Composition over inheritance: no class hierarchies. The only subclass, the reader that counts closes, overrides `close()` and calls `super.close()`, so it keeps `BufferedReader`'s contract. Every `ManifestSource` implementation must return a complete tally or throw. None may return partial results. |
| **I**nterface segregation | `ManifestSource` has the single method its client needs. No class implements methods it does not use. |
| **D**ependency inversion | `BatchTallier` (high-level policy: concurrency, completeness, merging) depends on the `ManifestSource` abstraction. `ManifestReader` (low-level detail: files and I/O) implements it, and is passed in by the `run` command (`Command.RUN`) through `BatchTallier`'s constructor. Tests pass in fake sources, for example one that fails on a chosen file, to prove failure propagation (D5) without broken files on disk. |

## 8. Testing approach

- JUnit 5 tests run with Maven (`./mvnw verify`). The Maven Wrapper is committed, so no local Maven
  installation is needed.
- Tests were written **red first**: the regression tests in `68bb3b0` failed against the original
  code before any fix existed, and each fix commit made its test pass.
- Every test asserts something that would fail if the behaviour were wrong. This was checked by
  introducing nine bugs by hand; the tests caught all nine. PIT was not run.
- The stress harness remains the regression evidence under load. Targeted tests cover what the sample
  data never exercises, such as domestic overweight and weights exactly at a limit (DIAGNOSIS.md
  observation 10).
- `BatchTally.run` returns the exit code instead of calling `System.exit`, so the command line can be
  tested without stopping the test JVM. `main` passes that code and `System::exit` to
  `exitOnFailure`; tests pass an action that records the code, so even ending the process is tested.
- **The generator and the tally share the rule code.** `DataGenerator` builds `EXPECTED.txt` with the
  same `ConsignmentType` the tally uses, so a wrong rule could make both agree. The committed data and
  `EXPECTED.txt` are unchanged from the starter, and the rule tests use literal limits, so a wrong rule
  is still caught.

Result: 83 tests, 100% line and branch coverage. Details in
[TESTING_AND_EVIDENCE.md](TESTING_AND_EVIDENCE.md).

## 9. The improvement: a coverage gate

The brief asks for one improvement. Four were considered:

| Option | Why chosen or not |
|---|---|
| **Coverage gate in `verify` (chosen)** | Protects every fix in this lab from being quietly undone: a later change, such as the transhipment type, cannot reach `main` with untested code without the build saying so. No change to the program's behaviour. |
| Clear command-line errors | Small user-facing benefit, so not chosen as *the* improvement. It was added afterwards, following a code review (`4b9f0dc`). |
| Report every bad line in a manifest | Useful to clerks, but changes the failure message and needs a decision on how many lines to show. |
| Timing in `stress` | Adds output to a tool whose output is compared line for line before and after. |

**Value:** for the business, the tally that clerks are being asked to trust again cannot quietly
regress. The original had no automated tests at all. For the next developer, the build itself says
when new code arrives without tests.

**How:** JaCoCo's `check` goal runs in the `verify` phase with a project-wide rule: line and branch
covered ratios at least `coverage.line.minimum` and `coverage.branch.minimum`, both 1.00.

**From 98% to 100%:** the AmaliTech standard (§9) requires 100% of statements and branches. The
gate started at 98% because one line, `System.exit` in `main`, could not run inside a test, and a
gate that always fails gets switched off. Passing the exit action into `exitOnFailure` made that
line testable, so the gate was raised to 100%. Now any new line or branch without a test fails the
build.

**Limits, stated honestly:** coverage shows that code ran, not that a test checked its result, which
is why every test asserts the behaviour and nine deliberate bugs were introduced to prove the tests
catch them (TESTING_AND_EVIDENCE.md, section 7). A new enum constant adds almost nothing to measure. The
existing `ConsignmentTypeTest` does fail when `TRANSHIPMENT` is added (it expects that code to be
rejected), which forces the tests to be revisited.

**Also beyond the brief, for the people who run the tally.** The coverage gate is the improvement
chosen, because it protects every other fix. Three smaller changes help operators directly. Each
has tests:

- **Errors an operator can act on** (`4b9f0dc`). A failed tally names the file and line, then
  gives one line per cause, without stack frames. Invalid arguments print the problem and the usage
  line and exit with code 2, so a scheduled job can tell bad arguments (2) from bad data (1).
- **A mistyped command no longer runs the report** (`44f517d`). The original treated `strss` as
  `run`, so an operator who meant to stress-test got a normal-looking report and exit code 0. It is
  now a usage error, and nothing runs.
- **The stress harness says why runs failed** (`6bb84f2`). After the summary it prints the first
  failure and its causes, so a failing stress run points at the file and line, not only at a count.

## Implementation order

Each step is one commit, verified by the stress harness and the tests before the next step began.
Fixes came before restructuring, so each fix's effect shows up on its own in the stress output.

| Step | Commit | What |
|---|---|---|
| Diagnosis | `d64a4e8` | DIAGNOSIS.md, before any code change |
| Root causes | `b17831c` | ROOT_CAUSE_ANALYSIS.md |
| Design | `1a56fb0`, `113b72d` | This document, then dependency inversion and the SOLID mapping |
| 1. Build | `f110714` | Maven Wrapper, JUnit 5 and JaCoCo. No behaviour change |
| 2. Tests first (red) | `68bb3b0` | Regression tests for readers left open, races and a swallowed `IOException`; all three fail |
| 3. Fix D4 | `7dfbaaa` | try-with-resources around each reader: `closed == opened` |
| 4. Fix D1, D2, D3, D5, D7 | `c9800ef` | Per-file results, `invokeAll`, merge in file order: 0 wrong runs |
| 5. Fix D6 and decision 2 | `5cdcbce` | Failures carry the file and cause; exit code 1; harness counts thrown runs |
| 6a. Refactor | `5ad2c2a` | Package classes and `ManifestSource`; report and stress output identical |
| 6b. Fix D8 | `1e86a0f` | `ConsignmentType` and `ManifestRecord`; unknown types and malformed lines fail with file and line |
| 7. Targeted tests | `d9b884d`, `6c37af2` | Limits, parsing, merge order, report text; then the command line, harness and generator |
| 9. Improvement | `69cd2b8` | Coverage gate |
| Review: edge-case tests | `997e4c4` | Empty file, CRLF, blank line and trailing comma recorded as tests |
| Review: tidy-ups | `ed22bfa`, `9c7dd3c` | No flag argument in the harness; `EXPECTED.txt` named once; manifests sorted by file name, case-sensitively |
| Review: clearer failures | `4b9f0dc`, `6bb84f2` | Usage errors exit 2; failures print one line per cause; the harness explains its first failure |
| Packages | `39c8d65` | Classes split into `model`, `tally` and `tools`; report and stress output identical |
| Command line | `44f517d` | `Command` and `CommandLine` take the dispatch and parsing out of `BatchTally`; an unknown command is a usage error (red test first) |
| `cli` package | `1339495` | `Command`, `CommandLine` and `UsageException` moved into `cli`; `BatchTally` stays in the root package |
| Full coverage | `a640415` | Exit action passed into `exitOnFailure`, so `System.exit` is tested; gate raised from 98% to 100% (red test first) |
| Standards tidy-ups | `869fc9e`, `8433ca1`, `2f0850b` | Shorter methods, no aligned test data, no side effects hidden in the harness or the generator; stress output and generated data unchanged |
| Probe | `f88531c` | The diagnosis probe, tidied to the coding standards and committed |
