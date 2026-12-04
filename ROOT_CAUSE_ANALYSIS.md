# Root-cause analysis

This document explains why the original `BatchTally` (commit `1db782c`) fails, building on the
observations in [DIAGNOSIS.md](DIAGNOSIS.md). Line numbers refer to
`src/main/java/BatchTally.java` at that commit.

Each defect is marked as one of two kinds:

- **Confirmed**: seen in the baseline runs recorded in DIAGNOSIS.md.
- **Latent**: found by reading the code. The sample data does not trigger it, but real input or a
  heavier day would.

## Summary

| # | Defect | Root cause | Why intermittent | Business risk | Correct solution |
|---|---|---|---|---|---|
| D1 | Vessel totals wrong: vessels missing, duplicated or undercounted. **Confirmed.** | `totals` is a plain `HashMap` that all pool threads write to with no synchronisation (lines 19, 49, 55). `HashMap` is not thread-safe, and a resize happening alongside another write corrupts its structure. | Corruption needs two threads inside the map at the same moment, mostly during one of the few resizes in a run. Whether that happens depends on how the OS schedules the threads. | The reported tonnage per vessel and the grand total are wrong, with no warning. | Stop sharing a mutable map. Give each task its own result and combine the results on one thread after the tasks finish (or use a thread-safe map with atomic updates). |
| D2 | Overweight count loses increments. **Confirmed.** | `overweightContainers = overweightContainers + 1` (lines 51, 57) is a read-modify-write on a plain `long`. It is not atomic. | The window is a few nanoseconds. Two threads must find overweight containers at almost the same instant. | The count of overweight containers in the report is too low. | Count within each task and add the counts together afterwards, or use an atomic counter. |
| D3 | Overweight flags lost or null, and worker crashes with `ConcurrentModificationException`. **Confirmed.** | `warnings` is a plain `ArrayList` shared by all threads. `add` is not atomic, and `addWarning` (lines 67-73) iterates the list while other threads add to it. | Depends on two threads adding, or one iterating while another adds, at the same moment. | **Overweight containers disappear from the report silently.** This is the danger the business named. | Same as D1: build the flags per task and combine them after the tasks finish. |
| D4 | Log readers are never closed; OS handles pile up. **Confirmed.** | `processFile` opens a reader (line 40) and has no `close()` and no try-with-resources. Handles are released only when the garbage collector runs. | It is not intermittent: no reader is ever closed. *When* the handle limit is hit depends on GC timing, the heap size and the OS limit. | On a busy day the process runs out of file handles and cannot open further manifests. Together with D6, those vessels then vanish from the report. | Open every reader in try-with-resources so it closes the moment the file is finished, even if an exception occurs. |
| D5 | A crashed task goes unnoticed; the report still prints and the program exits 0. **Confirmed.** | Tasks are started with `pool.execute(...)` (line 78) and nothing collects their outcome. An exception kills the worker thread, goes to the uncaught-exception handler, and never reaches `tally()`. | Only happens when a task throws, which today mainly means D3. | An incomplete report is presented as complete. | Submit tasks so each produces a `Future`, wait on every `Future`, and let any task failure fail the whole tally with context. |
| D6 | Unreadable manifests are skipped. **Latent.** | `catch (IOException e)` prints a line to standard output and carries on (lines 62-64). | Only when a file cannot be opened or read, for example once D4 has exhausted handles. | A whole vessel goes missing from the report, and the run still looks like a success. | Do not swallow the exception. Rethrow it with the file name as context and the original exception as its cause (AmaliTech §6.1, §6.3). |
| D7 | The tally may be read before all work has finished. **Latent.** | The `boolean` returned by `awaitTermination(1, MINUTES)` (line 80) is ignored. | Only when a run takes longer than one minute. | On a very large day, totals are summed while workers are still writing to them: a silent wrong answer. | Wait for each task's result. Do not rely on a timeout whose outcome is ignored. |
| D8 | Records of unknown types are silently ignored. **Latent, future.** | `if DOMESTIC … else if EXPORT …` has no final `else` (lines 48-60). The weight limits are magic numbers, repeated in `generate()`. | Not intermittent. It triggers on the first record of any new type. | When **transhipment** arrives, its containers would be left out of both the totals and the overweight checks, with no error. | Represent each consignment type explicitly, so an unhandled type is a compile-time or load-time error. That design is chosen in Stage 3. |

## Evidence from the diagnostic probe

The stress harness only says *that* a run was wrong. To see *what* was wrong inside the shared
objects, a small diagnostic program, [diagnosis/RaceProbe.java](diagnosis/RaceProbe.java), runs the
original `tally()` unchanged and inspects `totals`, `overweightContainers` and `warnings` after
each run. It compares them with a single-threaded run of the original, and counts worker crashes
through the default uncaught-exception handler. Its header comment says how to compile and run it.

| Over 300 runs | 16 threads, first run | 16 threads, re-run | 1 thread, both runs |
|---|---:|---:|---:|
| Runs with **duplicate vessel keys** in the `HashMap` | 5 | 5 | 0 |
| Runs with a **vessel missing** from the `HashMap` | 33 | 36 | 0 |
| Runs with a vessel total **below its true total** | 279 | 282 | 0 |
| Runs where the **overweight counter lost updates** | 43 (33 with no crash) | 43 (37 with no crash) | 0 |
| Runs with **fewer real flags** than expected | 299 | 298 | 0 |
| Runs with a **`null` element** in the warnings list | 7 | 4 | 0 |
| Runs wrong in some way **with no worker crash** | **290** | **292** | 0 |

The first run was made during the diagnosis, on JDK 25 with `--release 21`. The re-run used the
committed probe on JDK 21; the probe had been tidied to the coding standards in between, with the
same checks. The figures differ because the thread interleavings differ on every run, but the
picture is the same. The figures quoted in the rest of this document are from the first run, in
which one run held only 67 of the 150 vessels and **crashed nothing**.

## Defect details

### D1: the shared `HashMap` (lines 19, 49, 55)

```java
final Map<String, Long> totals = new HashMap<>();
...
totals.put(key, totals.getOrDefault(key, 0L) + value);
```

The comment on line 18 asks whether `final` makes the map safe to share. It does not. `final` stops
the *variable* from pointing at a different map. It does nothing to protect the *contents* of the
map from concurrent writes.

Each vessel's records come from one file, and each file is read by one thread. So two threads never
write the *same* vessel. The corruption still happens because all vessels share **one internal
structure**: the bucket array, the `size` field and, above all, the resize step. The map starts with
16 buckets and doubles when it holds more than 75% of its capacity. 150 vessels force four resizes
(16 → 32 → 64 → 128 → 256), and they all happen early in the run, while 16 threads are inserting
their first records.

In JDK 25 `HashMap.resize()`, the new empty table is published (`table = newTab`, line 712) *before*
the old entries are moved into it, and the old buckets are cleared as they are moved
(`oldTab[j] = null`, line 717). One possible interleaving that the evidence is consistent with:

1. Thread A starts a resize and publishes the new, still-empty table.
2. Thread B updates `VESSEL_017`. `getOrDefault` looks in the new table, finds nothing and returns
   `0`, and `put` inserts a fresh entry. That vessel's earlier kilograms are lost, so it is
   **undercounted**. If A later moves the old entry across, there are now **two entries for one
   key** (5 runs).
3. If a second thread starts its own resize while A is still clearing old buckets, it copies from
   buckets that are already empty. Every vessel in them is dropped. Vessels that had already finished
   are never written again, so they stay **missing** (one run: 67 of 150).

The exact interleaving differs from run to run, which is why no two outputs match.

### D2: the lost update on `overweightContainers` (lines 51, 57)

```java
overweightContainers = overweightContainers + 1;
```

This single line is three steps for the CPU: **read** the value, **add** 1, **write** the result back.

| Time | Thread A | Thread B | Field |
|---|---|---|---|
| 1 | reads 100 | | 100 |
| 2 | | reads 100 | 100 |
| 3 | writes 101 | | 101 |
| 4 | | writes 101 | **101 (should be 102)** |

This is a **race condition**: the result depends on the timing of the two threads. The three steps
form a **critical section** that must run as one indivisible (**atomic**) action, and nothing makes it
atomic. The window is tiny, which is why only 43 of 300 runs lost an update. 33 of those runs had
**no crash**, so the only symptom was a smaller number.

Making the field `volatile` would *not* fix this. `volatile` makes each read and write visible to
other threads, but the read, add and write are still three separate steps.

### D3: the shared `ArrayList` and `addWarning` (lines 21, 67-73)

```java
void addWarning(String msg) {
    boolean seen = false;
    for (String w : warnings) { ... }   // iterate
    if (!seen) warnings.add(msg);        // then add
}
```

There are three separate problems here.

1. **`add` is not atomic.** JDK 25 `ArrayList.add` reads the size `s`, may grow the array, writes
   `elementData[s] = e`, then sets `size = s + 1` (`ArrayList.java:482-487`). If two threads read the
   same `s`, both write to the same slot and one flag is overwritten, so it is **lost**. If one thread
   grows the array while another writes into the old one, a slot can stay **`null`** (7 runs).
2. **Iterating while others add.** `ArrayList`'s iterator is *fail-fast*. It checks the list's
   modification count on every `next()` and throws `ConcurrentModificationException` if the list
   changed underneath it. That is the crash at line 69. The exception is not the bug; it is
   `ArrayList` detecting the bug. It is also only *best-effort* detection: most overlapping updates are
   not caught, which is why flags were lost in 299 runs but crashes occurred in far fewer.
3. **Check-then-act.** "Is it already in the list? If not, add it." is two steps. Even with a
   thread-safe list, two threads could both find a message missing and both add it. It does not show
   up here only because every container ID is unique.

Every crash in the evidence came from line 58, the EXPORT branch. That fits observation 10 in
DIAGNOSIS.md: no DOMESTIC container in the sample data is overweight, so line 52 never runs.

### D4: readers never closed (line 40)

```java
BufferedReader r = openLog(f);
while ((line = r.readLine()) != null) { ... }
// no r.close(), no try-with-resources
```

`new FileReader(...)` asks the operating system for a **file handle**, a limited per-process resource.
The handle is given back only when the stream is closed. The code never closes it, so the handle stays
open until the garbage collector discovers the unreachable `FileInputStream` and the `Cleaner` it
registered (`FileInputStream.java:140`) closes it.

That makes the release time depend on the GC, not on the program. With normal heap settings, the
handle count followed the GC in a sawtooth up to 3,842. With a large heap, so that the GC barely ran,
it reached 22,058 in about 2 seconds. The harness counter is unambiguous: `closed: 0` in every run, at
every thread count.

On Windows the limit was not reached. On a system with a common per-process limit (Linux often
defaults to 1,024 open files), the next `new FileReader` fails with "Too many open files". That is
the brief's "after processing enough manifests it starts failing to open new ones", and it then
leads straight into D6. This step is **inferred, not observed** on this machine.

The fix is not to call the GC more often, or to raise the OS limit. Close each reader deterministically:

```java
try (BufferedReader reader = openLog(file)) {
    ...
}   // reader.close() runs here, even if an exception was thrown
```

### D5: task failures disappear (lines 78-80; crash detection at line 151)

```java
for (Path f : listData()) pool.execute(() -> processFile(f));
pool.shutdown();
pool.awaitTermination(1, TimeUnit.MINUTES);
```

`execute(Runnable)` is *fire and forget*: it returns nothing the caller could check. When a task
throws, `ThreadPoolExecutor` rethrows the exception in the worker thread (`ThreadPoolExecutor.java:1094`).
That kills the thread, the exception goes to the uncaught-exception handler, and `processWorkerExit`
quietly starts a replacement thread (line 1104). That is why an 8-thread pool shows a thread named
`pool-1-thread-10` in the error output of a single baseline `run`.

What follows from that:

- The rest of that file's records are never added. The probe shows this as undercounted vessels.
- Its reader is never closed, which adds to D4.
- `tally()` cannot tell anything went wrong, so it returns a total. `runOnce` prints it, and the JVM
  exits with **code 0**. The stack trace goes to standard error only, which is easily lost in a
  scheduled job.
- In `stress` mode, the default handler only counts the crash (line 151). That is why the stress
  runs' standard error is empty.

`submit(...)` without calling `Future.get()` would be **worse**: the exception would be stored inside
the `Future` and never printed at all. The fix is not only "use `submit`". Each task's result must be
collected, and its failure must be propagated (AmaliTech §5.2, §6.2).

The same path would swallow a malformed record: a missing field (`ArrayIndexOutOfBoundsException`) or
a non-numeric weight (`NumberFormatException`) would crash a worker in the same silent way.

### D6: an `IOException` caught and ignored (lines 62-64)

```java
} catch (IOException e) {
    System.out.println("could not read " + f + ": " + e.getMessage());
}
```

This is the AmaliTech §6.1 "bad" example almost exactly: log and carry on. The vessel's records are
left out, and the report prints normally with one vessel fewer. The original exception and its stack
trace are thrown away (§6.3). Not seen in the baseline (no "could not read" line appeared), but it is
exactly where D4 would end up on a system with a lower handle limit.

### D7: an ignored `awaitTermination` result (line 80)

`awaitTermination` returns `false` if the timeout expires before all tasks finish. The code ignores
that and immediately sums `totals` while workers may still be writing to it. With today's data a run
takes milliseconds, so this was not observed. A one-minute timeout that fails silently is still the
wrong contract for a tally that must be complete.

A related subtlety: the Java memory model guarantees that a task's writes are visible to the thread
that retrieves the task's result through `Future.get()`. Collecting results through `Future`s
therefore gives a documented visibility guarantee as well.

### D8: unknown types silently ignored (lines 48-60)

```java
if (type.equals("DOMESTIC")) { ... }
else if (type.equals("EXPORT")) { ... }
// anything else: silently skipped
```

A `TRANSHIPMENT` record today would be dropped from the totals **and** never checked against any
limit, with no error. The rules are also spread around: the limits `28000` and `26000` and their
label text appear as magic numbers in `processFile` and again in `generate()` (AmaliTech §3.4, DRY).
Adding a type means finding and editing every one of those places by hand. This is not a concurrency
bug, but it is the defect the operations lead warned about: a new type "reintroducing the very bugs".
The structure that prevents it is a Stage 3 design decision.

## Why the failures are intermittent

The OS scheduler decides when each thread runs, and on which core. The code is correct for *most*
interleavings and wrong for some. Which interleaving happens depends on core count, load, the timing
of the garbage collector and the JIT compiler, and chance. That is why:

- **1 thread is always correct.** There is no interleaving at all. This also rules out parsing and
  the business rules as the cause.
- **2 threads are almost always wrong** on this 8-core machine, and more threads are worse.
- **Each defect has its own odds.** The `HashMap` resize window occurs only four times per run, the
  counter's window is a few nanoseconds, and `addWarning` iterates a list of up to 250 items. So flag
  loss (299 of 300 runs) is far more common than counter loss (43 of 300).

*Unconfirmed observation:* every plain `run` (a fresh JVM each time) crashed, while only 7 to 12 of
200 stress runs did. A likely explanation is that a fresh JVM runs interpreted, slower code, which
widens the overlap windows, and that the JIT compiler later shrinks them. We have not tested this,
and no conclusion depends on it.

## The most dangerous defect for this business

**D3, together with D2: overweight containers silently missing from the report.**

The brief says an overweight container that slips through "can mean a fine or a refused shipment".
The tally's whole purpose is to catch those containers before the ship sails. In the evidence:

- 299 of 300 multi-threaded runs reported **fewer overweight flags than exist**.
- In 290 of 300 runs the report was wrong **with no crash and exit code 0**.
- One stress run showed the **correct** overweight count (251) next to only 238 flags, so a reader
  checking the count would be reassured.

**Why a missed overweight container is worse than a crash:** a crash is visible. Someone notices,
reruns the job or checks by hand, and nothing unsafe ships on the strength of the report. A silently
wrong report is **trusted**. The clerk sees a normal-looking list, the missing container is never
investigated, and the ship sails. The cost of a crash is time. The cost of a silent omission is a
fine, a refused shipment, and lost trust in the tool, which is exactly why the clerks went back to
manual checks.

D1 (wrong tonnage) is equally silent, but it affects totals rather than safety-critical flags. D4
with D6 can remove a whole vessel's flags, but only on systems with a lower handle limit.

## Why each defect must be fixed at its root

Each of these workarounds would make the symptoms rarer and leave the cause in place:

| Tempting workaround | Why it is not a fix |
|---|---|
| Catch `ConcurrentModificationException` and carry on | The exception is the *detector*, not the bug. Lost and `null` flags (D3) would continue silently, and the one visible sign would be gone. |
| Make the fields `volatile` | Fixes visibility, not atomicity. `x = x + 1` still loses updates (D2), and the `HashMap` and `ArrayList` internals are unaffected. |
| Use `synchronized` on `addWarning` only | The counter (D2) and the map (D1) are still unprotected. |
| Use `Collections.synchronizedList` | Each `add` becomes safe, but iterating in `addWarning` still needs manual locking, and check-then-act is still two steps. |
| Call `System.gc()` or raise the OS file limit | Makes D4 fail later instead of never. The leak remains. |
| Raise the `awaitTermination` timeout | D7 is moved further out, not removed. The `false` result is still ignored. |
| Re-run until the result matches `EXPECTED.txt` | In production there is no `EXPECTED.txt`, and nothing would say which run to trust. |
| Run with 1 thread | Correct today (200 of 200), but it hides the concurrency defects rather than removing them. The silent failure paths (D5, D6, D7) and the resource leak (D4) remain. Stage 3 will consider sequential processing honestly as a design option. |

The root-cause fixes, given here only as a direction, are:

- **Share as little mutable state as possible** (AmaliTech §5.3). Each task computes its own,
  task-confined result, and one thread combines them after all tasks have finished.
- **Close every resource deterministically** with try-with-resources.
- **Never lose a failure.** Collect every task's outcome and propagate exceptions with context
  (§5.2, §6.1, §6.3).
- **Make an unknown consignment type impossible to ignore.**

The specific mechanisms, and the alternatives to them, are decided in Stage 3 (DESIGN_DECISIONS.md).
