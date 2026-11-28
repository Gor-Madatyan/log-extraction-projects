# dependency-check log record schema

Every log line produced while OWASP dependency-check's tests run is written as one JSON object (one
line) to one of two files. This page describes what a record contains, which file it goes to, and
how records are grouped into **sessions** and joined with the test executions that produced them.

The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`dependency-check/1.0.0` extension**, which only adds three fields under `ext`. Logs of
dependency-check can therefore be loaded and compared with the same code as every other LogPath
project.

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

1. **Two streams, one schema.** `app-logs.jsonl` holds what dependency-check itself logs (and the
   libraries it runs with); `harness-logs.jsonl` holds everything caused by testing. Both use the
   same record layout and share one sequence counter per test JVM, so they can be merged back into
   the exact emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method, one test class (or nested / parameterised container), or the JVM itself.
   Grouping by `session.id` gives batches of related log entries.
3. **Correlation with test executions.** Application records carry the same `session.id`,
   `session.key` and `test` fields as the lifecycle events (start, phase, finish, status, duration,
   failure) of the test they belong to, so every application line can be labelled with its test and
   that test's outcome.
4. **Ground truth for log parsing.** Each log call keeps its raw `message_template`, its
   `message_arguments`, its exact source location (`caller`) and two hashed statement keys.
5. **Comparable across runs.** Random ids (`*_id`) join records within a run; stable keys
   (`*_key`, `statement_id`, `ext.location_id`) align the same test and statement across runs.
6. **Nothing omitted.** Every field is present on every record; `null`, `{}` or `[]` when it does
   not apply. Messages are never truncated or masked.

## 2. Files

```
OUTPUT_DIR/
├── app-logs.jsonl       stream = app      dependency-check code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), surefire-reports/<module>/
```

- UTF-8, one JSON object per line, `\n` line ends.
- Files are written in emission order. The **total order** of a run is
  `(process.started_at, seq)`; never order by `timestamp` (threads can make it go backwards).
- A run has one **process** (test JVM) per Maven module whose tests ran (`utils`, `core`, `cli`,
  `ant`, `maven`). JVMs run one after another.

## 3. Example

An application record from a real run (`dependency-check-core`, test
`EngineTest#testDatabaseRemainsOpenAfterUpdateFailure`), reformatted:

```json
{
  "schema_version": "1.0.0", "schema_extension": "dependency-check/1.0.0",
  "record_id": "425706e6-d802-4037-b9f6-14967c0da8d5:2155",
  "run_id": "fa5f2a88-fded-48cb-b901-4dea4d55e8f4", "project": "dependency-check",
  "process": {"id": "425706e6-d802-4037-b9f6-14967c0da8d5", "pid": 133, "module": "dependency-check-core",
              "started_at": "2026-11-27T17:32:14.576014Z"},
  "seq": 2155, "timestamp": "2026-11-27T17:32:25.079764Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "dependency-check-core", "artifact": "classes", "resolution": "code_source"},
  "level": "DEBUG", "logger": "org.owasp.dependencycheck.utils.WriteLock",
  "message": "Lock file created (main) 07476b537a4e7309b946c27cf0b2d4b2 @ 2026-11-27 17:32:25.079",
  "message_template": "Lock file created ({}) {} @ {}",
  "message_arguments": ["main", "07476b537a4e7309b946c27cf0b2d4b2", "2026-11-27 17:32:25.079"],
  "exception": null, "context": {},
  "statement_id": "08c5b6277be151ff",
  "caller": {"class": "org.owasp.dependencycheck.utils.WriteLock", "method": "lock",
             "file": "WriteLock.java", "line": 168},
  "thread": {"name": "main", "id": 3},
  "session": {"id": "73fd0843-02f8-48ea-ba9d-2c421266705b",
              "key": "[engine:junit-jupiter]/[class:org.owasp.dependencycheck.EngineTest]/[method:testDatabaseRemainsOpenAfterUpdateFailure(java.nio.file.Path)]",
              "scope": "test", "parent_id": "aae90e20-2c6e-4519-abc4-12cff805d413",
              "class_session_id": "aae90e20-2c6e-4519-abc4-12cff805d413",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "org.owasp.dependencycheck.EngineTest",
           "class_key": "[engine:junit-jupiter]/[class:org.owasp.dependencycheck.EngineTest]",
           "method": "testDatabaseRemainsOpenAfterUpdateFailure",
           "display_name": "testDatabaseRemainsOpenAfterUpdateFailure(Path)"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 10503.75, "markers": [], "location_id": "574055cfa6a0fb19"}
}
```

Fifty `seq` numbers later, `harness-logs.jsonl` holds the outcome of the same test. It carries the
**same `session.id`**, which is how application logs are joined with their test:

```json
{ "...": "...", "seq": 2205, "stream": "harness", "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO", "logger": "logpath.lifecycle",
  "message": "Test finished: org.owasp.dependencycheck.EngineTest#testDatabaseRemainsOpenAfterUpdateFailure [testDatabaseRemainsOpenAfterUpdateFailure(Path)] -> SUCCESSFUL",
  "session": {"id": "73fd0843-02f8-48ea-ba9d-2c421266705b", "scope": "test", "phase": "after_each", "...": "..."},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 192.927, "reason": null, "details": {}},
  "ext": {"elapsed_ms": 10623.727, "markers": [], "location_id": null} }
```

The whole session in emission order (`seq`, merged from both files):

```
2112 harness  test_started    phase before_each
2113 app      DEBUG  Properties loaded: …                     (BaseTest @BeforeEach: new Settings())
2114 app      DEBUG  Settings.getDataFile() - file: '/workspace/core/target/data'
2116 app      DEBUG  Connection String: 'jdbc:h2:file:…'       (BaseDBTestCase @BeforeEach)
2118 app      DEBUG  Lock file created (main) … @ …
2121 harness  phase_started   phase test_body
2122 app      DEBUG  Loaded Analyzer Archive Analyzer          (the test body)
 …
2205 harness  test_finished   SUCCESSFUL
```

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"dependency-check/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"dependency-check"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM. `module` is the Maven artifactId whose tests it runs: `dependency-check-utils`, `-core`, `-cli`, `-ant` or `-maven`. |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC, µs | Wall-clock time of the event. Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | string \| null | dependency-check module (artifactId) of the emitting code. |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `test-classes`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logger name; `logpath.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`Begin Analysis of '{}' ({})`); `null` for console and lifecycle records. When the code passes a ready-made string, the template is that string (section 11). |
| `message_arguments` | String value of each argument, in order; `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | SLF4J MDC of the thread; `{}` when empty. dependency-check itself sets none. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code. `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, so it is also stable for statements that concatenate values into their message (section 8). |
| `thread` | `{name, id}` of the emitting thread. |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what dependency-check would log in production; everything caused
by testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was
loaded from** (its class's code source), never from package or logger names: dependency-check's
tests share the `org.owasp.dependencycheck` packages with the code they test.

The emitting code is the `caller` frame. If that frame is JDK code (a JUL logger, an uncaught
exception handler…), the first non-JDK frame below it is classified instead (`platform_caller`).

| Code location | `origin.category` | File |
|---|---|---|
| `target/classes` or jar of a dependency-check module: `dependency-check-utils`, `-core`, `-cli`, `-ant`, `-maven` (listed in the image in `/opt/logextract/app-modules.txt`) | `app` | **app** |
| Third-party jar on the compile, provided or runtime classpath of at least one of those modules (Lucene, H2, Jackson, Apache HttpClient, open-vulnerability-clients, JCS, Velocity, Ant, Maven core, Logback…; `/opt/logextract/app-classpath.txt`) | `app_library` | **app** |
| `target/test-classes` of any module, and anything loaded from a module's `src/test` or `target/test-classes` at run time | `test` | harness |
| Third-party jar found only on test classpaths (JUnit, Mockito, Surefire, maven-plugin-testing-harness…) | `test_library` | harness |
| JDK code with no non-JDK caller | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`org.owasp.dependencycheck.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

Consequences worth knowing:

- A dependency-check class called **by a test** still logs to `app-logs.jsonl`; that is the point:
  those are the application's logs for that test.
- Lucene, H2 or HTTP-client lines triggered by dependency-check code are `app_library` (in the app
  file): they run in production too.
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the
  `println` call site.
- Console lines written by the Logback console appender are not recorded twice: the logging event
  itself is the record.

## 6. Sessions: grouping and correlation

A **session** is the innermost test-execution node that was running when the record was emitted.
Sessions nest:

```
process     one test JVM (= one Maven module)       key  process:dependency-check-core
└── container   top-level test class                key  [engine:junit-jupiter]/[class:org.owasp.dependencycheck.EngineTest]
    ├── container   @Nested class / parameterised template
    │   └── test        one invocation              key  …/[test-template:…]/[test-template-invocation:#1]
    └── test        one test method                 key  …/[method:testScanFile()]
```

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, discovery, shutdown), `container` (class-level), `test` (one test including its `@BeforeEach` / `@AfterEach`). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeAll` / `@AfterAll`. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread (the Engine's analyzer thread pool, HTTP client threads) while the node was running; `none` at process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after a class started, before its first test finished: class initialisation, `@BeforeAll` |
| `before_each` | after a test started, before its body: instance creation, `@BeforeEach` (`BaseTest` creates the `Settings`; `BaseDBTestCase` extracts the H2 database) |
| `test_body` | inside the test method |
| `after_each` | after the body: `@AfterEach` (`Settings.cleanup`) |
| `after_all` | after at least one test of the class finished: between tests, `@AfterAll` |

Tests of one JVM run **sequentially** (dependency-check configures no parallel test execution), so
exactly one node is active at a time and every record, whatever its thread, is attached to it. The
Engine analyses dependencies on a thread pool; those records carry the test's session with
`attribution = "concurrent"`. A background thread that outlives its test is attributed to whatever
runs next; filter on `attribution = "test_thread"` for strict causality.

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
| `container_started` | container | null | |
| `test_started` | test | null | |
| `phase_started` | test | null | on entering `test_body` and `after_each`; `details.phase` |
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; abort reason (a failed JUnit assumption, e.g. "Is dotnet installed?") in `reason` |
| `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception` |
| `skipped` | skipped node | `SKIPPED` | `reason` (e.g. `@Disabled`); the node gets its own session holding only this record |
| `reporting_entry` | any | null | JUnit `TestReporter` entries in `details` |
| `plan_finished` | process | `FAILED` if a test or class failed, else `SUCCESSFUL` | once per JVM; `details`: `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

One test produces, with its application records at the `seq` positions in between:

```
test_started    (phase before_each)
phase_started   (phase test_body)
phase_started   (phase after_each)
test_finished   SUCCESSFUL | FAILED | ABORTED
```

Dynamic tests (`@TestFactory`) have no hook around their body: their whole execution is
`test_body`.

## 8. Extension fields

The `dependency-check/1.0.0` extension defines exactly these keys under `ext`, present on every
record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for per-JVM timelines. |
| `markers` | string[] | SLF4J marker names of a `log` event; `[]` when none (dependency-check uses none). |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

**Why `location_id`.** dependency-check builds some messages by string concatenation
(`LOGGER.debug("Unable to process " + file)`, about 30 of its ~780 log statements). For those,
`message_template` is the rendered text, so the standard's `statement_id` changes with the data the
statement printed. In the representative selection, the application's 2,343 records come from 112
code locations but 152 distinct `statement_id` values. Between two identical runs both keys gave
the same sequence in the same 202 of 208 test sessions (the other 6 differ only by GC finalizer
lines, section 11), because the test data is the same in every run. Use `location_id` as the event
key when the data may differ (other inputs, other versions of the fixtures) or when training
sequence models on statement identity; use `statement_id` when the template matters.

## 9. run.json

Written once, after the last JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `13.0.1-SNAPSHOT`; commit from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor, OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `maven_offline`, `root_log_level`, `slf4j_provider_fix`, `fork_count` (1), `reuse_forks` (true), `test_modules`. |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if any JVM did not reach `plan_finished`. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}` per JVM, in start order. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | One entry per Maven invocation (`<label>` for utils / core / cli, `<label>-logback` for ant / maven): `test` pattern and `maven_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from dependency-check's own `mvn test` / `mvn verify`, and why.
Everything below happens inside the image only; no file of the repository is changed.

1. **Logging configuration.** Every test JVM uses
   [docker/logback-extract.xml](docker/logback-extract.xml) instead of the modules'
   `logback-test.xml`. It keeps the same console appender (`[%level] %msg` on `System.out`), root
   `INFO` and `org.apache.commons.jcs3` at `ERROR`, adds the JSONL appender, and sets
   `org.owasp.dependencycheck` to `LOG_LEVEL` (default `DEBUG`, so dependency-check's many debug
   statements are captured). The overrides of `core/src/test/resources/logback-test.xml` that only
   keep the console quiet are **not** reproduced: `FileUtils` at `OFF` (its errors in failure paths
   are real application logs) and `AssemblyAnalyzerTest`, `CentralSearchTest`,
   `ArtifactorySearchTest` at `WARN`.
2. **Logback for the `ant` and `maven` modules (`SLF4J_PROVIDER_FIX=true`, default).**
   dependency-check logs through SLF4J 2. `core` / `utils` have Logback on their test classpath and
   `cli` ships it, but:
   - `ant` registers its own provider (`AntSlf4jServiceProvider`), which forwards each log call to
     the running Ant task's `log()`; in unit tests there is no task, so the lines go nowhere;
   - `maven` has no SLF4J provider on its test classpath, so SLF4J falls back to its no-operation
     logger.

   The harness adds Logback 1.5.34 (dependency-check's version) to these two modules' test classpath
   and selects it with `-Dslf4j.provider=ch.qos.logback.classic.spi.LogbackServiceProvider`. Their
   tests are unaffected: the Ant provider test builds its providers directly, and `ant`'s
   integration test (`DependencyCheckTaskIT`, which runs real Ant builds) passes; its
   dependency-check lines then go to Logback, and so to the JSONL files, instead of the Ant build
   log. On the two modules'
   whole test set (37 tests) this is the difference between **4 and 2,271** application records.
3. **How tests are started.** Classes are compiled when the image is built; a run executes
   `mvn -o dependency:properties surefire:test` per module group. `dependency:properties` resolves
   the Mockito agent path that the root POM's `<argLine>` needs. That `<argLine>` is fixed in the
   POM, so `-DargLine` would be ignored: the harness passes its JVM options through the
   `runtime.extra.jvm.args` property used inside it (its default value is kept in front). JaCoCo is
   not attached (`@{surefireArgLine}` is empty).
4. **Integration tests through Surefire.** dependency-check runs `*IT` classes with Failsafe in
   `mvn verify`. The harness runs them with Surefire too (`TEST_SCOPE=all` or `it`, or by name), so
   they get the same sessions and lifecycle events; `*MySqlIT` stays excluded as in the POM (it needs
   a MySQL server). The fixtures Failsafe's `pre-integration-test` phase copies for `ant`'s
   integration test are copied at image build time (`mvn install`).
5. **One test JVM per module, one after another.** This is dependency-check's own Surefire setup
   (`forkCount=1`, `reuseForks=true`, no parallel execution); nothing is changed. A run makes two
   Maven invocations: `utils,core,cli`, then `ant,maven` (with the Logback fix).
6. **Runtime.** JDK 25 (Temurin), dependency-check CI's default JDK. The image has `git` and Go
   1.22 (Ubuntu's `golang-go`; GitHub's CI runners have Go preinstalled), used by
   `GolangModAnalyzer` (`go list -m all`). That command normally downloads module metadata from the
   Go proxy; the image build fills Go's module cache instead and containers run with `GOPROXY=off`
   (and `GOTOOLCHAIN=local`), so the Go analyzer's output never depends on the network. The image
   has no `dotnet`, Ruby, Elixir, Swift, Node package managers or other tools some analyzers shell
   out to. Tests whose tool is missing skip themselves where the test says so
   (`AssemblyAnalyzerTest` reports `ABORTED`, "Is dotnet installed?"); some integration tests of
   those analyzers may fail instead.
7. **JUL bridge.** The harness installs SLF4J's JUL bridge when the test plan starts, so
   `java.util.logging` output (Lucene, JDK) becomes log records from the start of the JVM.
   dependency-check installs the same bridge itself when it first builds its CPE index.
8. **Clean state per run.** The image build ends with a warm-up run; its leftovers (the extracted H2
   database in `core/target/data`, temp directories, reports) are deleted, so every container starts
   from the state of a fresh build and the first database test extracts `data.zip` again.

## 11. Known gaps

- **Concatenated messages.** For statements that build their text with `+`, `message_template`
  equals the rendered message and `message_arguments` is `[]`; see section 8 for the stable key.
- **Finalizer-thread lines.** `CveDB` and `DriverLoader` log `Entering finalize` from `finalize()`,
  which the JVM's `Finalizer` thread runs whenever garbage collection gets to it. Those records land
  in whichever test is active (`attribution = "concurrent"`) and are the only difference between two
  identical runs of the representative selection, and the only structural difference over 5 runs
  of the whole unit suite. Filter on `attribution = "test_thread"` (or drop
  `thread.name = "Finalizer"`) when comparing runs: then every test session had an identical
  sequence ([DETERMINISM.md](DETERMINISM.md)).
- **Maven `Log` in unit tests.** Mojos log through Maven's `Log` API; outside a Maven build it is
  `SystemStreamLog`, which prints `[debug] …` to `System.out`. Those lines are recorded as `stdout`
  records of `maven-plugin-api` (`app_library`, no `level`).
- **Network-dependent tests.** Some tests contact Maven Central, the NVD API, OSS Index or npm. The
  container has network access by default; with `--network none` they skip themselves or fail.
  Most integration tests need an NVD API key (`NVD_API_KEY`) and a full vulnerability database.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Surefire's
  `raw/surefire-reports/<module>/*.dumpstream` files hold what Surefire saw.
- **Dynamic tests.** `@TestFactory` tests have no hook around their body: their whole execution is
  `test_body`.
- **Integration tests not run as a whole.** The harness was checked on a fixed selection of 31
  classes from all five modules ([scripts/sample-classes.txt](scripts/sample-classes.txt)), on the
  whole `ant` and `maven` test sets, and on **every unit test, 5 times** (3,853 tests; see
  [DETERMINISM.md](DETERMINISM.md)); every run passes the standard's validator. Of the 22
  integration-test classes only `CveDBIT` and `DependencyCheckTaskIT` were run.
