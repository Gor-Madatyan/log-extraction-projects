# hadoop log record schema

Every log line produced while Apache Hadoop's HDFS tests run (module `hadoop-hdfs`, Hadoop 3.5.0)
is written as one JSON object (one line) to one of two files. This page describes what a record
contains, which file it goes to, and how records are grouped into **sessions** and joined with the
test executions that produced them.

The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`hadoop/1.0.0` extension**, which only adds three fields under `ext`. Logs of Hadoop can therefore
be loaded and compared with the same code as every other LogPath project.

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

1. **Two streams, one schema.** `app-logs.jsonl` holds what Hadoop itself logs (HDFS, Hadoop Common,
   the HDFS client, and the libraries they run with); `harness-logs.jsonl` holds everything caused
   by testing. Both use the same record layout and share one sequence counter per test JVM, so they
   can be merged back into the exact emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method, one test class (or parameterised class / method template), or the JVM itself.
   Grouping by `session.id` gives batches of related log entries.
3. **Correlation with test executions.** Application records carry the same `session.id`,
   `session.key` and `test` fields as the lifecycle events (start, phase, finish, status, duration,
   failure) of the test they belong to, so every application line can be labelled with its test and
   that test's outcome.
4. **Ground truth for log parsing.** Each log call keeps its raw `message_template` (recovered from
   SLF4J, section 8), its `message_arguments`, its exact source location (`caller`) and two hashed
   statement keys.
5. **Comparable across runs.** Random ids (`*_id`) join records within a run; stable keys
   (`*_key`, `statement_id`, `ext.location_id`) align the same test and statement across runs.
6. **Nothing omitted.** Every field is present on every record; `null`, `{}` or `[]` when it does
   not apply. Messages are never truncated or masked.

## 2. Files

```
OUTPUT_DIR/
├── app-logs.jsonl       stream = app      Hadoop code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), surefire-reports/
```

- UTF-8, one JSON object per line, `\n` line ends.
- Files are written in emission order. The **total order** of a run is
  `(process.started_at, seq)`; never order by `timestamp` (threads can make it go backwards, and
  log4j stamps events in milliseconds, section 11).
- A run has one **process** (test JVM) per test class: Hadoop's own Surefire setting
  `reuseForks=false` (section 6). JVMs run one after another and append to the same two files.
- `raw/surefire-reports/` holds Surefire's XML / text reports and, because Hadoop sets
  `redirectTestOutputToFile`, each class's console output in `<Class>-output.txt`.

## 3. Example

An application record from the reference run of the representative selection
(`data/hadoop/output/sample`): a DataNode transfer thread logs while
`TestAppendDifferentChecksum#testAlgoSwitchRandomized` runs. The template and its arguments come
from the SLF4J call `LOG.debug("writeBlock receive buf size {} tcp no delay {}", …)`.

```json
{
  "schema_version": "1.0.0", "schema_extension": "hadoop/1.0.0",
  "record_id": "8fa738f8-efca-4518-810e-3490c8d570d5:3931",
  "run_id": "8852fc26-b78e-46ba-899b-e005da9d2b98", "project": "hadoop",
  "process": {"id": "8fa738f8-efca-4518-810e-3490c8d570d5", "pid": 108, "module": "hadoop-hdfs",
              "started_at": "2026-12-07T11:25:53.500148Z"},
  "seq": 3931, "timestamp": "2026-12-07T11:25:56.884000Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "hadoop-hdfs", "artifact": "classes", "resolution": "code_source"},
  "level": "DEBUG", "logger": "org.apache.hadoop.hdfs.server.datanode.DataNode",
  "message": "writeBlock receive buf size 65536 tcp no delay true",
  "message_template": "writeBlock receive buf size {} tcp no delay {}",
  "message_arguments": ["65536", "true"],
  "exception": null, "context": {},
  "statement_id": "e512b822261143ea",
  "caller": {"class": "org.apache.hadoop.hdfs.server.datanode.DataXceiver", "method": "writeBlock",
             "file": "DataXceiver.java", "line": 748},
  "thread": {"name": "DataXceiver for client DFSClient_NONMAPREDUCE_-1103847486_1 at /127.0.0.1:58240 [Receiving block BP-1290643936-172.17.0.2-1796642754358:blk_1073741825_1001]",
             "id": 154},
  "session": {"id": "6802b4dc-23f9-44cf-80c3-250dbcf1f15e",
              "key": "[engine:junit-jupiter]/[class:org.apache.hadoop.hdfs.TestAppendDifferentChecksum]/[method:testAlgoSwitchRandomized()]",
              "scope": "test", "parent_id": "477c1ade-5381-479c-a364-9c8fafe0f659",
              "class_session_id": "477c1ade-5381-479c-a364-9c8fafe0f659",
              "phase": "test_body", "attribution": "concurrent"},
  "test": {"engine": "junit-jupiter", "class": "org.apache.hadoop.hdfs.TestAppendDifferentChecksum",
           "class_key": "[engine:junit-jupiter]/[class:org.apache.hadoop.hdfs.TestAppendDifferentChecksum]",
           "method": "testAlgoSwitchRandomized", "display_name": "testAlgoSwitchRandomized()"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 3383.852, "logging_api": "slf4j", "location_id": "ccd2f6b338ef7e5b"}
}
```

The lifecycle record that closes the same test session, in `harness-logs.jsonl` (same `session.id`):

```json
{
  "schema_version": "1.0.0", "schema_extension": "hadoop/1.0.0",
  "record_id": "8fa738f8-efca-4518-810e-3490c8d570d5:9615",
  "run_id": "8852fc26-b78e-46ba-899b-e005da9d2b98", "project": "hadoop",
  "process": {"id": "8fa738f8-efca-4518-810e-3490c8d570d5", "pid": 108, "module": "hadoop-hdfs",
              "started_at": "2026-12-07T11:25:53.500148Z"},
  "seq": 9615, "timestamp": "2026-12-07T11:26:02.062126Z",
  "stream": "harness", "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO", "logger": "logpath.lifecycle",
  "message": "Test finished: org.apache.hadoop.hdfs.TestAppendDifferentChecksum#testAlgoSwitchRandomized [testAlgoSwitchRandomized()] -> SUCCESSFUL",
  "message_template": null, "message_arguments": null, "exception": null, "context": {},
  "statement_id": null, "caller": null,
  "thread": {"name": "main", "id": 1},
  "session": {"id": "6802b4dc-23f9-44cf-80c3-250dbcf1f15e",
              "key": "[engine:junit-jupiter]/[class:org.apache.hadoop.hdfs.TestAppendDifferentChecksum]/[method:testAlgoSwitchRandomized()]",
              "scope": "test", "parent_id": "477c1ade-5381-479c-a364-9c8fafe0f659",
              "class_session_id": "477c1ade-5381-479c-a364-9c8fafe0f659",
              "phase": "after_each", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "org.apache.hadoop.hdfs.TestAppendDifferentChecksum",
           "class_key": "[engine:junit-jupiter]/[class:org.apache.hadoop.hdfs.TestAppendDifferentChecksum]",
           "method": "testAlgoSwitchRandomized", "display_name": "testAlgoSwitchRandomized()"},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 5304.313, "reason": null, "details": {}},
  "ext": {"elapsed_ms": 8561.979, "logging_api": null, "location_id": null}
}
```

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"hadoop/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"hadoop"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM. `module` is always `hadoop-hdfs`, the Maven module whose tests run. One JVM runs one test class. |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC, µs | Wall-clock time of the event; log records carry log4j's millisecond time. Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | string \| null | Hadoop module (artifactId) of the emitting code: `hadoop-hdfs`, `hadoop-common`, `hadoop-hdfs-client`, `hadoop-auth`… |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `test-classes`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR` `FATAL`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | log4j logger name (`org.apache.hadoop.hdfs.server.datanode.DataNode`, `org.apache.hadoop.hdfs.server.namenode.FSNamesystem.audit`…); `logpath.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`writeBlock receive buf size {} tcp no delay {}`) for SLF4J calls with arguments; the rendered message for every other log call (section 8); `null` for console and lifecycle records. |
| `message_arguments` | String value of each argument, in order (exception argument removed, as SLF4J does); `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | log4j MDC / event properties of the thread; `{}` when empty. HDFS sets none in the selection. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code. `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, stable also for statements that concatenate values into their message (section 8). **Use it as the event key for Hadoop.** |
| `thread` | `{name, id}` of the emitting thread (Hadoop thread names carry block ids, ports and client names). |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what Hadoop would log in production; everything caused by testing
goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was loaded from**
(its class's code source), never from package or logger names: HDFS tests share the
`org.apache.hadoop.hdfs` packages with the code they test, and the test utilities
(`MiniDFSCluster`, `DFSTestUtil`, `GenericTestUtils`) live in the same packages too.

The emitting code is the `caller` frame. If that frame is JDK code (a JUL logger, an uncaught
exception handler…), the first non-JDK frame below it is classified instead (`platform_caller`).

The application classpath is the **compile + runtime classpath of `hadoop-hdfs`**, recorded with
`mvn dependency:build-classpath` when the image is built (`/opt/logextract/app-classpath.txt`, 140
entries). Compile scope is needed because `hadoop-hdfs` declares `hadoop-common` as `provided`: in
production it runs next to it.

| Code location | `origin.category` | File |
|---|---|---|
| `hadoop-hdfs/target/classes` (the module under test) | `app` | **app** |
| A Hadoop jar (`org/apache/hadoop/...` in the local repository) on the application classpath: `hadoop-common`, `hadoop-hdfs-client`, `hadoop-auth`, `hadoop-annotations`… | `app` | **app** |
| Any other jar on the application classpath: Jetty, Netty, Guava, protobuf, Jackson, commons-*, reload4j, SLF4J, ZooKeeper, Curator… | `app_library` | **app** |
| `hadoop-hdfs/target/test-classes` (tests, `MiniDFSCluster`, `DFSTestUtil`…) | `test` | harness |
| A Hadoop jar that is not on the application classpath: test jars (`hadoop-common-3.5.0-tests.jar` with `GenericTestUtils`, `hadoop-hdfs-client-…-tests.jar`), `hadoop-minikdc` | `test` | harness |
| Any other jar not on the application classpath: JUnit, Mockito, AssertJ, Surefire, Kerby (MiniKdc)… | `test_library` | harness |
| JDK code with no non-JDK caller | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`org.apache.hadoop.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

In the reference run every record was resolved from its code source (`resolution = code_source`):
180,684 `app` and 795 `app_library` records (Jetty) in `app-logs.jsonl`; 936 `test`
and 310 `harness` records in `harness-logs.jsonl`; no `unknown`.

Consequences worth knowing:

- `MiniDFSCluster` is test code, but the NameNode, DataNodes and JournalNodes it starts are
  production code running in the test JVM: their logs are `app` records, attributed to the active
  test (section 6). This is the bulk of the application stream.
- A Hadoop class called **by a test** still logs to `app-logs.jsonl`; that is the point: those are
  the application's logs for that test.
- The `DFSClient` / `DataStreamer` code a test uses to read and write files is `hadoop-hdfs-client`,
  an application module: its logs are in the app file.
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the
  `println` call site.
- Console lines written by log4j's console appender are not recorded twice: the logging event
  itself is the record.

## 6. Sessions: grouping and correlation

**Process model.** Hadoop configures Surefire with `forkCount=1` and `reuseForks=false`
(`hadoop-project/pom.xml`): every test class runs in a **new JVM**, one class after another. A run
of N classes therefore has N processes (`process.module` = `hadoop-hdfs` for all of them, process
key `process:hadoop-hdfs`). No class shares a JVM, static state or a logging configuration with
another class. The harness keeps this setting.

A **session** is the innermost test-execution node that was running when the record was emitted.
Sessions nest:

```
process     one test JVM (= one test class)          key  process:hadoop-hdfs
└── container   top-level test class                 key  [engine:junit-jupiter]/[class:org.apache.hadoop.hdfs.TestFileAppend]
    ├── container   @ParameterizedTest template      key  …/[test-template:testCheck(boolean)]
    │   └── test        one invocation               key  …/[test-template:testCheck(boolean)]/[test-template-invocation:#1]
    └── test        one test method                  key  …/[method:testSimpleFlush()]

process
└── container   @ParameterizedClass template         key  [engine:junit-jupiter]/[class-template:org.apache.hadoop.hdfs.server.namenode.ha.TestHAFsck]
    └── container   one class invocation             key  …/[class-template-invocation:#1]
        └── test        one test method              key  …/[class-template-invocation:#1]/[method:testHaFsck()]
```

`@ParameterizedClass` (JUnit 5.13 class templates, 20 HDFS classes) run the whole class once per
parameter set; each invocation is a container of its own, and the template is the outermost
container (`test.class`, `session.class_session_id`).

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, discovery, shutdown), `container` (class-level), `test` (one test including its `@BeforeEach` / `@AfterEach`). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeAll` / `@AfterAll` (a cluster shared by the class starts and stops there). |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread while the node was running; `none` at process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after a class started, before its first test finished: class initialisation, `@BeforeAll` (shared `MiniDFSCluster` start-up) |
| `before_each` | after a test started, before its body: instance creation, `@BeforeEach` (per-test cluster start-up) |
| `test_body` | inside the test method |
| `after_each` | after the body: `@AfterEach` (cluster shutdown) |
| `after_all` | after at least one test of the class finished: between tests, `@AfterAll` |

Tests of one JVM run **sequentially** (hadoop-hdfs configures no parallel JUnit execution), so
exactly one node is active at a time and every record, whatever its thread, is attached to it. In
HDFS most application records come from other threads: the NameNode's IPC handlers, DataNode
`DataXceiver` and `PacketResponder` threads, heartbeats, the block report processor, the
asynchronous edit log, and the client's `DataStreamer`. In the reference run **85 % of the
application records are `concurrent`** (151,402 of 181,479). A daemon thread that is still running
when its test ends is attributed to whatever runs next (usually the `after_each` / `after_all`
shutdown of the same test); filter on `attribution = "test_thread"` for strict causality.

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
| `container_started` | container | null | test class, class-template invocation, parameterised-test template |
| `test_started` | test | null | |
| `phase_started` | test | null | on entering `test_body` and `after_each`; `details.phase` |
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; abort reason (a failed JUnit assumption, e.g. native code not available) in `reason` |
| `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure (e.g. a failing `@BeforeAll`) in `exception` |
| `skipped` | skipped node | `SKIPPED` | `reason` (e.g. `@Disabled("this is not implemented! See HDFS-2130")`); the node gets its own session holding only this record |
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
`container_finished` (`FAILED`). Both were checked with probe classes (USAGE.md, section 7).

## 8. Extension fields

The `hadoop/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for per-JVM timelines. |
| `logging_api` | `slf4j` \| `commons_logging` \| `log4j` \| `jul` \| null | The logging API the statement called (on `log` records; `null` otherwise). Tells which records can carry a real template. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

**How templates are recovered (`logging_api`).** Hadoop logs through SLF4J 1.7.36 into reload4j
1.2.22 (the maintained log4j 1.x). The SLF4J binding (`slf4j-reload4j`) renders the message itself
and hands log4j only the finished text, so a log4j appender never sees the template. The harness
adds a small Java agent (`-javaagent:logextract.jar`) that makes SLF4J's
`MessageFormatter.arrayFormat(String, Object[], Throwable)`, which every SLF4J formatting call
ends in, also hand its pattern and arguments to the harness; the appender uses them only if the
log4j event's message is the very string that call returned (object identity), so a template is
never attached to the wrong event. The binding itself is not replaced: Hadoop checks for it
(`GenericsUtil.isLog4jLogger` tests for `org.slf4j.impl.Reload4jLoggerAdapter`). Statements that
call another API (commons-logging, the log4j API directly) or SLF4J without arguments have no
separate template: their `message_template` is the rendered message, as the standard prescribes.
In the reference run all 181,473 application log records are `slf4j` calls; 117,349 (65 %) carry
a template that differs from the message. JUL output is not routed into log4j by HDFS (section 10)
and arrives as `stderr` lines.

**Why `location_id`.** Hadoop builds many messages by string concatenation
(`LOG.info("Assuming 'file' scheme for path " + s + " in configuration.")`,
`"Call: " + method + " took " + time + "ms"`, block and storage ids). For those, `message_template`
is the rendered text, so the standard's `statement_id` changes with the data the statement printed.
In the reference run the application's 181,479 records come from **610 code locations but 26,349
distinct `statement_id` values**. Use `location_id` as the event key for Hadoop; use
`statement_id` only when the template itself matters.

## 9. run.json

Written once, after the last JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `3.5.0`; `dbcc7cd797100e6b32cd84f85b53a5193a5f9af0` (tag `rel/release-3.5.0`), from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor (17.0.17, Eclipse Adoptium), OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `maven_offline`, `root_log_level`, `fork_count` (1), `reuse_forks` (false), `fork_timeout_s` (900), `message_templates`, `test_modules`. |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if any JVM did not reach `plan_finished` (e.g. killed by the fork timeout). **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}` per JVM (= per test class), in start order. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | The Maven invocation: `label` (`selected` or the scope), `test` pattern and `maven_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from Hadoop's own `mvn test` in `hadoop-hdfs`, and why.
Everything below happens inside the image only; no file of the repository is changed.

1. **Scope: the `hadoop-hdfs` module.** Only `hadoop-hdfs-project/hadoop-hdfs`'s tests run. The
   modules it depends on (hadoop-common, hadoop-auth, hadoop-hdfs-client, hadoop-kms, …; 12 in the
   reactor with `-am`) are built and installed, and their code logs into `app-logs.jsonl` while the
   HDFS tests run, but their own tests are not run. The rest of Hadoop (YARN, MapReduce, tools,
   the other HDFS modules) is out of scope.
2. **Logging configuration.** Every test JVM uses `/opt/logextract/log4j-extract.properties`
   (`-Dlog4j.configuration`), generated at image build time from `hadoop-hdfs`'s own
   `src/test/resources/log4j.properties` by [docker/make-log4j-config.sh](docker/make-log4j-config.sh).
   Everything of the original stays (console appender and pattern, the `PATTERNMATCHERAPPENDER`
   tests attach, audit and metrics loggers with their file appenders). Three changes, each guarded
   so the image build fails if the upstream line changed:
   - the root logger also writes to the JSONL appender (root level `LOGEXTRACT_ROOT_LEVEL`, default
     `INFO` as upstream);
   - the **non-additive** `FSNamesystem.audit`, `NameNodeMetricsLog` and `DataNodeMetricsLog`
     loggers also write to it (they never reach the root logger; the audit log is application
     output: 558 records in the reference run);
   - `org.apache.hadoop` is set to `LOG_LEVEL` (default `DEBUG`, so Hadoop's debug statements are
     captured; upstream inherits `INFO`). Tests that call `GenericTestUtils.setLogLevel` still
     override it for the loggers they name, as without the harness. The console therefore also
     shows debug lines.
3. **Template agent.** `-javaagent:logextract.jar` instruments SLF4J's `MessageFormatter` to hand
   over templates (section 8). It adds one static call before the method returns and changes
   nothing else. `MESSAGE_TEMPLATES=false` runs without it.
4. **How tests are started.** Classes are compiled when the image is built (`mvn install -pl
   hadoop-hdfs-project/hadoop-hdfs -am -DskipTests`); a run executes `mvn -o surefire:test` in the
   module. Hadoop fixes `<argLine>${maven-surefire-plugin.argLine}</argLine>`, so `-DargLine` would
   be ignored: the harness overrides that property with its upstream value (`-Xmx4096m -Xss4m
   -XX:+HeapDumpOnOutOfMemoryError` and the `--add-opens` list, resolved at build time into
   `/opt/logextract/upstream-argline.txt`) followed by its own options and `RUNTIME_OPTS`. With an
   empty `TEST_CLASSES` no `-Dtest` is passed, so Surefire uses Hadoop's own includes
   (`**/Test*.java`) and excludes. Lifecycle steps bound to `mvn test` that are not tests are not
   run (the `shelltest` bats driver needs `bats`, which the image does not have).
5. **Fork strategy unchanged.** One JVM per test class (`reuseForks=false`), `forkCount=1`, the
   900 s `surefire.fork.timeout` (`FORK_TIMEOUT`). The `parallel-tests` profile is not used, as in
   Hadoop's default build.
6. **Runtime.** JDK 17 (Temurin) and Maven 3.9.11, as Hadoop's CI (`dev-support/jenkins.sh`) and
   `BUILDING.txt`. No native code (`libhadoop`, no `-Pnative`): tests that need it abort through
   their assumptions (`TestDatanodeConfig#testMemlockLimit` in the selection).
7. **Unprivileged user.** Tests run as user `hadoop` (uid 1000), not root: several HDFS permission
   tests behave differently as root. The output directory must be writable by uid 1000.
8. **No JUL bridge.** HDFS never installs SLF4J's JUL bridge (only KMS does), so the harness does
   not either: `java.util.logging` output keeps going to `System.err` and is captured as `stderr`
   records, as it appears upstream.
9. **Clean state per run.** The image build ends with a warm-up run (`TestDFSUtil`,
   `TestHdfsAdmin`); its reports and the test data under `target/test`, `target/test-dir`,
   `target/log` and `target/tmp` are deleted, so every container starts from the state of a fresh
   build.

## 11. Known gaps

- **Concatenated messages.** For statements that build their text with `+`, or that call SLF4J
  without arguments, `message_template` equals the rendered message and `message_arguments` is
  `[]` (64,124 of 181,473 application log records in the reference run). Use `ext.location_id` as
  the stable key (section 8).
- **Arguments rendered at append time.** `message_arguments` are the arguments' `toString()` when
  the appender runs, microseconds after SLF4J rendered the message. Mutable objects can change in
  between: re-rendering the template with its arguments reproduced the message for all but 23 of
  117,349 templated records in the reference run (all `ipc.Server` "Served: …" lines, whose
  `ProcessingDetails` argument is still being updated). `message` is always exact.
- **Millisecond timestamps.** log4j 1.x stamps events in milliseconds; lifecycle and console
  records use microseconds. Together with concurrent threads this makes `timestamp` go backwards
  in `seq` order (the validator's only warning, `timestamp_order`). Order by `seq`.
- **Background threads.** Most application records come from server and client daemon threads
  (85 % `concurrent` in the reference run). Their number per test depends on timing (packet
  boundaries in `DataStreamer`, heartbeat and polling iterations), so record counts of cluster
  tests differ slightly between identical runs (USAGE.md, section 7). Filter on
  `attribution = "test_thread"` and use `ext.location_id` when comparing runs.
- **Metrics loggers.** `NameNodeMetricsLog` / `DataNodeMetricsLog` are captured when they log, but
  they log only every `dfs.namenode.metrics.logger.period.seconds` (600 s by default); no record
  appeared in the selection.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Surefire's
  `raw/surefire-reports/*.dumpstream` files hold what Surefire saw.
- **Surefire's per-class output files and class templates.** For `@ParameterizedClass` classes,
  Surefire's `<Class>-output.txt` keeps only the last invocation's console; the JSONL files hold
  all of them. Use the JSONL files, not `raw/`.
- **Offline runs need a resolvable host name.** With `docker run --network none` Docker does not
  put the container's host name into `/etc/hosts`, and every `MiniDFSCluster` test fails with
  `UnknownHostException`. Add `--hostname localhost` (USAGE.md, section 9).
- **The whole suite was not run.** The harness was checked on a representative selection of 13
  classes (58 tests; [scripts/sample-classes.txt](scripts/sample-classes.txt)) and on probe
  classes. The whole `hadoop-hdfs` suite (791 classes, ~4,800 test methods) was estimated, not run
  (USAGE.md, section 2).
