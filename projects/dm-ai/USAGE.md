# dm-ai test-log extraction: usage

This harness runs the tests of **dm.ai's `dmtools-core` module** (DMTools: integrations with Jira,
Confluence, Xray, GitHub, GitLab, Azure DevOps, Teams, Figma and AI providers, a JavaScript job
runner on GraalVM, an MCP command-line handler, knowledge-base agents and report generators; the
core library of a multi-project Gradle build) in a self-contained Docker image and writes every log
line produced during the run as JSON lines. Only `dmtools-core` is captured: the other two Gradle
projects (`dmtools-mcp-annotations`, `dmtools-annotation-processor`) have no tests.

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **dmtools-core code** and the libraries it runs with (GraalVM / Truffle, OkHttp…), plus their console output (e.g. stack traces printed by `RetryUtil`, Truffle's runtime warning) |
| `harness-logs.jsonl` | Logs and console output of **test classes** and **test tooling** (JUnit, Mockito, Gradle's test worker), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output (`console.log`) and Gradle's JUnit XML reports (`test-results/`) |

The record format, the routing rules and how to group records into sessions are described in
[SCHEMA.md](SCHEMA.md). The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/](../../log-record-standard)) with the `dm-ai/1.0.0` extension.

Contents:
[1 Build the image](#1-build-the-image) ·
[2 Run tests](#2-run-tests) ·
[3 Environment variables](#3-environment-variables) ·
[4 Exit codes](#4-exit-codes) ·
[5 Validate the output](#5-validate-the-output) ·
[6 Reading the logs](#6-reading-the-logs) ·
[7 How it works](#7-how-it-works) ·
[8 Differences from gradle test](#8-differences-from-gradle-test) ·
[9 Troubleshooting](#9-troubleshooting)

## 1. Build the image

From the project folder (`log-extraction-projects/dm.ai/`, the repository root), with Docker (BuildKit)
running:

```bash
docker build -f log-extraction/Dockerfile -t dm-ai-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

The build downloads the Gradle 9.9.2 distribution and every dependency, compiles dmtools-core's
main and test classes (and the two projects it needs), records which jars are application
libraries, builds the extractor jar and ends with a short warm-up test run (three small classes, one
JUnit 4, two Jupiter). It needs network access and took **111 seconds** with `--no-cache` (base
images already present; 6 CPUs, 4 GB for Docker); later builds reuse the compiled layers as long as
no file outside `log-extraction/` changes. The image is 1.53 GB on disk. `GIT_COMMIT` is optional;
it is copied into `run.json` (`git_commit`); `project_version` comes from `gradle.properties`.

The image contains JDK 17 (Temurin 17.0.21.1), git, the Gradle distribution and Gradle's dependency
cache, the compiled project in `/dm.ai`, and the extraction tooling in `/opt/logextract`. Runs need
**no network**: Gradle runs offline, and the representative selection gives the same results with
`docker run --network none` (check V11).

## 2. Run tests

Commands are run from the project folder. Output goes to the directory mounted on `/output`;
existing output files there are replaced. `log-extraction/output/` is git-ignored.

Selected classes (comma- or space-separated simple or fully-qualified names; **recommended**):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="KBOrchestratorTest,RetryUtilTest" dm-ai-test-logs
```

One method (`Class#method`) or a Gradle test-filter pattern:

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="ChangelogTest#testGetErrorMessages" dm-ai-test-logs
```

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="com.github.istin.dmtools.common.kb.*" dm-ai-test-logs
```

The representative selection used to check the harness
([scripts/sample-classes.txt](scripts/sample-classes.txt): 21 classes, 714 tests, 235 Jupiter and
479 JUnit 4; about 25–28 seconds per run; 3,594 application records (7.0 MB) and 3,941–3,945
harness records (7.0 MB) at the defaults; 6,797 application records with
`LOGEXTRACT_PRESERVE_LOG_LEVELS=true`):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' log-extraction/scripts/sample-classes.txt | paste -sd, -)" dm-ai-test-logs
```

Whole suite (empty `TEST_CLASSES`): every class `gradle :dmtools-core:test` runs, 593 test classes
with 7,918 `@Test` / `@ParameterizedTest` methods (3,399 in 233 Jupiter classes, 4,520 in 360
JUnit 4 classes; 6 parameterised methods, 6 disabled), about 8,000 tests once parameterised rows are
counted (8,034 tests in a run). **The whole suite was run** six times (warm-up + 5 runs, with
`LOGEXTRACT_PRESERVE_LOG_LEVELS=true`, [DETERMINISM.md](DETERMINISM.md)): 129–159 s and 143 MB of JSONL
(164–184 MB with `raw/`) per run, exit code 1 (12 tests fail, SCHEMA.md §11), `complete: true`.
Estimated before the runs (PROCEDURE.md Phase 5): about **2–4 minutes** and **60–150 MB** at the
defaults (100–250 MB with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`); the basis is in the table below.
It needs no network (the runs used the image only).

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" dm-ai-test-logs
```

| Basis of the estimate | Measured |
|---|---|
| Representative selection (biased towards heavy classes: GraalVM JS bridge, HTTP stub servers, retries) | 714 tests, test plan 18.2 s (25 ms per test), 28 s per container run; 14.3 MB (20 KB per test) at the defaults, 20.5 MB (29 KB per test) with preserved levels |
| `common` and `atlassian` packages (exploratory run, logging never switched off) | 2,654 tests, test plan 37.2 s (14 ms per test), 47 s per container run; 33.8 MB (13 KB per test) |
| One ordinary class alone (`ReportUtilsTest`) | 8 s per container run: Gradle and JVM start-up |
| Whole suite | ~8,000 tests × 14–25 ms + ~10 s start-up ≈ **2–4 min**; at the defaults about 70 % of the tests run after Log4j 2 has been switched off (SCHEMA.md §11) and add mainly lifecycle records (~7 KB per test), giving ≈ **60–150 MB**; with preserved levels 13–29 KB per test ≈ **100–250 MB** |
| Phase 6 (warm-up + 5 runs, whole suite) | Estimated ≈ 15–25 minutes, 0.4–1.5 GB; **measured** 15 min 4 s (6 runs) and about 1 GB |

A simple class name matches every test class with that simple name; use the fully-qualified name
to pick one. `scripts/run-repeated.sh` runs a selection several times in a row
(`CLASSES_FILE=log-extraction/scripts/sample-classes.txt`), `scripts/run-isolated.sh` runs each
class of the selection in its own container; both are for the determinism study.

## 3. Environment variables

Standard variables (same names and meanings in every LogPath harness):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run: simple or fully-qualified class names, `Class#method`, Gradle test-filter patterns (`*`); comma- or space-separated. Empty = whole suite within `TEST_SCOPE`. A name that matches no class that ran gives exit code 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit`, both every test of `gradle :dmtools-core:test` (upstream's CI suite); `it` ends with exit code 2: the `integrationTest` source set needs live services and credentials and is not run (SCHEMA.md §10). |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json` (e.g. `run-3`). |
| `LOG_LEVEL` | `DEBUG` | Level of the `com.github.istin` loggers (dmtools-core). `DEBUG` is also upstream's level. `INFO` drops the debug lines (on `KBOrchestratorTest,RetryUtilTest,AbstractRestClientRetryTest`: 299 instead of 324 `log` records; section 7, V10). |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines. `false` drops `RetryUtil`'s stack traces, Truffle's warnings and the tests' own printing. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | empty | Extra JVM options of the test JVM, added after upstream's (`-Xmx1536m`…), so an `-Xmx…` here wins. |

dm-ai-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_PRESERVE_LOG_LEVELS` | `false` | `false`: as upstream, the first `McpCliHandler` a test creates switches every Log4j 2 logger to `OFF` for the rest of the JVM. `true`: the harness Log4j 2 file is passed under a path containing `debug`, which the handler treats like the CLI's `--debug` flag, so levels stay as configured (SCHEMA.md §10, decision 4; §11). On the whole suite this changes outcomes: three `McpCliHandlerTest` tests fail with `true` (SCHEMA.md §10, decision 4). |
| `LOGEXTRACT_ROOT_LEVEL` | `DEBUG` | Level of the Log4j 2 root logger (libraries); `DEBUG` as upstream's `log4j2.xml`. |
| `PHASE_AGENT` | `true` | Load the extractor as a Java agent that marks the `test_body` / `after_each` boundaries of JUnit 4 tests. `false`: each JUnit 4 test is recorded entirely in `test_body`. Jupiter tests always get the boundaries. |
| `GRADLE_OFFLINE` | `true` | Run Gradle with `--offline`; the image already holds every dependency. |

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All selected tests passed (skipped tests do not count as failures). | `true` |
| `1` | At least one test or test class failed. The logs are complete. | `true` |
| `2` | Bad variable, `TEST_SCOPE=it`, or no test ran (e.g. a `TEST_CLASSES` name matched nothing: see `run.json` `ext.unmatched_selection`). | `true` |
| `3` | Harness error (Gradle / JVM failure, unreadable output, output dir not writable): output is incomplete. | `false` |

## 5. Validate the output

The LogPath standard ships a validator for the schema and every invariant (sequence numbers,
session tree, lifecycle bracketing, `statement_id`, `run.json` counts). From the `log-extraction-projects`
directory:

```bash
pip install jsonschema referencing
```

```bash
python3 log-record-standard/tools/validate.py dm.ai/log-extraction/output/run --extension dm.ai/log-extraction/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks; it takes about 3 seconds on the representative
selection. A `timestamp_order` warning can appear when a worker thread and the test thread log
within microseconds of each other (SCHEMA.md §11); it is the only accepted warning. Runs that end
before the test JVM writes a record (exit 2 for a bad variable or `TEST_SCOPE=it`, exit 3) have
empty files, which the validator rejects with `no records`.

## 6. Reading the logs

`seq` is shared by both files, so the exact emission order is `seq` after merging (there is one
test JVM). Some `jq` recipes (run inside the output directory):

```bash
# Outcome of every test: session id, test key, status, duration
jq -c 'select(.lifecycle.event=="test_finished") | {id:.session.id, key:.session.key, status:.lifecycle.status, ms:.lifecycle.duration_ms}' harness-logs.jsonl
```

```bash
# Application log lines per test session (count, session id)
jq -r 'select(.session.scope=="test") | .session.id' app-logs.jsonl | sort | uniq -c | sort -rn | head
```

```bash
# Event-key sequence of each test session, for sequence-based anomaly detection
jq -r 'select(.session.scope=="test") | [.session.key, .seq, .ext.location_id, .level, .message] | @tsv' app-logs.jsonl
```

```bash
# Application logs of the tests that failed
jq -r 'select(.lifecycle.event=="test_finished" and .lifecycle.status=="FAILED") | .session.id' harness-logs.jsonl > failed.txt
jq -c --rawfile ids failed.txt 'select(.session.id as $s | $ids | contains($s))' app-logs.jsonl
```

```bash
# Both files merged in emission order
jq -s -c 'sort_by(.seq) | .[]' app-logs.jsonl harness-logs.jsonl > merged.jsonl
```

In Python (pandas), labelling every application line with its test's outcome and building one
event sequence per test:

```python
import pandas as pd
app = pd.read_json("app-logs.jsonl", lines=True)
har = pd.read_json("harness-logs.jsonl", lines=True)
sid = lambda df: df["session"].str["id"]
done = har[har["lifecycle"].str["event"] == "test_finished"]
outcome = pd.DataFrame({"session_id": sid(done), "status": done["lifecycle"].str["status"]})
app["session_id"] = sid(app)
labelled = app.merge(outcome, on="session_id", how="left")   # status is NaN for class / process-scope lines
sessions = (labelled.sort_values("seq")
            .groupby("session_id")["ext"].apply(lambda e: [x["location_id"] for x in e]))
```

Grouping choices:

| Group by | Gives |
|---|---|
| `session.id` | One batch per test execution (one method or parameterised invocation with its set-up / tear-down), one per test class or parameterised method (class set-up, between tests), one for the JVM (start-up, discovery) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.key` | The same test across runs |
| `origin.category` | `app` for dmtools-core's own statements, `app_library` for libraries (in practice Truffle's console warnings) |
| `record_type` | `log` for Log4j 2 / SLF4J statements, `stderr` / `stdout` for printed lines (`RetryUtil` stack traces, Truffle) |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for concatenated messages contains data (SCHEMA.md §8). In the
selection, 109 code locations produce 128 distinct `statement_id` values. Filter on
`session.attribution = "test_thread"` to drop records of background threads.

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ ./gradlew --offline --no-daemon -I /opt/logextract/logextract.init.gradle :dmtools-core:test
               │        -x compileJava -x processResources -x classes -x compileTestJava … -x jacocoTestReport
               │      init script: logextract.jar on the test classpath, Jupiter extension auto-detection,
               │      test filter from TEST_CLASSES, JaCoCo off, ignoreFailures, never up to date,
               │      jvmArgs -javaagent:logextract.jar -Dlog4j2.configurationFile=/opt/logextract/log4j2-extract.xml
               │              (+ upstream's -Djava.awt.headless=true -Dnet.bytebuddy.experimental=true -Xmx1536m)
               │
               │   one test JVM (Gradle test worker; JUnit Platform: Jupiter engine, then Vintage engine; sequential):
               │     LogExtractListener  (JUnit Platform listener, ServiceLoader) → lifecycle records, current session
               │     PhaseExtension      (Jupiter extension, auto-detected)      → phase_started for Jupiter tests
               │     Junit4PhaseAgent    (Java agent, advice on FrameworkMethod) → phase_started for JUnit 4 tests
               │     Log4j2JsonlAppender (Log4j 2 plugin LogPathJsonl; SLF4J via log4j-slf4j2-impl) → log records
               │     ConsoleCapture      (tees System.out / err)                 → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → app-logs.jsonl or harness-logs.jsonl (appended, flushed per line)
               ├─ copies dmtools-core/build/test-results/test to raw/test-results
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes the `test`
  task, so nothing is compiled or downloaded. Gradle's start-up and the JVM take about 8 seconds of
  a run.
- Source layout: [extractor/](extractor) (Java, 11 classes, ByteBuddy shaded; Log4j 2 plugin index
  generated at build time), [docker/](docker) (`run-tests.sh`, `log4j2-extract.xml`,
  `logextract.init.gradle`, `classpaths.init.gradle`), [schema/](schema), [scripts/](scripts)
  (`sample-classes.txt`, `run-repeated.sh`, `run-isolated.sh`), [analysis/](analysis)
  (`determinism.py`, `isolation.py`, taken over from the metastore2 harness for Phase 6),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

**Checked on…** (PROCEDURE.md Phase 3, on image `sha256:e4274bfe09bd…`, commit `30e0bc11`, on
2026-12-01/02; run outputs in `log-extraction/output/sample` and `log-extraction/output/checks`).
V1: the final Dockerfile builds with `--no-cache` in 111 s and the warm-up passes (9 tests, exit 0).
V2/V3: the representative selection ran three times on the final harness (reference run, V4's second
run, V11's offline run), exit 0 each time, 714 tests (708 passed, 6 skipped), 3,594 application and
3,941–3,945 harness records, `run.json` `complete: true`, `validate.py` `OK` without warnings; every
other run of this section that wrote records also validates `OK` (the exploratory run and the
`LOGEXTRACT_PRESERVE_LOG_LEVELS=true` run each with the accepted `timestamp_order` warning, SCHEMA.md
§11). V4: `analysis/determinism.py` on two runs: same 714 tests, outcomes and execution order; all 96
application sessions present in both, with identical record counts and template sequences; message
texts identical after masking in 96.9 % of them (temp paths, timestamps in file names); in the
harness stream 740 of 742 sessions identical, the 2 others are `LLMOptimizedJsonTest`'s timing
printouts ("…% faster" / "…% slower"). V5: `app-logs.jsonl` holds 2,850 `app` and 744
`app_library` (Truffle `stderr`) records, all `code_source`; no test class appears as a caller in
it; nothing `unknown`; `harness-logs.jsonl` holds 2,895 lifecycle, 1,043 `test` and 3
`test_library` records. V6: the 1,757 Log4j 2 lines in `raw/console.log` equal the 1,757 `log`
records; 20 sampled messages were all found; the SLF4J bridge (`RetryUtil`), `System.err` of
application code and of Truffle, and JUL output of the JUnit Platform all produced records. V7:
throw-away probe classes (not left in the repository; sources in `output/checks/v7-probe-sources`)
with every hook logging, for both engines: a failing test, a failing `@BeforeEach` / `@Before`, a
failing `@BeforeAll`, `@Disabled` / `@Ignore`, assumption failures, a parameterised test, a
`@Nested` class, a second thread and a call into application code: every record in the expected
scope / phase / attribution (one limitation: Jupiter `@AfterEach` after a failing `@BeforeEach`
stays in `before_each`, SCHEMA.md §11), exit 1, `validate.py` `OK`. V8: the plain upstream
`./gradlew :dmtools-core:test --tests …` (JaCoCo, no extractor, upstream Log4j 2 file) in the same
image gives the same test cases with the same outcomes as the harness (706 passed + 6 skipped
distinct test cases in both; 714 in Gradle's report counts). V9: `ChangelogTest#testGetErrorMessages`
exit 0 (1 test); `ChangelogTest,NoSuchClassTest` exit 2 with `ext.unmatched_selection:
["NoSuchClassTest"]`; `TEST_SCOPE=bogus`, `TEST_SCOPE=it` and `LOG_LEVEL=LOUD` exit 2;
`TEST_SCOPE=unit` was not run (it is the whole suite, as `all`). V10 (on
`KBOrchestratorTest,RetryUtilTest,AbstractRestClientRetryTest`): `LOG_LEVEL=INFO` (with
`LOGEXTRACT_ROOT_LEVEL=INFO`) 299 instead of 324 `log` records; `CAPTURE_CONSOLE=false` no
`stdout` / `stderr` records (1,093 fewer); `MAX_STACK_DEPTH=3` gives `frames_omitted > 0` on 4
records; `RUN_ID` appears in every record and `RUN_LABEL` in `run.json`; a second run into the same
directory replaced all files. V11: the selection with `--network none` exits 0 with the same counts;
`RUNTIME_OPTS=-Xmx8m` exits 3 with `complete: false`. Found on the way: the `McpCliHandler` logging
switch (SCHEMA.md §11, new opt-in variable `LOGEXTRACT_PRESERVE_LOG_LEVELS`), and `unmatched_selection`
listing names for runs stopped before Gradle (fixed). V12: `git status` lists nothing outside
`log-extraction/`. V13: the schema is registered as
`log-record-standard/extensions/dm-ai.schema.json` and the validator finds it without
`--extension`. **The whole suite was not run during Phase 3** (it was run for Phase 6: section 2, DETERMINISM.md). Phase 6 found and fixed one harness defect: a test that builds its own class loader (`VacationsCoverageTest`) created a second recorder and made every whole-suite run `complete: false` (SCHEMA.md §10, decision 11); the selection was re-run after the fix with the same counts (714 tests, 3,594 / 3,941 records, exit 0, `validate.py` `OK`).

## 8. Differences from gradle test

Everything below happens inside the image only; no file of the repository is changed.
[SCHEMA.md §10](SCHEMA.md#10-decisions) gives the reasons in detail.

| `./gradlew :dmtools-core:test -x integrationTest` in the repository | In the harness |
|---|---|
| JUnit Platform, Jupiter and Vintage engines | The same; plus the LogPath listener, Jupiter extension auto-detection (`PhaseExtension`) and `logextract.jar` as Java agent for JUnit 4 phases (`PHASE_AGENT`) |
| JaCoCo agent on the test JVM, `jacocoTestReport` after the tests | Off |
| `dmtools-core/src/main/resources/log4j2.xml`: console, root `DEBUG` | [docker/log4j2-extract.xml](docker/log4j2-extract.xml): the same console appender and levels, plus the JSONL appender; `LOG_LEVEL` / `LOGEXTRACT_ROOT_LEVEL` |
| `McpCliHandler` switches every logger `OFF` for the rest of the JVM | The same by default; kept on with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` |
| Failing tests fail the build | `ignoreFailures`; the harness exit code says whether tests failed |
| Test JVM: `-Djava.awt.headless=true -Dnet.bytebuddy.experimental=true -Xmx1536m` | The same, plus `RUNTIME_OPTS` (an `-Xmx` there wins) |
| `*CliJarSmokeTest` excluded | The same |
| JDK 17 (CI), with a git identity configured | JDK 17, git with an identity configured in the image |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. |
| Exit 2 with `TEST_SCOPE=it` | The integration tests are not run by the harness (they need live services and credentials). |
| JUnit 4 classes (and Jupiter classes late in package order) have no application `log` records although they log when run alone | An earlier test created an `McpCliHandler`, which switched every Log4j 2 logger to `OFF` (SCHEMA.md §11). Upstream behaves the same. Use `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` to keep logging on. |
| Exit 3, `gradle_exit_code` ≠ 0 in `run.json` `ext.phases` | Gradle failed or the test JVM crashed; see `raw/console.log`. The test JVM uses up to 1.5 GB heap (upstream setting) plus GraalVM's memory; the checks ran with 4 GB for Docker. |
| Many `stderr` records about "fallback runtime" / "optimized Truffle runtime" | GraalVM prints this warning for each new JavaScript context on a non-Graal JDK (upstream too). They are `app_library` records; filter on `origin.category = "app"`. |
| `timestamp_order` warning from the validator | Two threads logged within microseconds; order by `seq` (SCHEMA.md §11). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output. |
| Exit 1 on the whole suite, 9 `CliCommandExecutorTest` tests fail with "not a git repository" | The image has no `.git` (SCHEMA.md §11); upstream's CI runs in a checkout. |
| Exit 1, three `McpCliHandlerTest` tests fail | `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` (SCHEMA.md §10, decision 4); they pass with `false`. |
| A test of the whole suite fails only in the container | Beyond the 12 above, not seen on the 8,034 tests of the whole-suite runs. Possible causes: a test that reaches a live service (none known), or one that reads an environment variable upstream's CI sets (`GITHUB_TOKEN`). Compare with the plain upstream command in the same image (V8). |
