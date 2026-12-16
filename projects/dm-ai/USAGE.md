# dm-ai test-log extraction: usage

This harness runs the tests of **dm.ai's `dmtools-core` module** (DMTools: integrations with Jira,
Confluence, Xray, GitHub, GitLab, Azure DevOps, Teams, Figma and AI providers, a JavaScript job
runner on GraalVM, an MCP command-line handler, knowledge-base agents and report generators; the
core library of a multi-project Gradle build) in a self-contained Docker image and writes every log
line produced during the run as JSON lines. Only `dmtools-core` is captured: the other two Gradle
projects (`dmtools-mcp-annotations`, `dmtools-annotation-processor`) have no tests.

The output files are described in the [standard](../../log-record-standard/docs/output-files.md)
and in [README.md](README.md#files); what the dm-ai extension adds, the routing rules and the
session mapping are in [SCHEMA.md](SCHEMA.md).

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

From the repository root, with Docker (BuildKit) running:

```bash
tools/build.sh dm-ai
```

`tools/build.sh` checks out the pinned upstream commit ([upstream.env](upstream.env)) when needed,
passes it to the build as the `upstream` context and as `GIT_COMMIT` (copied into `run.json`
`git_commit`). The build downloads the Gradle distribution and every dependency, compiles
`dmtools-core`'s main and test classes (and the two projects it needs), records which jars are
application libraries, builds the extractor jar and ends with a short warm-up test run (three small
classes, one JUnit 4, two Jupiter), which must pass. Upstream files are copied in a layer of their
own, so later builds reuse the compiled layers as long as the upstream checkout does not change.
`project_version` comes from upstream's `gradle.properties`.

The image contains JDK 17 (Temurin), git with an identity configured, the Gradle distribution and
Gradle's dependency cache, the compiled project in `/dm.ai`, and the extraction tooling in
`/opt/logextract`. The build needs network access; runs do not: Gradle runs offline.

## 2. Run tests

Commands are run from the repository root. Output goes to the directory mounted on `/output`;
existing output files there are replaced. `data/` is git-ignored.

Selected classes (comma- or space-separated simple or fully-qualified names; **recommended**):

```bash
docker run --rm -v "$PWD/data/dm-ai/output/run:/output" -e TEST_CLASSES="KBOrchestratorTest,RetryUtilTest" dm-ai-test-logs
```

One method (`Class#method`) or a Gradle test-filter pattern:

```bash
docker run --rm -v "$PWD/data/dm-ai/output/run:/output" -e TEST_CLASSES="ChangelogTest#testGetErrorMessages" dm-ai-test-logs
```

```bash
docker run --rm -v "$PWD/data/dm-ai/output/run:/output" -e TEST_CLASSES="com.github.istin.dmtools.common.kb.*" dm-ai-test-logs
```

The representative selection used to verify the harness,
[scripts/sample-classes.txt](scripts/sample-classes.txt) (one class per line, one comment line per
group saying which kind of test it covers):

```bash
docker run --rm -v "$PWD/data/dm-ai/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' projects/dm-ai/scripts/sample-classes.txt | paste -sd, -)" dm-ai-test-logs
```

Whole suite (empty `TEST_CLASSES`): every class `gradle :dmtools-core:test` runs. Its size, its
cost and whether it was run are in [README.md](README.md#results-of-the-reference-runs) and
[DETERMINISM.md](DETERMINISM.md#5-estimate-for-the-whole-suite). With the default log levels, the
first test that creates an `McpCliHandler` switches Log4j 2 off for the rest of the JVM
([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)); set `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` to keep
logging on (section 3).

```bash
docker run --rm -v "$PWD/data/dm-ai/output/run:/output" dm-ai-test-logs
```

A simple class name matches every test class with that simple name; use the fully-qualified name
to pick one.

[tools/run.sh](../../tools/run.sh) and [tools/run-repeated.sh](../../tools/run-repeated.sh) run the
image as [run.env](run.env) specifies (default selection, Docker arguments, validator command);
their options are in their headers. `tools/run-repeated.sh` runs a series for the determinism study.

## 3. Environment variables

Standard variables (same names and meanings in every harness,
[standard](../../log-record-standard/docs/harness-interface.md#environment-variables)):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run: simple or fully-qualified class names, `Class#method`, Gradle test-filter patterns (`*`); comma- or space-separated. Empty = whole suite within `TEST_SCOPE`. A name that matches no class that ran gives exit code 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit`, both every test of `gradle :dmtools-core:test` (upstream's CI suite); `it` ends with exit code 2: the `integrationTest` source set needs live services and credentials and is not run ([SCHEMA.md, decision 1](SCHEMA.md#7-decisions)). |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json` (e.g. `run-3`). |
| `LOG_LEVEL` | `DEBUG` | Level of the `com.github.istin` loggers (`dmtools-core`). `DEBUG` is also upstream's level; `INFO` drops the debug lines. |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines. `false` drops `RetryUtil`'s stack traces, Truffle's warnings and the tests' own printing. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | empty | Extra JVM options of the test JVM, added after upstream's (`-Xmx1536m`…), so an `-Xmx…` here wins. |

dm-ai-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_PRESERVE_LOG_LEVELS` | `false` | `false`: as upstream, the first `McpCliHandler` a test creates switches every Log4j 2 logger to `OFF` for the rest of the JVM. `true`: the harness Log4j 2 file is passed under a path containing `debug`, which the handler treats like the CLI's `--debug` flag, so levels stay as configured. `true` makes some `McpCliHandlerTest` tests fail ([SCHEMA.md, decision 4](SCHEMA.md#7-decisions)). |
| `LOGEXTRACT_ROOT_LEVEL` | `DEBUG` | Level of the Log4j 2 root logger (libraries); `DEBUG` as upstream's `log4j2.xml`. |
| `PHASE_AGENT` | `true` | Load the extractor as a Java agent that marks the `test_body` / `after_each` boundaries of JUnit 4 tests. `false`: each JUnit 4 test is recorded entirely in `test_body`. Jupiter tests always get the boundaries. |
| `GRADLE_OFFLINE` | `true` | Run Gradle with `--offline`; the image already holds every dependency. |

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All selected tests passed (skipped tests do not count as failures). | `true` |
| `1` | At least one test or test class failed. The logs are complete. | `true` |
| `2` | Bad variable, `TEST_SCOPE=it`, or no test ran (e.g. a `TEST_CLASSES` name matched nothing: see `run.json` `ext.unmatched_selection`). | `true` |
| `3` | Harness error (Gradle / JVM failure, unreadable output, output directory not writable): output is incomplete. | `false` |

## 5. Validate the output

The standard's validator checks the schema and every invariant (sequence numbers, session tree,
lifecycle bracketing, `statement_id`, `run.json` counts). From the repository root (the tools
folder is a uv project, which installs the validator's dependencies itself):

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/dm-ai/output/run --extension projects/dm-ai/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks. A `timestamp_order` warning can appear when a worker
thread and the test thread log within microseconds of each other
([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)); it is the only accepted warning. Runs that end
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
| `origin.category` | `app` for `dmtools-core`'s own statements, `app_library` for libraries (in practice Truffle's console warnings) |
| `record_type` | `log` for Log4j 2 / SLF4J statements, `stderr` / `stdout` for printed lines (`RetryUtil` stack traces, Truffle) |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for concatenated messages contains data
([SCHEMA.md, section 5](SCHEMA.md#5-ext-fields-of-records)). Filter on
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
               │     Log4j2JsonlAppender (Log4j 2 plugin LogExtractJsonl; SLF4J via log4j-slf4j2-impl) → log records
               │     ConsoleCapture      (tees System.out / err)                 → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → app-logs.jsonl or harness-logs.jsonl (appended, flushed per line)
               ├─ copies dmtools-core/build/test-results/test to raw/test-results
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes the `test`
  task, so nothing is compiled or downloaded.
- Source layout: [extractor/](extractor) (Java, ByteBuddy shaded; Log4j 2 plugin index generated at
  build time), [docker/](docker) (`run-tests.sh`, `log4j2-extract.xml`, `logextract.init.gradle`,
  `classpaths.init.gradle`), [schema/](schema), [scripts/](scripts) (`sample-classes.txt`),
  [analysis/](analysis) (`determinism.py`, `isolation.py`, for the
  [determinism study](../../PROCEDURE.md#step-8-run-repeatedly-and-analyse)),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

## 8. Differences from upstream's test command

Everything below happens inside the image only; no upstream file is changed.
[SCHEMA.md, decisions](SCHEMA.md#7-decisions) gives the reasons.

| `./gradlew :dmtools-core:test -x integrationTest` in the repository | In the harness |
|---|---|
| JUnit Platform, Jupiter and Vintage engines | The same; plus the listener, Jupiter extension auto-detection (`PhaseExtension`) and `logextract.jar` as Java agent for JUnit 4 phases (`PHASE_AGENT`) |
| JaCoCo agent on the test JVM, `jacocoTestReport` after the tests | Off |
| `dmtools-core/src/main/resources/log4j2.xml`: console, root `DEBUG` | [docker/log4j2-extract.xml](docker/log4j2-extract.xml): the same console appender and levels, plus the JSONL appender; `LOG_LEVEL` / `LOGEXTRACT_ROOT_LEVEL` |
| `McpCliHandler` switches every logger `OFF` for the rest of the JVM | The same by default; kept on with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` |
| Failing tests fail the build | `ignoreFailures`; the harness exit code says whether tests failed |
| Test JVM: `-Djava.awt.headless=true -Dnet.bytebuddy.experimental=true -Xmx1536m` | The same, plus `RUNTIME_OPTS` (an `-Xmx` there wins) |
| `*CliJarSmokeTest` excluded | The same |
| JDK 17 (CI), with a git identity configured, in a full git checkout | JDK 17, git with an identity configured in the image; no `.git` directory |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. |
| Exit 2 with `TEST_SCOPE=it` | The integration tests are not run by the harness (they need live services and credentials). |
| JUnit 4 classes (and Jupiter classes late in package order) have no application `log` records although they log when run alone | An earlier test created an `McpCliHandler`, which switched every Log4j 2 logger to `OFF` ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)). Upstream behaves the same. Use `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` to keep logging on. |
| Exit 3, `gradle_exit_code` ≠ 0 in `run.json` `ext.phases` | Gradle failed or the test JVM crashed; see `raw/console.log`. The test JVM uses up to 1.5 GB of heap (upstream's `-Xmx1536m`) plus GraalVM's memory; give Docker enough memory ([README.md, requirements](README.md#requirements-and-limitations)). |
| Many `stderr` records about "fallback runtime" / "optimized Truffle runtime" | GraalVM prints this warning for each new JavaScript context on a non-Graal JDK (upstream too). They are `app_library` records; filter on `origin.category = "app"`. |
| `timestamp_order` warning from the validator | Two threads logged within microseconds; order by `seq` ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output. |
| Exit 1 on the whole suite: `CliCommandExecutorTest` tests fail with "not a git repository" | The image has no `.git` ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)); upstream's CI runs in a checkout. |
| Exit 1: `McpCliHandlerTest` tests fail | `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` ([SCHEMA.md, decision 4](SCHEMA.md#7-decisions)); they pass with `false`. |
| Another test of the whole suite fails only in the container | Possible causes: a test that reaches a live service, or one that reads an environment variable upstream's CI sets (`GITHUB_TOKEN`). Compare with the plain upstream command in the same image (check V8 of [verification](../../procedure/verification.md#checks)). |
