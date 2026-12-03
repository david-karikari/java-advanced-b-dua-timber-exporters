# Design decisions

This document records how the corrected tally is designed and why. Each decision answers one or more
defects from [ROOT_CAUSE_ANALYSIS.md](ROOT_CAUSE_ANALYSIS.md) (D1 to D8). References such as §5.3
point to the AmaliTech Coding Standards, Java Edition.

> **Status:** agreed design, written before implementation. Sections will be updated with links to
> the implementing commits and test evidence once those exist.

## Goals and constraints

1. Correct totals, counts and flags under any number of threads (D1, D2, D3).
2. No resource leaks (D4).
3. No silent failures: a tally either completes fully or fails visibly (D5, D6, D7).
4. **The same report as the original**, whenever the original is correct.
5. A new consignment type (transhipment) can be added safely, with missed changes caught (D8).
6. Simple and maintainable: no frameworks, no abstractions without a present need (§2.2 KISS, YAGNI).

## Decision summary

| # | Decision | Chosen | Rejected alternatives | Fixes |
|---|---|---|---|---|
| 1 | Concurrency model | **Confine and merge:** each file is a `Callable` returning its own immutable result; one thread merges the results in file order | Shared concurrent collections; sequential processing | D1, D2, D3, D5, D7 |
| 2 | Failure policy | **The whole tally fails:** no report, an error naming the file and cause, non-zero exit code | A partial report with a list of failed files | D5, D6 |
| 3 | Example warnings | **Manifest order:** sorted file order, then line order | Unspecified order; heaviest first | Deterministic output |
| 4 | Consignment rules | **`enum ConsignmentType`** holding the limit and label | Sealed interface with records; interface with a registry map | D8 |
| 5 | Structure | **Package `com.amalitech.duatimber`, one small class per file** | Keeping a default-package launcher | §11.1, §12.1 |
| 6 | Stress harness | **Count an exception thrown by a run as a crashed, wrong run**; checks and output unchanged | Leaving the harness untouched | Honest evidence |
| 7 | Tests and coverage | **Maven with the Maven Wrapper, JUnit 5, JaCoCo** | `javac` with standalone jars | §9 |
| 8 | Dependency inversion | **`BatchTallier` depends on a `ManifestSource` interface**, with the file reader passed into its constructor | `BatchTallier` creating a concrete reader itself | §12.5, testability of D5 |

## Architecture

```mermaid
flowchart LR
    CLI["BatchTally<br/>main: run / stress / generate"] --> T["BatchTallier"]
    CLI --> R["TallyReport"]
    CLI --> S["StressHarness"]
    CLI --> G["DataGenerator"]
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

| Class | Single responsibility (§12.1) |
|---|---|
| `BatchTally` | Entry point. Dispatches `run`, `stress` and `generate`. Turns a failed tally into an error message and a non-zero exit code. |
| `BatchTallier` | Runs one task per manifest on a fixed thread pool, waits for **every** result, merges them in file order, and propagates the first failure with its file as context. Depends only on `ManifestSource`. |
| `ManifestSource` | An interface with a single method, `ManifestTally read(Path file)`: "turn one manifest into its tally". It is the abstraction `BatchTallier` depends on. |
| `ManifestReader` | Implements `ManifestSource` for files on disk. Reads **one** manifest inside try-with-resources. Counts readers opened and closed (an instance, not static state; §8). |
| `ManifestRecord` | An immutable `record` for one line (vessel, container, type, weight). Parses and validates the line, rejecting it with the file and line number if it is malformed. |
| `ConsignmentType` | An `enum` holding each type's weight limit, label and overweight rule. **The only place the rules live.** |
| `ManifestTally` | An immutable `record`: vessel totals, the overweight count, and overweight flags in order. Can be merged with another. |
| `TallyReport` | Builds the exact report text from a `ManifestTally`, as a `String` that tests can check. |
| `StressHarness` | The existing `stress` mode, with unchanged checks and output, plus counting thrown runs (decision 6). |
| `DataGenerator` | The existing `generate` mode. It takes its limits and labels from `ConsignmentType`, and writes to a directory passed in rather than a hard-coded one. |

## 1. Concurrency: confine, then merge

**Three different jobs, three different tools.** An `ExecutorService` only *runs* tasks; it does not
make their data safe.

| Job | Tool |
|---|---|
| Running tasks | A fixed thread pool of N threads, so `stress <runs> <threads>` keeps its meaning. The pool is opened in try-with-resources, because `ExecutorService` is `AutoCloseable` since Java 19, so it is always shut down. |
| Protecting state | **Thread confinement:** each task builds its result from local variables and shares nothing mutable. There is nothing left to lock (§5.3). |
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

- `ManifestReader` does not catch `IOException` to log it and carry on (§6.1). An I/O failure or a
  malformed line becomes a `ManifestException` whose message names the file (and line, where there is
  one), with the **original exception kept as the cause** (§6.3).
- `BatchTallier` unwraps the `ExecutionException` from `Future.get()` and rethrows the cause with the
  file as context. Files are checked in file order, so the failure reported is also deterministic.
- `InterruptedException`: if the waiting thread is interrupted, the interrupt flag is restored and
  the tally fails. It is not swallowed.
- `BatchTally.main` catches the failure, prints `Tally failed: <message>` and the cause chain to
  standard error, prints **no report**, and exits with a **non-zero code**, so scheduled jobs and
  operators can see that it failed.

**Behaviour change on invalid input only (deliberate).** Records that the original silently skipped
(an unknown type such as `TRANSHIPMENT` or `EXPORT ` with a trailing space), or that crashed a worker
(a missing field or a non-numeric weight), now fail the tally with a clear message. Valid manifests
produce exactly the original report.

**Business-rule ambiguity, documented and not invented:** the original accepts zero or negative
weights and duplicate container IDs. Rejecting them would be a new business rule, so the corrected
version keeps the original behaviour, and this is flagged for the operations lead to decide.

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

**The only change:** the five example flags are the first five in **manifest order** (sorted file
order, then line order). The original printed five in an order that changed on every run. Manifest
order is what the original prints whenever it is correct (single-threaded), and it can be tested.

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
2. Parsing (`ConsignmentType.valueOf`), the overweight check and the warning text all go through the
   enum, so they pick up the new type with no further edits.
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

- Package `com.amalitech.duatimber` (reversed domain, lower case; §3.5, §11.1), one top-level class per
  file, no wildcard imports, and braces on every block.
- Command-line usage keeps the same modes and arguments under the new class name:
  `java -cp target/classes com.amalitech.duatimber.BatchTally run | stress [runs] [threads] | generate`.
- The original single file is removed from the working tree. It stays in the history at
  `git show 1db782c:src/main/java/BatchTally.java`.

## 6. Stress harness

The checks (grand total, overweight count, number of flags) and the output lines stay identical, so
results from before and after the fix can be compared line for line. The one change: a run whose
`tally()` **throws** is counted as crashed and wrong. Without that change, failures that are no
longer sent to the uncaught-exception handler would be invisible, and the "after" evidence would
overstate success.

## SOLID principles (§12)

The final structure (implementation step 6) is checked against each principle. Steps 3 to 5 fix the
defects inside the original single class on purpose, so each fix's effect shows up separately in the
stress evidence. The code is not expected to meet SOLID until step 6.

| Principle | How the design meets it |
|---|---|
| **S**ingle responsibility | Each class has one reason to change: the weight rules (`ConsignmentType`), parsing a line (`ManifestRecord`), reading a file (`ManifestReader`), concurrency and merging (`BatchTallier`), report text (`TallyReport`), the stress harness and the data generator. The original single class had all of these. |
| **O**pen-closed | `BatchTallier`, `ManifestReader`, `ManifestRecord` and `TallyReport` do not change when a consignment type is added. The one edit is a new `ConsignmentType` constant, which the compiler checks. A class per type would also need a registry to map `TRANSHIPMENT` to the class, and a forgotten registration would be caught only at runtime (decision 4). |
| **L**iskov substitution | Composition over inheritance (§2.2): no class hierarchies. The only subclass, the reader that counts closes, overrides `close()` and calls `super.close()`, so it keeps `BufferedReader`'s contract. Every `ManifestSource` implementation must return a complete tally or throw. None may return partial results. |
| **I**nterface segregation | `ManifestSource` has the single method its client needs. No class implements methods it does not use. |
| **D**ependency inversion | `BatchTallier` (high-level policy: concurrency, completeness, merging) depends on the `ManifestSource` abstraction. `ManifestReader` (low-level detail: files and I/O) implements it, and is passed in by `BatchTally.main` through `BatchTallier`'s constructor. Tests pass in fake sources, for example one that fails on a chosen file, to prove failure propagation (D5) without broken files on disk. |

## 7. Testing approach

- JUnit 5 tests run with Maven (`./mvnw test`). The Maven Wrapper is committed, so no local Maven
  installation is needed.
- JaCoCo measures **statement and branch coverage** (§9). The target is 100%; the actual figure is
  reported, not assumed.
- Every test asserts something that would fail if the behaviour were wrong. Mutation testing (PIT) is
  considered later as a check on that.
- The stress harness remains the regression evidence under load. Targeted tests cover what the sample
  data never exercises, such as domestic overweight and weights exactly at a limit (DIAGNOSIS.md
  observation 10).

## Implementation order

Each step is one commit, verified by the stress harness and the tests before the next step begins.
Fixes come before restructuring, so each fix's effect shows up on its own in the stress output.

1. **Build:** add the Maven Wrapper, JUnit 5 and JaCoCo to `pom.xml`. No behaviour change.
2. **Tests first (red):** regression tests against the original `BatchTally` that fail today: readers
   left open, wrong totals under concurrency, and a failure that is swallowed.
3. **Fix D4:** try-with-resources around each reader. The harness should show `closed == opened`.
4. **Fix D1, D2, D3, D5, D7:** confine per-file results, then `invokeAll` and an in-order merge. The
   harness should show 0 wrong runs.
5. **Fix D6 and decision 2:** propagate failures with context and a non-zero exit code, and update the
   harness's crash counting (decision 6).
6. **Refactor:** split into the package classes above, introduce `ConsignmentType` (D8) and `ManifestSource` (DIP). The report,
   the tests and the stress output must stay identical.
7. **Targeted tests and coverage:** boundaries, domestic overweight, malformed input, report text and
   merge order. Measure coverage.
