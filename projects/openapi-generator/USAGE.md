# openapi-generator test-log extraction: usage

This harness runs the tests of **`modules/openapi-generator`** (the core library: the generators,
templates, parser glue and `DefaultCodegen`) in a self-contained Docker image and writes every log
line produced during the run as JSON lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **openapi-generator code** (`openapi-generator`, `openapi-generator-core`) and the libraries it runs with (swagger-parser, Jackson, jmustache, Handlebars, Guava…), plus their console output (e.g. the "Thanks for using OpenAPI Generator" banner) |
| `harness-logs.jsonl` | Logs of **test classes** and **test tooling** (TestNG, JUnit, Mockito, Logback, Surefire…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output (`console.log`) and Surefire reports |

The record format, the routing rules and how to group records into sessions are described in
[SCHEMA.md](SCHEMA.md); how reproducible the logs are in [DETERMINISM.md](DETERMINISM.md). The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/](../../log-record-standard)) with the `openapi-generator/1.0.0` extension.

Contents:
[1 Build the image](#1-build-the-image) ·
[2 Run tests](#2-run-tests) ·
[3 Environment variables](#3-environment-variables) ·
[4 Exit codes](#4-exit-codes) ·
[5 Validate the output](#5-validate-the-output) ·
[6 Reading the logs](#6-reading-the-logs) ·
[7 How it works](#7-how-it-works) ·
[8 Differences from mvn test](#8-differences-from-mvn-test) ·
[9 Troubleshooting](#9-troubleshooting)

## 1. Build the image

From the repository root (`log-extraction-projects/`), with Docker (BuildKit) running:

```bash
tools/build.sh openapi-generator
```

The build compiles `openapi-generator-core` and `openapi-generator` (main and test classes),
records which jars are application libraries, builds the extractor jar and ends with a short
warm-up test run. It needs network access and takes about 6 minutes the first time; later builds
reuse the compiled layers as long as no file outside `projects/openapi-generator/` changes. `GIT_COMMIT` is
optional; it is copied into `run.json` (`git_commit`).

The image contains JDK 17 (Temurin), Maven 3.9, the compiled module, every dependency in the local
Maven repository, and the extraction tooling in `/opt/logextract`. Runs need no network access:
Maven runs offline, and the representative selection passes with `docker run --network none`
(the whole suite was not tried that way).

## 2. Run tests

Output goes to the directory mounted on `/output`; existing output files there are replaced.

Selected classes (comma- or space-separated simple or fully-qualified names; **recommended**):

```bash
docker run --rm -v "$PWD/data/openapi-generator/out:/output" -e TEST_CLASSES="DefaultGeneratorTest,OpenAPINormalizerTest" openapi-generator-test-logs
```

One method, or a Surefire pattern:

```bash
docker run --rm -v "$PWD/data/openapi-generator/out:/output" -e TEST_CLASSES="DefaultGeneratorTest#testIgnoreFileProcessing" openapi-generator-test-logs
```

```bash
docker run --rm -v "$PWD/data/openapi-generator/out:/output" -e TEST_CLASSES="*Php*Test" openapi-generator-test-logs
```

The representative selection used to check the harness
([scripts/sample-classes.txt](scripts/sample-classes.txt): 26 classes, 494 tests including 183
data-provider rows, about 25 seconds per run; about 48,000 application records, 126 MB at the
default `LOG_LEVEL=DEBUG`):

```bash
docker run --rm -v "$PWD/data/openapi-generator/out:/output" -e TEST_CLASSES="$(grep -v '^#' projects/openapi-generator/scripts/sample-classes.txt | paste -sd, -)" openapi-generator-test-logs
```

Whole suite (empty `TEST_CLASSES`): every class `mvn test` runs in the module, about 300 classes
with some 4,000 test methods plus data-provider rows. It was **not run** while building the harness
(it takes a long time and produces very large files at `LOG_LEVEL=DEBUG`); prefer a selection, and
give Docker enough memory if you do run it:

```bash
docker run --rm -v "$PWD/data/openapi-generator/out:/output" openapi-generator-test-logs
```

A simple class name matches every test class with that simple name; use the fully-qualified name
to pick one.

## 3. Environment variables

Standard variables (same names and meanings in every LogPath harness):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run: simple or fully-qualified class names, `Class#method`, Surefire patterns; comma- or space-separated. Empty = whole suite within `TEST_SCOPE`. A name that matches no class that ran gives exit code 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit`, both Surefire's default includes (`Test*`, `*Test`, `*Tests`, `*TestCase`), exactly the classes `mvn test` runs; `it` selects `IT*`, `*IT`, `*ITCase`. The module has no integration-test classes, so `it` ends with exit code 2. |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json` (e.g. `run-3`). |
| `LOG_LEVEL` | `DEBUG` | Level of the `org.openapitools` loggers. `INFO` gives much smaller files (section 9). |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | `-Xmx2g` | JVM options of the test JVM. |

openapi-generator-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Level of the root logger (third-party libraries), as in the module's `src/test/resources/logback.xml`. |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`; the image already holds every dependency. |

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All selected tests passed (skipped tests do not count as failures). | `true` |
| `1` | At least one test or test class failed. The logs are complete. | `true` |
| `2` | Bad variable, or no test ran (e.g. a `TEST_CLASSES` name matched nothing: see `run.json` `ext.unmatched_selection`). | `true` |
| `3` | Harness error (Maven / JVM failure, unreadable output, output dir not writable): output is incomplete. | `false` |

## 5. Validate the output

The LogPath standard ships a validator for the schema and every invariant (sequence numbers,
session tree, lifecycle bracketing, `statement_id`, `run.json` counts). From the `log-extraction-projects`
directory:

```bash
pip install jsonschema referencing
```

```bash
python3 log-record-standard/tools/validate.py data/openapi-generator/out --extension projects/openapi-generator/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks. A `timestamp_order` warning is expected: log events
carry Logback 1.2's millisecond timestamp while lifecycle records carry microseconds, so a log line
can look a few hundred microseconds older than the lifecycle record before it (SCHEMA.md §11).

## 6. Reading the logs

`seq` is shared by both files, so the exact emission order is `(process.started_at, seq)` after
merging. Some `jq` recipes (run inside the output directory):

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
jq -s -c 'sort_by(.process.started_at, .seq) | .[]' app-logs.jsonl harness-logs.jsonl > merged.jsonl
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
| `session.id` | One batch per test execution (one data-provider row, with its `@BeforeMethod` / `@AfterMethod`), one per test class (class set-up, between tests), one per data-provider method, one for the JVM (start-up, shutdown) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.parent_id` of tests | All rows of one data-provider method together |
| `session.key` | The same test (or data-provider row) across runs |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for concatenated messages contains data (SCHEMA.md §8).

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ mvn -o -pl modules/openapi-generator surefire:test [-Dtest=<selection>]
               │      -Dmaven.test.additionalClasspath=/opt/logextract/logextract.jar
               │      -Dmaven.test.dependency.excludes=org.slf4j:slf4j-simple
               │      -DargLine="-Xmx2g -Dlogback.configurationFile=logback-extract.xml
               │                 -Djunit.jupiter.extensions.autodetection.enabled=true …"
               │
               │   one test JVM (JUnit Platform: testng-engine + Jupiter engine, sequential); inside it:
               │     LogExtractListener   (JUnit Platform listener)       → lifecycle records, current session
               │     TestNgPhaseListener  (TestNG listener, ServiceLoader) → phase_started for TestNG tests
               │     PhaseExtension       (Jupiter extension)             → phase_started for Jupiter tests
               │     JsonlAppender        (Logback appender)              → log records
               │     ConsoleCapture       (tees System.out / err)         → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → app-logs.jsonl or harness-logs.jsonl (appended, flushed per line)
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `surefire:test`, so nothing is compiled or downloaded.
- Almost all of the module's test classes are TestNG tests, run through `testng-engine` on the
  JUnit Platform; two classes are JUnit Jupiter tests, for which Surefire adds
  `junit-jupiter-engine` itself. The image build's warm-up run downloads that engine, so
  containers can run offline.
- Source layout: [extractor/](extractor) (Java, 11 classes), [docker/](docker) (`run-tests.sh`,
  `logback-extract.xml`), [schema/](schema), [scripts/](scripts) (`sample-classes.txt`,
  `run-repeated.sh`, `run-isolated.sh`), [analysis/](analysis) (`determinism.py`, `isolation.py`),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

Checked on the representative selection, run twice: exit 0 both times, 494 tests (489 TestNG,
5 Jupiter) all passed, 48,221 application and 2,117 harness records each time, `validate.py`
reporting `OK`. The `ext.location_id` sequence of every one of the 494 test sessions was identical
in both runs; `statement_id` sequences were identical in 487 (the other 7 log messages that
concatenate random temp-directory paths, SCHEMA.md §8); message texts were identical in all 494
after masking timestamps, UUIDs and temp paths (the standard's L1–L3 masks). Also checked: the
selection with `--network none` (exit 0), a single `Class#method` (exit 0), an unknown class name,
`TEST_SCOPE=it` and an invalid `TEST_SCOPE` (exit 2), and
throw-away TestNG probe classes for the phase placement of `@BeforeClass` / `@BeforeMethod` /
`@AfterMethod` / `@AfterClass` / data providers, for a failing test, a failing `@BeforeMethod` and a
failing `@BeforeClass` (exit 1, output valid). The whole suite was **not** run.

## 8. Differences from mvn test

Everything below happens inside the image only; no file of the repository is changed.
[SCHEMA.md §10](SCHEMA.md#10-decisions) gives the reasons in detail.

| `mvn test` in the repository | In the harness |
|---|---|
| `.mvn/extensions.xml` loads the Gradle Develocity extension (build scans, build cache) | Removed: its build cache could replay test results instead of running the tests |
| Failing tests are re-run up to 2 times (`rerunFailingTestsCount`) | Not re-run: every test runs once and gets one session |
| `@{argLine}` is filled by JaCoCo's agent | JaCoCo is not attached; `${argLine}` takes the harness JVM options |
| SLF4J finds Logback and slf4j-simple on the test classpath and picks the first | slf4j-simple is removed from the test classpath; Logback is used, as before |
| `src/test/resources/logback.xml`: console, root `INFO` | [docker/logback-extract.xml](docker/logback-extract.xml): same console (INFO and above), plus the JSONL appender, `org.openapitools` at `LOG_LEVEL` (`DEBUG`) |
| JDK 11 or 17 (CI matrix) | JDK 17 |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. Classes without active tests (e.g. `GlobalSettingsTest`, whose only test is commented out) also end up here. |
| Exit 3, `maven_exit_code` ≠ 0 in `run.json` `ext.phases` | The test JVM crashed or Maven failed; see `raw/console.log` and `raw/surefire-reports/*.dumpstream`. Raise memory with `RUNTIME_OPTS=-Xmx4g` (and the Docker memory limit). |
| Very large `app-logs.jsonl` | `DefaultCodegen` and the generators log a lot at `DEBUG`. Use `LOG_LEVEL=INFO` for a smaller, `mvn test`-like view, or select fewer classes. |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output (it prints the whole test console). Usually a network problem while Surefire downloads its JUnit Platform provider. |
