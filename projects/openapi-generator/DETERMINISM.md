# Determinism of the extracted logs

Does running the same tests again produce the same logs? This page answers that for
`modules/openapi-generator` with three experiments on the 26-class representative selection
([scripts/sample-classes.txt](scripts/sample-classes.txt), 494 tests), the choice recorded in
[run.env](run.env), and estimates what to expect from the whole suite, which was **not run** (its
size: [SURVEY.md](SURVEY.md); procedure: [step 8](../../procedure/determinism-study.md)).

**Short answer.**

- **Test outcomes: identical** in every run (494 of 494 passed in all 33 runs). Test order inside
  a class never changed; the order of the classes did, once the CPU count changed (§4.4).
- **`harness-logs.jsonl`: identical** in event sequence across runs; raw text differs only where
  test code prints temp-directory paths.
- **`app-logs.jsonl`, same machine, 5 repeats:** same record count, same events and same event
  frequencies in every session. **99.0 %** of sessions have the identical event order. The other
  1 % (4 of 382 sessions) contain the same records in a different order, because the JDK's
  `Map.of` / `Set.of` iterate in an order that is randomised for each JVM (§4.1). Message text
  matches once temp paths and object hashes are masked (L3), except in 6 sessions affected by that
  same ordering.
- **What the record content depends on:** `OnceLogger` drops repeated warnings within a 1-second window,
  shared across the whole JVM. Whether a warning is logged therefore depends on what ran just before and
  how fast. It changed **2.4 %** of sessions on a 1-CPU run and **3.6 %** of tests when a class ran alone
  instead of with the others (§4.2). Without `ONCE` records, every session matched apart from the
  `Map.of` order.
- **Whole suite (estimate, §5):** repeated runs on the same machine should keep about **97–99 %** of test
  sessions identical in event order and 100 % in outcome. Across machines or loads, expect a few percent
  more sessions to differ by an `ONCE` warning. Flaky tests are possible: the project's own build re-runs
  failing tests twice, and the harness does not.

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
| System under test | openapi-generator `7.29.0-SNAPSHOT`, commit `16ca4215`, module `modules/openapi-generator` |
| Image | `openapi-generator-test-logs` ([Dockerfile](Dockerfile)), JDK 17 (Eclipse Temurin), Maven offline; image digest not recorded |
| Host | Docker Desktop 29.9.3, aarch64, 6 vCPU, 4 GB |
| Selection | the 26 classes, 494 tests of `scripts/sample-classes.txt`: small TestNG unit tests, data providers, code-generation tests (Go, PHP, Protobuf, Asciidoc, WSDL, Elm…), options tests, the two JUnit Jupiter classes |
| Variables | defaults (`LOG_LEVEL=DEBUG`, console capture on) |
| Runs | 33: 5 repeats (A), 2 slowed down (B), 26 isolated (C), each in a fresh container; dates not recorded |
| Duration | 22–32 s per run of the selection, 38–40 s on one CPU (§3.1) |
| Validation | `validate.py`: `OK` for every run |
| Analysis | [analysis/determinism.py](analysis/determinism.py) and [analysis/isolation.py](analysis/isolation.py); commands in §7 |
| Per-test metrics | a separate, later series: 3 runs of the same selection back to back in one container (`tools/run-repeated.sh`), `run-1` … `run-3`, 2026-12-17 16:04–16:07 UTC, image `sha256:418e5098c9a8…`; exit 0, `complete: true` and 494 of 494 passed in each; `validate.py` prints `OK` for each |

| Experiment | What it shows |
|---|---|
| **A. Repeat:** 5 runs back to back, fresh container each | Run-to-run variation under identical conditions |
| **B. Slowed down:** 2 runs with `docker run --cpus=1` (instead of 6 CPUs) | Whether timing matters: `OnceLogger` drops repeated messages within a 1,000 ms window, so a slower machine could log more |
| **C. Isolated:** each of the 26 classes alone in its own container, compared with the same tests in run A-1 | Whether a test's logs depend on which classes ran before it in the same JVM (static caches, class initialisation, `OnceLogger`). This is what changes when the same test runs inside the whole suite |

## 2. Method

[analysis/determinism.py](analysis/determinism.py) (adapted from the dependency-check harness)
aligns the sessions of several runs on `session.key` (the JUnit Platform unique id, stable across
runs) and checks, per session and stream, in increasing strictness:

| Check | Same in all runs… |
|---|---|
| count | number of records |
| multiset | multiset of event templates (`logger` + `message_template`, order ignored) |
| template sequence | ordered sequence of event templates |
| event keys | ordered sequence of `statement_id` / `ext.location_id` (what sequence-based detectors consume; no masking) |
| L0 … L4 | ordered sequence of rendered messages: L0 raw, then masking timestamps (L1), ids (L2), temp paths / ports / IPs (L3), all numbers (L4) |

The masks are those of the standard
([standard: comparing runs](../../log-record-standard/docs/comparing-runs.md)); the project-defined
L2 patterns (UUIDs, object ids, hex strings, `@hash` object identities, generated class names) are
`MASKS` in [analysis/determinism.py](analysis/determinism.py). Where a
session varies, the tool reports which templates differ in count, which only change order, and
which mask level first makes the messages equal; it repeats everything for filtered views
(test-thread records only, by test class, and without `OnceLogger` records). Because one run is
about 130 MB of JSON, it keeps only slim records in memory (messages as hashes of their five mask
levels).

[analysis/isolation.py](analysis/isolation.py) compares experiment C: every test and container
session of the combined run against the same `session.key` from the class's isolated run, on record
count, `location_id` / `statement_id` sequences and masked messages.

## 3. Results

### 3.1 Tests and volume

| | Run 1 | Run 2 | Run 3 | Run 4 | Run 5 | Slow 1 | Slow 2 |
|---|---|---|---|---|---|---|---|
| Exit code | 0 | 0 | 0 | 0 | 0 | 0 | 0 |
| Tests passed (of 494) | 494 | 494 | 494 | 494 | 494 | 494 | 494 |
| Duration | 24 s | 22 s | 25 s | 32 s | 24 s | 40 s | 38 s |
| `app-logs.jsonl` records | 48,221 | 48,221 | 48,221 | 48,221 | 48,221 | **48,218** | **48,220** |
| `harness-logs.jsonl` records | 2,117 | 2,117 | 2,117 | 2,117 | 2,117 | 2,117 | 2,117 |
| Test execution order | = run 1 | = | = | = | = | **different** | **different** |
| `validate.py` | OK | OK | OK | OK | OK | OK | OK |

The 26 isolated runs (experiment C) all passed and validated as well.

- Application logs: 382 sessions with records (378 of them tests), 177 distinct event templates,
  150 code locations, 219 `statement_id` values. **All 177 templates occur in every one of the 5
  repeats with the same frequency.** Everything is emitted on the test thread (the module's code
  starts no threads).
- `OnceLogger` contributes 16 records in 9 sessions per run (`URLPathUtils.sanitizeUrl`: "'host'
  … not defined in the spec. Default to [http://localhost]…", and 6 other statements).
- Harness logs: 534 sessions: 2,103 lifecycle records, 13 lines printed by test code and 1 log
  record of a test library.

### 3.2 Per-test metrics

The metrics of the [determinism study, 8.3](../../procedure/determinism-study.md#83-per-test-metrics),
from the `per_test` section of `determinism.py`'s report, on the separate three-run series of §1, not
on the five repeats of experiment A. The unit is one test method (its `session.key`); a test
produces logs when at least one `app-logs.jsonl` record is attributed to its session in every run;
it is deterministic raw when its application messages, unmasked, form the same sequence in every
run, and deterministic by template when its template sequence does.

On the representative selection only (26 classes), three runs:

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---|---|---|
| Tests executed | 494 | 100 % | |
| Tests that produce logs | 378 | 76.52 % | 100 % |
| Deterministic, raw | 299 | 60.53 % | 79.10 % |
| Deterministic, template | 368 | 74.49 % | 97.35 % |

No test produces logs in some runs only. Of the 79 tests that are not deterministic raw:

- 66 have the same template sequence and differ in values only: 64 are equal once temp paths are
  masked (L3), 2 once object hashes are (L2) (§4.3);
- 6 (5 `OpenAPINormalizerTest` tests and `DefaultGeneratorTest#testHandlesRelativeUrlsWithSpecialChars`)
  log the same records in a different order, from iterating a `Map.of` (§4.1); in 3 of them only
  values change places, so the template sequence stays the same, in the other 3 it does not;
- 7 differ by `OnceLogger` warnings (§4.2): one or two `ONCE` records appear or disappear
  (`CSharpClientDeepObjectTest#deepObject`, 3 `GoClientCodegenTest` / `PhpClientCodegenTest` tests,
  2 `ProtobufSchemaCodegenTest` tests, `DefaultGeneratorTest#testHandlesRelativeUrlsInServers`).
  Without `ONCE` records their template sequences are equal. In the five repeats of experiment A,
  each in a fresh container, every `ONCE` record was placed identically; in this series, three runs
  in one container, they moved between runs.

### 3.3 Experiment A: five repeats, same machine

Share of application-log sessions that are the same in all 5 runs:

| Check | Sessions (382) |
|---|---|
| Same record count | 100 % |
| Same multiset of events | 100 % |
| Same event sequence (templates) | **98.95 %** (4 sessions differ in order only) |
| Same `ext.location_id` sequence | 99.21 % |
| Same `statement_id` sequence | 97.12 % (concatenated temp paths, §4.3) |
| Identical raw text (L0) | 79.06 % |
| … after masking timestamps (L1) | 79.06 % |
| … + ids, object hashes (L2) | 79.84 % |
| … + temp paths (L3) | **98.43 %** |
| … + numbers (L4) | 98.43 % |

The 6 sessions that stay different after L3 are all caused by the ordering of §4.1: in 4 the
records come in a different order, in 2 more (`OpenAPINormalizerTest#testCustomRoleFilter`,
`#testSecuritySchemesFilterAndBearerAuthName`) records of the same template swap their values
("Operation `list` …" / "Operation `delete` …"). Masks cannot fix an order. The harness stream is identical in event sequence in all
534 sessions; its raw text differs in 5 sessions, all because test code prints lists of generated
files under `/tmp` (identical after L3).

Record level: in the 378 sessions with an identical event sequence, 48,191 records were aligned
across the 5 runs. 96.2 % have identical text, 1,715 become equal after masking temp paths (L3),
97 after masking object hashes (L2: `ExampleGenerator` printing `[Ljava.lang.Object;@38b506dc`,
`CodegenConfigLoader` naming a class loader instance), and 4 differ beyond every mask: the
swapped operation names of §4.1.

### 3.4 Experiment B: slower machine (`--cpus=1`)

Run 1 and 2 against the two slowed runs:

| Check | Sessions (382) |
|---|---|
| Same record count | 97.64 % (9 sessions differ) |
| Same event sequence | 96.60 % (9 structural + the 4 reordered) |
| Same `ext.location_id` sequence | 96.83 % |
| … without `ONCE` records | **99.21 %** (only the 4 reordered remain) |

All 9 structural differences are `OnceLogger` warnings that were logged in one run and dropped in
another: `URLPathUtils`'s server-URL warning (4 sessions), `ModelUtils` "Failed to get the schema
name: null" (3), `DefaultCodegen` "OpenAPI 3.1 support is still in beta…" (2), one
`ExamplesUtils` and one `DefaultCodegen.escapeUnsafeCharacters` warning. The slowed runs also ran
the classes in another order (§4.4), so these differences have two causes: speed and order.

### 3.5 Experiment C: classes alone vs. together

Each test session of run 1 (26 classes in one JVM) against the same test from its class's
isolated run (one class per JVM):

| Check | Test sessions (494) | Class sessions (39) |
|---|---|---|
| Same record count | 96.36 % | 100 % |
| Same `ext.location_id` sequence | 95.75 % (21 differ) | 100 % |
| Same `statement_id` sequence | 94.33 % | 100 % |
| Same `location_id` sequence without `ONCE` records | **99.39 %** (3 differ: the `OpenAPINormalizerTest` sessions reordered by §4.1) | 100 % |
| Identical messages after L3 | 95.34 % | 100 % |

Of the 21 differing tests, 3 are the `OpenAPINormalizerTest` sessions that reorder in any run
(§4.1). The other **18 (3.6 %)** differ by `OnceLogger` warnings, and always in the same direction:
the isolated run has one or two warnings **more**. Alone, a class logs a warning that in the
combined run an earlier class had already logged less than a second before. The statements involved are `URLPathUtils.sanitizeUrl` (9
sessions), `DefaultCodegen.setOpenAPI`, `ExamplesUtils.getContentExample`, `ModelUtils.getSimpleRef`
(4 each) and `DefaultCodegen.escapeUnsafeCharacters` (1). The differing sessions are large
generator tests and hold 21 % of the records, but differ in only one or two records each. Apart
from `OnceLogger`, no static cache or class initialisation changed what a test logs.

## 4. Sources of non-determinism

### 4.1 JDK immutable collections: order of records (run to run)

`Map.of(…)`, `Set.of(…)` and their `copyOf` variants iterate in an order that the JDK randomises for
each JVM start (a salt chosen at start-up, on purpose, so that code does not rely on the order).
Where openapi-generator or a test loops over such a collection and logs per element, the records come
out in a different order from run to run:

- `OpenAPINormalizer` applies the operation filter to each HTTP method from a
  `Map.of("get", …, "put", …, …)` and logs "Operation `put` does not match any filter…" per method
  (5 sessions of `OpenAPINormalizerTest`);
- `DefaultGeneratorTest#testHandlesRelativeUrlsWithSpecialChars` loops over a `Map.of` of four
  spec files, so the order of their records changes.

The set of records, their count and their text do not change; only the order does. There is no JVM
option to fix the salt. The main code uses `Map.of` / `Set.of` 39 times in 18 files (generators,
`DefaultGenerator`, `ModelUtils`, `OpenAPINormalizer`…), the tests 888 times. Only collections
that are *iterated* while logging matter (a lookup, or a copy into a `HashMap`, iterates in a fixed
order); in the selection that was two places.

### 4.2 `OnceLogger`: which warnings appear (time and neighbourhood)

`OnceLogger.once(LOGGER)` (37 statements in 9 files) drops a message it has already logged within
the last 1,000 ms (Surefire setting; 2,000 ms in production). Its cache is static, so it is shared
by every test of the JVM. Whether a warning appears in a given test therefore depends on:

- what ran just before: the same warning from the previous test or class suppresses it
  (experiment C: 18 of 494 tests);
- how fast: on a slower or busier machine more than a second can pass between two occurrences, so
  the warning is logged again (experiment B: 9 of 382 sessions);
- class order, which itself is not guaranteed (§4.4).

On an unchanged machine the five repeats placed every `ONCE` record identically. Records subject to
this are marked with `ext.markers = ["ONCE"]`; dropping them removes the effect completely (the
"without `ONCE`" rows above).

### 4.3 Run-specific values (equalised by masks)

| Value | Example | Mask | Where |
|---|---|---|---|
| Temp directories | `outputDir='/tmp/test10165337629708566045'`, `writing file /tmp/test…/models/animal.proto` | L3 | 1,720 records in 72 sessions per run (tests generate into `Files.createTempDirectory`; 118 test files do so) |
| Object identity hashes | `[Ljava.lang.Object;@38b506dc`, `URLClassLoader@4b4ae295` | L2 | 96 records (`ExampleGenerator`, `DefaultCodegen`, `CodegenConfigLoader`) |

Some of these messages are built by string concatenation, so the temp path ends up in
`message_template` and changes `statement_id` (97.1 % of sessions stable) while
`ext.location_id` is unaffected (99.2 %, the rest being §4.1). Masking timestamps (L1) changed
nothing: the selection's logs contain no run-dependent times.

### 4.4 Order of test classes

The 5 repeats ran the classes in the same order (as did every earlier run of the selection on
this machine), but both 1-CPU runs used another order, different from each other. Test order
*inside* each class never changed (TestNG orders methods by name). The class order is decided by
TestNG / testng-engine and is not specified; the cause of the change was not pinned down. It
affects nothing by itself (sessions are aligned by `session.key`), only through `OnceLogger`
(§4.2).

### 4.5 What is *not* a source of variation here

- **Threads:** the module's production code starts no worker threads, and in the selection every
  record is on the test thread. There is no garbage-collector or background-thread noise. (Two tests
  outside the selection run application code on thread pools, §5.)
- **Randomness in the code paths tested:** the Python and TypeScript generators use `new Random(18)`
  (a fixed seed), so their output is stable.
- **Clock:** no timestamps in the selection's logs (`DefaultGenerator`'s `generatedDate` goes into
  generated files, not into logs).
- **Network:** none of the selection's tests uses the network (it passes with `--network none`).

## 5. Estimate for the whole suite

The whole suite (every class `mvn test` runs in the module; size in [SURVEY.md](SURVEY.md)) was not
run. The estimate combines the measurements above with a survey of the code that the selection does
not cover ([FINDINGS.md](FINDINGS.md)).

| Aspect | Selection (measured) | Whole suite (estimated) | Why |
|---|---|---|---|
| Test outcomes, repeated runs | 494/494 stable | Stable for almost all; **a few flaky tests are possible** | Upstream's pom re-runs failing tests twice (`rerunFailingTestsCount=2`), which suggests flaky tests exist. The harness does not re-run, so a flaky test shows as `FAILED` in some runs |
| Event multiset per session, same machine | 100 % | ~100 % | No production-code threads; `OnceLogger` placement was stable on an unchanged machine |
| Event order per session, same machine | 99.0 % | **~97–99 %** | §4.1, and the thread-pool test of the *Threads* row. Sessions of generators that iterate `Map.of` / `Set.of` (18 main files) and of tests that loop over them can reorder; most uses do not reach logs |
| Sessions differing by an `ONCE` warning, other machine / load / class order | 2.4–3.6 % | **~2–6 %** | The suite runs every class next to all the others, in an order that can change with the CPU count; the 37 `OnceLogger` statements sit in shared code (`URLPathUtils`, `ModelUtils`, `DefaultCodegen`) used by most generator tests |
| Messages needing masks | L3 equalises all but reordered sessions | L1–L3 still sufficient for almost everything; **some values beyond the masks** | Not covered by the selection: `AspNetServerCodegen`, `CSharpFunctionsServerCodegen`, `AspnetFastendpointsServerCodegen` create random GUIDs (L2 masks them where logged); `JavaCXFExtServerCodegen` generates test data with `Math.random()` (only its 9 warning / error statements could show such values); TypeScript snapshot versions contain the date (L4) |
| `statement_id` vs `ext.location_id` | 97.1 % vs 99.2 % stable | `location_id` clearly more stable | 81 of the module's log statements concatenate values into the message |
| Threads | every record on the test thread | Two tests with `concurrent` records | `DefaultCodegenTest#testExecutePostProcessor` and `CompositionDescriptorTest#isolatesCompositionStateAcrossParallelGeneratorInstances` run application code on thread pools; the second logs from four threads in an order that is not fixed ([FINDINGS.md §2](FINDINGS.md#2-concurrency)) |
| Live data and missing tools | none in the selection | Some tests depend on the network or are skipped | The Helidon generator tests download a version list from `helidon.io`; tests calling `go`, `node` / `tsc` or `php` return early or throw `SkipException` in the image ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)) |
| Cost of one run | 22–32 s, 126 MB of application logs | **10–25 minutes, several GB** at `LOG_LEVEL=DEBUG` | Extrapolated from the selection, which is biased towards heavy generator classes; a single class can dominate the volume (README); how the range was derived was not recorded |

In short: on a fixed machine, the whole suite's application logs should be almost as reproducible as
the selection's, the main difference being more sessions with reordered records. Across machines,
the `ONCE` warnings are the part that moves.

## 6. Recommendations for using these logs

- **Align runs on `session.key`**, never on `seq`, `timestamp` or file position: class order can
  change.
- **Use `ext.location_id` as the event key**; it is immune to concatenated temp paths.
- **Drop or flag `ext.markers` containing `ONCE`** when comparing runs or training on "normal"
  sequences; those records depend on timing and neighbours, not on the test.
- **Treat order inside a few sessions as noisy**, or compare multisets / n-gram counts for the
  sessions listed in §4.1 (five `OpenAPINormalizerTest` filter tests,
  `DefaultGeneratorTest#testHandlesRelativeUrlsWithSpecialChars`, and similar ones in the full
  suite).
- **Mask messages up to L3** (timestamps, ids and hashes, temp paths) before comparing text.
- **Repeat runs and drop tests with varying outcomes** before using a whole-suite run as a "normal"
  baseline (§5).

## 7. Reproducing

The runs of this study were made with the harness's own run scripts, before the harness moved
into this repository; they started a fresh container for every run. Those scripts were replaced by
[tools/run-repeated.sh](../../tools/run-repeated.sh) and [tools/run.sh](../../tools/run.sh) (the old
scripts are in the history of `projects/openapi-generator/scripts/`). The commands below are the
replacements; they were not used for this study. `tools/run-repeated.sh` runs a series in one
container by default (options in its header), while this study used one container per run.

From the repository root (`log-extraction-projects/`), with the image built ([USAGE.md §1](USAGE.md#1-build-the-image)):

```bash
tools/run-repeated.sh openapi-generator
```

```bash
tools/run-repeated.sh openapi-generator -n 2 --prefix slow -- --cpus=1
```

```bash
for c in $(grep -v '^\s*#' projects/openapi-generator/scripts/sample-classes.txt); do
  tools/run.sh openapi-generator --out data/openapi-generator/runs/isolated/${c##*.} TEST_CLASSES=$c RUN_LABEL=isolated-${c##*.}
done
```

```bash
python3 projects/openapi-generator/analysis/determinism.py data/openapi-generator/runs/run-{1,2,3,4,5} --json data/openapi-generator/runs/determinism-report.json
```

```bash
python3 projects/openapi-generator/analysis/determinism.py data/openapi-generator/runs/run-1 data/openapi-generator/runs/run-2 data/openapi-generator/runs/slow-1 data/openapi-generator/runs/slow-2 --json data/openapi-generator/runs/determinism-report-slow.json
```

```bash
python3 projects/openapi-generator/analysis/isolation.py data/openapi-generator/runs/run-1 data/openapi-generator/runs/isolated --json data/openapi-generator/runs/isolation-report.json
```

The series of the per-test metrics (§3.2), three runs in one container, each validated, then its
analysis (about 2 minutes):

```bash
tools/run-repeated.sh openapi-generator --classes-file projects/openapi-generator/scripts/sample-classes.txt --validate
```

```bash
python3 projects/openapi-generator/analysis/determinism.py data/openapi-generator/runs/run-{1,2,3} --json data/openapi-generator/runs/determinism-report.json
```

The whole series took about 6 minutes of container time; each `determinism.py` call took about
45 s and 0.8 GB of memory for 5 runs. The runs of this study and the three reports (1.1 GB) are not
in the repository; the commands above write runs and reports to `data/openapi-generator/runs/`
(git-ignored).
