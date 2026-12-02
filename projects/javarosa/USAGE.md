# javarosa test-log extraction: usage

This harness runs the tests of **JavaRosa** (the ODK XForms engine: form parsing, XPath
evaluation, the form-entry model, serialisation; one Gradle project) in a self-contained Docker
image and writes every log line produced during the run as JSON lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **JavaRosa code** (including the `org.javarosa.test.Scenario` helpers, which ship in the library) and the libraries it runs with (kxml2, Jackson, Joda-Time…), plus their console output (e.g. the form XML `Scenario` prints) |
| `harness-logs.jsonl` | Logs of **test classes** and **test tooling** (JUnit, Hamcrest, Logback, Gradle's test worker…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output (`console.log`) and Gradle's JUnit XML reports (`test-results/`) |

The record format, the routing rules and how to group records into sessions are described in
[SCHEMA.md](SCHEMA.md). The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/](../../log-record-standard)) with the `javarosa/1.0.0` extension.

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

From the project folder (`log-extraction-projects/javarosa/`, the repository root), with Docker (BuildKit)
running:

```bash
docker build -f log-extraction/Dockerfile -t javarosa-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

The build downloads the Gradle 9.3.1 distribution and every dependency, compiles JavaRosa's main
and test classes, records which jars are application libraries, builds the extractor jar and ends
with a short warm-up test run. It needs network access and took **342 seconds** from a clean state
(`--no-cache`, 6 CPUs); later builds reuse the compiled layers as long as no file outside
`log-extraction/` changes (about 25 seconds after a harness change). The image is 1.74 GB on disk
(571 MB compressed). `GIT_COMMIT` is optional; it is copied into `run.json` (`git_commit`, and
`project_version` derived from it).

The image contains JDK 17 (Temurin 17.0.21), `git`, the Gradle distribution and Gradle's dependency
cache, the compiled project in `/javarosa`, and the extraction tooling in `/opt/logextract`. Runs
need no network access: Gradle runs offline, and the representative selection passes with
`docker run --network none` (the whole suite was not tried that way; no test uses the network).

## 2. Run tests

Commands are run from the project folder. Output goes to the directory mounted on `/output`;
existing output files there are replaced. `log-extraction/output/` is git-ignored.

Selected classes (comma- or space-separated simple or fully-qualified names; **recommended**):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="XFormParserTest,TriggerableDagTest" javarosa-test-logs
```

One method (`Class#method`) or a Gradle test-filter pattern:

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="IntegerDataTests#testGetData" javarosa-test-logs
```

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="*DataTests" javarosa-test-logs
```

The representative selection used to check the harness
([scripts/sample-classes.txt](scripts/sample-classes.txt): 15 classes, 261 tests, of which 86 are
rows of parameterised tests; about 24 seconds per run; 65,500 application records, 112 MB, at the
default `LOG_LEVEL=DEBUG`; 4,290 records, 8 MB, at `LOG_LEVEL=INFO`):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' log-extraction/scripts/sample-classes.txt | paste -sd, -)" javarosa-test-logs
```

Whole suite (empty `TEST_CLASSES`): every class `gradle test` runs, 123 test classes with 762 test
methods plus parameterised rows, 937 tests in all. The harness checks (section 7) used the
selection, but the **whole suite was run** for the determinism study ([DETERMINISM.md](DETERMINISM.md)):
8 runs, each about 18 s, 69,330 application and 9,559 harness records (117 MB + 16 MB) at
`LOG_LEVEL=DEBUG`, all validated `OK`:

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" javarosa-test-logs
```

A simple class name matches every test class with that simple name; use the fully-qualified name
to pick one. `scripts/run-repeated.sh` runs a selection several times in a row
(`CLASSES_FILE=log-extraction/scripts/sample-classes.txt`), `scripts/run-isolated.sh` runs each
class of the selection in its own container; both are used for the determinism study.

## 3. Environment variables

Standard variables (same names and meanings in every LogPath harness):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run: simple or fully-qualified class names, `Class#method`, Gradle test-filter patterns (`*`); comma- or space-separated. Empty = whole suite within `TEST_SCOPE`. A name that matches no class that ran gives exit code 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit`, both every test `gradle test` runs (JavaRosa has no separate integration tests); `it` selects nothing and ends with exit code 2. |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json` (e.g. `run-3`). |
| `LOG_LEVEL` | `DEBUG` | Level of JavaRosa's loggers (`org.javarosa`, and through the root logger the six loggers named by simple class name). `INFO` gives files 14 times smaller on the selection (section 9). |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | `-Xmx1g` | JVM options of the test JVM. |

javarosa-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | `LOG_LEVEL` | Level of the root logger (libraries and the loggers named by simple class name). |
| `PHASE_AGENT` | `true` | Load the extractor as a Java agent that marks the `test_body` / `after_each` boundaries of JUnit 4 tests. `false`: each test is recorded entirely in `test_body`. |
| `GRADLE_OFFLINE` | `true` | Run Gradle with `--offline`; the image already holds every dependency. |

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All selected tests passed (skipped tests do not count as failures). | `true` |
| `1` | At least one test or test class failed. The logs are complete. | `true` |
| `2` | Bad variable, or no test ran (e.g. a `TEST_CLASSES` name matched nothing: see `run.json` `ext.unmatched_selection`). | `true` |
| `3` | Harness error (Gradle / JVM failure, unreadable output, output dir not writable): output is incomplete. | `false` |

## 5. Validate the output

The LogPath standard ships a validator for the schema and every invariant (sequence numbers,
session tree, lifecycle bracketing, `statement_id`, `run.json` counts). From the `log-extraction-projects`
directory:

```bash
pip install jsonschema referencing
```

```bash
python3 log-record-standard/tools/validate.py javarosa/log-extraction/output/run --extension javarosa/log-extraction/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks; it takes about 40 seconds on the representative
selection (the whole suite: see DETERMINISM.md §1). A `timestamp_order` warning is possible only when
something logs before the test plan starts (SCHEMA.md §11); the selection runs had none, the
whole-suite runs had one each. Runs that end before the test JVM starts
(exit 2 for a bad variable, exit 3) have empty files, which the validator rejects.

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
| `session.id` | One batch per test execution (one method, or one parameterised row, with its `@Before` / `@After`), one per test class (class set-up, between tests), one per parameter set, one for the JVM (start-up, discovery) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.parent_id` of tests | All tests of one parameter set together |
| `session.key` | The same test (or parameterised row) across runs |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for JavaRosa's many concatenated messages contains data (SCHEMA.md
§8). In the selection, 29 code locations produce 1,898 distinct `statement_id` values.

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ ./gradlew --offline --no-daemon -I /opt/logextract/logextract.init.gradle test
               │        -x compileJava -x processResources -x classes -x compileTestJava …
               │      init script: useJUnitPlatform() + junit-vintage-engine, logextract.jar on the test classpath,
               │      test filter from TEST_CLASSES, JaCoCo off, ignoreFailures, never up to date,
               │      jvmArgs -javaagent:logextract.jar -Xmx1g -Dlogback.configurationFile=logback-extract.xml
               │
               │   one test JVM (Gradle test worker; JUnit Platform, Vintage engine, sequential); inside it:
               │     LogExtractListener  (JUnit Platform listener, ServiceLoader) → lifecycle records, current session
               │     Junit4PhaseAgent    (Java agent, advice on FrameworkMethod)  → phase_started for JUnit 4 tests
               │     JsonlAppender       (Logback appender)                       → log records
               │     ConsoleCapture      (tees System.out / err)                  → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → app-logs.jsonl or harness-logs.jsonl (appended, flushed per line)
               ├─ copies build/test-results/test to raw/test-results
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes the `test`
  task, so nothing is compiled or downloaded. Gradle's start-up and the JVM take about 10 of the
  24 seconds of a selection run.
- Source layout: [extractor/](extractor) (Java, 10 classes, ByteBuddy shaded), [docker/](docker)
  (`run-tests.sh`, `logback-extract.xml`, `logextract.init.gradle`, `classpaths.init.gradle`),
  [schema/](schema), [scripts/](scripts) (`sample-classes.txt`, `run-repeated.sh`,
  `run-isolated.sh`), [analysis/](analysis) (`determinism.py`, `isolation.py`),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

**Checked on…** (PROCEDURE.md Phase 3, on image `sha256:533ffe4bba1e…`, commit `56a1a55fd`, on
2026-12-01). V1: the image builds from a clean state in 342 s and the warm-up passes. V2/V3: the
representative selection ran twice, exit 0 both times, 261 tests (251 passed, 10 `@Ignore`
skipped), 65,500 application and 1,656 harness records each time, `run.json` `complete: true`,
`validate.py` reporting `OK` without warnings. V4: the two runs had the same tests, outcomes,
execution order and record counts; the template and `ext.location_id` sequences were identical in
all 145 test sessions with application records, `statement_id` sequences in 11 (the others print
timings, SCHEMA.md §8); message texts differed only in numbers (timings) and temp paths. V5: every
application record is JavaRosa code (`code_source`), no test class appears as a caller in
`app-logs.jsonl`, nothing `unknown`. V6: the Logback lines in `raw/console.log` (65,984) equal the
log records of both files; 20 sampled lines and 20 sampled continuation lines of multi-line
messages were all found. V7: throw-away JUnit 4 probe classes (not left in the repository) with
every hook logging, a failing test, a failing `@Before`, a failing `@BeforeClass`, an `@Ignore`d
test, an assumption failure, a parameterised test, an `Enclosed` nested class and a second thread:
every record in the expected scope / phase / attribution, exit 1, `validate.py` `OK` (one
`timestamp_order` warning from a `@Parameters` method, SCHEMA.md §11). V8: Gradle's reports with
the plain upstream `./gradlew test --tests …` in the same image list the same 261 test cases with
the same outcomes. V9: `IntegerDataTests#testGetData` exit 0 (1 test); an unknown class exit 2 with
`ext.unmatched_selection: ["NoSuchClassTest"]`; `TEST_SCOPE=bogus` and `TEST_SCOPE=it` exit 2;
`TEST_SCOPE=unit` selects the whole suite (the determinism study ran it as `all`). V10 (on `XFormParserTest,TriggerableDagTest`):
`LOG_LEVEL=INFO` 733 instead of 1,539 application records; `CAPTURE_CONSOLE=false` no `stdout` /
`stderr` records (46 fewer); `MAX_STACK_DEPTH=3` gives `frames_omitted: 1` on the probe's failed
assertion; `RUN_ID` / `RUN_LABEL` appear in the records / `run.json`; a second run into the same
directory replaced all files. V11: the selection with `--network none` exit 0 with the same counts;
`RUNTIME_OPTS=-Xmx8m` exit 3, `complete: false`. V12: `git status` lists nothing outside
`log-extraction/`. V13: the schema is registered as
`log-record-standard/extensions/javarosa.schema.json` and the validator finds it without
`--extension`. These checks used the selection; the whole suite was run later for the
determinism study (DETERMINISM.md), validated `OK` each time.

## 8. Differences from gradle test

Everything below happens inside the image only; no file of the repository is changed.
[SCHEMA.md §10](SCHEMA.md#10-decisions) gives the reasons in detail.

| `./gradlew test` in the repository | In the harness |
|---|---|
| Gradle's JUnit 4 runner | JUnit Platform with `junit-vintage-engine` 5.14.4 (same JUnit 4 runners; same test cases and outcomes) |
| No hook between `@Before`, the test and `@After` | `logextract.jar` as Java agent marks the `@Test` method's boundaries (`PHASE_AGENT`) |
| JaCoCo agent on the test JVM | Off |
| No `logback-test.xml`: Logback's default console configuration, root `DEBUG` | [docker/logback-extract.xml](docker/logback-extract.xml): the same console appender, plus the JSONL appender, `org.javarosa` and root at `LOG_LEVEL` (`DEBUG`) |
| Test output hidden from the console | Shown (`showStandardStreams`), so it is in `raw/console.log` |
| Failing tests fail the build | `ignoreFailures`; the harness exit code says whether tests failed |
| Test JVM without options | `RUNTIME_OPTS` (`-Xmx1g`) |
| JDK 17 (toolchain, CI) | JDK 17 |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. A class without runnable tests also ends up here. |
| Exit 3, `gradle_exit_code` ≠ 0 in `run.json` `ext.phases` | Gradle failed or the test JVM crashed; see `raw/console.log`. Raise memory with `RUNTIME_OPTS=-Xmx2g` (and the Docker memory limit). |
| Very large `app-logs.jsonl` | `XPathEqExpr` logs two `DEBUG` lines per evaluation of `=` / `!=`; `ChildVaccinationTest` alone gives 59,000 records (100 MB). Use `LOG_LEVEL=INFO` (4,290 records, 8 MB on the selection), or select fewer classes. |
| A pattern such as `*DataTests` lists unrelated `Parameterized` classes in `selection.resolved` | Gradle's test filter cannot decide a `Parameterized` class from a pattern, so the class is started and every row is filtered out: an empty container, no tests (seen with `DigestTest`, `TreeReferenceContextualizeTest`, `TreeReferenceIsAncestorOfTest`). Use class names to avoid it. |
| A class's tests are missing and its container is `FAILED` | Its `@BeforeClass` failed; the Vintage engine does not report the tests (SCHEMA.md §11). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output (it prints the whole test console). Usually a network problem while Gradle downloads the Vintage engine. |
