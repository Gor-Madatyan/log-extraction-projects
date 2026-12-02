# metastore2 test-log extraction: usage

This harness runs the tests of **MetaStore2** (KIT Data Manager's metadata repository and schema
registry: a Spring Boot 3.5 service with REST controllers for schemas and metadata documents, JSON /
XML validation, OAI-PMH, command-line runners and monitoring; one Gradle project) in a
self-contained Docker image and writes every log line produced during the run as JSON lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **MetaStore2 code** and the libraries it runs with (KIT Data Manager `repo-core` / `service-base`, Spring…), plus their console output (e.g. the Spring Boot banner) |
| `harness-logs.jsonl` | Logs of **test classes** and **test tooling** (Spring Test and its MockMvc `print()` output, JUnit, Gradle's test worker…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output (`console.log`) and Gradle's JUnit XML reports (`test-results/`) |

The record format, the routing rules and how to group records into sessions are described in
[SCHEMA.md](SCHEMA.md). The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/](../../log-record-standard)) with the `metastore2/1.0.0` extension.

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

From the project folder (`log-extraction-projects/metastore2-test-extraction/`, the repository root),
with Docker (BuildKit) running:

```bash
docker build -f log-extraction/Dockerfile -t metastore2-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

The build downloads the Gradle 9.2.1 distribution and every dependency, compiles MetaStore2's main
and test classes, records which jars are application libraries, builds the extractor jar and ends
with a short warm-up test run (three classes, one of them a Spring Boot test). It needs network
access and took **202 seconds** with `--no-cache` (332 s the very first time, when the base images
were downloaded too; 6 CPUs, 4 GB for Docker);
later builds reuse the compiled layers as long as no file outside `log-extraction/` changes (about
40 seconds after a harness change). The image is 1.73 GB on disk. `GIT_COMMIT` is optional; it is
copied into `run.json` (`git_commit`); `project_version` comes from `gradle.properties`.

The image contains JDK 23 (Temurin 23.0.2), the Gradle distribution and Gradle's dependency cache,
the compiled project in `/metastore2`, and the extraction tooling in `/opt/logextract`. Gradle runs
offline, but **several tests need network access** (json-schema.org meta-schemas, httpbin.org,
example.org; SCHEMA.md §11): without it, 31 of the representative selection's 130 tests fail.

## 2. Run tests

Commands are run from the project folder. Output goes to the directory mounted on `/output`;
existing output files there are replaced. `log-extraction/output/` is git-ignored.

Selected classes (comma- or space-separated simple or fully-qualified names; **recommended**):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="JsonUtilsTest,MetadataControllerFilterTest" metastore2-test-logs
```

One method (`Class#method`) or a Gradle test-filter pattern:

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="AclEntryTest#testHashCode" metastore2-test-logs
```

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="*DaoTest" metastore2-test-logs
```

The representative selection used to check the harness
([scripts/sample-classes.txt](scripts/sample-classes.txt): 17 classes, 130 tests, 9 of the classes
with a Spring application context; about 80 seconds per run; 5,037–5,038 application records (10 MB) and
24,493 harness records (44 MB) at the default `LOG_LEVEL=DEBUG`; 32,347 application records (64 MB)
at `LOG_LEVEL=TRACE`, upstream's level):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' log-extraction/scripts/sample-classes.txt | paste -sd, -)" metastore2-test-logs
```

Whole suite (empty `TEST_CLASSES`): every class `gradle test` runs, 82 test classes with 942 test
methods (2 `@Ignore`d; no parameterised tests), of which 39 classes / 666 tests start a Spring Boot
application context. **The whole suite has not been run with the harness.** Estimated cost of one
run (PROCEDURE.md Phase 5, from the reference run and from two classes timed alone): about **6–9
minutes** and **250–450 MB** at `LOG_LEVEL=DEBUG` (0.7–1 GB at `TRACE`); it needs network access.

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" metastore2-test-logs
```

A simple class name matches every test class with that simple name; use the fully-qualified name
to pick one. `scripts/run-repeated.sh` runs a selection several times in a row
(`CLASSES_FILE=log-extraction/scripts/sample-classes.txt`), `scripts/run-isolated.sh` runs each
class of the selection in its own container; both are for the determinism study.

## 3. Environment variables

Standard variables (same names and meanings in every LogPath harness):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run: simple or fully-qualified class names, `Class#method`, Gradle test-filter patterns (`*`); comma- or space-separated. Empty = whole suite within `TEST_SCOPE`. A name that matches no class that ran gives exit code 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit`, both every test `gradle test` runs (MetaStore2 has no separate integration tests); `it` selects nothing and ends with exit code 2. |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json` (e.g. `run-3`). |
| `LOG_LEVEL` | `DEBUG` | Level of the `edu.kit.datamanager` loggers (MetaStore2, `repo-core`, `service-base`). Upstream's test configuration uses `TRACE`: 6.4 times more application records on the selection. `INFO` gives about a third of the `DEBUG` records (section 7, V10). |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines. `false` drops the MockMvc `print()` output, most of `harness-logs.jsonl`. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | empty | Extra JVM options of the test JVM. An `-Xmx…` here replaces upstream's `maxHeapSize = 8192m`. |

metastore2-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | unset | Unset: as upstream, the root logger is at `DEBUG` until the first Spring Boot context starts and `OFF` afterwards (SCHEMA.md §10, decision 3). Set (e.g. `OFF`, `INFO`): that root level for the whole run. |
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
python3 log-record-standard/tools/validate.py metastore2-test-extraction/log-extraction/output/run --extension metastore2-test-extraction/log-extraction/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks; it takes about 13 seconds on the representative
selection. Expect one `timestamp_order` warning per run whose selection contains a Spring test: the
first log event is stamped by Logback just before the recorder starts (SCHEMA.md §11). Runs that end
before the test JVM starts (exit 2 for a bad variable, exit 3) have empty files, which the validator
rejects.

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
| `session.id` | One batch per test execution (one method with its `@Before` / `@After`), one per test class (class set-up including the Spring context start-up, between tests), one for the JVM (start-up, discovery) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.key` | The same test across runs |
| `origin.category` | `app` for MetaStore2's own statements, `app_library` for `repo-core`, `service-base` and Spring |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for concatenated messages contains data (SCHEMA.md §8). In the
selection, 142 code locations produce 271 distinct `statement_id` values. Filter on
`session.attribution = "test_thread"` to drop the monitoring scheduler's timing-dependent records.

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ ./gradlew --offline --no-daemon -I /opt/logextract/logextract.init.gradle test
               │        -x compileJava -x processResources -x classes -x compileTestJava …
               │        -x generateGitProperties -x bootBuildInfo -x jacocoTestReport
               │      init script: useJUnitPlatform() + junit-vintage-engine, logextract.jar on the test classpath,
               │      test filter from TEST_CLASSES, JaCoCo off, ignoreFailures, never up to date,
               │      jvmArgs -javaagent:logextract.jar -Dlogback.configurationFile=… -Dlogging.config=…
               │              -Dlogging.level.edu.kit.datamanager=LOG_LEVEL (+ upstream's Mockito agent, 8 GB heap)
               │
               │   one test JVM (Gradle test worker; JUnit Platform, Vintage engine, sequential); inside it:
               │     LogExtractListener  (JUnit Platform listener, ServiceLoader) → lifecycle records, current session
               │     Junit4PhaseAgent    (Java agent, advice on FrameworkMethod)  → phase_started for JUnit 4 tests
               │     JsonlAppender       (Logback appender; Spring Boot reloads logback-extract.xml) → log records
               │     ConsoleCapture      (tees System.out / err)                  → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → app-logs.jsonl or harness-logs.jsonl (appended, flushed per line)
               ├─ copies build/test-results/test to raw/test-results
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes the `test`
  task, so nothing is compiled or downloaded. Gradle's start-up and the JVM take about 8 seconds of
  a run (a 17-test plain unit class runs in 9 s).
- Source layout: [extractor/](extractor) (Java, 10 classes, ByteBuddy shaded), [docker/](docker)
  (`run-tests.sh`, `logback-extract.xml`, `logextract.init.gradle`, `classpaths.init.gradle`),
  [schema/](schema), [scripts/](scripts) (`sample-classes.txt`, `run-repeated.sh`,
  `run-isolated.sh`), [analysis/](analysis) (`determinism.py`, `isolation.py`, taken over from the
  javarosa harness for Phase 6), [Dockerfile](Dockerfile),
  [Dockerfile.dockerignore](Dockerfile.dockerignore).

**Checked on…** (PROCEDURE.md Phase 3, on image `sha256:6e4f7ace8091…`, commit `7c8dec288`, on
2026-12-01; run outputs in `log-extraction/output/sample` and `log-extraction/output/checks`).
V1: the final Dockerfile builds with `--no-cache` in 202 s and the warm-up passes (later harness
changes rebuild in about 40 s). V2/V3: the representative selection ran twice, exit 0 both times, 130
tests (129 passed, 1 `@Ignore` skipped), 5,037 and 5,038 application and 24,493 harness records,
`run.json` `complete: true`, `validate.py` reporting `OK` with one `timestamp_order` warning each
(SCHEMA.md §11); every other completed run of this section also validates `OK`. V4:
`analysis/determinism.py` on the two runs: same 130 tests, outcomes and execution order; all 78
application sessions present in both; record counts and template sequences identical in 77 of 78
sessions; the one difference is a single `MetaStoreMonitoringService` record of the monitoring
scheduler in `ActuatorPrometheusTest` (timing, `concurrent`; SCHEMA.md §11); message texts equal
after masking numbers (object hashes) in all but that session. V5: `app-logs.jsonl` holds 2,321
`app` and 2,716 `app_library` records (`repo-core`, `service-base`, Spring Boot), all
`code_source`; no test class appears as a caller in it; nothing `unknown`; `harness-logs.jsonl`
holds 23,252 `test_library` records (MockMvc `print()` and Spring Test logging), 687 `test` and 554
lifecycle records. Found on the way: JUnit 4 and Hamcrest reach the production classpath through
`json-simple` and are excluded by rule (SCHEMA.md §5). V6: the 5,101 Logback lines in
`raw/console.log` equal the 5,101 log records of both files; 20 sampled messages were all found.
V7: throw-away JUnit 4 probe classes (not left in the repository) with every hook logging, a
failing test, a failing `@Before`, a failing `@BeforeClass`, an `@Ignore`d test, an assumption
failure, a `Parameterized` test, an `Enclosed` nested class, a second thread, and a Spring Boot
test with MockMvc: every record in the expected scope / phase / attribution (Spring context
start-up in the class's `before_all`, the second thread `concurrent`, the assumption `ABORTED`,
the failing `@BeforeClass` a FAILED container), exit 1, `validate.py` `OK`. V8: the plain upstream
`./gradlew test --tests …` (JUnit 4 runner, JaCoCo, no extractor) in the same image gives the same
130 test cases with the same outcomes as the harness. V9: `AclEntryTest#testHashCode` exit 0
(1 test); `AclEntryTest,NoSuchClassTest` exit 2 with `ext.unmatched_selection:
["NoSuchClassTest"]`; `TEST_SCOPE=bogus` and `TEST_SCOPE=it` exit 2; `TEST_SCOPE=unit` was not run
(it is the whole suite, as `all`). V10 (on `JsonUtilsTest,MetadataControllerFilterTest`, 54
tests): `LOG_LEVEL=INFO` 462 instead of 1,483 application records; `CAPTURE_CONSOLE=false` no
`stdout` / `stderr` records (2,207 fewer); `MAX_STACK_DEPTH=3` gives `frames_omitted` of 66–74 on
logged exceptions; `RUN_ID` appears in every record and `RUN_LABEL` in `run.json`; a second run into
the same directory replaced all files. V11: the selection with `--network none` exits 1 with 31
failed tests, all of them network fetches (`JsonUtilsTest` 15, `MetadataControllerFilterTest` 11,
`DownloadUtilTest` 2, `ElasticIndexerRunnerTest` 2, `OaiPmhControllerTest` 1; SCHEMA.md §11);
`RUNTIME_OPTS=-Xmx8m` exits 3 with `complete: false`. Found on the way and fixed: upstream's
`build.gradle` configures `maxHeapSize` and JaCoCo after the init script, so both are now applied
after project evaluation. V12: `git status` lists nothing outside `log-extraction/`. V13: the
schema is registered as `log-record-standard/extensions/metastore2.schema.json` and the validator
finds it without `--extension`. **The whole suite was not run** (section 2).

## 8. Differences from gradle test

Everything below happens inside the image only; no file of the repository is changed.
[SCHEMA.md §10](SCHEMA.md#10-decisions) gives the reasons in detail.

| `./gradlew test` in the repository | In the harness |
|---|---|
| Gradle's JUnit 4 runner | JUnit Platform with `junit-vintage-engine` (version from Spring Boot's dependency management; same JUnit 4 runners, same test cases and outcomes, V8) |
| No hook between `@Before`, the test and `@After` | `logextract.jar` as Java agent marks the `@Test` method's boundaries (`PHASE_AGENT`) |
| JaCoCo agent on the test JVM | Off |
| `generateGitProperties`, `bootBuildInfo`, `jacocoTestReport` run with the tests | Skipped (`.git` is not in the image; nothing in the tests reads them) |
| No Logback file: Logback's default (root `DEBUG`) until the first Spring context, then Spring Boot's default with `root OFF`, `edu.kit.datamanager TRACE` | [docker/logback-extract.xml](docker/logback-extract.xml): Spring Boot's console appender plus the JSONL appender; the same root behaviour; `edu.kit.datamanager` at `LOG_LEVEL` (`DEBUG`) |
| Test output shown (`showStandardStreams = true`) | The same, also in `raw/console.log` |
| Failing tests fail the build | `ignoreFailures`; the harness exit code says whether tests failed |
| Test JVM: Mockito agent, `--add-opens`, `-Xmx8192m` | The same, plus `RUNTIME_OPTS` (an `-Xmx` there replaces the 8 GB) |
| JDK 21 and 23 (CI matrix) | JDK 23 |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. A class whose tests are all commented out (`OAIPMHBuilderTest`, `MetastoreOAIPMHRepositoryTest`) also ends up here. |
| Exit 1, many JSON tests fail with `Error downloading resource from 'https://json-schema.org/…'` | No network in the container (`--network none`, proxy, DNS). The tests need json-schema.org, httpbin.org and example.org. |
| Exit 3, `gradle_exit_code` ≠ 0 in `run.json` `ext.phases` | Gradle failed or the test JVM crashed; see `raw/console.log`. The test JVM may use up to 8 GB heap (upstream setting): give Docker enough memory, or cap it with `RUNTIME_OPTS=-Xmx2g`. |
| Very large `harness-logs.jsonl` | The controller tests print every MockMvc request and response (`.andDo(print())`): 23,126 console lines on the selection. `CAPTURE_CONSOLE=false` drops them (and every other console line). |
| A plain unit class logs Spring / library `DEBUG` lines when run alone, but not in a larger selection | Upstream's root level switches to `OFF` when the first Spring context starts (SCHEMA.md §11). Set `LOGEXTRACT_ROOT_LEVEL=OFF` for the same levels in every run. |
| A class's tests are missing and its container is `FAILED` | Its `@BeforeClass` failed; the Vintage engine does not report the tests (SCHEMA.md §11). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output. Usually a network problem (Gradle downloads the Vintage engine; `JsonUtilsTest` fetches json-schema.org). |
