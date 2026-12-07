# zookeeper log record schema

Every log line produced while Apache ZooKeeper's server tests run (module `zookeeper-server`,
ZooKeeper 3.9.7) is written as one JSON object (one line) to one of two files. This page describes
what a record contains, which file it goes to, and how records are grouped into **sessions** and
joined with the test executions that produced them.

The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`zookeeper/1.0.0` extension**, which only adds three fields under `ext`. Logs of ZooKeeper can
therefore be loaded and compared with the same code as every other LogPath project.

> **Status: no test has been run with this harness yet.** The image builds and the paths that end
> before a test starts were checked (USAGE.md, section 7). Every place below that needs a number or
> a record from a run says *not run yet*; fill it in from the reference run
> (`data/zookeeper/output/sample`) once it exists.

| File | Content |
|---|---|
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema 2020-12 of one record (base standard + extension). **Authoritative** where it and this page disagree. |
| [log-record.base.schema.json](../../log-record-standard/schema/log-record.base.schema.json) | The base schema it references. |
| [run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json) | JSON Schema of `run.json`. |
| [USAGE.md](USAGE.md) | How to build the image, run tests and read the output. |

Contents:
[1 Design goals](#1-design-goals) ·
[2 Files](#2-files) ·
[3 Example](#3-example) ·
[4 Fields](#4-fields) ·
[5 Which file a record goes to](#5-which-file-a-record-goes-to) ·
[6 Sessions](#6-sessions-grouping-and-correlation) ·
[7 Lifecycle events](#7-lifecycle-events) ·
[8 Extension fields](#8-extension-fields) ·
[9 run.json](#9-runjson) ·
[10 Decisions](#10-decisions) ·
[11 Known gaps](#11-known-gaps)

## 1. Design goals

1. **Two streams, one schema.** `app-logs.jsonl` holds what ZooKeeper itself logs (the server,
   the client, quorum peers, jute, and the libraries they run with); `harness-logs.jsonl` holds
   everything caused by testing. Both use the same record layout and share one sequence counter per
   test JVM, so they can be merged back into the exact emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method or parameterised invocation, one test class (or parameterised-test template), or
   the JVM itself. Grouping by `session.id` gives batches of related log entries.
3. **Correlation with test executions.** Application records carry the same `session.id`,
   `session.key` and `test` fields as the lifecycle events (start, phase, finish, status, duration,
   failure) of the test they belong to, so every application line can be labelled with its test and
   that test's outcome.
4. **Correlation inside ZooKeeper.** Each record also lists the client session ids, zxids and
   quorum server ids it mentions (`ext.zk_ids`, section 8), so the records of one client session or
   one quorum member can be followed across threads.
5. **Ground truth for log parsing.** Each log call keeps its raw `message_template` (Logback hands
   it over), its `message_arguments`, its exact source location (`caller`) and two hashed statement
   keys.
6. **Comparable across runs.** Random ids (`*_id`) join records within a run; stable keys
   (`*_key`, `statement_id`, `ext.location_id`) align the same test and statement across runs.
7. **Nothing omitted.** Every field is present on every record; `null`, `{}` or `[]` when it does
   not apply. Messages are never truncated or masked.

## 2. Files

```
OUTPUT_DIR/
├── app-logs.jsonl       stream = app      ZooKeeper code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (Maven's console), surefire-reports/ (reports, <Class>-output.txt)
```

- UTF-8, one JSON object per line, `\n` line ends.
- Files are written in emission order per JVM. The **total order** of a run is
  `(process.started_at, seq)`; never order by `timestamp` (threads can make it go backwards).
- A run has one **process** (test JVM) per test class: ZooKeeper's own Surefire setting
  `reuseForks=false` (section 6). By default JVMs run one after another (`FORK_COUNT=1`); with
  `FORK_COUNT` > 1 several JVMs append to the same two files at once, each record with a single
  append-mode write, so lines never interleave but the records of different JVMs do.
- ZooKeeper sets `redirectTestOutputToFile=true`, so the test JVMs' console (Logback's `CONSOLE`
  appender and every `System.out` print) is in `raw/surefire-reports/<Class>-output.txt`, not in
  `raw/console.log`.

## 3. Example

*Not run yet.* After the reference run, put here one application record from
`data/zookeeper/output/sample/app-logs.jsonl` (preferably a quorum record with `context.myid` and
non-empty `ext.zk_ids`) and the `test_finished` lifecycle record of the same test session from
`harness-logs.jsonl`.

Every record has the fields of section 4 in this order: `schema_version`, `schema_extension`,
`record_id`, `run_id`, `project`, `process`, `seq`, `timestamp`, `stream`, `record_type`, `origin`,
`level`, `logger`, `message`, `message_template`, `message_arguments`, `exception`, `context`,
`statement_id`, `caller`, `thread`, `session`, `test`, `lifecycle`, `ext`.

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"zookeeper/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"zookeeper"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM. `module` is always `zookeeper-server`, the Maven module whose tests run. One JVM runs one test class. |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC, µs | Wall-clock time of the event. Log records carry Logback 1.3's event `Instant` (microseconds on Linux). Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | string \| null | ZooKeeper module (artifactId) of the emitting code: `zookeeper-server`, `zookeeper-jute`. |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `test-classes`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logback logger name (`org.apache.zookeeper.server.NIOServerCnxnFactory`, `org.apache.zookeeper.server.quorum.QuorumPeer`, `org.apache.zookeeper.audit.Slf4jAuditLogger`…); `logpath.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | Rendered text (`ILoggingEvent.getFormattedMessage()`), stack trace excluded. |
| `message_template` | The message **as written in the statement** (`ILoggingEvent.getMessage()`, e.g. `Expiring session 0x{}, timeout of {}ms exceeded`); for statements without arguments or built by concatenation, the rendered message (section 8); `null` for console and lifecycle records. |
| `message_arguments` | String value of each argument, in order (`[]` when there is none); `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | SLF4J MDC of the logging thread; `{}` when empty. ZooKeeper sets one key, `myid`: the quorum server id on peer threads (`QuorumPeerConfig`), and `host:port` of the server on a client's `SendThread` (`ClientCnxn`). |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code. `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, stable also for statements that concatenate values into their message (section 8). |
| `thread` | `{name, id}` of the emitting thread. ZooKeeper thread names carry server ids and addresses (`QuorumPeer[myid=1](plain=…)`, `SendWorker:2`, `main-SendThread(127.0.0.1:11222)`). |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `engine` is always `junit-jupiter`; `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what ZooKeeper would log in production; everything caused by
testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was loaded
from** (its class's code source), never from package or logger names: ZooKeeper's tests share the
`org.apache.zookeeper` packages with the code they test, and the test utilities (`ClientBase`,
`QuorumBase`, `QuorumPeerTestBase`, `PortAssignment`, `LoggerTestTool`) live in the same packages
too.

The emitting code is the `caller` frame. If that frame is JDK code (an uncaught exception handler…),
the first non-JDK frame below it is classified instead (`platform_caller`).

The application classpath is the **compile + runtime classpath of `zookeeper-server`**, recorded
with `mvn dependency:build-classpath` when the image is built (`/opt/logextract/app-classpath.txt`,
41 entries). Compile scope is needed because `zookeeper-server` declares Jetty, Jackson, jline,
metrics-core, commons-cli and snappy as `provided`: the admin server, the CLI and optional features
use them in production, where the distribution ships them.

| Code location | `origin.category` | File |
|---|---|---|
| `zookeeper-server/target/classes` (the module under test) | `app` | **app** |
| A ZooKeeper jar (`org/apache/zookeeper/...` in the local repository) on the application classpath: `zookeeper-jute` | `app` | **app** |
| Any other jar on the application classpath: Netty (incl. tcnative, epoll), Jetty, Jackson, Logback, SLF4J, commons-io, commons-cli, metrics-core, jline, snappy-java, servlet API, annotations | `app_library` | **app** |
| `zookeeper-server/target/test-classes` (tests, `ClientBase`, `QuorumBase`, `PortAssignment`…) | `test` | harness |
| A ZooKeeper jar that is not on the application classpath (`*-tests.jar`; none in this build) | `test` | harness |
| Any other jar not on the application classpath: JUnit (Jupiter, Platform, 4.13), Mockito, Byte Buddy, JMockit, Kerby (Kerberos KDC), Bouncy Castle, Nimbus JOSE, Hamcrest, commons-collections4, Burningwave, Surefire | `test_library` | harness |
| JDK code with no non-JDK caller | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`org.apache.zookeeper.*` / `org.apache.jute.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

Counts per category and resolution in the reference run: *not run yet*.

Consequences worth knowing:

- `ClientBase` / `QuorumBase` are test code, but the `ZooKeeperServer`, `QuorumPeer`s and
  `ZooKeeper` clients they start are production code running in the test JVM: their logs are `app`
  records, attributed to the active test (section 6). This is expected to be the bulk of the
  application stream.
- A ZooKeeper class called **by a test** still logs to `app-logs.jsonl`; that is the point: those
  are the application's logs for that test.
- `ZKTestCase`'s `STARTING` / `FINISHED` lines around every test are test code: harness.
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the
  `println` call site.
- Console lines written by Logback's `CONSOLE` appender are not recorded twice: the logging event
  itself is the record.

## 6. Sessions: grouping and correlation

**Process model.** ZooKeeper configures Surefire with `reuseForks=false` and
`forkCount=${surefire-forkcount}` (8 in the root `pom.xml`; ZooKeeper's CI job for the Java tests
passes `-Dsurefire-forkcount=1`). Every test class runs in a **new JVM**. The harness keeps
`reuseForks=false` and runs one JVM at a time by default, as the CI job (`FORK_COUNT`, section 10).
A run of N classes therefore has N processes (`process.module` = `zookeeper-server` for all of
them, process key `process:zookeeper-server`). No class shares a JVM, static state or a logging
configuration with another class.

A **session** is the innermost test-execution node that was running when the record was emitted.
Sessions nest:

```
process     one test JVM (= one test class)          key  process:zookeeper-server
└── container   top-level test class                 key  [engine:junit-jupiter]/[class:org.apache.zookeeper.test.QuorumTest]
    ├── container   @ParameterizedTest template      key  …/[test-template:testX(…)]
    │   └── test        one invocation               key  …/[test-template:testX(…)]/[test-template-invocation:#1]
    └── test        one test method                  key  …/[method:testDeleteWithChildren()]
```

zookeeper-server has no `@Nested` classes and no class templates (JUnit 5.6.2).

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, discovery, shutdown), `container` (class-level), `test` (one test including its `@BeforeEach` / `@AfterEach`). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeAll` / `@AfterAll`. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread while the node was running; `none` at process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after a class started, before its first test finished: class initialisation, `@BeforeAll` |
| `before_each` | after a test started, before its body: instance creation, `@BeforeEach` (`ClientBase.setUp` starts a server; `QuorumBase` starts the peers) |
| `test_body` | inside the test method |
| `after_each` | after the body: `@AfterEach` (server and quorum shutdown) |
| `after_all` | after at least one test of the class finished: between tests, `@AfterAll` |

Tests of one JVM run **sequentially** (zookeeper-server configures no parallel JUnit execution), so
exactly one node is active at a time and every record, whatever its thread, is attached to it.
ZooKeeper logs mostly from other threads: the NIO / Netty selector and worker threads, the request
processor pipeline (`SyncThread`, `CommitProcessor`, `ProcessThread`), session expiry
(`SessionTracker`), leader election (`WorkerSender`, `WorkerReceiver`, `QuorumConnectionThread`),
quorum peers (`QuorumPeer[myid=N]`, `LearnerHandler`, `SendWorker`, `RecvWorker`) and the client's
`SendThread` / `EventThread`. Share of `concurrent` application records in the reference run: *not
run yet*. A daemon thread that is still running when its test ends is attributed to whatever runs
next (usually the `after_each` shutdown of the same test, sometimes the next test); filter on
`attribution = "test_thread"` for strict causality.

**Joining logs with outcomes.** An application record does not carry its test's result (it is not
known yet when the line is logged). Take the `test_finished` records from `harness-logs.jsonl` and
join `lifecycle.status` onto `app-logs.jsonl` by `session.id` (test level), or the
`container_finished` records by `session.class_session_id` (class level).
[USAGE.md](USAGE.md#6-reading-the-logs) has ready-made `jq` and pandas snippets.

## 7. Lifecycle events

Written by the harness into `harness-logs.jsonl`, each in the session of the node it describes.

| `lifecycle.event` | Scope | `status` | Notes |
|---|---|---|---|
| `process_started` | process | null | `seq` 1 of every JVM; `details`: `runtime_version`, `runtime_vendor`, `os`, `log_level` |
| `plan_started` | process | null | `details.tests_found` |
| `container_started` | container | null | test class, parameterised-test template |
| `test_started` | test | null | |
| `phase_started` | test | null | on entering `test_body` and `after_each`; `details.phase` |
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; abort reason (a failed assumption) in `reason` |
| `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure (e.g. a failing `@BeforeAll`) in `exception` |
| `skipped` | skipped node | `SKIPPED` | `reason` (the `@Disabled` text); the node gets its own session holding only this record |
| `reporting_entry` | any | null | JUnit `TestReporter` entries in `details` |
| `plan_finished` | process | `FAILED` if a test or class failed, else `SUCCESSFUL` | once per JVM; `details`: `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

One test produces, with its application records at the `seq` positions in between:

```
test_started    (phase before_each)
phase_started   (phase test_body)
phase_started   (phase after_each)
test_finished   SUCCESSFUL | FAILED | ABORTED
```

A test whose `@BeforeEach` fails has no `phase_started`: `test_finished` (`FAILED`) follows in
`before_each`. A class whose `@BeforeAll` fails has only `container_started` and
`container_finished` (`FAILED`). This is the behaviour of the shared listener code; for ZooKeeper it
has not been checked with probe classes yet (USAGE.md, section 7, V7).

## 8. Extension fields

The `zookeeper/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for per-JVM timelines. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |
| `zk_ids` | `{session_ids, zxids, server_ids}` | ZooKeeper identifiers the record mentions (below). All three lists empty on lifecycle records. |

**`zk_ids`.** ZooKeeper prints client session ids and zxids alike as `0x<hex>`
(`Long.toHexString`), so they are told apart by the words in front of them. The patterns
([ZkIds.java](extractor/src/main/java/logpath/logextract/ZkIds.java)) come from the earlier
ZooKeeper capture prototype of this research and are checked by
[ZkIdsCheck.java](extractor/src/main/java/logpath/logextract/ZkIdsCheck.java) (32 cases from real
ZooKeeper 3.9 messages and thread names) every time the image is built; the build fails if one
fails.

| List | Taken from | Normalised to |
|---|---|---|
| `session_ids` | `session`, `sessionid`, `session id`, `session closing`, `revalidating client` followed by `0x<hex>`; `0x0` (no session yet) is left out | `0x` + lower-case hex without leading zeros |
| `zxids` | `zxid`-words (`zxid`, `pzxid`, `lastProcessedZxid`, `zxid of leader is`…), the messages that name a zxid without the word (`Snapshotting:`, `Getting a diff from the leader`, `first proposal`, `Committing`…), three messages that print it without `0x`, and txn log / snapshot file names (`log.<hex>`, `snapshot.<hex>`) | same |
| `server_ids` | the MDC value `myid` of the logging thread when it is a number; server ids in the thread name (`QuorumPeer[myid=1]`, `WorkerReceiver[myid=2]`, `ProcessThread(sid:3 …)`, `SyncThread:1`, `CommitProcessor:1`, `SendWorker:2`, `RecvWorker:2`, `QuorumConnectionReqThread-2`…); `sid`, `myid`, `server id`, `leader` followed by a decimal number in the text (not IP addresses) | decimal digits |

The text searched is the message, then the message of every exception along the cause chain. On
`stdout` / `stderr` records only the line and the thread name are used (the MDC is not read there).
Each list keeps the order of first appearance without duplicates. Worker indexes in thread names
(`NIOWorkerThread-3`, `CommitProcWorkThread-2`) are not server ids. Extraction is heuristic: a
message that prints an id with words not in these patterns is not recognised.

**Why `location_id`.** Most ZooKeeper statements use SLF4J placeholders, but some build their
message by string concatenation (`LOG.debug("Closing session: 0x" + Long.toHexString(getSessionId()))`
in `ZooKeeper.close`; 19 single-line statements of this kind in `zookeeper-server`'s main code, by a
simple search). For those, `message_template` is the rendered text, so the standard's
`statement_id` changes with the data the statement printed.
Number of code locations versus distinct `statement_id` values in the reference run: *not run yet*.
Use `location_id` as the event key when comparing runs; use `statement_id` when the template itself
matters.

**No markers, no key-value pairs.** ZooKeeper 3.9.7 uses neither SLF4J markers nor SLF4J 2's
fluent key-value API (checked in the sources), so the extension has no `markers` / `key_values`
fields.

## 9. run.json

Written once, after the last JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `3.9.7`; `0cc8919035e246f6a6e3ebb4ef1df15c4243bce7` (tag `release-3.9.7`), from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor (11.0.29, Eclipse Adoptium), OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `maven_offline`, `root_log_level`, `fork_count` (`FORK_COUNT`), `reuse_forks` (false), `fork_timeout_s` (`FORK_TIMEOUT`, 0 = none), `test_modules`. |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if any JVM did not reach `plan_finished` (e.g. killed by the fork timeout) or Maven failed. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}` per JVM (= per test class), in start order. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | The Maven invocation: `label` (`selected` or the scope), `test` pattern and `maven_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from ZooKeeper's own `mvn test` in `zookeeper-server`, and why.
Everything below happens inside the image only; no file of the repository is changed.

1. **Scope: the `zookeeper-server` module.** Only `zookeeper-server`'s tests run: 341 of the
   repository's 362 `*Test.java` classes. The modules it depends on (the parent and
   `zookeeper-jute`) are built and installed, and jute's code logs into `app-logs.jsonl` while the
   server tests run, but its own 3 test classes are not run. The other modules with tests
   (`zookeeper-recipes`, `zookeeper-prometheus-metrics`, `zookeeper-compatibility-tests`, the
   `zookeeper-contrib` modules of the `full-build` profile) and the C client's cppunit tests are out
   of scope.
2. **Logging configuration.** Every test JVM uses `/opt/logextract/logback-extract.xml`
   (`-Dlogback.configurationFile`), generated at image build time from `zookeeper-server`'s own
   `src/test/resources/logback.xml` by
   [docker/make-logback-config.sh](docker/make-logback-config.sh). Everything of the original stays:
   the `CONSOLE` appender with its pattern and `INFO` threshold, which `LoggerTestTool` looks up by
   name on the root logger and whose layout it reuses. Three changes, each guarded so the image build
   fails if the upstream line changed:
   - the root logger also writes to the JSONL appender (`logpath.logextract.LogbackJsonlAppender`);
   - the root level comes from `LOGEXTRACT_ROOT_LEVEL` (default `INFO`, as upstream);
   - `org.apache.zookeeper` and `org.apache.jute` are set to `LOG_LEVEL` (default `DEBUG`, so
     ZooKeeper's debug statements are captured; upstream inherits `INFO`). The console threshold
     stays `INFO`, so `<Class>-output.txt` shows what upstream's run shows. Tests that change a
     logger level at run time (`LoggerTestTool` sets the root and the named logger to `INFO`) still
     do so, as without the harness.
3. **How tests are started.** Classes are compiled when the image is built (`mvn install -pl
   zookeeper-server -am -DskipTests`, static checks skipped); a run executes `mvn -o surefire:test`
   in the module. With an empty `TEST_CLASSES` no `-Dtest` is passed, so Surefire uses ZooKeeper's
   own include (`**/*Test.java`).
4. **JVM options.** `zookeeper-server` fixes `<argLine>-Xmx512m -Dtest.junit.threads=…
   -Dzookeeper.junit.threadid=${surefire.forkNumber} -javaagent:${org.jmockit:jmockit:jar}</argLine>`
   in its `pom.xml`, so `-DargLine` would be ignored. The image appends ` ${logextract.argLine}` to
   that line (guarded: the build fails if the line changed) and checks with `help:effective-pom`
   that the result resolves; `run-tests.sh` sets `logextract.argLine` to the logging configuration,
   the levels, JUnit extension auto-detection and `RUNTIME_OPTS`. Upstream's options come first and
   are unchanged. Because `surefire:test` runs without the lifecycle, `run-tests.sh` passes the JMockit
   jar path (`-Dorg.jmockit:jmockit:jar=…`, recorded at build time in
   `/opt/logextract/jmockit-agent.txt`) explicitly.
5. **Fork strategy.** One JVM per test class (`reuseForks=false`, unchanged). `forkCount` is
   `FORK_COUNT`, default **1** as ZooKeeper's CI job for the Java tests
   (`-Dsurefire-forkcount=1`), instead of the pom default 8: sequential JVMs keep each JVM's records
   contiguous in the files, keep timing closer to CI and keep runs comparable (lesson L10).
   `FORK_COUNT=8` gives upstream's local default and a much shorter whole-suite run; compare only runs
   with the same setting. `-Dtest.junit.threads` follows `FORK_COUNT`, so `PortAssignment` splits
   the port range as upstream does for that fork count.
6. **No re-runs of failing tests.** CI passes `-Dsurefire.rerunFailingTestsCount=5`; the harness
   does not (lesson L1): every test runs once and its first outcome is recorded. Flaky tests can
   therefore fail here where CI would pass them on a re-run. The build fails if upstream's POMs ever
   configure re-runs themselves.
7. **No fork timeout by default.** Upstream configures none; `FORK_TIMEOUT` (seconds, default 0 =
   none) can set Surefire's `forkedProcessTimeoutInSeconds`. A killed JVM makes the run incomplete
   (exit 3).
8. **Runtime.** JDK 11 (Temurin 11.0.29) and Maven 3.9.11, as ZooKeeper's CI job for the Java tests
   (`.github/workflows/ci.yaml`, `full-build-java-tests`, JDK 11). The extractor is compiled for
   Java 11.
9. **Unprivileged user.** Tests run as user `zookeeper` (uid 1000), not root: some tests check
   file permissions (`ZKUtilTest#testUnreadableFileInput`), which root bypasses. The output
   directory must be writable by uid 1000.
10. **Clean state per run.** `run-tests.sh` deletes `target/surefire-reports` and the tests' data
    directory `target/surefire` (`build.test.dir`) before Surefire starts, so every run starts from
    the state of a fresh build.
11. **Warm-up.** The Dockerfile ends with a warm-up run (`PathUtilsTest`, `SessionTest`) that must
    exit 0, as the procedure requires. It runs tests, so the image built so far was built with
    `--build-arg WARMUP=false`, which skips it; Surefire's JUnit Platform provider is fetched with
    `dependency:get` either way so that containers can run Maven offline.

## 11. Known gaps

- **Nothing has been run yet.** No test class has run with this harness, so none of the checks
  that need a run (USAGE.md, section 7: V2–V8, V10, parts of V9 and V11) have been made, and the
  records' contents, routing and session placement are unverified for ZooKeeper. The extractor is
  the one used by the other harnesses (adapted to Logback 1.3 and Java 11) and compiles; the image
  builds.
- **JUnit 4 tests are not run, as upstream.** 11 classes use JUnit 4's `org.junit.Test` for some
  or all of their methods (`EnforceAuthenticationTest`, `StatsTrackTest`, `QuotasTest`, the
  `server.controller` tests…), 5 of them with no Jupiter test at all. zookeeper-server has no
  `junit-vintage-engine`, so Surefire's JUnit Platform provider does not run them, with or without
  the harness (by reading the build; not confirmed by a run). A `TEST_CLASSES` naming only such a
  class ends with exit 2. The image build fails if the vintage engine ever appears on the test
  classpath.
- **Concatenated messages.** For statements that build their text with `+`, or that call SLF4J
  without arguments, `message_template` equals the rendered message and `message_arguments` is
  `[]`. Use `ext.location_id` as the stable key (section 8).
- **Arguments rendered at append time.** `message_arguments` are the arguments' `toString()` when
  the appender runs; mutable objects can change between SLF4J's rendering and that moment.
  `message` is always exact.
- **Background threads.** Servers, quorum peers and clients log from their own threads, and their
  number of records per test depends on timing (session ticks, election rounds, ping intervals,
  reconnects). Records of threads that outlive their test (a peer still shutting down, a client
  reconnecting) are attributed to whatever runs next. Filter on `attribution = "test_thread"` and use
  `ext.location_id` when comparing runs.
- **Logger levels changed by tests.** `LoggerTestTool` sets the root logger and the logger it
  watches to `INFO` and does not restore them; until the JVM ends (the end of the class), DEBUG
  records of that logger are no longer captured. One JVM per class limits the effect to that
  class.
- **`zk_ids` is heuristic** (section 8).
- **`timestamp` order.** Logback 1.3 stamps events with microsecond `Instant`s, so the millisecond
  problem of older backends should not occur; threads can still make `timestamp` go backwards in
  `seq` order. Whether the validator reports `timestamp_order` is *not run yet*.
- **Console of the test JVMs in `raw/`.** Because of `redirectTestOutputToFile`, Surefire writes
  each class's console to `<Class>-output.txt`; the JSONL files hold the same lines as records.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Surefire's
  `raw/surefire-reports/*.dumpstream` files hold what Surefire saw.
- **The whole suite was not run.** The representative selection is 11 classes (114 test methods by
  source count; [scripts/sample-classes.txt](scripts/sample-classes.txt)), not run yet either. The
  whole `zookeeper-server` suite (about 335 runnable classes, ~1,700 test methods plus parameter
  rows) was estimated, not run (USAGE.md, section 7, *Cost of the whole suite*).
