# Determinism of the extracted logs

Does running the same tests again produce the same logs? This page answers that for BChemXtract
with three experiments on the 17-class representative selection
([scripts/sample-classes.txt](scripts/sample-classes.txt), 237 tests), and estimates what to expect
from the whole suite, which was **not run through the harness** (53 classes, 477 tests; about
3 GB per run at `DEBUG`, [USAGE.md §2](USAGE.md#2-run-tests)).

**Short answer.**

- **Test outcomes: identical** in every run (234 passed, 3 skipped by `@Disabled`, in all 7 series
  runs and in the 17 isolated runs). The execution order of the tests never changed.
- **`harness-logs.jsonl`: identical** in all 259 sessions, down to the raw text (L0).
- **`app-logs.jsonl`, same machine, 5 repeats:** 335,811 records in every run. All 156 sessions have
  the same record count, the same events, the same event order and the same `statement_id` /
  `ext.location_id` sequences. Messages are identical in **97.4 %** of sessions as logged and in
  **100 %** after masking numbers (L4). The other 4 sessions (all in `MarkushHandlerTest`) differ in
  16 records (0.005 %): `AbbreviationLayout` logs `Laid out N expanded abbreviation atom(s).` with
  a count that changes from run to run (§4.1).
- **What the variation depends on:** only on the iteration order of a `HashSet` of atoms inside
  `AbbreviationLayout`; not on speed (`--cpus=1` changed nothing) and not on the classes that ran
  before (isolated classes: the same 4 sessions, nothing else).
- **Whole suite (estimate, §5):** outcomes and event sequences should stay reproducible in
  about **97–99 %** of sessions; the part that moves is the numbers printed by the few statements
  that iterate hash-ordered collections.

Contents:
[1 Setup](#1-setup) ·
[2 Method](#2-method) ·
[3 Results](#3-results) ·
[4 Sources of non-determinism](#4-sources-of-non-determinism) ·
[5 Estimate for the whole suite](#5-estimate-for-the-whole-suite) ·
[6 Recommendations](#6-recommendations-for-using-these-logs) ·
[7 Reproducing](#7-reproducing)

## 1. Setup

| | |
|---|---|
| System under test | BChemXtract `1.5.0`, commit `eab10875a732c64be7e0fe73f9aba45fdbc59857`, module `bchemxtract` |
| Image | `bchemxtract-test-logs` ([Dockerfile](Dockerfile)), digest `sha256:7b4673244831…`, built 2026-12-02; JDK 25.0.1 (Eclipse Temurin), Maven offline, Log4j 2.26.1 |
| Host | Docker Desktop 29.10.1, aarch64, 6 vCPU, 4 GB |
| Selection | the 17 classes of `scripts/sample-classes.txt` (237 tests): plain unit tests, `@BeforeEach` / `@BeforeAll` set-up, parameterised tests, Mockito and `@Disabled` tests, test bodies on a second thread (`@Timeout`), the CDX integration tests. `MarkushBugTest` and the other very large classes are left out |
| Variables | defaults (`LOG_LEVEL=DEBUG`, console capture on), one test JVM |
| Runs | 2026-12-02: one discarded warm-up and `run-1`…`run-5` (15:07–15:12 UTC), `slow-1`, `slow-2` (15:12–15:14), 17 isolated runs (15:14–15:15) |
| Validation | `validate.py` with the extension schema: `OK` for all 7 runs, `complete: true`, exit code 0 |

| Experiment | What it shows |
|---|---|
| **A. Repeat:** 5 runs back to back, a fresh container each | Run-to-run variation under identical conditions |
| **B. Slowed down:** 2 runs with `docker run --cpus=1` (instead of 6 CPUs) | Whether timing changes the logs. This project has no rate-limited loggers; the experiment checks it for the `junit-timeout-thread` bodies and the GC |
| **C. Isolated:** each of the 17 classes alone in its own container, compared with the same tests in run 1 | Whether a test's logs depend on which classes ran before it in the same JVM (static caches, one-time initialisation). This is what changes when a test runs inside the whole suite |

## 2. Method

[analysis/determinism.py](analysis/determinism.py) aligns the sessions of several runs on
`session.key` (the JUnit Platform unique id, stable across runs) and checks, per session and stream,
in increasing strictness:

| Check | Same in all runs… |
|---|---|
| count | number of records |
| multiset | multiset of event templates (`logger` + `message_template`, order ignored) |
| template sequence | ordered sequence of event templates |
| event keys | ordered sequence of `statement_id` / `ext.location_id` (what sequence-based detectors consume; no masking) |
| L0 … L4 | ordered sequence of rendered messages: L0 raw, then masking timestamps (L1), ids (L2), temp paths / ports / IPs (L3), all numbers (L4) |

The masks are those of the LogPath standard
([README §13](../../log-record-standard/README.md#13-comparing-runs-normalisation-masks)). The tool
repeats everything for filtered views: records emitted on the test thread only
(`session.attribution = test_thread`) and per test class. There are no `ONCE`-style rate-limited
records in this project, so no view without them is needed.
[analysis/isolation.py](analysis/isolation.py) compares experiment C: every test and class session
of run 1 against the same `session.key` from the class's isolated run.

## 3. Results

### 3.1 Tests and volume

| | Run 1 | Run 2 | Run 3 | Run 4 | Run 5 | Slow 1 | Slow 2 |
|---|---|---|---|---|---|---|---|
| Exit code | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Tests passed / skipped (of 237) | 234 / 3 | 234 / 3 | 234 / 3 | 234 / 3 | 234 / 3 | 234 / 3 | 234 / 3 |
| Duration (`run.json`) | 45 s | 48 s | 49 s | 65 s | 47 s | 48 s | 45 s |
| `app-logs.jsonl` records | 335,811 | 335,811 | 335,811 | 335,811 | 335,811 | 335,811 | 335,811 |
| `harness-logs.jsonl` records | 1,005 | 1,005 | 1,005 | 1,005 | 1,005 | 1,005 | 1,005 |
| Output (with `raw/`) | 602 MB | 602 MB | 602 MB | 602 MB | 602 MB | 602 MB | 602 MB |
| Test execution order | = run 1 | = | = | = | = | = | = |
| `validate.py` | OK (1 `timestamp_order` warning) | OK | OK | OK (1 warning) | OK | OK | OK |

The 17 isolated runs all passed (exit 0) and validated as well. The series took 45–65 s per run,
the reference runs of Phase 3 32–35 s; the difference comes from the host (the same image, the same
selection), not from the logs, which are the same size. The `--cpus=1` runs were not slower: the
tests run one at a time on one thread, so a single CPU is enough.

The two `timestamp_order` warnings (run 1: once; run 4: twice) are the wall-clock step-backs
described in [SCHEMA.md §11](SCHEMA.md#11-known-gaps); order by `seq`.

- Application logs: 156 sessions with records (155 tests and one class), 122 distinct event
  templates, 68 code locations, 5,052 `statement_id` values (the high number comes from messages
  built with concatenated values). **All 122 templates occur in every run with the same
  frequency.** 97.5 % of the records are `DEBUG` traces of the binary CDX reader
  (`CDXUtils` 231,375, `CDXReader` 95,973 per run).
- 55,537 application records (16.5 %) are emitted by `junit-timeout-thread-*` and attributed
  `concurrent` (3 `CipLabelCageTest` sessions with `@Timeout(threadMode = SEPARATE_THREAD)`);
  4 more in `SubstanceXtractorTest#unresolvedPositionVariationScaffoldIsSkipped`. They come
  out in the same sessions, with the same counts, in every run.
- Harness logs: 259 sessions, 1,005 records (22 distinct templates): lifecycle records and the
  few lines printed by test code.

### 3.2 Experiment A: five repeats, same machine

Share of application-log sessions (156) that are the same in all 5 runs:

| Check | All sessions (156) | Test thread only (153) |
|---|---|---|
| Same record count | 100 % | 100 % |
| Same multiset of events | 100 % | 100 % |
| Same event sequence (templates) | 100 % | 100 % |
| Same `statement_id` sequence | 100 % | 100 % |
| Same `ext.location_id` sequence | 100 % | 100 % |
| Identical raw text (L0) | 97.44 % | 97.39 % |
| … after masking timestamps (L1), ids (L2), temp paths (L3) | 97.44 % | 97.39 % |
| … after masking numbers (L4) | **100 %** | **100 %** |

By test class, 11 of 12 classes (91.7 %) are fully identical; `MarkushHandlerTest` is the one
that is not. Harness stream: **100 %** of the 259 sessions are identical at every level, L0
included.

Record level: all 335,811 records of the 5 runs were aligned. 335,795 have identical text; 16
differ and are made equal by the number mask (L4). They are all the same statement,
`AbbreviationLayout`'s `Laid out {} expanded abbreviation atom(s).` (4 `MarkushHandlerTest` sessions:
`writtenOutChainGraftsAsAChain()`, `leadingMultiplierCountsTheGroup()`, `namedSubstituentsGraft()`,
`ringFormulaCarriesEverySubstituentItNames()`), with counts between 2 and 11, e.g. 8 / 11 / 9 for the
same test in different runs. Every record stays on the same thread.

### 3.3 Experiment B: slower machine (`--cpus=1`)

Run 1 and 2 against the two slowed runs:

| Check | Sessions (156) |
|---|---|
| Same record count, multiset, template sequence, `statement_id` and `ext.location_id` sequence | 100 % |
| Identical raw text (L0 to L3) | 97.44 % |
| … after masking numbers (L4) | 100 % |

The same four `MarkushHandlerTest` sessions differ (15 records), again only in the numbers of
`Laid out N …`. Nothing else changed: no records appear or disappear on a slower machine, and the
`concurrent` records of the timeout threads keep their counts.

### 3.4 Experiment C: classes alone vs. together

Each session of run 1 (17 classes in one JVM) against the same session from its class's isolated
run (one class per JVM):

| Check | Test sessions (234) | Class sessions (21) |
|---|---|---|
| Same record count | 100 % | 100 % |
| Same `statement_id` and `ext.location_id` sequence (with and without markers) | 100 % | 100 % |
| Identical messages, L0 to L3 | 98.29 % (4 differ) | 100 % |
| Identical messages after masking numbers (L4) | **100 %** | 100 % |

The 4 differing sessions are the same four as in experiment A. Running a class alone or after
other classes changed nothing else: there are no static caches, one-time warnings or rate-limited
loggers in the application code that the selection reaches.

## 4. Sources of non-determinism

### 4.1 `AbbreviationLayout`: hash order of a set of atoms (values in 4 sessions)

`AbbreviationLayout.layoutExpandedAbbreviations` builds `Set<IAtom> fixedAtoms` and `Set<IAtom> placeableAtoms` as
`HashSet`s, then runs

```java
for (IAtom atom : new ArrayList<>(fixedAtoms)) {
  if (!hasFixedNeighbour(container, atom, fixedAtoms)) {
    fixedAtoms.remove(atom);
    placeableAtoms.add(atom);
  }
}
```

and logs `placeableAtoms.size()` ("Laid out {} expanded abbreviation atom(s)."). The loop removes atoms
while it iterates, and whether an atom still has a fixed neighbour depends on which neighbours
were removed before it, so the result depends on the order in which the `HashSet` delivers the
atoms. That order is decided by the atoms' hash codes, which are not the same in every JVM
(identity hashes). This is the reading of the code; it was not instrumented. It matches the
evidence: the template and the record count never change, only the number in the message, in
the same 4 of 50 sessions that reach the statement (38 of them in `MarkushHandlerTest`; the others
in `MarkushTest`, `IntegrationTest` and `FragmentConverterTest` were stable).

- **Kind:** value. **Records:** 16 of 335,811 (0.005 %), 4 of 156 sessions. **Removed by:**
  the number mask (L4) or by ignoring the argument; `message_template`, `statement_id` and
  `ext.location_id` are not affected.
- The layout coordinates themselves are not logged, so nothing else in the logs depends on the order.

### 4.2 Timestamps and the wall clock

`timestamp` is the wall clock at microsecond precision and differs in every run by definition.
The clock can also step back by a few tens of microseconds between two events of one thread (once
in run 1, twice in run 4); order by `seq`, never by `timestamp` (SCHEMA.md §11).

### 4.3 What is *not* a source of variation here

- **Threads and the garbage collector:** the application code starts no threads. The only other
  thread that logs is JUnit's `junit-timeout-thread-N` (the bodies of `CipLabelCageTest`), and its
  records came out identically in all runs and under `--cpus=1`. There is no finalizer or
  background logging noise.
- **Timing and rate limiting:** the module has no `OnceLogger`-style statements; a 1-CPU run
  changed nothing.
- **Class order:** the order of the classes and tests was the same in all 7 runs; it is not
  needed for the comparison, since sessions are aligned by `session.key`.
- **Static state between classes:** isolated classes match the combined run (§3.4).
- **Temp paths, ports, ids and object hashes in messages:** none in the application stream of the
  selection (L1 to L3 changed nothing). No record of either stream contains a `/tmp/` path.
- **Network and clock in messages:** none (the tests pass with `--network none`, USAGE.md §7,
  V11).

## 5. Estimate for the whole suite

The whole suite (53 classes, 477 tests) was **not run through the harness**: one run would write about
3 GB at `DEBUG` (USAGE.md §2). The estimate combines the measurements above with a survey of
what the selection does not cover (36 classes; among them `MarkushBugTest`,
`PositionVariationInchiTest`, `ExtractionTest`: more CDX fixtures read through the same
`CDXUtils` / `CDXReader` trace).

| Aspect | Selection (measured) | Whole suite (estimated) | Why |
|---|---|---|---|
| Test outcomes, repeated runs | 237/237 stable | Stable | Upstream's own command ran the whole suite in 20 s, all 477 tests passing; the project has no re-run setting and no network, browser or key dependency |
| Record counts and event sequences per session | 100 % | **~97–100 %** of sessions | The log statements that print per-element data from hash-ordered collections are the only risk. 20 main classes with logging use `HashSet` / `HashMap`; only `AbbreviationLayout` was found to iterate one while changing what it logs, and only that was observed. Not audited exhaustively |
| Messages as logged (L0) per session | 97.4 % | **~95–99 %** | `MarkushHandler` and `FragmentConverter` call `AbbreviationLayout`; classes of the suite that were not measured may reach the `Laid out` statement in more sessions |
| Messages after masking numbers (L4) | 100 % | ~100 % | Same cause only |
| `statement_id` vs `ext.location_id` | both 100 % stable | `location_id` more robust | 5,052 `statement_id` values for 68 code locations: values are concatenated into templates; stable here only because the input files are fixed |
| Volume | 336,812 records, 602 MB | 1.5–1.8 million records, 3.0–3.7 GB | USAGE.md §2 |

In short: the application logs of the whole suite should be as reproducible as the selection's on
a fixed machine. The part that can move is the value of a few numbers, not the structure.

## 6. Recommendations for using these logs

- **Align runs on `session.key`**, never on `seq`, `timestamp` or file position.
- **Use `ext.location_id` as the event key** (68 values) or `statement_id`; both were identical in
  every session of every run. `location_id` is the safer choice if the input files change.
- **Mask numbers (L4) when comparing messages**; without it, 4 `MarkushHandlerTest` sessions differ.
- **Treat `concurrent` records as part of their session**: those of `CipLabelCageTest` are on a
  timeout thread, stable in every run. A `test_thread`-only view drops 16.5 % of the records and
  3 sessions.
- **Use `LOG_LEVEL=INFO` for a smaller, equally stable data set** when the binary reader's `DEBUG`
  trace is not needed (35,000–45,000 records instead of 336,000 for the selection).
- **Repeat a whole-suite run** at least once and drop tests whose outcome varies before using it
  as a "normal" baseline (none were found in the selection).

## 7. Reproducing

From the repository root (`log-extraction-projects/`), with the image built ([USAGE.md §1](USAGE.md#1-build-the-image)):

```bash
WARMUP=true CLASSES_FILE=projects/bchemxtract/scripts/sample-classes.txt projects/bchemxtract/scripts/run-repeated.sh 5 data/bchemxtract/runs
```

```bash
PREFIX=slow CLASSES_FILE=projects/bchemxtract/scripts/sample-classes.txt projects/bchemxtract/scripts/run-repeated.sh 2 data/bchemxtract/runs -- --cpus=1
```

```bash
projects/bchemxtract/scripts/run-isolated.sh data/bchemxtract/runs/isolated
```

```bash
python3 projects/bchemxtract/analysis/determinism.py data/bchemxtract/runs/run-{1,2,3,4,5} --json data/bchemxtract/runs/determinism-report.json
```

```bash
python3 projects/bchemxtract/analysis/determinism.py data/bchemxtract/runs/run-1 data/bchemxtract/runs/run-2 data/bchemxtract/runs/slow-1 data/bchemxtract/runs/slow-2 --json data/bchemxtract/runs/determinism-report-slow.json
```

```bash
python3 projects/bchemxtract/analysis/isolation.py data/bchemxtract/runs/run-1 data/bchemxtract/runs/isolated --json data/bchemxtract/runs/isolation-report.json
```

Check every run, from `log-extraction-projects/` (`pip install jsonschema referencing`):

```bash
python3 log-record-standard/tools/validate.py data/bchemxtract/runs/run-1 --extension projects/bchemxtract/schema/log-record.schema.json
```

The series takes about 9 minutes of container time (warm-up, 5 runs, 2 slow runs, 17 isolated
runs). `determinism.py` took about 2 minutes for 5 runs and the same again for the slowed pair;
`isolation.py` less than a minute. The runs and the three reports are in `runs/` (5.3 GB,
git-ignored).
