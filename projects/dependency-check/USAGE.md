# dependency-check test-log extraction: usage

A self-contained Docker image that holds OWASP dependency-check, its compiled tests and every
dependency. When the container starts it runs the test classes named in `TEST_CLASSES` (or the
whole suite when the variable is empty) and writes every log line produced during the run as JSON
lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **dependency-check application code** (the `utils`, `core`, `cli`, `ant` and `maven` modules) and the libraries it runs with (Lucene, H2, Jackson, HttpClient, open-vulnerability-clients…) |
| `harness-logs.jsonl` | Logs of **test classes**, **test tooling** (JUnit, Mockito, Surefire, Maven plugin testing harness…) and the JDK alone, plus **test lifecycle events** (start, phase, finish, status, duration, failure) |
| `run.json` | Run manifest: selection, versions, settings, test JVMs, counts, completeness, exit code |
| `raw/` | `console.log` (everything the container printed) and `surefire-reports/<module>/` |

The record format, the routing rules and the session model are described in
[SCHEMA.md](SCHEMA.md): the LogPath log-record standard 1.0.0
([log-record-standard/](../../log-record-standard)) with the `dependency-check/1.0.0` extension.

Contents:
[1 Build](#1-build-the-image) ·
[2 Run](#2-run-tests) ·
[3 Variables](#3-environment-variables) ·
[4 Exit codes](#4-exit-codes) ·
[5 Validate](#5-validate-the-output) ·
[6 Reading the logs](#6-reading-the-logs) ·
[7 How it works](#7-how-it-works) ·
[8 Troubleshooting](#8-troubleshooting)

## 1. Build the image

From the **repository root** (`log-extraction-projects/`):

```bash
tools/build.sh dependency-check
```

`GIT_COMMIT` is optional and only ends up in `run.json`. The build needs network access (Maven
Central, and the published suppression file that `core`'s build downloads). The first build takes
several minutes, mostly downloading dependencies; changes under `projects/dependency-check/` rebuild in about a
minute because the compiled project is in an earlier layer.

What the image contains (`maven:3.9.11-eclipse-temurin-25`, JDK 25 as dependency-check CI's
default):

- the dependency-check sources in `/workspace`, with `utils`, `core`, `cli`, `ant` and `maven`
  compiled (main and test classes) and installed into the local Maven repository (`/root/.m2`), so
  tests run with `mvn -o`; `archetype` (no tests) is left out
- `git` and Go 1.22 (for `GolangModAnalyzer`), with the Go module cache filled at build time and
  `GOPROXY=off`, so the Go analyzer never uses the network in a run; no `dotnet`, Ruby, Node package
  managers or other external analyzer tools (SCHEMA.md §10.6)
- `/opt/logextract/`: `logextract.jar`, `logback-extract.xml`, `run-tests.sh` (the entrypoint),
  `log-record.schema.json`, `app-modules.txt` / `app-classpath.txt` (origin rules), `lib/` (the
  Logback jars used by `SLF4J_PROVIDER_FIX`)

## 2. Run tests

Output goes to the directory mounted on `/output`; existing output files there are replaced.

Selected classes (comma- or space-separated simple or fully-qualified names; **recommended**):

```bash
docker run --rm -v "$PWD/data/dependency-check/out:/output" -e TEST_CLASSES="EngineTest,JarAnalyzerTest,AppTest" dependency-check-test-logs
```

One method, or a Surefire pattern:

```bash
docker run --rm -v "$PWD/data/dependency-check/out:/output" -e TEST_CLASSES="EngineTest#testScanFile" dependency-check-test-logs
```

```bash
docker run --rm -v "$PWD/data/dependency-check/out:/output" -e TEST_CLASSES="*AnalyzerTest" dependency-check-test-logs
```

The representative selection used to check the harness (31 classes from all five modules, 249
tests in 5 JVMs, about 20 seconds per run; the very first run on a fresh machine took about
80 seconds):

```bash
docker run --rm -v "$PWD/data/dependency-check/out:/output" -e TEST_CLASSES="$(grep -v '^#' projects/dependency-check/scripts/sample-classes.txt | paste -sd, -)" dependency-check-test-logs
```

Only some modules (`utils`, `core`, `cli`, `ant`, `maven`), with all or selected classes:

```bash
docker run --rm -v "$PWD/data/dependency-check/out:/output" -e TEST_MODULES="ant,maven" dependency-check-test-logs
```

Unit tests only (`mvn test`'s set: about 140 classes, 3,853 tests, 30–90 s), or integration tests
only (the `*IT` classes of `mvn verify`):

```bash
docker run --rm -v "$PWD/data/dependency-check/out:/output" -e TEST_SCOPE=unit dependency-check-test-logs
```

```bash
docker run --rm -v "$PWD/data/dependency-check/out:/output" -e TEST_SCOPE=it -e NVD_API_KEY=<your key> dependency-check-test-logs
```

Whole suite (empty `TEST_CLASSES`, `TEST_SCOPE=all`): about 140 unit-test classes and 22
integration-test classes. The unit part was run 5 times for the determinism study
([DETERMINISM.md](DETERMINISM.md)); the integration tests were **not run** as a whole (only
`CveDBIT` and `ant`'s `DependencyCheckTaskIT`). Many of them download vulnerability data and need an
NVD API key, so expect a long run and some failures without one. Run it only when needed:

```bash
docker run --rm -v "$PWD/data/dependency-check/out:/output" dependency-check-test-logs
```

A simple class name that exists in several modules runs in every module that has it; use the
fully-qualified name to pick one. Tests that contact Maven Central, NVD, OSS Index or npm need
network access, which containers have by default.

## 3. Environment variables

Standard variables (same names and meanings in every LogPath harness):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run: simple or fully-qualified class names, `Class#method`, Surefire patterns; comma- or space-separated. Empty = whole suite within `TEST_SCOPE`. A name that matches no class gives exit code 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` (unit + integration tests), `unit` (Surefire's default includes `Test*`, `*Test`, `*Tests`, `*TestCase`) or `it` (`IT*`, `*IT`, `*ITCase`, without `*MySqlIT`). |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json` (e.g. `run-3`). |
| `LOG_LEVEL` | `DEBUG` | Level of the `org.owasp.dependencycheck` loggers. |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | `-Xmx1g` | JVM options of the test JVMs. |

dependency-check-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `TEST_MODULES` | `utils,core,cli,ant,maven` | Comma-separated modules to run. Combines with `TEST_CLASSES` / `TEST_SCOPE`. |
| `SLF4J_PROVIDER_FIX` | `true` | Make the `ant` and `maven` test JVMs log through Logback (SCHEMA.md §10.2). `false` keeps their classpath as it is: their application logs are then lost. |
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Level of the root logger (third-party libraries). |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |
| `NVD_API_KEY` | empty | Passed to the tests as the `nvd.api.key` system property (used by integration tests that update the NVD data). |

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All selected tests passed (aborted / skipped tests do not count as failures). | `true` |
| `1` | At least one test or test class failed. The logs are complete. | `true` |
| `2` | Bad variable, or no test ran (e.g. a `TEST_CLASSES` name matched nothing: see `run.json` `ext.unmatched_selection`). The log files are empty. | `true` |
| `3` | Harness error (Maven / JVM failure, unreadable output, output dir not writable): output is incomplete. | `false` |

## 5. Validate the output

The LogPath standard ships a validator for the schema and every invariant (sequence numbers,
session tree, lifecycle bracketing, `statement_id`, `run.json` counts). From the `log-extraction-projects`
directory:

```bash
pip install jsonschema
```

```bash
python3 log-record-standard/tools/validate.py data/dependency-check/out --extension projects/dependency-check/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks. A `timestamp_order` warning is expected: the Engine's
analyzer threads make wall-clock time go backwards in `seq` order. A run with exit code 2 fails the
`files` check (no records), as expected.

## 6. Reading the logs

`seq` is shared by both files of a JVM, so the exact emission order is
`(process.started_at, seq)` after merging. Some `jq` recipes (run inside the output directory):

```bash
# Outcome of every test: session id, JUnit key, status, duration
jq -c 'select(.lifecycle.event=="test_finished") | {id:.session.id, key:.session.key, status:.lifecycle.status, ms:.lifecycle.duration_ms}' harness-logs.jsonl
```

```bash
# Application log lines per test session (count, session id)
jq -r 'select(.session.scope=="test") | .session.id' app-logs.jsonl | sort | uniq -c
```

```bash
# Event-key sequence of each test session, for sequence-based anomaly detection (test thread only)
jq -r 'select(.session.scope=="test" and .session.attribution=="test_thread") | [.session.key, .seq, .ext.location_id, .level, .message] | @tsv' app-logs.jsonl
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
sequence per test:

```python
import pandas as pd
app = pd.read_json("app-logs.jsonl", lines=True)
har = pd.read_json("harness-logs.jsonl", lines=True)
sid = lambda df: df["session"].str["id"]
done = har[har["lifecycle"].str["event"] == "test_finished"]
outcome = pd.DataFrame({"session_id": sid(done), "status": done["lifecycle"].str["status"]})
app["session_id"] = sid(app)
app["started"] = app["process"].str["started_at"]
labelled = app.merge(outcome, on="session_id", how="left")   # status is NaN for class / process-scope lines
sessions = (labelled.sort_values(["started", "seq"])
            .groupby("session_id")["ext"].apply(lambda e: [x["location_id"] for x in e]))
```

Grouping choices:

| Group by | Gives |
|---|---|
| `session.id` | One batch per test execution (with its `@BeforeEach` / `@AfterEach`), one per test class (class set-up, between tests), one per JVM (start-up and shutdown) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `process.id` | One batch per Maven module |
| `session.key` | The same test across runs |
| `session.id` + `session.attribution == "test_thread"` | Only what the test's own thread emitted (strict causality; drops analyzer-pool and GC-finalizer lines) |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for concatenated messages contains data (SCHEMA.md §8).

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ invocation 1 (utils, core, cli):
               │    mvn -o -fae -pl <modules> dependency:properties surefire:test -Dtest=<selection>
               │      -Dmaven.test.additionalClasspath=logextract.jar
               │      -Druntime.extra.jvm.args="… -Dlogback.configurationFile=logback-extract.xml
               │                                -Djunit.jupiter.extensions.autodetection.enabled=true"
               ├─ invocation 2 (ant, maven): same, plus Logback on the classpath and -Dslf4j.provider=…Logback
               │
               │   one test JVM per module, one after another; inside each:
               │     LogExtractListener   (JUnit Platform listener)  → lifecycle records, current session
               │     PhaseExtension       (Jupiter extension)        → phase_started records
               │     JsonlAppender        (Logback appender)         → log records
               │     ConsoleCapture       (tees System.out / err)    → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → app-logs.jsonl or harness-logs.jsonl (appended, flushed per line)
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `dependency:properties surefire:test`, so nothing is compiled or downloaded.
- The image build ends with a warm-up run (online, one class per module) so that Surefire's JUnit
  Platform provider is in the image; its leftovers are deleted.
- Source layout: [extractor/](extractor) (Java, 10 classes), [docker/](docker) (`run-tests.sh`,
  `logback-extract.xml`), [schema/](schema), [scripts/sample-classes.txt](scripts/sample-classes.txt),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

Checked on the representative selection, run twice: exit 0, 5 JVMs, 249 tests (246 passed, 3
`AssemblyAnalyzerTest` tests aborted because `dotnet` is not installed), 2,343 application and 1,087
harness records each time, `validate.py` reporting `OK`. 202 of 208 test sessions had identical
application-log sequences in both runs; all of them did when restricted to
`attribution = "test_thread"` (SCHEMA.md §11). Also checked: `TEST_MODULES=ant,maven` (37 tests
including `ant`'s integration test, exit 0), an unknown class name and an invalid `TEST_SCOPE`
(exit 2).

## 8. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. Check `TEST_MODULES` if you restricted the modules. |
| Exit 3, `maven_exit_code` ≠ 0 in `run.json` `ext.phases` | A test JVM crashed or Maven failed; see `raw/console.log` and `raw/surefire-reports/<module>/*.dumpstream`. Raise memory with `RUNTIME_OPTS=-Xmx2g` (and the Docker memory limit). |
| `AssemblyAnalyzerTest` reported `ABORTED` | Expected: it needs `dotnet`, which the image does not contain. |
| Network tests fail or abort | The container has no network (`--network none`, proxy), or the remote service is down / rate-limited. Integration tests that update NVD data need `NVD_API_KEY`. |
| No application records for `ant` / `maven` | `SLF4J_PROVIDER_FIX=false`, or `LOG_LEVEL` set above `DEBUG`. |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
