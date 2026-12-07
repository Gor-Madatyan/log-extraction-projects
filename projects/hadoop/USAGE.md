# hadoop test-log extraction: usage

A self-contained Docker image that holds Apache Hadoop 3.5.0 with the `hadoop-hdfs` module and the
modules it depends on compiled, its compiled tests and every dependency. When the container starts
it runs the test classes named in `TEST_CLASSES` (or the whole `hadoop-hdfs` suite when the variable
is empty) and writes every log line produced during the run as JSON lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **Hadoop application code** (`hadoop-hdfs`, and `hadoop-common`, `hadoop-hdfs-client`, `hadoop-auth`… as HDFS uses them, including the NameNode / DataNode / JournalNode daemons that test clusters start in-process) and the libraries it runs with (Jetty, Netty…) |
| `harness-logs.jsonl` | Logs of **test classes** and test utilities (`MiniDFSCluster`, `DFSTestUtil`, `GenericTestUtils`), **test tooling** (JUnit, Mockito, Surefire, MiniKdc…) and the JDK alone, plus **test lifecycle events** (start, phase, finish, status, duration, failure) |
| `run.json` | Run manifest: selection, versions, settings, test JVMs, counts, completeness, exit code |
| `raw/` | `console.log` (everything the container printed) and `surefire-reports/` (including each class's console in `<Class>-output.txt`) |

The record format, the routing rules and the session model are described in
[SCHEMA.md](SCHEMA.md): the LogPath log-record standard 1.0.0
([log-record-standard/](../../log-record-standard)) with the `hadoop/1.0.0` extension.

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
tools/build.sh hadoop
```

The script checks out the pinned upstream commit (`upstream.env`: tag `rel/release-3.5.0`, commit
`dbcc7cd797100e6b32cd84f85b53a5193a5f9af0`) into `work/hadoop/src` if needed and passes it to the
build as the `upstream` context. The build needs network access (Maven Central). A build from a
clean state (`--no-cache`, base image already pulled) took **7 min 26 s** on a 12-core machine;
most of it compiles and installs the 12 Maven modules `hadoop-hdfs` needs. Changes under
`projects/hadoop/` rebuild in about 2 minutes, because the compiled project is in an earlier layer.
The image is **1.9 GB**.

What the image contains (`maven:3.9.11-eclipse-temurin-17`, JDK 17 as Hadoop's CI):

- the Hadoop sources in `/workspace`, with `hadoop-hdfs` and the modules it depends on (`-am`:
  hadoop-main, build-tools, project, annotations, project-dist, maven-plugins, minikdc, auth,
  common, kms, hdfs-client, hdfs) compiled (main and test classes) and installed into the local
  Maven repository (`/home/hadoop/.m2`), so tests run with `mvn -o`; no native code
- an unprivileged user `hadoop` (uid 1000) that runs everything
- `/opt/logextract/`: `logextract.jar` (extractor and template agent), `log4j-extract.properties`
  (generated from `hadoop-hdfs`'s test `log4j.properties`), `run-tests.sh` (the entrypoint),
  `make-log4j-config.sh`, `log-record.schema.json`, `app-classpath.txt` / `test-classpath.txt` /
  `app-modules.txt` (origin rules), `upstream-argline.txt` (Hadoop's resolved Surefire `argLine`)

The build ends with a warm-up run (`TestDFSUtil`, `TestHdfsAdmin`: 46 tests, 2 JVMs) that must exit
0 and write a complete `run.json`.

## 2. Run tests

Output goes to the directory mounted on `/output`; existing output files there are replaced. The
container runs as uid 1000, so the directory must be writable by uid 1000 (create it yourself
first; see section 9).

Selected classes (comma- or space-separated simple or fully-qualified names; **recommended**):

```bash
mkdir -p data/hadoop/out
docker run --rm -v "$PWD/data/hadoop/out:/output" -e TEST_CLASSES="TestFSNamesystemLock,TestHost2NodesMap" hadoop-test-logs
```

One method, or a Surefire pattern:

```bash
docker run --rm -v "$PWD/data/hadoop/out:/output" -e TEST_CLASSES="TestFSNamesystemLock#testFSLockGetWaiterCount" hadoop-test-logs
```

The **representative selection** used to check the harness
([scripts/sample-classes.txt](scripts/sample-classes.txt): 13 classes, 58 tests, 13 JVMs; plain
unit tests, executors, `@ParameterizedTest`, `@ParameterizedClass`, timing-dependent logging,
`@Disabled`, per-test and shared `MiniDFSCluster`, journal nodes, HA, assumptions). One run takes
about **90 seconds** and writes about **340 MB** at the default `LOG_LEVEL=DEBUG`:

```bash
docker run --rm -v "$PWD/data/hadoop/out:/output" -e TEST_CLASSES="$(grep -v '^#' projects/hadoop/scripts/sample-classes.txt | paste -sd, -)" hadoop-test-logs
```

Repeated runs of the selection, one directory per run (`data/hadoop/runs/run-1` …):

```bash
CLASSES_FILE=projects/hadoop/scripts/sample-classes.txt projects/hadoop/scripts/run-repeated.sh 2
```

**Whole suite** (empty `TEST_CLASSES`; `TEST_SCOPE=all` and `unit` are the same set, Surefire's
`**/Test*.java`): **791 test classes, about 4,700 `@Test` and 76 `@ParameterizedTest` methods**
(plus parameter rows; 20 `@ParameterizedClass` classes run once per parameter set), 548 classes
starting a `MiniDFSCluster` / journal cluster, 10 a MiniKdc. It was **not run**. Each class gets its
own JVM. Estimated from the selection, one run takes **about 2 to 13 hours and writes about 3.5 to
20 GB** at `LOG_LEVEL=DEBUG` (section 7, *Cost of the whole suite*). Run it only when needed:

```bash
docker run --rm -v "$PWD/data/hadoop/out:/output" hadoop-test-logs
```

A simple class name that exists in several packages runs every class of that name; use the
fully-qualified name to pick one. `hadoop-hdfs` has no integration tests: `TEST_SCOPE=it` exits
with code 2.

## 3. Environment variables

Standard variables (LogPath standard, section 11):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run, comma- or space-separated: simple or fully-qualified class names, `Class#method`, Surefire patterns. Empty = the whole suite within `TEST_SCOPE`. An unknown class name ends the run with exit 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit` (both: Hadoop's own Surefire includes, `**/Test*.java`); `it` → exit 2 (no integration tests). |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Level of the `org.apache.hadoop` loggers. `INFO` is upstream's level and gives fewer records. |
| `CAPTURE_CONSOLE` | `true` | Capture `System.out` / `System.err` lines as `stdout` / `stderr` records. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | empty | Extra JVM options for the test JVMs, after Hadoop's own (`-Xmx4096m -Xss4m …`), so `-Xmx` here wins. |

Hadoop-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Level of the log4j root logger (libraries; upstream's level). |
| `MESSAGE_TEMPLATES` | `true` | Load the template agent, so SLF4J calls keep `message_template` / `message_arguments` (SCHEMA.md §8). `false`: no agent; every template is the rendered message. |
| `FORK_TIMEOUT` | `900` | Seconds after which Surefire kills a test JVM (Hadoop's `surefire.fork.timeout`). A killed JVM makes the run incomplete (exit 3). |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`; the image holds every dependency. |

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All tests passed (aborted and skipped tests do not count as failures). | true |
| `1` | At least one test or class failed. The logs are complete. | true |
| `2` | Bad selection (a name matched nothing, listed in `ext.unmatched_selection`), invalid variable, or no test ran. | true |
| `3` | Harness error: a test JVM crashed or was killed, Maven failed, or the output directory is not writable. The output is incomplete. | false |

The code is computed from the records, never passed through from Maven.

## 5. Validate the output

The LogPath standard ships a validator for the schema and every invariant (sequence numbers,
session tree, lifecycle bracketing, `statement_id`, `run.json` counts). From the
`log-extraction-projects` directory:

```bash
pip install jsonschema referencing
```

```bash
python3 log-record-standard/tools/validate.py data/hadoop/out --extension projects/hadoop/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks. It takes about 3 minutes for one run of the
representative selection (180,000 records). A `timestamp_order` warning is expected: log4j stamps
events in milliseconds and daemon threads log concurrently, so wall-clock time goes backwards in
`seq` order (SCHEMA.md §11). Runs that ended with exit code 2 or 3 before a test JVM wrote anything
fail the `files` check (no records), as expected. Without `--extension` the validator finds the
copy in `log-record-standard/extensions/hadoop.schema.json`.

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
# Both files merged in emission order (needs memory: one selection run is ~340 MB)
jq -s -c 'sort_by(.process.started_at, .seq) | .[]' app-logs.jsonl harness-logs.jsonl > merged.jsonl
```

Two Hadoop-specific ones:

```bash
# Which records carry a real SLF4J template (template differs from the message)
jq -r '[.ext.logging_api, (.message_template != .message)] | @tsv' app-logs.jsonl | sort | uniq -c
```

```bash
# HDFS audit log of each test (one line per file-system operation)
jq -r 'select(.logger=="org.apache.hadoop.hdfs.server.namenode.FSNamesystem.audit") | [.test.method, .message] | @tsv' app-logs.jsonl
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
| `session.id` | One batch per test execution (with its `@BeforeEach` / `@AfterEach`, usually cluster start and shutdown), one per test class (class set-up, between tests), one per JVM (start-up and shutdown) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `process.id` | Also one batch per test class (one JVM per class), plus JVM start-up and shutdown |
| `session.key` | The same test across runs |
| `session.id` + `session.attribution == "test_thread"` | Only what the test's own thread emitted (strict causality; drops the 85 % of application lines that come from NameNode, DataNode and client daemon threads) |

For keys: use `ext.location_id` (the code location alone). `statement_id` (the standard's key) also
includes the template, which for Hadoop's many concatenated messages contains data: 610 code
locations gave 26,349 distinct `statement_id` values in the reference run (SCHEMA.md §8).

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint, user hadoop)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ mvn -o -pl hadoop-hdfs-project/hadoop-hdfs surefire:test [-Dtest=<selection>]
               │      -Dmaven.test.additionalClasspath=logextract.jar
               │      -Dmaven-surefire-plugin.argLine="<Hadoop's argLine> -javaagent:logextract.jar
               │          -Dlog4j.configuration=file:log4j-extract.properties
               │          -Dlogextract.root.level=… -Dlogextract.hadoop.level=…
               │          -Djunit.jupiter.extensions.autodetection.enabled=true <RUNTIME_OPTS>"
               │
               │   one test JVM per test class, one after another; inside each:
               │     TemplateAgent         (Java agent)                 → SLF4J template + arguments per call
               │     LogExtractListener    (JUnit Platform listener)    → lifecycle records, current session
               │     PhaseExtension        (Jupiter extension)          → phase_started records
               │     Reload4jJsonlAppender (log4j 1.2 appender)         → log records (root, audit, metrics loggers)
               │     ConsoleCapture        (tees System.out / err)      → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → app-logs.jsonl or harness-logs.jsonl (appended, flushed per line)
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `surefire:test`, so nothing is compiled or downloaded.
- Source layout: [extractor/](extractor) (Java, 13 classes), [docker/](docker) (`run-tests.sh`,
  `make-log4j-config.sh`), [schema/](schema), [scripts/](scripts) (`sample-classes.txt`,
  `run-repeated.sh`, `run-isolated.sh`), [analysis/](analysis) (`determinism.py`, `isolation.py`),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

**Checked on 2026-12-07** (image `sha256:a767c077…`, JDK 17.0.17, 12-core Linux host), with the
representative selection unless stated otherwise. Run output is in `data/hadoop/output/`.

| # | Check | Result |
|---|---|---|
| V1 | Clean build (`--no-cache`), warm-up | Pass: 7 min 26 s, warm-up exit 0 (46 tests, 48,273 application records) |
| V2 | Reference run (`output/sample`) | Pass: exit 0, `complete: true`, 13 JVMs, 58 tests (56 passed, 1 aborted, 1 skipped), 181,479 application and 1,246 harness records (336 MB + 2 MB), 93 s |
| V3 | Validator on every run with records | Pass: `OK` on the reference run, the second run, the probe runs and the variable / offline runs; only warning `timestamp_order` (SCHEMA.md §11). Exit-2 / exit-3 runs have no records and fail `files`, as expected |
| V4 | Second run (`output/sample-2`), `analysis/determinism.py` | Same 58 tests, outcomes and execution order; 183,996 vs 181,479 application records. Application event-key (`location_id`) sequences identical in 56.9 % of the test sessions, 70.8 % with `attribution = test_thread`. Every session of the classes without a cluster (36 of 36 test-thread sessions) is identical; the differences are in `MiniDFSCluster` tests (`TestFileAppend`, `TestAppendDifferentChecksum`): the number of `DataStreamer` / `DFSOutputStream` packet records and of polling calls (`getDatanodeReport`) depends on timing. Explained, not a harness effect; quantified in Phase 6 |
| V5 | Routing | Pass: `app`/`app_library` only in `app-logs.jsonl`, all `resolution = code_source`, no `unknown`; no test-class caller in `app-logs.jsonl`; top loggers `FsDatasetImpl`, `DataNode`, `ipc.Server`, metrics, `DataStreamer`, `FSEditLog`. Modules: hadoop-hdfs 115,208, hadoop-common 52,978, hadoop-hdfs-client 12,370, hadoop-auth 128; Jetty 795 (`app_library`) |
| V6 | Capture completeness | Pass, on all lines instead of a sample: each of the 178,669 log4j console lines in Surefire's `*-output.txt` files is in the JSONL files. The JSONL files hold more (all invocations of `@ParameterizedClass` classes, whose output file Surefire overwrites; 2 process-scope records per JVM). Audit logger captured (558 records). Backends reached: SLF4J → reload4j (all application records), log4j API, `System.out` / `System.err`, JUL (to `stderr`) |
| V7 | Probe classes (throw-away, compiled into a container only) | Pass: every hook logs in its expected scope / phase (`before_all`, `before_each`, `test_body`, `after_each`, `after_all`); failing test, failing `@BeforeEach` (FAILED in `before_each`, no body phase), failing `@BeforeAll` (container FAILED), `@Disabled` (`skipped` only), assumption (ABORTED), `@ParameterizedTest`, `@Nested`, second thread (`concurrent`); `logging_api` `slf4j` vs `log4j`; exit 1; validator `OK` |
| V8 | Outcomes unchanged | Pass: the plain upstream command (`mvn -o surefire:test -Dtest=…`, no extractor, upstream logging) in the same image gives the same per-class results (58 run, 0 failures, 2 skipped), equal to the harness counts and Surefire's reports |
| V9 | Interface | Pass: `Class#method` → exit 0 (1 test); unknown class → exit 2, `unmatched_selection: ["TestDoesNotExist"]`; `TEST_SCOPE=bogus` → exit 2; `TEST_SCOPE=it` → exit 2 |
| V10 | Variables | Pass: `LOG_LEVEL=INFO` fewer records (no DEBUG); `CAPTURE_CONSOLE=false` 0 console records (4 with the default, probe run); `MAX_STACK_DEPTH=3` `frames_omitted > 0` on all 3 exceptions; `RUN_ID` / `RUN_LABEL` in records and `run.json`; a second run into the same directory replaced the files |
| V11 | Offline, crash | Pass: `--network none --hostname localhost` → exit 0, same 58 outcomes (without `--hostname localhost` every cluster test fails, section 9); `RUNTIME_OPTS=-Xmx8m` → exit 3, `complete: false` |
| V12 | Nothing changed outside the harness | Pass: only `projects/hadoop/` and `log-record-standard/extensions/hadoop.schema.json`; `work/hadoop/src` unchanged |
| V13 | Extension registered | Pass: validator without `--extension` uses `extensions/hadoop.schema.json`, `OK` |

**Cost of the whole suite (Phase 5).** Not run; estimated from the reference run. The selection
averaged 7 s per class (93 s for 13 JVMs), but it is biased: `TestFileAppend` alone took 43 s and
wrote 85 % of the records; the other 12 classes took about 4 s and wrote about 4.4 MB each. 548 of
the 791 classes start a mini cluster, like `TestFileAppend` or `TestHAFsck`. With 10 to 60 s and 4
to 26 MB per class, one whole-suite run takes **about 2 to 13 hours and writes about 3.5 to 20 GB**
at `LOG_LEVEL=DEBUG` (fewer at `INFO`; upstream's CI runs this module for hours on parallel forks).
The Phase 6 series (warm-up + 5 runs) would be six times that. This is far above the procedure's
default limit for running the whole suite (5 minutes, 1 GB per run). The whole suite needs no live
external data; with network access it should run apart from tests that abort for missing native
code. **Recommendation: Phase 6 on the representative selection** (about 90 s and 340 MB per run).
A measured per-class figure from a random sample of classes was started and stopped before it
finished; the range above is not measured on the whole suite.

## 8. Differences from upstream's test command

Upstream: `mvn test` in `hadoop-hdfs-project/hadoop-hdfs` (after `mvn install -DskipTests`).

| Aspect | Upstream | Harness | Why |
|---|---|---|---|
| Command | `mvn test` (whole lifecycle) | `mvn -o surefire:test` | Classes compiled at build time; no network, no recompilation |
| Selection | `-Dtest=…` or Surefire includes | Same; empty `TEST_CLASSES` passes no `-Dtest` | Whole suite = upstream's set |
| Fork strategy | `forkCount=1`, `reuseForks=false`, 900 s timeout | Unchanged (`FORK_TIMEOUT`) | Comparable logs (lesson L10) |
| JVM options | `${maven-surefire-plugin.argLine}` | Same value + agent, log4j config, levels, JUnit auto-detection, `RUNTIME_OPTS` | `-DargLine` is ignored by Hadoop's POM |
| Logging configuration | `src/test/resources/log4j.properties`, root and Hadoop at `INFO` | Generated copy + JSONL appender on root, audit and metrics loggers; `org.apache.hadoop` at `LOG_LEVEL` (`DEBUG`) | Capture; Hadoop's debug statements |
| SLF4J binding | `slf4j-reload4j` | Unchanged, plus the template agent | Hadoop checks the binding class |
| Native code | Optional (`-Pnative`) | None | Default build; native tests abort |
| `shelltest` bats tests | Run by `mvn test` when `bats` is installed | Not run | Not JUnit tests; `bats` not installed |
| User | Whoever builds | `hadoop`, uid 1000 | Permission tests differ as root |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 3 at once, `OUTPUT_DIR /output is not writable by uid 1000` | The mounted directory is owned by root (Docker created it) or another user. Create it yourself before `docker run` (`mkdir -p data/hadoop/out`), or `sudo chown 1000:1000` it. |
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. |
| Exit 3, `maven_exit_code` ≠ 0 in `run.json` `ext.phases` | A test JVM crashed or was killed after `FORK_TIMEOUT` seconds; see `raw/console.log` and `raw/surefire-reports/*.dumpstream`. Raise `FORK_TIMEOUT`, or memory (`RUNTIME_OPTS=-Xmx6g` and the Docker memory limit). |
| With `--network none`, every `MiniDFSCluster` test fails with `UnknownHostException: <container id>` | Docker does not put the host name into `/etc/hosts` without a network. Add `--hostname localhost`. |
| A test is reported `ABORTED` | An assumption failed, usually missing native code (`NativeIO.isAvailable()`); expected in this image. |
| Output much larger than expected | `LOG_LEVEL=DEBUG` (default) captures Hadoop's debug statements; `TestFileAppend` alone writes ~290 MB. Use `LOG_LEVEL=INFO`. |
| `message_template` equals `message` | The statement concatenates its message or calls SLF4J without arguments (SCHEMA.md §8), or `MESSAGE_TEMPLATES=false`. |
| Validator takes minutes | Expected for hundreds of MB; it checks every record. |
