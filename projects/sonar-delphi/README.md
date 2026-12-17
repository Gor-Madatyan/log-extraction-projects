# sonar-delphi test-log extraction

Runs the tests of **sonar-delphi** (a SonarQube plugin for Delphi, Maven, Java), module
**`sonar-delphi-plugin`**, in a self-contained Docker image. Every log line produced during the run
is captured as JSON lines, in the [log-record standard 1.0.0](../../log-record-standard/README.md)
with the [sonar-delphi extension 1.0.0](SCHEMA.md). No sonar-delphi source file is modified: the
extractor is injected at test time (a JUnit Platform listener, a Jupiter extension that marks the
phases of each test, and a Log4j 2 appender); the POM changes the image makes are listed in
[SCHEMA.md, decisions](SCHEMA.md#7-decisions). Why this module and not others:
[SURVEY.md](SURVEY.md#decision) and [FINDINGS.md](FINDINGS.md#9-decision).

## Files

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **sonar-delphi code** (the plugin, and `delphi-frontend` that it runs) and of the libraries the plugin packages (`sonar-analyzer-commons`) |
| `harness-logs.jsonl` | Log statements and console output of **test classes** and **test tooling**, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code, the Maven invocation |
| `raw/` | Container console output (`console.log`) and Surefire's reports |

## Quick start

From the repository root. Build the image (a few minutes from scratch; network needed):

```bash
tools/build.sh sonar-delphi
```

Selected classes:

```bash
docker run --rm -v "$PWD/data/sonar-delphi/out:/output" -e TEST_CLASSES=DelphiSensorTest,DelphiNUnitSensorTest sonar-delphi-test-logs
```

The representative selection ([scripts/sample-classes.txt](scripts/sample-classes.txt)) is every
test class of the module, so it equals the whole suite: 5 classes, 22 tests, one test JVM, about
3 to 6 seconds and 0.24 MB of JSONL per run. **The whole suite was run**, for the checks and for the
determinism study (three runs and two slowed-down runs):

```bash
tools/run.sh sonar-delphi --suite --validate
```

Validate an output directory:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/sonar-delphi/out --extension projects/sonar-delphi/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [SURVEY.md](SURVEY.md) | Size and log statements per module, and the module chosen |
| [FINDINGS.md](FINDINGS.md) | What the sources show: concurrency, build, tests, logging, pitfalls; the module in scope |
| [USAGE.md](USAGE.md) | Build, run, environment variables, exit codes, validation, reading the logs, how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The sonar-delphi extension: origin rules, process model, session mapping, `ext` fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Whether repeated runs of the whole suite give the same logs, and where not |
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema of the extension (registered as [log-record-standard/extensions/sonar-delphi.schema.json](../../log-record-standard/extensions/sonar-delphi.schema.json)) |

## Layout

```
projects/sonar-delphi/
├── upstream.env              pinned upstream repository and commit
├── README.md, SURVEY.md, FINDINGS.md, SCHEMA.md, USAGE.md, DETERMINISM.md
├── Dockerfile, Dockerfile.dockerignore
├── run.env                   how tools/run.sh and tools/run-repeated.sh run the harness
├── docker/                   entrypoint (run-tests.sh), Log4j 2 configuration
├── extractor/                Maven project of the extractor (JUnit listener, Jupiter phase extension, Log4j 2 appender)
├── schema/                   log-record.schema.json (extension schema)
├── scripts/                  sample-classes.txt (representative selection)
└── analysis/                 determinism.py
```

Run output is written outside the project folder, to `data/sonar-delphi/` (git-ignored): `output/`
for single runs and the checks, `runs/` for the determinism series and its reports.

## Results of the reference runs

### Reference runs

| Run | Tests | Duration | `app-logs.jsonl` | `harness-logs.jsonl` | Validation |
|---|---|---|---|---|---|
| Representative selection = whole suite (reference run, `data/sonar-delphi/output/sample`) | 22 successful, 5 classes, exit 0 | 3.2 s | 29 records (0.071 MB), 6 sessions | 101 records (0.17 MB), 28 sessions | `OK` without warnings, `complete: true` |
| Whole suite, determinism series (three runs, [DETERMINISM.md](DETERMINISM.md)) | 22 successful in every run, exit 0 | 3.2–5.5 s | 29 records in every run, 6 sessions | 101 records in every run, 28 sessions | `OK` without warnings, `complete: true` |

More about the reference run:

- **Tests:** all JUnit Jupiter unit tests: the plugin's registration (`DelphiPluginTest`), its
  exclusion patterns (`DelphiExclusionsFileFilterTest`) and its three sensors, run against
  `SensorContextTester` and Mockito mocks ([FINDINGS.md §4](FINDINGS.md#4-tests)).
- **Routing:** `app-logs.jsonl` holds 25 `app` records (14 of `sonar-delphi-plugin`, 11 of
  `delphi-frontend`) and 4 `app_library` records (`ProgressReport` of `sonar-analyzer-commons`),
  all captured through Log4j 2. `harness-logs.jsonl` holds only the 101 lifecycle records; the test
  classes log and print nothing.
- **Sessions and threads:** every application record is in `test_body`. The 4 `ProgressReport`
  records are logged by the report threads and marked `concurrent`; the other 25 are on the test
  thread.
- **Event keys:** the 29 application records come from 20 `statement_id` values and 17 code
  locations (`ext.location_id`); the difference is `ProgressReport`, which concatenates the file
  count and the verb into its messages.

### Verification checks

The checks of [verification](../../procedure/verification.md#checks)
([Step 6](../../PROCEDURE.md#step-6-verify-the-harness-on-a-small-selection)), on upstream commit
`223a6c32`, 2026-12-17; outputs in `data/sonar-delphi/output/`. Since the representative selection
is the whole suite, the checks ran on the whole suite.

| # | Result |
|---|---|
| V1 | Passed. `tools/build.sh sonar-delphi --no-cache` exits 0, including the warm-up run; the image is 1.09 GB. |
| V2 | Passed. The representative selection: exit 0, `complete: true`, 22/22 successful, 5 containers, 29 application and 101 harness records, about 3 s per container run. |
| V3 | Passed. `validate.py` prints `OK` for every run, without a `timestamp_order` warning. |
| V4 | Passed. `analysis/determinism.py` on two runs: same 22 tests, outcomes and order; all 6 application and 28 harness sessions identical in record count, templates and event keys; the messages of 2 application sessions differ only in a temporary directory and a random path ([DETERMINISM.md §4.1](DETERMINISM.md#41-random-values-chosen-by-the-tests-values)). |
| V5 | Passed. `check_routing.py` with `--production-prefix au.com.integradev.delphi --production-prefix org.sonarsource.analyzer.commons`: exit 0, nothing `unknown` or `unresolved`; the top loggers of `app-logs.jsonl` are `SymbolTableBuilder`, the three sensors, `ProgressReport` and `DelphiNUnitParser`. |
| V6 | Passed. A plain upstream run (the original POMs, `slf4j-simple`) printed 22 log lines at `INFO` and above; with the random paths masked they equal, in level, logger and message, the 22 records at those levels of the reference run. The test classes print nothing. The only line of `raw/console.log` without a record is the HotSpot warning about class-data sharing, which the JVM writes natively ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| V7 | Passed, with two known deviations. Throw-away probe classes (not left in the repository) with logs in every hook, the constructor and the test body, console output, a failing test, a failing `@BeforeEach` and `@BeforeAll`, a disabled test, an assumption, a parameterised test, a nested class and a second thread: every record in the expected scope, phase and attribution, exit 1, `validate.py` `OK`. Constructor output lands in the class container instead of the test's `before_each`, and after a failing `@BeforeEach` the `@AfterEach` output stays in `before_each` ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| V8 | Passed. Surefire's reports list the same 22 tests, without failures. Plain `mvn surefire:test` with upstream's original POMs in the image runs 22 tests without failures, in random class order (upstream's `runOrder`, which `-Dsurefire.runOrder` does not override). |
| V9 | Passed. `Class#method`: exit 0, 1 test; an unknown class: exit 2 with `ext.unmatched_selection: ["NoSuchTest"]`; a wildcard that matches nothing: exit 2; `TEST_SCOPE=bogus` and `TEST_SCOPE=it`: exit 2; `TEST_SCOPE=unit`: exit 0, 22 tests. |
| V10 | Passed. `LOG_LEVEL=INFO` gives 17 instead of 24 application records on two classes; `CAPTURE_CONSOLE=false` no `stdout` / `stderr` records; `MAX_STACK_DEPTH=3` sets `frames_omitted` on 2 records; `RUN_ID` appears in every record and `RUN_LABEL` in `run.json`; a second run into the same directory replaces the harness's files. |
| V11 | Passed. `--network none`: exit 0, whole suite; `RUNTIME_OPTS=-Xmx8m`: exit 3, `complete: false`. |
| V12 | Passed. `git status` listed nothing outside `projects/sonar-delphi/` and the extension copy; nothing was written to the upstream checkout. |
| V13 | Passed. The schema is registered as `log-record-standard/extensions/sonar-delphi.schema.json` and the validator finds it without `--extension`. |

Found and fixed during the checks:

- The build-time Maven steps that record the classpaths ran offline before the dependency plugin
  was in the local repository; they now run online.
- A selection that matches no test made the run exit with 3: Surefire then starts no test JVM, so
  there were no process records. `RunManifest` now treats that case as a bad selection (exit 2,
  `complete: true`, [SCHEMA.md §6](SCHEMA.md#6-runjson-ext)).

### Determinism highlights

From [DETERMINISM.md](DETERMINISM.md), on the whole suite:

- Outcomes, the execution order, templates and event keys are identical in all three runs and in
  two slowed-down runs, in both streams; the harness stream is identical as written.
- Of 22 tests, 6 produce application logs: all 6 are deterministic by template, 4 raw. The other two
  log a temporary directory and a random path that the tests choose; the id and temp-path masks
  remove them.
- The `ProgressReport` threads kept their place in every run, also with one CPU.

## Requirements and limitations

- Docker (BuildKit); the checks and the study ran with 4 GB of memory for Docker. The build needs
  network access (Maven Central); the runs do not.
- One test JVM; tests run sequentially; only the `ProgressReport` threads of
  `sonar-analyzer-commons` log from other threads ([SCHEMA.md §3](SCHEMA.md#3-process-model)).
- **Only `sonar-delphi-plugin`** is captured; `delphi-frontend` runs as part of the plugin's tests,
  but its own tests and those of the other modules do not run ([SURVEY.md](SURVEY.md#decision)).
- The `debug` statements of `SymbolTableBuilder` and `DelphiNUnitParser` are written only because
  the harness sets `au.com.integradev.delphi` to `DEBUG`; upstream's `slf4j-simple` writes `INFO`
  and above ([SCHEMA.md, decision 1](SCHEMA.md#7-decisions)).
- A small suite: few application records per run, from few tests.
- Known gaps (progress-line timing, test-instance construction, native JVM output) are in
  [SCHEMA.md §8](SCHEMA.md#8-known-gaps).
- Not run: experiment C of the determinism study (isolated classes), which applies to a selection.
