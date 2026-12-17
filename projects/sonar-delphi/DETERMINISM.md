# Determinism study: sonar-delphi

Question: does running the same tests again produce the same logs, and where it does not, why?
Method and section order: [determinism study](../../procedure/determinism-study.md)
([Step 8](../../PROCEDURE.md#step-8-run-repeatedly-and-analyse) of the procedure).

**Short answer**

- **Outcomes: deterministic.** Three whole-suite runs give the same 22 tests, all passed, in the
  same execution order.
- **Harness stream (`harness-logs.jsonl`): deterministic.** 101 records and 28 sessions in every
  run, 100 % of the sessions identical as written.
- **Application stream (`app-logs.jsonl`): deterministic up to values.** 29 records and 6 sessions in
  every run; 100 % of the sessions have the same template sequence and the same event-key
  sequences. As written, 4 of the 6 sessions (66.67 %) are identical; with the id and temp-path
  masks (L3), all 6 are. Of the 22 tests, 6 produce application logs: 6 are deterministic by
  template, 4 raw.
- **What the variation depends on:** two values the tests choose at random, a temporary directory in
  `DelphiSensorTest` and a random report path in `DelphiNUnitSensorTest` (section 4.1). The
  `ProgressReport` threads, the only concurrency on the tested paths, kept their place in every run,
  also slowed down (section 4.2).
- **For anomaly detection:** `statement_id` and `ext.location_id` are both stable event keys (100 %
  of the sessions identical, also in the slowed-down runs); align sessions on `session.key`; mask
  ids and temporary paths (L3) before comparing messages (section 6).
- **Whole suite:** run in full, so there is no estimate to extrapolate (section 5). Experiment B
  (slowed down) was run on the whole suite, because the survey found timing-dependent logging;
  experiment C (isolated classes) applies to a selection and was not run.

## 1. Setup

| Item | Value |
|---|---|
| System under test | sonar-delphi, module `sonar-delphi-plugin`, version 1.12.1, upstream commit `223a6c32e27e99c7b86078a66aaab51b587d6c3e` |
| Image | `sonar-delphi-test-logs`, id `sha256:9ae90df8f8319cb9855009127028dbda846120b8798e508d883a0ce3eb3db7c0`, created 2026-12-17 17:19:29 UTC, JDK 17.0.17 (Eclipse Adoptium) |
| Host | Apple Silicon Mac, Docker Desktop with 6 CPUs and 4.1 GB; container `Linux 7.0.14-linuxkit aarch64` |
| Selection | The whole suite: empty `TEST_CLASSES`, `TEST_SCOPE=all`: 5 test classes, 22 tests, one test JVM |
| Settings | defaults (`LOG_LEVEL=DEBUG`, `LOGEXTRACT_ROOT_LEVEL=INFO`, console captured) |
| Runs | three runs back to back in one container (`runs/run-1` … `runs/run-3`), 2026-12-17 17:20:59–17:21:13 UTC; experiment B: two runs with `--cpus=1` in one container (`runs/slow-1`, `runs/slow-2`), 17:21:15–17:21:36 UTC |
| Duration per run | 3.2, 3.4 and 5.5 s (`run.json` start to finish); 15 s for the series of three. Slowed down: 10.8 and 8.3 s |
| Validation | `validate.py` prints `OK` without warnings for all five runs; every `run.json` has `complete: true` and `exit_code: 0` |
| Analysis | `python3 projects/sonar-delphi/analysis/determinism.py data/sonar-delphi/runs/run-{1,2,3} --json data/sonar-delphi/runs/determinism-report.json`, from the repository root (section 7) |

`runs/` is `data/sonar-delphi/runs/` in the repository (git-ignored).

## 2. Method

`determinism.py` aligns sessions across runs on `session.key` (the JUnit unique id) and compares, per
session and per stream, in increasing strictness: record count; multiset of event templates;
template sequence (logger + `message_template`; console lines by record type and masked text);
event-key sequence (`statement_id`, `ext.location_id`); rendered messages at the mask levels of the
[standard's masks](../../log-record-standard/docs/comparing-runs.md): L0 raw, L1 timestamps, L2 ids
(UUID, object id, hex, hexadecimal `@hash`), L3 temp paths and ports, L4 every remaining number. The
patterns are the `MASKS` list of [analysis/determinism.py](analysis/determinism.py). A session is
"equal" when it is equal in all runs compared.

Per-test metrics ([determinism study, 8.3](../../procedure/determinism-study.md#83-per-test-metrics))
come from the report's `per_test` section: the unit is one test method (its `session.key`); a test
"produces logs" when at least one `app-logs.jsonl` record is attributed to its session in every run;
it is deterministic raw when its application messages, unmasked, form the same sequence in every
run, and deterministic by template when its template sequence does.

Filtered views: **test thread only** (records with `session.attribution != "concurrent"`, which
drops the `ProgressReport` lines) and **by test class** (all records of a class in one sequence).
sonar-delphi has no rate-limited logger and no SLF4J marker
([FINDINGS.md §5](FINDINGS.md#5-logging),
[§6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)), so there is no "without ONCE"
view.

## 3. Results

### 3.1 Tests and volume per run

| Run | Exit | Tests (passed / failed / aborted / skipped) | `app-logs.jsonl` records / MB | `harness-logs.jsonl` records / MB | Duration |
|---|---|---|---|---|---|
| run-1 | 0 | 22 (22 / 0 / 0 / 0) | 29 / 0.071 | 101 / 0.166 | 3.2 s |
| run-2 | 0 | 22 (22 / 0 / 0 / 0) | 29 / 0.071 | 101 / 0.167 | 3.4 s |
| run-3 | 0 | 22 (22 / 0 / 0 / 0) | 29 / 0.071 | 101 / 0.167 | 5.5 s |

The application stream holds 25 `app` records (14 of `sonar-delphi-plugin`, 11 of
`delphi-frontend`) and 4 `app_library` records (`ProgressReport` of `sonar-analyzer-commons`), all
`log` records captured through Log4j 2: 19 `INFO`, 7 `DEBUG`, 1 `WARN`, 2 `ERROR`. They come from
20 templates (`statement_id`) at 17 code locations (`ext.location_id`). All 29 are in `test_body`;
25 are on the test thread `main`, the 4 `ProgressReport` lines `concurrent` on the report threads.
`DelphiSensorTest` writes 16 of them, all in one test; `DelphiNUnitSensorTest` 8 and
`DelphiCoverageSensorTest` 5; `DelphiPluginTest` and `DelphiExclusionsFileFilterTest` write none.
The harness stream holds only the 101 lifecycle records: no test class logs or prints. Each run
directory, with `raw/`, is 440 KB.

### 3.2 Per-test metrics

On the whole suite, three runs:

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---|---|---|
| Tests executed | 22 | 100 % | |
| Tests that produce logs | 6 | 27.27 % | 100 % |
| Deterministic, raw | 4 | 18.18 % | 66.67 % |
| Deterministic, template | 6 | 27.27 % | 100 % |

No test produces logs in some runs only. The two tests that are not deterministic raw are
`DelphiSensorTest#testWhenShouldExecuteOnProjectReturnsTrueThenExecutorIsCalled` and
`DelphiNUnitSensorTest#testExecuteWithInvalidReportPath` (section 4.1). The 16 tests without
application logs are the 8 tests of `DelphiPluginTest` and `DelphiExclusionsFileFilterTest`, which
run no code that logs, and 8 sensor tests that reach no log statement (for example
`DelphiCoverageSensorTest#testToString`).

### 3.3 Session level

| Check | Application: 6 sessions | Harness: 28 sessions |
|---|---|---|
| Present in all runs | 100 % | 100 % |
| Same record count | 100 % | 100 % |
| Same multiset of templates | 100 % | 100 % |
| Same template sequence | 100 % | 100 % |
| Identical messages, L0 (as written) and L1 | 66.67 % | 100 % |
| Identical messages, L2 (ids) | 83.33 % | 100 % |
| Identical messages, L3 (temp paths) and L4 | 100 % | 100 % |
| Same `ext.location_id` sequence | 100 % | no records with a caller |
| Same `statement_id` sequence | 100 % | no records with a caller |

The filtered views change nothing: with the test thread only, the application figures are the ones
above (the `ProgressReport` lines are identical in every run). By test class, the 3 application
sessions have the same template sequence; 1 is identical as written, 2 at L2 and all 3 at L3. The 6
harness class sessions are identical as written.

### 3.4 Record level

In both streams every record aligns one to one across the runs (29 application, 101 harness
records). In the application stream 25 of the 29 records (86.21 %) have identical messages as
written; the other 4 become identical with the id mask (1 record) or the temp-path mask (3 records).
Every record keeps its thread name. The harness records are identical.

### 3.5 Experiment B: slowed down

`--cpus=1`, `runs/slow-1` and `runs/slow-2`, compared with `run-1` and `run-2`
(`data/sonar-delphi/runs/determinism-report-slow.json`). Each run takes 8 to 11 s instead of 3 to 6.
The outcomes, the execution order, the record counts (29 / 101), the template sequences and both
event-key sequences are the same in all four runs, and the harness stream stays identical as
written. The application stream varies exactly as in the series: the same two sessions, the same
four records, resolved by the same masks. The per-test metrics over the four runs are the same as in
section 3.2. In particular the `ProgressReport` lines keep their place (section 4.2).

## 4. Sources of non-determinism

### 4.1 Random values chosen by the tests (values)

- **Temporary directory.** `DelphiSensorTest` creates its base directory with
  `Files.createTempDirectory("baseDir")` in `@BeforeEach`
  (`sonar-delphi-plugin/src/test/java/au/com/integradev/delphi/DelphiSensorTest.java`), whose name
  has a random suffix. `SymbolTableBuilder.indexUnit` (`delphi-frontend`) logs
  `Indexing file: {}` with the absolute path of each unit it indexes, so 3 records of
  `testWhenShouldExecuteOnProjectReturnsTrueThenExecutorIsCalled` differ in every run
  (`/tmp/baseDir3299832727455080324/…` vs `/tmp/baseDir262670433151278871/…`).
- **Random report path.** `DelphiNUnitSensorTest#testExecuteWithInvalidReportPath` sets the report
  path to `UUID.randomUUID()`, and `DelphiNUnitSensor` logs `Report path not found {}` with it:
  1 record differs in every run.

Kind: values. The templates and event keys do not carry them (both statements use `{}`
placeholders); the L2 mask (UUID) and the L3 mask (temp paths) remove them.

`DelphiCoverageSensorTest#testWhenBadCoverageReportDoNotInvokeParser` also sets a
`UUID.randomUUID()` report path, but its record, `Error while parsing coverage reports:`, has a
fixed message; the path appears only in the message of the logged exception, which the comparison
of messages does not cover. A consumer that reads `exception.message` sees a new value in every run.

### 4.2 Not sources of variation

- **The `ProgressReport` threads** ([FINDINGS.md §2](FINDINGS.md#2-concurrency),
  [SCHEMA.md §8](SCHEMA.md#8-known-gaps)): in all five runs, including the slowed-down ones, the
  four lines are the last four records of `DelphiSensorTest`'s test, in the same order. The
  `… to be indexed` line could race with the two `debug` lines that `indexUnit` logs for the source
  file between `start()` and `stop()`, but its thread logged after them every time; the
  `… to be analyzed` line has no test-thread record to race with, because the test's executor is a
  mock. The completion lines are logged before `stop()` returns. No analysis reaches the 10 s period
  that would add a progress line.
- **Outcomes and order of tests**: identical in all runs (one test JVM, Surefire's alphabetical run
  order, [SCHEMA.md §7](SCHEMA.md#7-decisions), no parallel execution, Jupiter's deterministic
  method order).
- **Which events are logged**: the same 20 application templates with the same frequencies in every
  run, and the same harness templates.
- **Absolute paths of the test resources** (`DelphiNUnitParser`'s `Processing reports in {}`):
  they depend on where the module is built, which is the same in every container of the image.
- **The network**: none is used (check V11 ran the suite with `--network none`).
- **Files left in the container by earlier runs**: `DelphiSensorTest` deletes its temporary
  directory in `@AfterEach`; the first run of the series logs the same records as the later ones.

## 5. Estimate for the whole suite

Not needed: the whole suite was run (section 1). One run takes 3 to 6 s and writes 0.24 MB of JSONL
(440 KB with `raw/`).

Running it followed from the [cost gate](../../procedure/cost-gate.md)
([Step 7](../../PROCEDURE.md#step-7-decide-what-to-run-repeatedly)): the representative selection of
Step 6 ([scripts/sample-classes.txt](scripts/sample-classes.txt)) already holds every test class of
the module, so the verification runs measured the whole suite itself, far within the 5 minutes /
1 GB rule, and the suite needs no network.

## 6. Recommendations for using these logs

- **Align** application and test records on `session.key`; join outcomes on `session.id` /
  `session.class_session_id` ([USAGE.md, reading the logs](USAGE.md#6-reading-the-logs)).
- **Event key:** `ext.location_id` or `statement_id`; both are identical in 100 % of the sessions,
  also slowed down. `statement_id` of a `ProgressReport` line includes the file count, which the
  report concatenates into its message; `ext.location_id` does not.
- **Masks:** apply the id (L2) and temp-path (L3) masks before comparing messages; with them every
  session is identical. Treat `exception.message` the same way.
- **Threads:** the `ProgressReport` lines are `concurrent`. They kept their place here, but their
  position is not guaranteed; filter on `session.attribution = "test_thread"` for strict causality.
- **Volume:** the suite is small (29 application records per run, from 6 tests); it suits as a
  clean, fully explained sample rather than as a large training set.
- **Order by `seq`**, not by `timestamp` ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)).

## 7. Reproducing

From the repository root. Build the image (a few minutes from scratch, a few seconds when every
layer is cached). A rebuild from the cache keeps the layers but gets a new image id, so compare
`docker image inspect --format '{{.Created}}'`, not the id:

```bash
tools/build.sh sonar-delphi
```

The series (about 15 s; image and validator come from [run.env](run.env)):

```bash
tools/run-repeated.sh sonar-delphi --suite --validate
```

Experiment B (about 20 s):

```bash
tools/run-repeated.sh sonar-delphi -n 2 --prefix slow --suite --validate -- --cpus=1
```

Validate every run of the series and of experiment B (a few seconds each):

```bash
for r in run-1 run-2 run-3 slow-1 slow-2; do uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/sonar-delphi/runs/$r --extension projects/sonar-delphi/schema/log-record.schema.json; done
```

Analyse:

```bash
python3 projects/sonar-delphi/analysis/determinism.py data/sonar-delphi/runs/run-{1,2,3} --json data/sonar-delphi/runs/determinism-report.json
```

```bash
python3 projects/sonar-delphi/analysis/determinism.py data/sonar-delphi/runs/run-1 data/sonar-delphi/runs/run-2 data/sonar-delphi/runs/slow-1 data/sonar-delphi/runs/slow-2 --json data/sonar-delphi/runs/determinism-report-slow.json
```

The runs are in `data/sonar-delphi/runs/`, the reports in
`data/sonar-delphi/runs/determinism-report.json` and `determinism-report-slow.json` (all
git-ignored). The per-test metrics of section 3.2 are under `per_test` in each report.
