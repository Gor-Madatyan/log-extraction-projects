# Determinism study: dm.ai (dmtools-core)

Question: does running the same tests again produce the same logs, and where it does not, why?
Method and section order: [determinism study](../../procedure/determinism-study.md)
([Step 8](../../PROCEDURE.md#step-8-run-repeatedly-and-analyse) of the procedure).

**Short answer**

- **Outcomes: deterministic.** Five whole-suite runs give the same 8,034 tests with the same
  outcomes (8,015 passed, 12 failed, 1 aborted, 6 skipped), the same 12 failing tests, and the same
  execution order. No test changes outcome.
- **Harness stream (`harness-logs.jsonl`): deterministic** except for `LLMOptimizedJsonTest`'s timing
  printouts. 8,638 sessions; 99.99 % have the same record count in all five runs, 99.98 % the same
  template sequence, 99.98 % identical messages after masking numbers (L4). 4 of the 34,622 records
  appear in one run only.
- **Application stream (`app-logs.jsonl`): the events are deterministic, the texts are not always.**
  41,771 records in every run. 3,855 sessions: 100 % have the same record count and the same
  multiset of event templates; 99.35 % the same template sequence; all 2,304 distinct templates
  occur in every run with the same frequency. The rest is order only (25 sessions, all caused by
  threads other than the test thread). Message *texts* are identical in 73.2 % of the sessions
  as written, in 83.4 % after masking ids (L2), in 95.1 % after masking numbers too (L4).
- **What the variation depends on:** temporary directory names (`/tmp/junit-…`), measured durations
  ("in 945ms"), random Mockito class names, epoch-millisecond file names, and the interleaving of
  worker threads (`pool-N-thread-N`, `jsr-worker`) with the test thread. Nothing in these logs
  depends on the clock of the host, on the network or on the order of tests (that order is fixed).
- **For anomaly detection:** use `ext.location_id` as the event key (99.35 % of the sessions
  identical as is, 99.95 % when only the test thread is kept), align sessions on `session.key`, and
  mask before comparing texts (section 6).
- **Whole suite:** run in full, so there is no estimate to extrapolate (section 5), and experiments
  B and C (slowed-down and isolated runs), which apply to a selection, were not run.

Everything below was measured with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`: Log4j 2 stays on for the
whole run. With the default, about 70 % of the suite logs nothing through Log4j 2 after the first
`McpCliHandler` is created ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)), which would make the
application stream look *more* deterministic only because it would be mostly empty.

## 1. Setup

| Item | Value |
|---|---|
| System under test | dm.ai (DMTools), module `dmtools-core`, version 1.7.291, upstream commit `30e0bc11072db6ab65dabb364b50f73346b33469` |
| Image | `dm-ai-test-logs`, digest `sha256:543c43ab165f1d9d5fb7c59b1a2fc760983506b98b89bf4af54cf47dddb58d10`, built with `--build-arg GIT_COMMIT=30e0bc11…`, JDK 17.0.21.1 (Temurin), Gradle 9.9.2 |
| Host | Apple Silicon Mac, Docker Desktop with 6 CPUs and 4.1 GB; container `Linux 7.0.14-linuxkit aarch64` |
| Selection | The whole suite: empty `TEST_CLASSES`, `TEST_SCOPE=all`: 593 test classes, 8,034 tests, 603 containers |
| Settings | defaults except `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` (`LOG_LEVEL=DEBUG`, console captured) |
| Runs | one discarded warm-up (`runs/warmup`) and five runs back to back, a fresh container each (`runs/run-1` … `runs/run-5`), 2026-12-01 20:48–21:03 UTC |
| Duration per run | 141, 148, 147, 129 and 159 s (warm-up 155 s) |
| Validation | `validate.py` prints `OK` for the warm-up and all five runs; every `run.json` has `complete: true` and `exit_code: 1` (12 failing tests, [SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)). Each run has one `timestamp_order` warning (107–170 reversals, same section) |
| Analysis | `python3 projects/dm-ai/analysis/determinism.py data/dm-ai/runs/run-{1,2,3,4,5} --json data/dm-ai/runs/determinism-report.json`, from the repository root (section 7); report in `runs/determinism-report.json` |
| Per-test metrics | a separate, later series with the current harness and tools: 3 runs of the whole suite back to back in one container (`tools/run-repeated.sh`), same settings, `run-1` … `run-3`, 2026-12-17 16:14–16:27 UTC, 4–4.5 min per run, image `sha256:1808f67700a7…`; each `complete: true`, exit 1 with the same 12 failing tests, 8,015 passed, 1 aborted, 6 skipped; `validate.py` prints `OK` for each, with one `timestamp_order` warning (115–278 reversals) |

`runs/` is `data/dm-ai/runs/` in the repository (git-ignored).

A first series of the same size (six runs, started 20:32 UTC) was discarded: every run ended with
exit 3 and `complete: false` because `VacationsCoverageTest`'s own class loader started a second
recorder ([SCHEMA.md, decision 11](SCHEMA.md#7-decisions)). The harness was fixed, the image
rebuilt, and the series repeated; all numbers here come from the repeated series. The first series
gave the same test counts and outcomes and the same 41,775 application records (4 are the Apache
POI lines of the second recorder).

## 2. Method

`determinism.py` aligns sessions across runs on `session.key` (the JUnit unique id) and compares, per
session and per stream, in increasing strictness: record count; multiset of event templates;
template sequence (logger + `message_template`; console lines by record type and masked text);
event-key sequence (`statement_id`, `ext.location_id`); rendered messages at the mask levels of the
[standard's masks](../../log-record-standard/docs/comparing-runs.md): L0 raw, L1 timestamps, L2 ids
(UUID, object id, hex, hash), L3 temp paths and ports, L4 every remaining number. The L2 patterns
this project uses are the `MASKS` list of [analysis/determinism.py](analysis/determinism.py). A
session is "equal" when it is equal in all five runs.

Filtered views: **test thread only** (records with `session.attribution != "concurrent"`) isolates
the effect of worker threads; **by test class** groups the records of all tests of a class in one
sequence, so a difference in the order of two tests' records would show up. There is no
rate-limited logger and no SLF4J marker in dm.ai ([FINDINGS.md](FINDINGS.md#6-external-needs-and-timing-dependent-logging)),
so there is no "without ONCE" view.

## 3. Results

### 3.1 Tests and volume per run

| Run | Exit | Tests (passed / failed / aborted / skipped) | `app-logs.jsonl` records / MB | `harness-logs.jsonl` records / MB | Duration |
|---|---|---|---|---|---|
| run-1 | 1 | 8,034 (8,015 / 12 / 1 / 6) | 41,771 / 82.9 | 34,622 / 60.6 | 141 s |
| run-2 | 1 | 8,034 (8,015 / 12 / 1 / 6) | 41,771 / 81.5 | 34,622 / 60.6 | 148 s |
| run-3 | 1 | 8,034 (8,015 / 12 / 1 / 6) | 41,771 / 82.3 | 34,622 / 60.6 | 147 s |
| run-4 | 1 | 8,034 (8,015 / 12 / 1 / 6) | 41,771 / 84.2 | 34,626 / 60.6 | 129 s |
| run-5 | 1 | 8,034 (8,015 / 12 / 1 / 6) | 41,771 / 82.7 | 34,622 / 60.6 | 159 s |

The application stream holds 36,666 `app` records and 5,105 `app_library` records (GraalVM / Truffle
warnings and Apache POI); 39,391 are attributed to the test thread and 2,380 to other threads
(`concurrent`). Run 4's four extra harness records are four more `stdout` lines of
`LLMOptimizedJsonTest#testAdvancedOptimizations` (section 4.5).

### 3.2 Per-test metrics

The metrics of the [determinism study, 8.3](../../procedure/determinism-study.md#83-per-test-metrics),
from the `per_test` section of `determinism.py`'s report, on the separate three-run series of
section 1, not on runs 1–5. The unit is one test method (its `session.key`); a test produces logs
when at least one `app-logs.jsonl` record is attributed to its session in every run; it is
deterministic raw when its application messages, unmasked, form the same sequence in every run, and
deterministic by template when its template sequence does.

On the whole suite, three runs:

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---|---|---|
| Tests executed | 8,028 | 100 % | |
| Tests that produce logs | 3,855 | 48.02 % | 100 % |
| Deterministic, raw | 2,824 | 35.18 % | 73.26 % |
| Deterministic, template | 3,831 | 47.72 % | 99.38 % |

The 6 skipped tests did not execute; the 12 failing and the aborted test did and are counted. No
test produces logs in some runs only. Of the 1,031 tests that are not deterministic raw:

- 1,007 have the same template sequence and differ in values only. The first mask level at which
  they are equal: L1 for 4, L2 for 390, L3 for 116, L4 for 333; 164 are not equal even at L4
  (random Mockito class names and epoch-millisecond file names, 4.3).
- 21 differ only in the interleaving of worker-thread records (`pool-N-thread-N`, `jsr-worker`,
  `confluence-parallel`) with the test thread (4.4); keeping only the test thread makes them equal.
- `JiraClientTest#testSearchAndPerformWithEmptyFields`: `JiraClient` logs the duration of a request
  minus 200 ms by concatenation (`time + " " + url`, `JiraClient.java` line 2890 at the pinned
  commit), so the value is negative in some runs (11, −151, −122) and its sign changes the masked
  template (a measured duration, 4.2).
- `CliExecutionHelperTest#testFilterEnvVariables_ExactAndRegex`: the order of the three "Excluding
  env variable" records follows the iteration of the test's `Map.of`, which the JDK randomises for
  each JVM. This source did not show up in the five-run series.
- `MermaidIndexCoverageTest#testIndexWithPdfRegeneratesOutdatedPageDiagram`: PDFBox builds its
  on-disk font cache, with three records, in run 1 only. The cache stays in the container, and the
  three runs of this series share one container; in the five-run series each run had a fresh
  container.

### 3.3 Session level

| Check | Application: 3,855 sessions | Harness: 8,638 sessions |
|---|---|---|
| Present in all runs | 100 % | 100 % |
| Same record count | 100 % | 99.99 % |
| Same multiset of templates | 100 % | 99.98 % |
| Same template sequence | 99.35 % | 99.98 % |
| Identical messages, L0 (as written) | 73.18 % | 99.76 % |
| L1 (timestamps masked) | 73.23 % | 99.77 % |
| L2 (+ ids) | 83.37 % | 99.77 % |
| L3 (+ paths, ports) | 86.33 % | 99.84 % |
| L4 (+ numbers) | 95.10 % | 99.98 % |
| Same `ext.location_id` sequence | 99.35 % | 98.67 % of the 75 sessions that have one |
| Same `statement_id` sequence | 97.51 % | 98.67 % |

`statement_id` is less stable than `location_id` in the application stream because dm.ai builds many
messages by concatenation; the template then contains the data
([SCHEMA.md, section 5](SCHEMA.md#5-ext-fields-of-records)).

Filtered views (application stream):

| View | Sessions | Same template sequence | Identical at L4 | Records in sessions with a stable template sequence |
|---|---|---|---|---|
| all records | 3,855 | 99.35 % | 95.10 % | n/a |
| test thread only | 3,847 | **99.95 %** | 95.68 % | 99.98 % |
| by test class | 245 | 95.92 % | 93.06 % | 86.19 % |
| by test class, test thread only | 245 | 99.59 % | 96.73 % | 99.49 % |

The 25 sessions (0.65 %) whose template *sequence* differs have the same multiset of templates:
the records are the same, in another order. With worker-thread records removed, 2 of 3,847 sessions
still differ.

### 3.4 Record level

In the 3,830 application sessions whose template sequence is identical in all runs, the 39,420
records align one to one. 94.31 % of them have identical messages; the other 5.69 % differ only in
values: ids and temp paths 1,300 records (removed at L2), numbers 447 (L4), temp paths and ports 290
(L3), timestamps 34 (L1), and 171 that need masks beyond L4 (section 4.3). In the harness stream
34,586 records align: 99.86 % identical, 30 differ in numbers, 15 in paths and ports, 2 in timestamps.
The thread name (modulo the number of a pool thread) is the same in 100 % of the aligned records.

### 3.5 Experiments B and C

Not run: they apply when the study uses a selection, and the whole suite was run.

## 4. Sources of non-determinism

### 4.1 Temporary directories (value)

Tests create `@TempDir` / `Files.createTempDirectory` directories (`/tmp/junit-13297615848002259475`,
`/tmp/teams-auth-tools-test2979185066428767872`). Classes whose application code logs such a path:
`Bitrise` ("Reading bitrise.yml from file: …"), `CliAgent` ("Prepared outputs folder: …"),
`JobJavaScriptBridge`, `TokenCache`, `TeamsAuthTools`, `CliExecutionHelper`. This is the largest source
(1,300 records, 391 sessions at session level). Removed by masking temp paths and ids (L2/L3).

### 4.2 Measured durations (value)

Messages that print how long something took: `AbstractRestClient` ("POST response received … in 945ms"),
`JobJavaScriptBridge` ("JavaScript context initialized in 19ms"), `McpCliHandler` ("Non-AI client
instances initialized in 8ms"), `ContextOrchestrator` ("TIMING: … completed in 1ms") and, in the harness
stream, test code that prints its own timings. 447 application records, 338 sessions. Removed at L4.

### 4.3 Random class names and epoch-millisecond file names (value, beyond L4)

171 records in 164 sessions stay different after L4. Examples: Mockito generates class names with a
random suffix (`…cacheBitbucket$MockitoMock$morH0VnY`, `TrackerClient$MockitoMock$tC2qbxn9`), and
`CommandLineUtils` names its transcript after the time (`…/.dmtools-logs/cli/1796158276843-be1c1ac8.log`).
Removed by two extra masks: `\$MockitoMock\$\w+` and `\d{13}-[0-9a-f]{8}`.

### 4.4 Worker threads (order, attribution)

The 25 sessions with a different template sequence are those in which code logs from threads other
than the test thread, so the interleaving with the test thread's records changes. Records attributed
to `concurrent` come from: `pool-N-thread-N` (`TestCasesGenerator` 1,476 records, mostly one test,
`findAndLink_parallelChunkProcessing_collectsDeduplicatedResults`; `XrayRestClient`;
`InstructionsGenerator`), `jsr-worker` (`JobJavaScriptBridge`; `RunAsyncJobTest` alone has 471
records, `JsCrossRuntimeConformanceTest` 127), `Time-limited test` (JUnit 4 `timeout=`, in
`CommandLineUtils` and `CliCommandExecutor`) and `Thread-N` (`OAuth2AuthenticationFlow`). Top loggers of
the order-only sessions: `JobJavaScriptBridge` (52), `XrayRestClient` (38), `stderr` (20, GraalVM
warnings printed on the `jsr-worker` thread), `TestCasesGenerator` (15). The *content* is the same in
every run (templates equal in 100 % of the sessions); only the order changes. This is also why the
validator warns about `timestamp_order` ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)). The code
that starts these threads is listed in [FINDINGS.md](FINDINGS.md#2-concurrency). Removed by keeping
the test thread only (99.95 % identical sequences) or by comparing the multiset of templates.

### 4.5 Test-printed timing comparisons (structural, harness stream)

`LLMOptimizedJsonTest` (JUnit 4) prints performance comparisons: "Final vs StringUtils: N% faster ⚡"
or "… slower", "wellFormed vs regular: -N% faster ⚡", and, when its own thresholds are met, extra
verdict lines ("✅ One-pass processing", "🎊 ADVANCED OPTIMIZATIONS SUCCESSFUL!"). Which line is printed
depends on the measured time, so whole `stdout` records appear or disappear: 2 harness sessions, 14
templates present in some runs only (all `stdout`), 4 extra records in run 4. In the application
stream there is no such effect: all 2,304 templates occur in every run with identical frequency.
Removed by dropping the `stdout` records of these two tests.

### 4.6 Timestamps printed by tests (value)

Tests that print the current time (`created: "2026-12-01T20:51:14.266574339Z"`, "Individual call times:
[1796158268678, …]"): 34 application records, 2 harness records. Removed at L1.

### 4.7 Not sources of variation

- **Outcomes and order of tests**: identical in all five runs (one JVM, one worker, no parallel forks,
  no re-runs, stable class order).
- **Which events are logged**: the same templates with the same frequencies in every run (application
  stream), apart from section 4.5.
- **The network**: none is used (check V11 ran the selection with `--network none`; the whole-suite
  runs needed none).
- **The wall clock inside messages**: only where a test prints it (4.6).
- **Logging switched off part-way ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps))**: that is
  *order-dependent* but deterministic. With `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` it does not happen.

## 5. Estimate for the whole suite

Not needed: the whole suite was run (section 1). One run takes 129–159 s and writes 143 MB of
JSONL (164–184 MB with `raw/`); the series of six took 15 min 4 s and about 1 GB.

Running it followed from the [cost gate](../../procedure/cost-gate.md)
([Step 7](../../PROCEDURE.md#step-7-decide-what-to-run-repeatedly)): before the runs, one whole-suite
run was estimated at about **2–4 minutes** and **60–150 MB** at the defaults (100–250 MB with
`LOGEXTRACT_PRESERVE_LOG_LEVELS=true`), within the 5 minutes / 1 GB rule, and the suite needs no
network. The estimate counted 593 test classes with 7,918 `@Test` / `@ParameterizedTest` methods
(3,399 in 233 Jupiter classes, 4,520 in 360 JUnit 4 classes; 6 parameterised methods, 6 disabled),
about 8,000 tests once parameterised rows are counted. These counts were made before
[SURVEY.md](SURVEY.md) existed, by another count than `tools/count-size.py`'s. The basis:

| Basis of the estimate | Measured |
|---|---|
| Representative selection (biased towards heavy classes: GraalVM JS bridge, HTTP stub servers, retries) | 714 tests, test plan 18.2 s (25 ms per test), 28 s per container run; 14.3 MB (20 KB per test) at the defaults, 20.5 MB (29 KB per test) with preserved levels |
| `common` and `atlassian` packages (exploratory run, logging never switched off) | 2,654 tests, test plan 37.2 s (14 ms per test), 47 s per container run; 33.8 MB (13 KB per test) |
| One ordinary class alone (`ReportUtilsTest`) | 8 s per container run: Gradle and JVM start-up |
| Whole suite | ~8,000 tests × 14–25 ms + ~10 s start-up ≈ **2–4 min**; at the defaults about 70 % of the tests run after Log4j 2 has been switched off and add mainly lifecycle records (~7 KB per test), giving ≈ **60–150 MB**; with preserved levels 13–29 KB per test ≈ **100–250 MB** |
| Step 8 series (warm-up + 5 runs, whole suite) | Estimated ≈ 15–25 minutes, 0.4–1.5 GB; **measured** 15 min 4 s (6 runs) and about 1 GB |

## 6. Recommendations for using these logs

- **Align** application and test records on `session.key`; join outcomes on `session.id` /
  `session.class_session_id` ([USAGE.md, reading the logs](USAGE.md#6-reading-the-logs)).
- **Event key:** `ext.location_id` (99.35 % of the sessions identical as is, 99.95 % for the test
  thread). `statement_id` only for statements that use `{}` placeholders.
- **Filter:** compare `attribution = test_thread` records when the order matters; keep
  `concurrent` records for volume or content checks (multiset of templates), not for sequences.
- **Masks** before comparing texts: standard masks L0–L4
  ([comparing-runs.md](../../log-record-standard/docs/comparing-runs.md)), with this project's L2
  patterns from [analysis/determinism.py](analysis/determinism.py), plus `\$MockitoMock\$\w+` and
  `\d{13}-[0-9a-f]{8}`. With them the application stream is identical in about 95–99 % of the
  sessions.
- **Do not use `stdout` records of `LLMOptimizedJsonTest`** as a training signal; they are the only
  records that exist in some runs and not in others.
- **Choose the log-level setting on purpose.** `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` gives
  41,771 application records instead of a mostly empty stream for the last 70 % of the suite, at the
  price of three more failing tests (`McpCliHandlerTest`,
  [SCHEMA.md, decision 4](SCHEMA.md#7-decisions)). Use the same value in every run you compare.

## 7. Reproducing

The series was run before this repository's shared `tools/` scripts existed, with the harness's own
run script of that time: `WARMUP=true log-extraction/scripts/run-repeated.sh 5 log-extraction/runs -- -e LOGEXTRACT_PRESERVE_LOG_LEVELS=true`,
from the old project folder, which made one warm-up run and then five runs, each in a fresh
container. That script and folder no longer exist. The commands below are the same steps in the
current layout, run from the repository root; they have not been run in this form. Unlike the
original script, `tools/run-repeated.sh` makes no warm-up run and uses one container for all runs
unless `--container-per-run` is given. About 25 s for the build when the layers are cached,
15 minutes for the series:

```bash
tools/build.sh dm-ai
```

```bash
tools/run-repeated.sh dm-ai -- -e LOGEXTRACT_PRESERVE_LOG_LEVELS=true
```

The series of the per-test metrics (section 3.2), three runs in one container, each validated, then
its analysis (about 13 minutes for the series, 20 s and 0.7 GB for the analysis):

```bash
tools/run-repeated.sh dm-ai --suite --validate LOGEXTRACT_PRESERVE_LOG_LEVELS=true
```

```bash
python3 projects/dm-ai/analysis/determinism.py data/dm-ai/runs/run-{1,2,3} --json data/dm-ai/runs/determinism-report.json
```

It writes to the same `run-1` … `run-3` and report as the commands below.

Validate each run (the study used `pip install jsonschema referencing` and `python3`; the
[uv command of USAGE.md](USAGE.md#5-validate-the-output) is the current way):

```bash
for r in warmup run-1 run-2 run-3 run-4 run-5; do python3 log-record-standard/tools/validate.py data/dm-ai/runs/$r; done
```

Analyse (the runs are large):

```bash
python3 projects/dm-ai/analysis/determinism.py data/dm-ai/runs/run-{1,2,3,4,5} --json data/dm-ai/runs/determinism-report.json
```

The runs are in `data/dm-ai/runs/` and the report in `data/dm-ai/runs/determinism-report.json`
(both git-ignored). The failing tests are listed in the report under `tests.always_failing`. The
check that the log-level setting changes outcomes:

```bash
docker run --rm -v "$PWD/data/dm-ai/output/preserve-vs-default:/output" -e TEST_CLASSES=McpCliHandlerTest,CliCommandExecutorTest -e LOGEXTRACT_PRESERVE_LOG_LEVELS=true dm-ai-test-logs
```

(12 failures with `true`, 9 with `false`; run it once with each value and a different output directory.)
