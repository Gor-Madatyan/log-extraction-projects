# dm.ai test-log extraction

Runs the tests of **dm.ai** (DMTools), module **`dmtools-core`** (Gradle, Java 17, JUnit Jupiter and
JUnit 4 through the Vintage engine, Log4j 2), in a self-contained Docker image and captures every
log line produced during the run as JSON lines, in the
[log-record standard 1.0.0](../../log-record-standard/README.md) with the
[dm-ai extension 1.0.0](SCHEMA.md). No dm.ai source file is modified: the extractor is injected at
test time (a Gradle init script, a JUnit Platform listener, a Jupiter extension and a ByteBuddy Java
agent that marks the test body / `@After` phases of JUnit 4 tests); the changes the image makes are
listed in [SCHEMA.md, decisions](SCHEMA.md#7-decisions). Only `dmtools-core` is captured: the other
Gradle projects have no tests, and its `integrationTest` source set needs live services.

## Files

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **dm.ai code** and the libraries it runs with (Log4j 2 and SLF4J output, GraalVM / Truffle and Apache POI messages), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (JUnit, Gradle's test worker), console output of tests, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output (`console.log`) and Gradle's JUnit XML reports (`test-results/`) |

## Quick start

From the repository root. Build the image:

```bash
tools/build.sh dm-ai
```

Selected classes (recommended):

```bash
docker run --rm -v "$PWD/data/dm-ai/output/run:/output" -e TEST_CLASSES="ChangelogTest,AIPromptConfigTest" dm-ai-test-logs
```

The representative selection ([scripts/sample-classes.txt](scripts/sample-classes.txt): 21 classes,
714 tests, about 28 seconds per run):

```bash
docker run --rm -v "$PWD/data/dm-ai/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' projects/dm-ai/scripts/sample-classes.txt | paste -sd, -)" dm-ai-test-logs
```

Whole suite: 593 classes, 8,034 tests, 129–159 s and about 143 MB of JSONL per run with
`LOGEXTRACT_PRESERVE_LOG_LEVELS=true`. **It was run** for the determinism study (a warm-up and five
runs, with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`); its exit code is 1 because 12 tests fail in the
container (see [requirements and limitations](#requirements-and-limitations)):

```bash
docker run --rm -v "$PWD/data/dm-ai/output/run:/output" -e LOGEXTRACT_PRESERVE_LOG_LEVELS=true dm-ai-test-logs
```

Validate:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/dm-ai/output/run --extension projects/dm-ai/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [SURVEY.md](SURVEY.md) | Size and log statements per module, and the modules chosen |
| [FINDINGS.md](FINDINGS.md) | What the sources show: concurrency, build, tests, logging, pitfalls; the modules in scope |
| [USAGE.md](USAGE.md) | Build, run, environment variables, exit codes, validation, reading the logs, how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The dm-ai extension: origin rules, process model, session mapping, `ext` fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Whether repeated runs of the whole suite give the same logs, and where not |
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema of the extension (registered as [log-record-standard/extensions/dm-ai.schema.json](../../log-record-standard/extensions/dm-ai.schema.json)) |

## Layout

```
projects/dm-ai/
├── upstream.env              pinned upstream repository and commit
├── README.md, SURVEY.md, FINDINGS.md, SCHEMA.md, USAGE.md, DETERMINISM.md
├── Dockerfile, Dockerfile.dockerignore
├── run.env                   how tools/run.sh and tools/run-repeated.sh run the harness
├── docker/                   entrypoint (run-tests.sh), Gradle init scripts, log4j2-extract.xml
├── extractor/                Maven project of the extractor (JUnit listener, Log4j 2 appender, Jupiter extension, JUnit 4 phase agent, session tracker)
├── schema/                   log-record.schema.json (extension schema)
├── scripts/                  sample-classes.txt (representative selection)
└── analysis/                 determinism.py, isolation.py
```

Run output is written outside the project folder, to `data/dm-ai/` (git-ignored): `output/` for
single runs and the checks, `runs/` for the determinism series and its report.

## Results of the reference runs

### Reference runs

| Run | Tests | Duration | `app-logs.jsonl` | `harness-logs.jsonl` | Validation |
|---|---|---|---|---|---|
| Representative selection, defaults (reference run, `data/dm-ai/output/sample`) | 714 (708 successful, 6 skipped), exit 0 | 25–28 s per container run | 3,594 records (7.0 MB), 96 sessions | 3,941 records (7.0 MB), 742 sessions | `OK`, `complete: true` |
| Whole suite, `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` (five runs, [DETERMINISM.md](DETERMINISM.md)) | 8,034 (8,015 successful, 12 failed, 1 aborted, 6 skipped), exit 1 | 129–159 s | 41,771 records in every run (81.5–84.2 MB), 3,855 sessions | 34,622 records in four runs, 34,626 in one (60.6 MB), 8,638 sessions | `OK` with one `timestamp_order` warning (107–170 reversals), `complete: true`, all runs and the warm-up |

More about the reference run of the selection:

- **Tests:** 235 Jupiter and 479 JUnit 4 tests; the 6 skipped are 5 `@Disabled` in
  `GitHubWorkflowIntegrationTest` and 1 `@Ignore` in `LLMOptimizedJsonTest`. 27 containers: 12
  Jupiter classes, 9 JUnit 4 classes, 6 `@ParameterizedTest` methods.
- **Routing:** `app-logs.jsonl` holds 2,850 `app` records (1,757 `log`, 1,093 `stderr` from
  `RetryUtil`'s printed stack traces) and 744 `app_library` records (Truffle's `stderr` warnings,
  `truffle-api-25.5.5.0.3.jar`), all `code_source`; `harness-logs.jsonl` holds 2,895 lifecycle
  records, 1,043 `test` records (`stdout` of test classes, mostly `LLMOptimizedJsonTest`'s
  performance report) and 3 `test_library` records (the JUnit Platform's discovery warning). The top
  application loggers are `JobJavaScriptBridge` (998), `KBOrchestrator` (235),
  `AIComponentsModule` (138) and `CommandLineUtils` (110).
- **Sessions and phases:** the 3,594 application records fall in 96 sessions, 2,797 in `test_body`
  and 797 in `before_each` (`@BeforeEach` methods building the job runner's JavaScript bridge and
  Dagger components); 8 records (the browser authentication flow that
  `OAuth2AuthenticationFlowTest` starts on a `Thread-N`) have `attribution = "concurrent"`.
- **Event keys:** 871 of the 1,757 application `log` records have no argument; the 1,757 records
  come from 109 code locations but 128 distinct `statement_id` values.
- **Logging switched off:** `McpCliHandlerCoverageTest` switches Log4j 2 off; the one Jupiter class
  after it (`AbstractRestClientRetryTest`) and the 9 JUnit 4 classes produce no application `log`
  record, including the REST-client classes that log the most when logging is on
  (`JiraClientCoverageTest`: 951 records, `XrayRestClientCoverageTest`: 829, in an earlier run of
  their packages). In the whole suite, at most about 2,300 of the ~8,000 tests (the Jupiter classes
  in packages before `job`) can run before the switch.
- **With `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`** the selection gives the same 714 outcomes and 6,797
  instead of 3,594 application records (`data/dm-ai/output/checks/preserve-log-levels`). On
  `TEST_CLASSES=McpCliHandlerTest,CliCommandExecutorTest`: 9 failures with `false`, 12 with `true`.
- **`timestamp_order`:** none in the reference run; 2 pairs in a run of the selection with
  `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`, 1 in the exploratory run.

### Verification checks

The checks of [verification](../../procedure/verification.md#checks)
([Step 6](../../PROCEDURE.md#step-6-verify-the-harness-on-a-small-selection)), on image
`sha256:e4274bfe09bd…`, commit `30e0bc11`, 2026-12-01/02; outputs in `data/dm-ai/output/sample` and
`data/dm-ai/output/checks`. The whole suite was not part of them.

| # | Result |
|---|---|
| V1 | Passed. The final Dockerfile builds with `--no-cache` in 111 s (base images already present; 6 CPUs, 4 GB for Docker) and the warm-up passes (9 tests, exit 0). The image is 1.53 GB on disk. |
| V2 | Passed. The representative selection ran three times on the final harness (reference run, V4's second run, V11's offline run): exit 0 each time, 714 tests (708 passed, 6 skipped), 3,594 application and 3,941–3,945 harness records, `complete: true`. |
| V3 | Passed. `validate.py` prints `OK` without warnings for those three runs (about 3 seconds); every other run of the checks that wrote records also validates `OK` (the exploratory run and the `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` run each with the accepted `timestamp_order` warning). |
| V4 | Passed. `analysis/determinism.py` on two runs: same 714 tests, outcomes and execution order; all 96 application sessions present in both, with identical record counts and template sequences; message texts identical after masking in 96.9 % of them (temp paths, timestamps in file names); in the harness stream 740 of 742 sessions identical, the 2 others are `LLMOptimizedJsonTest`'s timing printouts ("…% faster" / "…% slower"). |
| V5 | Passed. Distribution as above (routing); no test class appears as a caller in `app-logs.jsonl`; nothing `unknown` / `unresolved`. |
| V6 | Passed. The 1,757 Log4j 2 lines in `raw/console.log` equal the 1,757 `log` records; 20 sampled messages were all found; the SLF4J bridge (`RetryUtil`), `System.err` of application code and of Truffle, and JUL output of the JUnit Platform all produced records. |
| V7 | Passed, with one limitation. Throw-away probe classes (not left in the repository; sources in `data/dm-ai/output/checks/v7-probe-sources`) with every hook logging, for both engines: a failing test, a failing `@BeforeEach` / `@Before`, a failing `@BeforeAll`, `@Disabled` / `@Ignore`, assumption failures (`ABORTED` tests), a parameterised test, a `@Nested` class, a second thread and a call into application code: every record in the expected scope / phase / attribution, exit 1, `validate.py` `OK`. Limitation: a Jupiter `@AfterEach` after a failing `@BeforeEach` stays in `before_each` ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)). |
| V8 | Passed. The plain upstream `./gradlew :dmtools-core:test --tests …` (JaCoCo, no extractor, upstream Log4j 2 file) in the same image gives the same test cases with the same outcomes as the harness (706 passed + 6 skipped distinct test cases in both; 714 in Gradle's report counts). |
| V9 | Passed, except `TEST_SCOPE=unit`, not run (it is the whole suite, as `all`). `ChangelogTest#testGetErrorMessages`: exit 0 (1 test); `ChangelogTest,NoSuchClassTest`: exit 2 with `ext.unmatched_selection: ["NoSuchClassTest"]`; `TEST_SCOPE=bogus`, `TEST_SCOPE=it` and `LOG_LEVEL=LOUD`: exit 2. |
| V10 | Passed, on `KBOrchestratorTest,RetryUtilTest,AbstractRestClientRetryTest`: `LOG_LEVEL=INFO` (with `LOGEXTRACT_ROOT_LEVEL=INFO`) gives 299 instead of 324 `log` records; `CAPTURE_CONSOLE=false` no `stdout` / `stderr` records (1,093 fewer); `MAX_STACK_DEPTH=3` gives `frames_omitted > 0` on 4 records; `RUN_ID` appears in every record and `RUN_LABEL` in `run.json`; a second run into the same directory replaced all files. |
| V11 | Passed. The selection with `--network none` exits 0 with the same counts; `RUNTIME_OPTS=-Xmx8m` exits 3 with `complete: false`. |
| V12 | Passed. `git status` listed nothing outside `projects/dm-ai/`. |
| V13 | Passed. The schema is registered as `log-record-standard/extensions/dm-ai.schema.json` and the validator finds it without `--extension`. |

Found on the way and fixed: the `McpCliHandler` logging switch (new opt-in variable
`LOGEXTRACT_PRESERVE_LOG_LEVELS`), and `unmatched_selection` listing names for runs stopped before
Gradle. The whole-suite runs of the determinism study found one more harness defect: a test that
builds its own class loader (`VacationsCoverageTest`) created a second recorder and made every
whole-suite run `complete: false` ([SCHEMA.md, decision 11](SCHEMA.md#7-decisions)); after the fix
the selection was run again with the same counts (714 tests, 3,594 / 3,941 records, exit 0,
`validate.py` `OK`). In the first whole-suite series this second recorder held 4 Apache POI `DEBUG`
lines of `VacationsCoverageTest`, which are not captured since the fix.

### Determinism highlights

From [DETERMINISM.md](DETERMINISM.md), on the whole suite with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`:

- Outcomes, the 12 failing tests, the execution order and the set of application templates (2,304,
  each with the same frequency) are identical in all runs.
- Application stream: 100 % of the sessions have the same record count and template multiset,
  99.35 % the same template sequence (99.95 % for the test thread only); 73.2 % identical texts,
  95.1 % after masking numbers. The differences are temp directory names, measured durations,
  random Mockito class names and the interleaving of worker threads.
- Harness stream: 99.98 % of the sessions have the same template sequence; the exception is
  `LLMOptimizedJsonTest`'s "N% faster / slower" printouts.

## Requirements and limitations

- Docker (BuildKit); the checks and the study ran with 4 GB of memory for Docker (the test JVM uses
  up to 1.5 GB plus GraalVM). The build needs network access (Gradle distribution, dependencies);
  the runs do not.
- One test JVM, tests run sequentially; the image is 1.5 GB.
- **12 tests fail in the container on the whole suite:** nine `CliCommandExecutorTest` tests need a
  git checkout (the image has no `.git`), three `McpCliHandlerTest` tests fail only with
  `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)). Exit
  code 1 is therefore the normal result of the whole suite.
- **Log levels:** at the default, the first `McpCliHandler` a test creates switches Log4j 2 off for
  the rest of the JVM (as upstream), so about 70 % of the suite logs nothing through Log4j 2. The
  whole-suite study used `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`; the default was not run on the whole
  suite.
- **Concurrency:** `dmtools-core`'s production code starts thread pools, worker threads and an
  embedded server ([FINDINGS.md](FINDINGS.md#2-concurrency)); their records are attributed to the
  active test and their order varies (DETERMINISM.md, section 4.4).
- Records logged by code running in a test's own class loader are not captured
  ([SCHEMA.md, decision 11](SCHEMA.md#7-decisions)).
- The integration tests (live services) are not run; `TEST_SCOPE=it` exits 2.
- `timestamp_order` warning in every whole-suite run (worker threads; order by `seq`).
- Not run: experiments B (slowed down) and C (isolated classes), which apply to a selection;
  `TEST_SCOPE=unit`; the whole suite at the default log levels.
