# signservice test-log extraction: usage

A self-contained Docker image that holds Sweden Connect SignService, its compiled tests and every
dependency. When the container starts it runs the test classes named in `TEST_CLASSES` (or the
whole suite of the seven modules in scope when the variable is empty) and writes every log line
produced during the run as JSON lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **signservice application code** (`core`, `authn/saml`, `protocol/dss-ext11`, `signhandler`, `keycert/base`, `keycert/simple`, `engine`, and the `authn-base` / `audit-base` modules they use) and the libraries it runs with (OpenSAML, credentials-support, algorithm-registry, ca-engine, signservice-commons, PDFBox, Santuario…) |
| `harness-logs.jsonl` | Logs of **test classes**, **test tooling** (JUnit, Mockito, Surefire, Spring Test…) and the JDK alone, plus **test lifecycle events** (start, phase, finish, status, duration, failure) |
| `run.json` | Run manifest: selection, versions, settings, test JVMs, counts, completeness, exit code |
| `raw/` | `console.log` (everything the container printed) and `surefire-reports/<module dir>/` |

The record format, the routing rules and the session model are described in
[SCHEMA.md](SCHEMA.md): the LogPath log-record standard 1.0.0
([log-record-standard/](../../log-record-standard)) with the `signservice/1.0.0` extension. The
modules in scope are the selected and optional modules of [MODULES.md](MODULES.md).

Contents:
[1 Build](#1-build-the-image) ·
[2 Run](#2-run-tests) ·
[3 Variables](#3-environment-variables) ·
[4 Exit codes](#4-exit-codes) ·
[5 Validate](#5-validate-the-output) ·
[6 Reading the logs](#6-reading-the-logs) ·
[7 How it works](#7-how-it-works) ·
[8 Differences from upstream](#8-differences-from-upstreams-test-command) ·
[9 Troubleshooting](#9-troubleshooting)

## 1. Build the image

From the **repository root** (`log-extraction-projects/`):

```bash
tools/build.sh signservice
```

`GIT_COMMIT` is optional and only ends up in `run.json`. The build needs network access (Maven
Central and the Shibboleth repository for OpenSAML). A build from scratch took 108 s on a 6-CPU
Docker Desktop VM (base image already pulled), most of it downloading dependencies and compiling;
changes under `projects/signservice/` rebuild in about 10 s because the compiled project is in an earlier
layer. The image is about 1.0 GB.

What the image contains (`maven:3.9.11-eclipse-temurin-17`, JDK 17 as signservice's CI):

- the signservice sources in `/workspace`, with the seven modules in scope and the modules they
  depend on compiled (main and test classes) and installed into the local Maven repository
  (`/root/.m2`), so tests run with `mvn -o`
- `/opt/logextract/`: `logextract.jar`, `logback-extract.xml`, `run-tests.sh` (the entrypoint),
  `log-record.schema.json`, `app-modules.txt` / `app-classpath.txt` (origin rules), `lib/` (the
  Logback 1.5.18 jars that replace slf4j-simple, SCHEMA.md §10.2)

## 2. Run tests

Output goes to the directory mounted on `/output`; existing output files there are replaced.

Selected classes (comma- or space-separated simple or fully-qualified names):

```bash
docker run --rm -v "$PWD/data/signservice/out:/output" -e TEST_CLASSES="DefaultSignServiceEngineTest,DssProtocolHandlerTest" signservice-test-logs
```

One method, or a Surefire pattern:

```bash
docker run --rm -v "$PWD/data/signservice/out:/output" -e TEST_CLASSES="DssProtocolHandlerTest#testDecodeRequest" signservice-test-logs
```

```bash
docker run --rm -v "$PWD/data/signservice/out:/output" -e TEST_CLASSES="*TBSDataProcessorTest" signservice-test-logs
```

The representative selection used to check the harness (19 classes from all seven modules, 231
tests in 7 JVMs, about 20 seconds per run):

```bash
docker run --rm -v "$PWD/data/signservice/out:/output" -e TEST_CLASSES="$(grep -v '^\s*#' projects/signservice/scripts/sample-classes.txt | grep -v '^\s*$' | paste -sd, -)" signservice-test-logs
```

Only some modules (`core`, `authn/saml`, `protocol/dss-ext11`, `signhandler`, `keycert/base`,
`keycert/simple`, `engine`), with all or selected classes:

```bash
docker run --rm -v "$PWD/data/signservice/out:/output" -e TEST_MODULES="engine" signservice-test-logs
```

Whole suite (empty `TEST_CLASSES`): every class `mvn verify` runs in the seven modules, 96 test
classes with 468 tests (core 45 / 117, authn/saml 8 / 108, protocol/dss-ext11 10 / 71, signhandler
13 / 47, keycert/base 8 / 47, keycert/simple 7 / 34, engine 5 / 44). It **has been run through
the harness** (the runs of DETERMINISM.md): 24–26 s and 4,010 records (1,485 application, 2,525
harness; 7.7 MB of JSON lines, 11 MB with `raw/`) per run at `LOG_LEVEL=DEBUG`, all 468 tests passing. One test,
`SamlAuthenticationHandlerFactoryTest#testSeveralMetadataProviders`, downloads SAML metadata from
`eid.svelegtest.se`; add `--network none` to keep runs independent of that server (the test
still passes, SCHEMA.md §11):

```bash
docker run --rm -v "$PWD/data/signservice/out:/output" signservice-test-logs
```

```bash
docker run --rm --network none -v "$PWD/data/signservice/out:/output" signservice-test-logs
```

A simple class name that exists in several modules runs in every module that has it; use the
fully-qualified name to pick one.

## 3. Environment variables

Standard variables (same names and meanings in every LogPath harness):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run: simple or fully-qualified class names, `Class#method`, Surefire patterns; comma- or space-separated. Empty = whole suite within `TEST_SCOPE`. A name that matches no class gives exit code 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit`, both Surefire's default includes as in `mvn verify` (signservice has only unit tests); `it` (`IT*`, `*IT`, `*ITCase`) selects nothing and ends with exit code 2. |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json` (e.g. `run-3`). |
| `LOG_LEVEL` | `DEBUG` | Level of the `se.swedenconnect.signservice` loggers. Upstream's test configuration uses `TRACE` (SCHEMA.md §10.3). |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | `-Xmx1g` | JVM options of the test JVMs. |

signservice-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `TEST_MODULES` | all seven | Comma-separated module directories to run (`core,authn/saml,protocol/dss-ext11,signhandler,keycert/base,keycert/simple,engine`). Combines with `TEST_CLASSES` / `TEST_SCOPE`. An unknown module gives exit code 2. |
| `LOGEXTRACT_ROOT_LEVEL` | each module's own | Level of the root logger (third-party libraries). Unset: the module's `simplelogger.properties` level, `INFO` (`DEBUG` in `keycert/base` and `keycert/simple`). |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All selected tests passed (aborted / skipped tests do not count as failures). | `true` |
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
python3 log-record-standard/tools/validate.py data/signservice/out --extension projects/signservice/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks. The extension is also registered as
`log-record-standard/extensions/signservice.schema.json`, so `--extension` can be left out. No
warning is expected: signservice's tests log from one thread only, so the `timestamp_order` warning
does not occur. A run in which no test process started (exit 2 for a bad variable or an empty
selection, exit 3 for a JVM that cannot start) fails the `files` check (`no records`), as expected.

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
| `session.id` + `session.attribution == "test_thread"` | Only what the test's own thread emitted (in signservice that is every record) |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for ready-made messages contains data (SCHEMA.md §8).

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ mvn -o -fae -pl <modules> surefire:test [-Dtest=<selection>]
               │      -Dmaven.test.dependency.excludes=org.slf4j:slf4j-simple
               │      -Dmaven.test.additionalClasspath=logextract.jar,logback-classic.jar,logback-core.jar
               │      -DargLine="-Xmx1g -Dlogback.configurationFile=logback-extract.xml
               │                 -Dslf4j.provider=…LogbackServiceProvider -Dslf4j.internal.verbosity=WARN
               │                 -Djunit.jupiter.extensions.autodetection.enabled=true"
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
  `surefire:test`, so nothing is compiled or downloaded.
- The image build ends with a warm-up run (online, one class per module) so that Surefire's JUnit
  Platform provider is in the image; its output is deleted.
- Source layout: [extractor/](extractor) (Java, 10 classes, adapted from the dependency-check
  harness), [docker/](docker) (`run-tests.sh`, `logback-extract.xml`), [schema/](schema),
  [scripts/](scripts) (`sample-classes.txt`, `run-repeated.sh`, `run-isolated.sh`),
  [analysis/](analysis) (`determinism.py`, `isolation.py`), [Dockerfile](Dockerfile),
  [Dockerfile.dockerignore](Dockerfile.dockerignore).

**Checked on…** the representative selection (19 classes, 231 tests, 7 JVMs) with image
`sha256:b59735a36981…` (signservice commit `8b5d67a3`, 2026-12-02), JDK 17.0.17 on Docker Desktop
(6 CPUs, 4 GB). Every check ran on that image; the runs are kept in `output/sample/`,
`runs/v4-second/`, `runs/v7-probes/` and `runs/checks/<check>/`:

| # | Check | Result |
|---|---|---|
| V1 | Image builds from a clean state (`--no-cache`); warm-up (7 classes, 21 tests) passes | Pass: 108 s |
| V2 | Reference run into `output/sample/` | Pass: exit 0, 231 tests passed, 1,320 application and 1,316 harness records, `complete: true`, 21 s |
| V3 | Validator on every run with tests | `OK` on all 17 kept runs; no warnings. The 3 runs without a test process (V9 bad scope, V9 `it`, V11 crash) report `no records`, as expected, and are not kept |
| V4 | Second run (`runs/v4-second`), `analysis/determinism.py` | Pass: same 231 outcomes in the same order; application stream identical in all 180 sessions by record count, template sequence, `statement_id` and `location_id` sequences (messages identical after mask L2: UUIDs and timestamps); harness stream: same record counts in all 257 sessions, `location_id` sequences identical in all, one session (`PDFTBSDataProcessorTest#getTBSData`) with a different `statement_id` sequence (a test log of a CMS structure containing the signing time) |
| V5 | Routing (`stream` × `origin`) | Pass: app = `app` 1,007 + `app_library` 313 (incl. 2 JAXP `[Fatal Error]` lines on stderr from `signservice-commons`); harness = 983 lifecycle + 333 `test` (test classes' own SLF4J logs); no test class in `app-logs.jsonl`; no `unknown` / `unresolved` |
| V6 | Capture completeness | Pass: all 1,651 Logback lines of `raw/console.log` found in the JSONL files and vice versa, both stderr lines found; the only console lines not captured are HotSpot's native `Sharing is only supported…` warning (7, one per JVM, SCHEMA.md §11). One backend (SLF4J → Logback); Commons Logging (`spring-jcl`) reaches it (V7); no JUL output in the selection |
| V7 | Throw-away probe classes in `core` (every hook, failing test, failing `@BeforeEach`, failing `@BeforeAll`, `@Disabled`, assumption, `@ParameterizedTest`, `@Nested`, second thread, `System.out`, Commons Logging, JUL), compiled only inside a container | Pass: every record in the expected scope / phase / attribution (second-thread record `concurrent`), lifecycle sequences as standard §7, exit 1 (2 failed tests, 1 failed class, 1 aborted, 1 skipped), validator `OK` |
| V8 | Outcomes vs Surefire's reports and upstream | Pass: per-class counts equal to `raw/surefire-reports`; same results as upstream's own `mvn surefire:test` run of the whole suite in the same image (96 classes, 468 tests, all passed, 21 s) |
| V9 | Interface | Pass: `DssProtocolHandlerTest#testDecodeRequest` exit 0 (1 test); `ChoiceTest,NoSuchTest` exit 2 with `unmatched_selection: ["NoSuchTest"]`; `TEST_SCOPE=bogus` exit 2; `TEST_SCOPE=it` exit 2 (no `*IT` classes); `TEST_SCOPE=unit TEST_MODULES=engine` exit 0, the module's 5 classes / 44 tests |
| V10 | Variables | Pass: `DssProtocolHandlerTest` gives 25 application records at `DEBUG`, 17 at `INFO`, 47 at `TRACE`; `CAPTURE_CONSOLE=false` gives no stdout / stderr records (`DefaultSignatureHandlerTest`); `MAX_STACK_DEPTH=3` gives `frames_omitted` 81–94; `RUN_ID` / `RUN_LABEL` on every record / in `run.json`; a second run into the same directory replaced every file |
| V11 | Offline; crash | Offline (`--network none`): exit 0, all 231 tests pass; 2 more application records, all in `SamlAuthenticationHandlerFactoryTest#testSeveralMetadataProviders` (live metadata download, SCHEMA.md §11). `RUNTIME_OPTS=-Xmx8m`: exit 3, `complete: false` |
| V12 | Repository untouched | Pass: `git status --porcelain` lists only `MODULES.md` (added before the harness) and `projects/signservice/` |
| V13 | Extension registered | Pass: validator without `--extension` finds `log-record-standard/extensions/signservice.schema.json`, `OK` |

The whole suite was later run through the harness five times with `--network none` (all 468 tests passed, validator `OK`; see [DETERMINISM.md](DETERMINISM.md)).

## 8. Differences from upstream's test command

Upstream CI runs `mvn --batch-mode --update-snapshots verify` with JDK 17. SCHEMA.md §10 explains
each difference.

| Upstream (`mvn verify`) | Harness |
|---|---|
| All modules of the reactor | The seven modules of MODULES.md (`TEST_MODULES`) |
| Compile, test, package, JaCoCo, javadoc in one build | Compiled at image build; a run executes `mvn -o surefire:test` only; no JaCoCo agent |
| slf4j-simple, `simplelogger.properties` per module | Logback 1.5.18 with the same levels, console target and line layout, plus the JSONL appender |
| `se.swedenconnect.signservice` at `TRACE` | `LOG_LEVEL`, default `DEBUG` |
| Network available | Network available by default; one test downloads metadata (`--network none` makes runs independent of it) |
| One JVM per module, sequential | Same |
| Surefire default includes | Same with empty `TEST_CLASSES`; `-Dtest=<TEST_CLASSES>` otherwise |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. Check `TEST_MODULES` if you restricted the modules. `MetadataProviderConfigurationTest` has no active tests and always counts as unmatched. |
| Exit 3, `maven_exit_code` ≠ 0 in `run.json` `ext.phases` | A test JVM crashed or Maven failed; see `raw/console.log` and `raw/surefire-reports/<module dir>/*.dumpstream`. Raise memory with `RUNTIME_OPTS=-Xmx2g` (and the Docker memory limit). |
| Exit 3 right after a harness change | Maven runs offline (`MAVEN_OFFLINE=true`); a new plugin or dependency must be downloaded at image build time (warm-up run). |
| Logs of `testSeveralMetadataProviders` differ between runs | It downloads live metadata from `eid.svelegtest.se`; run with `--network none`. |
| Fewer application lines than upstream's console | `LOG_LEVEL` defaults to `DEBUG`; upstream logs signservice at `TRACE`. Use `LOG_LEVEL=TRACE`. |
| `OpenJDK 64-Bit Server VM warning: Sharing is only supported…` in `raw/console.log` but not in the JSONL files | Native JVM output, as upstream (SCHEMA.md §11). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
