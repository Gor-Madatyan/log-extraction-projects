# zookeeper test-log extraction: usage

A self-contained Docker image that holds Apache ZooKeeper 3.9.7 with the `zookeeper-server` module
and the modules it depends on compiled, its compiled tests and every dependency. When the container
starts it runs the test classes named in `TEST_CLASSES` (or the whole `zookeeper-server` suite when
the variable is empty) and writes every log line produced during the run as JSON lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **ZooKeeper application code** (`zookeeper-server`, `zookeeper-jute`, including the servers, quorum peers and clients that tests start in-process) and the libraries it runs with (Netty, Jetty…) |
| `harness-logs.jsonl` | Logs of **test classes** and test utilities (`ClientBase`, `QuorumBase`, `ZKTestCase`, `PortAssignment`), **test tooling** (JUnit, Mockito, JMockit, Kerby, Surefire…) and the JDK alone, plus **test lifecycle events** (start, phase, finish, status, duration, failure) |
| `run.json` | Run manifest: selection, versions, settings, test JVMs, counts, completeness, exit code |
| `raw/` | `console.log` (Maven's console) and `surefire-reports/` (including each class's console in `<Class>-output.txt`) |

The record format, the routing rules and the session model are described in
[SCHEMA.md](SCHEMA.md): the LogPath log-record standard 1.0.0
([log-record-standard/](../../log-record-standard)) with the `zookeeper/1.0.0` extension.

> **Status: no test has been run with this harness yet.** Durations, sizes and record counts that
> need a run say *not run yet*. Section 7 lists which checks were made and which were not.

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
tools/build.sh zookeeper
```

The script checks out the pinned upstream commit (`upstream.env`: tag `release-3.9.7`, commit
`0cc8919035e246f6a6e3ebb4ef1df15c4243bce7`) into `work/zookeeper/src` if needed and passes it to
the build as the `upstream` context. The build needs network access (Maven Central). The default
build ends with a warm-up run of two test classes (below). To build without running any test:

```bash
tools/build.sh zookeeper --build-arg WARMUP=false
```

That build, from a clean state (`--no-cache`, base image already pulled), took **1 min 49 s** on
a 12-core machine; most of it compiles and installs `zookeeper-jute` and `zookeeper-server`. The
image is **1.15 GB**.

What the image contains (`maven:3.9.11-eclipse-temurin-11`, JDK 11 as ZooKeeper's CI job for the
Java tests):

- the ZooKeeper sources in `/workspace`, with `zookeeper-server` and the modules it depends on
  (`-am`: the parent and `zookeeper-jute`) compiled (main and test classes) and installed into the
  local Maven repository (`/home/zookeeper/.m2`), so tests run with `mvn -o`; the C client, docs
  and contrib modules are not built
- an unprivileged user `zookeeper` (uid 1000) that runs everything
- `/opt/logextract/`: `logextract.jar` (extractor), `logback-extract.xml` (generated from
  `zookeeper-server`'s test `logback.xml`), `run-tests.sh` (the entrypoint),
  `make-logback-config.sh`, `log-record.schema.json`, `app-classpath.txt` (41 entries) /
  `test-classpath.txt` (87 entries) / `app-modules.txt` (origin rules), `jmockit-agent.txt` (the
  JMockit jar upstream's `argLine` loads as agent)

Build-time checks (no test runs): the extractor's identifier patterns pass their self-check
(`ZkIdsCheck`, 32 cases); the classpaths hold the expected Logback, SLF4J and jute jars and no test
library on the application side; upstream's `argLine` line is the expected one and resolves with the
harness options appended (`help:effective-pom`); the generated Logback file keeps the `CONSOLE`
appender.

The warm-up (`WARMUP=true`, default) runs `PathUtilsTest` and `SessionTest` and fails the build
unless they exit 0 and write a complete `run.json`. *Not run yet*: the image so far was built with
`WARMUP=false`.

## 2. Run tests

Output goes to the directory mounted on `/output`; existing output files there are replaced. The
container runs as uid 1000, so the directory must be writable by uid 1000 (create it yourself
first; see section 9).

Selected classes (comma- or space-separated simple or fully-qualified names; **recommended**):

```bash
mkdir -p data/zookeeper/out
docker run --rm -v "$PWD/data/zookeeper/out:/output" -e TEST_CLASSES="PathUtilsTest,SessionTest" zookeeper-test-logs
```

One method, or a Surefire pattern:

```bash
docker run --rm -v "$PWD/data/zookeeper/out:/output" -e TEST_CLASSES="SessionTest#testSession" zookeeper-test-logs
```

The **representative selection** ([scripts/sample-classes.txt](scripts/sample-classes.txt): 11
classes, 114 test methods by source count, 11 JVMs; plain unit tests, JMockit, `@ParameterizedTest`,
an assumption, `@Disabled`, standalone server and clients with session expiry, Netty, the Jetty
admin server, the audit log with `LoggerTestTool`, SASL, an in-process quorum). One run takes *not
run yet* and writes *not run yet*:

```bash
docker run --rm -v "$PWD/data/zookeeper/out:/output" -e TEST_CLASSES="$(grep -v '^#' projects/zookeeper/scripts/sample-classes.txt | paste -sd, -)" zookeeper-test-logs
```

The reference run of the procedure (Phase 3, V2) goes to `data/zookeeper/output/sample`:

```bash
mkdir -p data/zookeeper/output/sample
docker run --rm -v "$PWD/data/zookeeper/output/sample:/output" -e TEST_CLASSES="$(grep -v '^#' projects/zookeeper/scripts/sample-classes.txt | paste -sd, -)" zookeeper-test-logs
```

Repeated runs of the selection, one directory per run (`data/zookeeper/runs/run-1` …):

```bash
CLASSES_FILE=projects/zookeeper/scripts/sample-classes.txt projects/zookeeper/scripts/run-repeated.sh 2
```

**Whole suite** (empty `TEST_CLASSES`; `TEST_SCOPE=all` and `unit` are the same set, Surefire's
`**/*Test.java`): **341 `*Test.java` files, about 335 runnable test classes** (one is abstract, 5
contain only JUnit 4 tests that do not run, as upstream), **about 1,460 `@Test` and 256
`@ParameterizedTest` methods** by source count, plus parameter rows (`ServerIdTest` alone has 512).
Each class gets its own JVM. It was **not run**; estimated at **about 1.5 to 4 hours and 2 to 40
GB** (section 7, *Cost of the whole suite*):

```bash
docker run --rm -v "$PWD/data/zookeeper/out:/output" zookeeper-test-logs
```

`FORK_COUNT=8` (upstream's pom default) runs eight JVMs at a time and shortens that a lot, at the
price of interleaved JVMs (section 3).

A simple class name that exists in several packages runs every class of that name; use the
fully-qualified name to pick one. `zookeeper-server` has no integration tests: `TEST_SCOPE=it` exits
with code 2.

## 3. Environment variables

Standard variables (LogPath standard, section 11):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run, comma- or space-separated: simple or fully-qualified class names, `Class#method`, Surefire patterns. Empty = the whole suite within `TEST_SCOPE`. An unknown class name ends the run with exit 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit` (both: ZooKeeper's own Surefire include, `**/*Test.java`); `it` → exit 2 (no integration tests). |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Level of the `org.apache.zookeeper` and `org.apache.jute` loggers. `INFO` is upstream's level and gives fewer records. |
| `CAPTURE_CONSOLE` | `true` | Capture `System.out` / `System.err` lines as `stdout` / `stderr` records. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | empty | Extra JVM options for the test JVMs, after ZooKeeper's own (`-Xmx512m … -javaagent:jmockit`), so `-Xmx` here wins. |

ZooKeeper-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Level of the Logback root logger (libraries; upstream's level). |
| `FORK_COUNT` | `1` | Test JVMs at the same time (Surefire `forkCount`, ZooKeeper's `surefire-forkcount`). 1 as ZooKeeper's CI job for the Java tests; upstream's pom default is 8. Each class always gets its own JVM. With more than 1, the records of concurrent JVMs interleave in the files (each line stays whole). |
| `FORK_TIMEOUT` | `0` | Seconds after which Surefire kills a test JVM; 0 = never, as upstream. A killed JVM makes the run incomplete (exit 3). |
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
python3 log-record-standard/tools/validate.py data/zookeeper/out --extension projects/zookeeper/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks. Expected warnings on a run with records: *not run
yet*. Runs that ended with exit code 2 or 3 before a test JVM wrote anything fail the `files` check
(`no records`), as expected; this was seen on the exit-2 runs of section 7. Without `--extension`
the validator finds the copy in `log-record-standard/extensions/zookeeper.schema.json`.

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
# Both files merged in emission order (needs memory for large runs)
jq -s -c 'sort_by(.process.started_at, .seq) | .[]' app-logs.jsonl harness-logs.jsonl > merged.jsonl
```

Two ZooKeeper-specific ones:

```bash
# Everything one client session did, across threads and tests (session id from ext.zk_ids)
jq -c 'select(.ext.zk_ids.session_ids | index("0x1000a3f2c4b0000")) | [.seq, .thread.name, .message]' app-logs.jsonl
```

```bash
# Records per quorum server id in each test session (which peer logged what)
jq -r 'select(.session.scope=="test") | [.session.key, (.ext.zk_ids.server_ids[0] // "-")] | @tsv' app-logs.jsonl | sort | uniq -c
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
| `session.id` | One batch per test execution (with its `@BeforeEach` / `@AfterEach`, usually server or quorum start and shutdown), one per test class (class set-up, between tests), one per JVM (start-up and shutdown) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `process.id` | Also one batch per test class (one JVM per class), plus JVM start-up and shutdown |
| `session.key` | The same test across runs |
| `session.id` + `session.attribution == "test_thread"` | Only what the test's own thread emitted (strict causality; drops the server, peer and client thread records) |
| an id in `ext.zk_ids.session_ids` | One ZooKeeper client session, across threads (and tests, if it outlives one) |
| the first id in `ext.zk_ids.server_ids` / `context.myid` | One quorum member |

For keys: use `ext.location_id` (the code location alone). `statement_id` (the standard's key) also
includes the template, which for concatenated messages contains data (SCHEMA.md §8).

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint, user zookeeper)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ mvn -o -pl zookeeper-server surefire:test [-Dtest=<selection>]
               │      -Dsurefire-forkcount=<FORK_COUNT> -Dsurefire.timeout=<FORK_TIMEOUT>
               │      -Dmaven.test.additionalClasspath=logextract.jar
               │      -Dorg.jmockit:jmockit:jar=<jmockit jar>
               │      -Dlogextract.argLine="-Dlogback.configurationFile=logback-extract.xml
               │          -Dlogextract.root.level=… -Dlogextract.zookeeper.level=…
               │          -Djunit.jupiter.extensions.autodetection.enabled=true <RUNTIME_OPTS>"
               │      (appended to upstream's argLine: -Xmx512m … -javaagent:jmockit)
               │
               │   one test JVM per test class, FORK_COUNT at a time (default 1); inside each:
               │     LogExtractListener    (JUnit Platform listener)    → lifecycle records, current session
               │     PhaseExtension        (Jupiter extension)          → phase_started records
               │     LogbackJsonlAppender  (Logback appender on root)   → log records, template + arguments, MDC
               │     ConsoleCapture        (tees System.out / err)      → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → ZkIds from message, exception, MDC myid, thread name
               │                   → app-logs.jsonl or harness-logs.jsonl (one append-mode write per line)
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `surefire:test`, so nothing is compiled or downloaded.
- Source layout: [extractor/](extractor) (Java 11, 12 classes), [docker/](docker) (`run-tests.sh`,
  `make-logback-config.sh`), [schema/](schema), [scripts/](scripts) (`sample-classes.txt`,
  `run-repeated.sh`, `run-isolated.sh`), [analysis/](analysis) (`determinism.py`, `isolation.py`,
  `per_class.py`), [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

**Checked on 2026-12-07** (image `sha256:fc2e6de6…`, built with `WARMUP=false`, JDK 11.0.29, 12-core Linux host).
**No test class was run**: every check that needs one is marked *not run*. The output of the checks
that were made is in `data/zookeeper/interface/`.

| # | Check | Result |
|---|---|---|
| V1 | Clean build (`--no-cache`), warm-up | Pass with `--build-arg WARMUP=false`: 1 min 49 s, image `sha256:fc2e6de6…`, including the build-time checks of section 1. Warm-up: *not run* (it runs tests) |
| V2 | Reference run (`output/sample`) | *Not run* |
| V3 | Validator on every run with records | *Not run* (no run with records). On the exit-2 runs below, `run.json` validates against the run-manifest schema and the validator reports only `files: no records`, as expected |
| V4 | Second run, `analysis/determinism.py` | *Not run* |
| V5 | Routing | *Not run*. Build-time part: the application classpath holds 41 entries (zookeeper-jute, Netty, Jetty, Jackson, Logback, SLF4J…) and no JUnit, Mockito or JMockit jar |
| V6 | Capture completeness | *Not run* |
| V7 | Probe classes | *Not run* |
| V8 | Outcomes unchanged | *Not run* |
| V9 | Interface | Partly: `TEST_SCOPE=bogus` → exit 2; `TEST_SCOPE=it` → exit 2; `LOG_LEVEL=LOUD` → exit 2; `FORK_COUNT=0` → exit 2; unknown class (`TEST_CLASSES=NoSuchZkClassXyz`) → exit 2, `unmatched_selection: ["NoSuchZkClassXyz"]`, Maven `BUILD SUCCESS` with no test JVM started; all `complete: true`. `Class#method` → exit 0: *not run* |
| V10 | Variables | *Not run* |
| V11 | Offline, crash | Partly: the unknown-class run above used `--network none`, so Maven starts offline. A run with tests offline and the crash case (`RUNTIME_OPTS=-Xmx8m`): *not run* |
| V12 | Nothing changed outside the harness | Pass: only `projects/zookeeper/` and `log-record-standard/extensions/zookeeper.schema.json`; `work/zookeeper/src` unchanged (no file newer than the checkout) |
| V13 | Extension registered | Schema copied to `log-record-standard/extensions/zookeeper.schema.json`, valid JSON Schema 2020-12; validator without `--extension` on a run with records: *not run* |

**Cost of the whole suite (Phase 5).** Not run, and the selection has not been run either, so the
estimate rests on the source counts above and on an earlier ZooKeeper capture prototype of this
research, run on 2026-11-21 on the same release (JDK 11, one JVM per class, `INFO` only, a smaller
record format). Its five classes took: `PathUtilsTest` 0.2 s, `Slf4JAuditLoggerTest` 1.5 s,
`SessionTest` 15 s, `QuorumTest` 45 s, `ServerIdTest` 107 s (512 rows), and logged 0 to 41,753
events per class (58,690 in total). Hadoop's reference run, same record format, gives about 1.9 KB
per record. Assumptions: 335 JVMs at 15 to 40 s each (start-up included; many classes start a
server or a quorum, a few are as heavy as `ServerIdTest`), and 3,000 to 12,000 records per class at
`INFO` (several times more at the default `DEBUG`, by an unmeasured factor). One whole-suite run at
`FORK_COUNT=1` then takes **about 1.5 to 4 hours** and writes **about 2 to 8 GB at `INFO`, up to
about 40 GB at `DEBUG`**. `FORK_COUNT=8` would divide the time by up to about 4 to 6. The Phase 6
series (warm-up + 5 runs) would be six times that. This is far above the procedure's default limit
for the whole suite (5 minutes, 1 GB per run). The suite needs no live external data (Kerberos
tests use an in-process KDC). **Recommendation: Phase 6 on the representative selection.** These
figures are estimates, not measurements; measure the selection and one ordinary class alone before
relying on them.

## 8. Differences from upstream's test command

Upstream: `mvn test` in `zookeeper-server` (after `mvn install -DskipTests`); CI's Java-test job:
`mvn -Pfull-build verify -Dsurefire-forkcount=1 -DskipCppUnit -Dsurefire.rerunFailingTestsCount=5`.

| Aspect | Upstream | Harness | Why |
|---|---|---|---|
| Command | `mvn test` (whole lifecycle) | `mvn -o surefire:test` | Classes compiled at build time; no network, no recompilation |
| Selection | `-Dtest=…` or Surefire includes | Same; empty `TEST_CLASSES` passes no `-Dtest` | Whole suite = upstream's set |
| Fork strategy | `reuseForks=false`; `forkCount` 8 (pom) / 1 (CI) | `reuseForks=false`; `forkCount` = `FORK_COUNT`, default 1 | As CI; comparable logs (lesson L10) |
| Failing tests | Re-run up to 5 times in CI | Run once | Every test once (lesson L1) |
| Fork timeout | None | None by default (`FORK_TIMEOUT`) | As upstream |
| JVM options | `<argLine>` fixed in `zookeeper-server/pom.xml` | Same options + `${logextract.argLine}` appended in the image | `-DargLine` is ignored by ZooKeeper's POM |
| JMockit agent path | `${org.jmockit:jmockit:jar}` | Same property, passed explicitly | `surefire:test` runs without the lifecycle |
| Logging configuration | `src/test/resources/logback.xml`, everything at `INFO` | Generated copy + JSONL appender on root; `org.apache.zookeeper` / `org.apache.jute` at `LOG_LEVEL` (`DEBUG`); console still `INFO` | Capture; ZooKeeper's debug statements |
| Static checks | checkstyle, spotbugs, RAT in other CI jobs | Skipped | Not tests |
| Other modules | `-Pfull-build` runs every module's tests and the C client's | `zookeeper-server` only | Scope (SCHEMA.md §10) |
| User | Whoever builds | `zookeeper`, uid 1000 | Permission tests differ as root |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 3 at once, `OUTPUT_DIR /output is not writable by uid 1000` | The mounted directory is owned by root (Docker created it) or another user. Create it yourself before `docker run` (`mkdir -p data/zookeeper/out`), or `sudo chown 1000:1000` it. |
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. A class with only JUnit 4 tests also ends here (SCHEMA.md §11). |
| Exit 3, `maven_exit_code` ≠ 0 in `run.json` `ext.phases` | A test JVM crashed or was killed after `FORK_TIMEOUT` seconds; see `raw/console.log` and `raw/surefire-reports/*.dumpstream`. Raise memory (`RUNTIME_OPTS=-Xmx2g` and the Docker memory limit) or `FORK_TIMEOUT`. |
| Exit 3 with `Could not resolve` / offline errors in `raw/console.log` | The image was built with `WARMUP=false` and Surefire needs an artifact the build did not fetch. Run once with `-e MAVEN_OFFLINE=false` (network needed), or rebuild without `WARMUP=false`. |
| Tests fail that pass in ZooKeeper's CI | CI re-runs failing tests up to 5 times; the harness does not. Run the class alone to see whether it is flaky. |
| Output much larger than expected | `LOG_LEVEL=DEBUG` (default) captures ZooKeeper's debug statements. Use `LOG_LEVEL=INFO`. |
| `message_template` equals `message` | The statement concatenates its message or calls SLF4J without arguments (SCHEMA.md §8). |
| Validator takes minutes | Expected for hundreds of MB; it checks every record. |
