# pf4j harness: usage

The image runs the tests of pf4j's `pf4j` module and writes the logs they produce as JSON lines in
the [log-record standard](../../log-record-standard/README.md) 1.0.0 format with the extension
`pf4j/1.0.0` ([SCHEMA.md](SCHEMA.md)). Results of runs are in [README.md](README.md) and
[DETERMINISM.md](DETERMINISM.md).

All commands below run from the **repository root**.

Contents:
[1 Build the image](#1-build-the-image) ·
[2 Run tests](#2-run-tests) ·
[3 Environment variables](#3-environment-variables) ·
[4 Exit codes](#4-exit-codes) ·
[5 Validate the output](#5-validate-the-output) ·
[6 Reading the logs](#6-reading-the-logs) ·
[7 How it works](#7-how-it-works) ·
[8 Differences from upstream's test command](#8-differences-from-upstreams-test-command) ·
[9 Troubleshooting](#9-troubleshooting)

## 1. Build the image

```bash
tools/build.sh pf4j
```

- **Requirements:** Docker with BuildKit (the default in current Docker Desktop and Docker Engine),
  and network access during the build, to download Maven dependencies. Running the image needs no
  network.
- **Commit:** `tools/build.sh` passes the pinned commit of [upstream.env](upstream.env) as the build
  argument `GIT_COMMIT`; `run.json` records it as `git_commit`.
- **Rebuilds are fast:** Maven's downloads are kept in a BuildKit cache.
- **Rebuild after every change:** the image holds the compiled code, so a change to the harness or
  to the pin shows up only after a rebuild.

What the image contains ([Dockerfile](Dockerfile)). The build stage (`maven:3.9.9-eclipse-temurin-17`)
packages the `pf4j` module with tests, JaCoCo, javadoc and source jars skipped, splits its
dependencies by classpath ([SCHEMA.md](SCHEMA.md#2-origin-rules)) and builds the capture jar from
[capture/](capture). The run stage is `eclipse-temurin:17-jdk` (a JDK, because some tests compile
sources at run time) with, under `/workspace`:

| Path | Content |
|---|---|
| `pf4j/target/classes`, `pf4j/target/test-classes` | pf4j's compiled main and test classes |
| `pf4j/target/pf4j.jar` | the packaged jar, which `MultiReleaseJarIT` inspects |
| `lib/app/`, `lib/test/`, `lib/harness/` | runtime dependencies; test-only dependencies and the JUnit Platform Launcher; the capture jar |
| `schema/log-record.schema.json` | the extension schema |
| `run-tests.sh` | the entrypoint |
| `build-info.env` | pf4j's version, recorded at build time |

The working directory is `/workspace/pf4j`, the module directory Surefire uses.

## 2. Run tests

Mount a host directory on `/output`; the files are written there.

Selected classes, through the variable:

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" -e TEST_CLASSES="DefaultPluginManagerTest,LoadPluginsTest" pf4j-test-logs
```

or as arguments, which take precedence over `TEST_CLASSES`:

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" pf4j-test-logs DefaultPluginManagerTest LoadPluginsTest
```

| Form | Example |
|---|---|
| Simple class name | `LoadPluginsTest` |
| Fully qualified class name | `org.pf4j.util.StringUtilsTest` |
| A single test method | `DirectedGraphTest#topologicalSort` |

Separate names with commas or spaces. A name that matches no test class, a simple name that matches
more than one class, or a method the class does not have, fails the run before any test starts
(exit code 2).

**Representative selection:** this harness has none (no `scripts/sample-classes.txt`); its
[run.env](run.env) runs the whole suite.

**Whole suite:**

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" pf4j-test-logs
```

This runs every class that `mvn verify` would run, chosen by Surefire's and Failsafe's default name
patterns. `-e TEST_SCOPE=unit` keeps only Surefire's patterns, `-e TEST_SCOPE=it` only Failsafe's.
The size of the suite is in [SURVEY.md](SURVEY.md#2-size-per-module); whether it was run, and what a
run produced, is in [README.md](README.md#results-of-the-reference-runs).

Example with every level captured, a fixed run id and a label:

```bash
docker run --rm -v "$PWD/data/pf4j/out/trace-run:/output" -e LOG_LEVEL=TRACE -e RUN_ID=trace-run -e RUN_LABEL=trace pf4j-test-logs
```

**Output.** The mounted directory receives `app-logs.jsonl`, `harness-logs.jsonl` and `run.json`
([standard: output files](../../log-record-standard/docs/output-files.md)).

- **Files are replaced on every run.** Use a separate directory per run to keep earlier results.
- **`run.json` marks a finished run.** It is deleted when a run starts (once the settings are
  valid) and written after both log files are closed. A run without `run.json`, or with
  `"complete": false`, is unusable.
- **No `raw/` directory:** the console output is not saved.
- **Linux hosts:** the container runs as root, so the files are owned by root. Run
  `sudo chown -R "$(id -u):$(id -g)" out` if needed.

The console shows progress and a summary; log records do not go to the console. Its format:

```
Run <run_id>: entire test suite
[CLASS] org.pf4j.DefaultPluginManagerTest
  [PASS] validateOK() (<ms> ms)
  ...
Tests: <found> found, <passed> passed, <failed> failed, <aborted> aborted, <skipped> skipped
Logs:  /output/app-logs.jsonl (<n> records)
       /output/harness-logs.jsonl (<n> records)
       /output/run.json (exit code <code>)
```

## 3. Environment variables

The standard variables ([standard: environment variables](../../log-record-standard/docs/harness-interface.md#environment-variables)),
with what they do here:

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty (whole suite) | Tests to run ([section 2](#2-run-tests)). Arguments to the container take precedence. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all`, `unit` (Surefire's patterns `Test*`, `*Test`, `*Tests`, `*TestCase`) or `it` (Failsafe's patterns `IT*`, `*IT`, `*ITCase`). |
| `OUTPUT_DIR` | `/output` | Where the three files are written. Existing files are replaced. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json`, e.g. `det-run-3`. |
| `LOG_LEVEL` | `DEBUG` | Lowest SLF4J level recorded: `TRACE`, `DEBUG`, `INFO`, `WARN` or `ERROR`. `DEBUG` is the level of upstream's `simplelogger.properties`; `TRACE` captures everything. |
| `CAPTURE_CONSOLE` | `true` | `false` stops recording `System.out` / `System.err` lines. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable and per cause; dropped frames are counted in `exception.frames_omitted`. With `0`, `stack_trace` is exactly `printStackTrace()`. |
| `RUNTIME_OPTS` | empty | Extra JVM options, e.g. `-Xmx1g`. |

pf4j-specific:

| Variable | Default | Meaning |
|---|---|---|
| `LOG_ECHO` | `false` | `true` also prints the captured `System.out` / `System.err` lines to the console. |
| `GIT_COMMIT` | build argument | Commit recorded in `run.json`. |
| `PROJECT_VERSION` | from the pom, at build time | Version recorded in `run.json`. |

`LOG_OUTPUT_DIR` and `JAVA_OPTS` of the pre-standard harness were renamed to `OUTPUT_DIR` and
`RUNTIME_OPTS`; the old names are ignored. An invalid value of `LOG_LEVEL`, `TEST_SCOPE`,
`CAPTURE_CONSOLE`, `MAX_STACK_DEPTH` or `LOG_ECHO` stops the run with exit code 2 before anything is
written.

## 4. Exit codes

| Code | Meaning | `run.json` |
|---|---|---|
| `0` | All selected tests passed; skipped tests do not count as failures. | `complete: true` |
| `1` | At least one test or test class failed. The logs are complete. | `complete: true` |
| `2` | Bad selection (unknown or ambiguous name, unknown method) or no tests found: no test ran, and the output holds only the process-level lifecycle records. An invalid setting also exits with 2, but before anything is written: the output directory keeps whatever it held. | `complete: true`; none for an invalid setting |
| `3` | Harness error: the JUnit launcher failed, a record could not be written, or the output directory is unusable. The output is incomplete. | `complete: false`, or missing |

Aborted tests (failed assumptions) do not change the exit code, as in Maven.

## 5. Validate the output

The standard's validator checks the schema and every invariant. From the repository root:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/pf4j/out --extension projects/pf4j/schema/log-record.schema.json
```

It prints `OK`, or the failed checks. No warning is expected: the capture code takes each record's
`timestamp` under the same lock that assigns its `seq`
([LogSink.java](capture/src/main/java/logextract/capture/LogSink.java)), so a `timestamp_order`
warning would mean that the system clock was set back during the run.

The harness also has its own validator, [validate_logs.py](validate_logs.py), which is the
`RUN_VALIDATE` command of [run.env](run.env). It runs the same checks with plain `python3` (the schema
checks need `jsonschema`; without it they are skipped and only the invariants are checked):

```bash
pip install jsonschema
```

```bash
python3 projects/pf4j/validate_logs.py data/pf4j/out
```

Beyond the standard validator, it checks:

- one process per run, with `process.module` `pf4j`;
- every `app` record in `app-logs.jsonl` comes from `classes` or `pf4j.jar`;
- every test (`session.key`) has at most one outcome (`test_finished` or `skipped`);
- `run.json` `tests_found` equals the number of outcomes recorded;
- `run.json` says `complete: true`.

It also prints how the records are distributed over origin categories, record types, session scopes
and attribution, and the number of distinct application statements. It finds the standard next to
the repository, or in `--standard DIR` / `$LOG_RECORD_STANDARD`.

## 6. Reading the logs

Every record carries its test context, so the files can be used directly; fields are described in
the standard ([record](../../log-record-standard/docs/record.md),
[sessions and lifecycle](../../log-record-standard/docs/sessions-and-lifecycle.md)). Both files
share one `run_id`, one process and one `seq` counter. These examples use `jq`.

Outcome of every test, to label application sessions:

```bash
jq -r 'select(.lifecycle.event == "test_finished") | [.session.id, .test.class, .test.method, .lifecycle.status] | @tsv' data/pf4j/out/harness-logs.jsonl
```

Number of application sessions, one per test execution that logged anything:

```bash
jq -s 'group_by(.session.id) | length' data/pf4j/out/app-logs.jsonl
```

Application logs of one test's body only, without set-up or tear-down:

```bash
jq -c 'select(.test.method == "unloadPlugin" and .session.phase == "test_body")' data/pf4j/out/app-logs.jsonl
```

Event-key sequence (`statement_id`) of every test session, keyed by the stable JUnit id:

```bash
jq -s -c 'group_by(.session.key)[] | {key: .[0].session.key, events: map(.statement_id)}' data/pf4j/out/app-logs.jsonl
```

Both files merged in emission order:

```bash
cat data/pf4j/out/app-logs.jsonl data/pf4j/out/harness-logs.jsonl | jq -s -c 'sort_by(.seq)[]' > data/pf4j/out/all.jsonl
```

**Application logs of failed tests:** take the `session.id` of the `test_finished` records whose
`lifecycle.status` is `FAILED` in `harness-logs.jsonl`, and select the records of `app-logs.jsonl`
with those ids. **Outcomes in a data frame:** load both files (for example with pandas
`read_json(..., lines=True)`), take `session.id` and `lifecycle.status` of the `test_finished`
records, and left-join them onto the application records by `session.id`; class- and process-scope
records get no status.

| Group by | Gives |
|---|---|
| `session.id` | One batch per test execution (the method with its `@BeforeEach` / `@AfterEach`), one per test class (class set-up, between tests), one for the process |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.key` | The same test across runs; `test.class_key` for the class |
| `session.phase` | What a test does (`test_body`) apart from its set-up and tear-down |
| `origin.category` | `app` for pf4j's own statements, `app_library` for its runtime libraries |
| `record_type` | `log` for SLF4J statements, `stdout` / `stderr` for printed lines |

Use `statement_id` as the event key and `message_template` / `message_arguments` as the parsing
ground truth; for statements whose template is built from values, `statement_id` can change with
the value ([SCHEMA.md](SCHEMA.md#8-known-gaps)). Restore order with `seq`, never `timestamp`.

## 7. How it works

```
docker run ─► /workspace/run-tests.sh (entrypoint)
               └─ exec java -cp test-classes:classes:lib/app/*:lib/test/*:lib/harness/*   (Surefire's order)
                        -Dpf4j.jar=… -Dlogcapture.{app,test,app.library,test.library}.paths=…
                        logextract.capture.junit.TestRunner [names]
                    one JVM, tests run sequentially:
                    TestRunner              resolves TEST_CLASSES / TEST_SCOPE, runs the JUnit Platform Launcher,
                                            writes process_started and plan_finished, then run.json; exit code
                    CaptureListener         JUnit listener → lifecycle records; keeps the active session (TestContext)
                    PhaseTrackingExtension  Jupiter extension, auto-detected → phase_started test_body / after_each
                    CaptureServiceProvider  SLF4J provider (CaptureLogger) → log records, template and arguments kept apart
                    StreamCapture           replaces System.out / System.err → stdout / stderr records, one per line
                    every record: caller from the stack → origin from the class's code location (CodeOrigin)
                                  → LogSink: one seq counter → app-logs.jsonl or harness-logs.jsonl
```

- **SLF4J provider.** It takes the place of `slf4j-simple`, which is left off the classpath, and
  turns every logger call into a record.
- **Origin.** Decided from the code location of the calling class
  ([SCHEMA.md](SCHEMA.md#2-origin-rules)).
- **stdout / stderr.** Lines are buffered per thread and attributed to the code that wrote the line's
  newline.
- **Test context.** The listener maintains the active session (process, container, test); the
  Jupiter extension marks the phases; `session.attribution` says whether a record came from the
  thread running the node.
- **No Maven at run time.** Everything is compiled and resolved when the image is built, so the
  container needs no network access.
- **`run.json`.** Written by the runner after the plan finishes and both log files are closed.

The code is in [capture/](capture), a small Maven project that is not part of the pf4j build.

## 8. Differences from upstream's test command

Upstream's command is `cd pf4j && mvn -B verify` (`.github/workflows/build.yml`). The reasons are in
[SCHEMA.md, Decisions](SCHEMA.md#7-decisions).

| Upstream | Harness |
|---|---|
| Surefire and Failsafe run the tests | The JUnit Platform Launcher, called by the capture code's runner; no Maven at run time |
| Two test JVMs (Surefire's fork, Failsafe's fork) | One JVM |
| Surefire's and Failsafe's default includes and class order | The same name patterns; class order from the Launcher's scan of `target/test-classes` |
| `slf4j-simple` with `simplelogger.properties` | The capture's SLF4J provider; `LOG_LEVEL` (default `DEBUG`) |
| Failsafe sets `pf4j.jar` | `run-tests.sh` sets `pf4j.jar` to the jar in the image |
| JaCoCo agent, javadoc and source jars, japicmp, Sonar analysis | None |
| Jupiter extension auto-detection off | On, for the phase extension |
| Maven's exit status | Exit code from the test outcomes ([section 4](#4-exit-codes)) |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| `failed to connect to the docker API` | Start Docker Desktop or the Docker daemon. |
| `unknown test class 'X'` | Check the spelling: the name must match a compiled class of `pf4j/src/test/java`. Rebuild the image if the class is new. |
| `'X' is ambiguous` | Use the fully qualified name. |
| `has no method 'y'` | The method after `#` must exist in the class or one of its superclasses. |
| Exit code 2 and the files of an earlier run | An invalid variable value: the run stopped before writing anything. The console names the variable. |
| Empty `app-logs.jsonl` | The selected tests exercise no pf4j code that logs at `LOG_LEVEL` or above. Try `LOG_LEVEL=TRACE` or other tests. |
| A line like `OpenJDK ... Sharing is only supported for boot loader classes` on the console | Written by the JVM when Mockito loads its agent; harmless, and not captured ([SCHEMA.md](SCHEMA.md#8-known-gaps)). |
| Code changes not reflected | Rebuild the image. |
