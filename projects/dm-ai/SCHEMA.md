# dm-ai log record schema

Every log line produced while the tests of dm.ai's **dmtools-core** module run is written as one
JSON object (one line) to one of two files. This page describes what a record contains, which file
it goes to, and how records are grouped into **sessions** and joined with the test executions that
produced them.

The format is the **log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`dm-ai/1.0.0` extension**, which only adds two fields under `ext`. Logs of dm.ai can therefore be
loaded and compared with the same code as every other project.

| File | Content |
|---|---|
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema 2020-12 of one record (base standard + extension). **Authoritative** where it and this page disagree. Registered as [log-record-standard/extensions/dm-ai.schema.json](../../log-record-standard/extensions/dm-ai.schema.json). |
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

1. **Two streams, one schema.** `app-logs.jsonl` holds what dmtools-core itself logs or prints (and
   the libraries it runs with: GraalVM/Truffle, OkHttp, POI…); `harness-logs.jsonl` holds everything
   caused by testing. Both use the same record layout and share one sequence counter per test JVM,
   so they can be merged back into the exact emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method (or parameterised invocation), one test class, or the JVM itself. Grouping by
   `session.id` gives batches of related log entries.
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
├── app-logs.jsonl       stream = app      dmtools-core code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), test-results/ (Gradle's JUnit XML reports)
```

Both JSONL files are UTF-8, one record per line, written and flushed line by line as events happen.
In the reference run of the representative selection (21 classes, 714 tests;
[scripts/sample-classes.txt](scripts/sample-classes.txt); `data/dm-ai/output/sample`)
`app-logs.jsonl` holds 3,594 records (7.0 MB) and `harness-logs.jsonl` 3,941 records (7.0 MB),
2,895 of them lifecycle records.

## 3. Example

An application record from the reference run: the knowledge-base orchestrator starting a run,
logged in the body of a Jupiter test.

```json
{
  "schema_version": "1.0.0",
  "schema_extension": "dm-ai/1.0.0",
  "record_id": "dd35be70-31c8-43f2-88cc-915fd526ef6c:243",
  "run_id": "1cf3a895-6670-42ca-9ae1-8c245db0aab6",
  "project": "dm-ai",
  "process": {"id": "dd35be70-31c8-43f2-88cc-915fd526ef6c", "pid": 146, "module": "dmtools-core",
              "started_at": "2026-12-01T20:13:45.459090Z"},
  "seq": 243,
  "timestamp": "2026-12-01T20:13:46.561864Z",
  "stream": "app",
  "record_type": "log",
  "origin": {"category": "app", "module": "dmtools-core", "artifact": "classes", "resolution": "code_source"},
  "level": "INFO",
  "logger": "com.github.istin.dmtools.common.kb.agent.KBOrchestrator",
  "message": "Starting KB orchestration for source: test_source (mode: FULL)",
  "message_template": "Starting KB orchestration for source: {} (mode: {})",
  "message_arguments": ["test_source", "FULL"],
  "exception": null,
  "context": {},
  "statement_id": "a9bc4a381a9d4cc0",
  "caller": {"class": "com.github.istin.dmtools.common.kb.agent.KBOrchestrator", "method": "run",
             "file": "KBOrchestrator.java", "line": 113},
  "thread": {"name": "Test worker", "id": 1},
  "session": {"id": "4af1f4ce-0ac0-40cf-8cdb-b5da673a0064",
              "key": "[engine:junit-jupiter]/[class:com.github.istin.dmtools.common.kb.agent.KBOrchestratorTest]/[method:testSourceCleanupIsInvoked()]",
              "scope": "test", "parent_id": "17f3d4ad-30d6-4dc9-8454-8e43d0a33e8f",
              "class_session_id": "17f3d4ad-30d6-4dc9-8454-8e43d0a33e8f",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "com.github.istin.dmtools.common.kb.agent.KBOrchestratorTest",
           "class_key": "[engine:junit-jupiter]/[class:com.github.istin.dmtools.common.kb.agent.KBOrchestratorTest]",
           "method": "testSourceCleanupIsInvoked", "display_name": "testSourceCleanupIsInvoked()"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 1102.774, "location_id": "7d808e3cf4bbf96c"}
}
```

A lifecycle record from the same run, in `harness-logs.jsonl`: the end of the same test.

```json
{
  "schema_version": "1.0.0",
  "schema_extension": "dm-ai/1.0.0",
  "record_id": "dd35be70-31c8-43f2-88cc-915fd526ef6c:279",
  "run_id": "1cf3a895-6670-42ca-9ae1-8c245db0aab6",
  "project": "dm-ai",
  "process": {"id": "dd35be70-31c8-43f2-88cc-915fd526ef6c", "pid": 146, "module": "dmtools-core",
              "started_at": "2026-12-01T20:13:45.459090Z"},
  "seq": 279,
  "timestamp": "2026-12-01T20:13:46.632031Z",
  "stream": "harness",
  "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO",
  "logger": "logextract.lifecycle",
  "message": "Test finished: com.github.istin.dmtools.common.kb.agent.KBOrchestratorTest#testSourceCleanupIsInvoked [testSourceCleanupIsInvoked()] -> SUCCESSFUL",
  "message_template": null,
  "message_arguments": null,
  "exception": null,
  "context": {},
  "statement_id": null,
  "caller": null,
  "thread": {"name": "Test worker", "id": 1},
  "session": {"id": "4af1f4ce-0ac0-40cf-8cdb-b5da673a0064",
              "key": "[engine:junit-jupiter]/[class:com.github.istin.dmtools.common.kb.agent.KBOrchestratorTest]/[method:testSourceCleanupIsInvoked()]",
              "scope": "test", "parent_id": "17f3d4ad-30d6-4dc9-8454-8e43d0a33e8f",
              "class_session_id": "17f3d4ad-30d6-4dc9-8454-8e43d0a33e8f",
              "phase": "after_each", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "com.github.istin.dmtools.common.kb.agent.KBOrchestratorTest",
           "class_key": "[engine:junit-jupiter]/[class:com.github.istin.dmtools.common.kb.agent.KBOrchestratorTest]",
           "method": "testSourceCleanupIsInvoked", "display_name": "testSourceCleanupIsInvoked()"},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 866.899, "reason": null,
                "details": {}},
  "ext": {"elapsed_ms": 1172.941, "location_id": null}
}
```

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"dm-ai/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"dm-ai"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM (Gradle's test worker). `module` is always `dmtools-core`: only that Gradle project's tests are run. |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC, µs | Wall-clock time of the event. Informative only (section 11). |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | `"dmtools-core"` \| `"dmtools-mcp-annotations"` \| null | The Gradle project of dm.ai's own code (main or test). |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `resources` (main source set), `test-classes` / `test-resources`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR` (Log4j 2's `FATAL` is kept as `FATAL`); `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logger name; `logextract.lifecycle` for lifecycle records, `null` for console lines. dmtools-core's loggers are mostly named after their class; a few classes log through a logger they receive from the caller (section 5). |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`Starting KB orchestration for source: {} (mode: {})`); `null` for console and lifecycle records. When the code passes a ready-made string, the template is that string (section 8). |
| `message_arguments` | String value of each argument, in order; `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | Log4j 2 thread context (MDC); `{}` when empty. dmtools-core sets none. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code (Log4j 2, the SLF4J bridge, `java.io`, Gradle's output plumbing). `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, so it is also stable for statements that concatenate values into their message (section 8). |
| `thread` | `{name, id}` of the emitting thread. Tests run on Gradle's `Test worker` thread; client executors and helper threads log on `pool-N-thread-M`, `Thread-N`, `confluence-parallel-N`. |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `engine` is `junit-jupiter` or `junit-vintage`, `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what dmtools-core would log in production; everything caused by
testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was
loaded from** (its class's code source), never from package or logger names: dmtools-core's tests
share the `com.github.istin.dmtools` packages with the code they test, and several tests pass
loggers named after the test class into application code (below).

The emitting code is the `caller` frame. If that frame is JDK code, the first non-JDK frame below
it is classified instead (`platform_caller`). The classpaths are recorded when the image is built
(Gradle init script [docker/classpaths.init.gradle](docker/classpaths.init.gradle)) into
`/opt/logextract/`.

| Code location | `origin.category` | File |
|---|---|---|
| `dmtools-core/build/classes/java/main`, `dmtools-core/build/resources/main` (module `dmtools-core`, including the `MCPToolExecutor` that dmtools-annotation-processor generates), and the classes / jar of the Gradle project `dmtools-mcp-annotations`, an `api` dependency of dmtools-core (module `dmtools-mcp-annotations`). Listed in `/opt/logextract/app-modules.txt` | `app` | **app** |
| Jar on the compile or runtime classpath of dmtools-core's main source set, or a jar of the test classpath that resolves one of those modules in another version (`/opt/logextract/app-classpath.txt`, 132 jars): Log4j 2 and the SLF4J bridge, OkHttp, GraalVM polyglot / Truffle / JS, Jackson, Gson, POI, PDFBox, jsoup, flexmark, FreeMarker, Dagger, AWS SDK, Google auth… | `app_library` | **app** |
| `build/classes/java/test`, `build/resources/test`, and anything loaded from `src/test` at run time | `test` | harness |
| Jar found only on the test classpath: JUnit 4, Jupiter, Vintage, the JUnit Platform launcher, Mockito / ByteBuddy, Gradle's test-worker jars | `test_library` | harness |
| JDK code with no non-JDK caller | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`com.github.istin.dmtools.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

The image build fails if JUnit or Mockito ever reaches dmtools-core's main classpath (they would
then count as `app_library`).

Consequences worth knowing:

- **Loggers named after test classes can be application records.** Some application classes log
  through a logger handed to them (e.g. `KBStructureManager`, `CacheManager`); the tests pass
  `LogManager.getLogger(SomeTest.class)`. The statement is in application code, so the record is
  `app` with a logger name such as `…KBStructureManagerIdMappingTest`. Use `caller`, not `logger`,
  to see whose statement it is.
- **Application console output is application output.** `RetryUtil` prints stack traces with
  `e.printStackTrace()` (1,093 `stderr` records in the reference run, all `app`).
- **GraalVM writes to `System.err`.** Each new polyglot JavaScript context prints Truffle's
  fallback-runtime warning ("The polyglot engine uses a fallback runtime…", "Your Java runtime …
  is incompatible with optimized Truffle runtime…") through its own stream handler: 744 `stderr`
  records in the reference run, `app_library` (`truffle-api-25.5.5.0.3.jar`).
- **JUnit Platform's discovery warning** (the Vintage engine is deprecated) comes through
  `java.util.logging` on `System.err`: 3 `stderr` records at process scope, `test_library` via
  `platform_caller`.
- A dmtools-core class called **by a test** still logs to `app-logs.jsonl`; that is the point:
  those are the application's logs for that test.
- Console lines written by the Log4j 2 console appender are not recorded twice: the logging event
  itself is the record.

Distribution in the reference run (V5 of [PROCEDURE.md](../../PROCEDURE.md#phase-3-verify-the-harness)):
`app-logs.jsonl` holds 2,850 `app` records (1,757 `log`, 1,093 `stderr`) and 744 `app_library`
records (Truffle `stderr`), all `code_source`; `harness-logs.jsonl` holds 2,895 lifecycle records,
1,043 `test` records (`stdout` of test classes, mostly `LLMOptimizedJsonTest`'s performance report)
and 3 `test_library` records. No record was `unknown` / `unresolved`, and no test class appears as a
caller in `app-logs.jsonl`. The top application loggers are `JobJavaScriptBridge` (998),
`KBOrchestrator` (235), `AIComponentsModule` (138) and `CommandLineUtils` (110).

## 6. Sessions: grouping and correlation

A **session** is the innermost test-execution node that was running when the record was emitted.
dmtools-core has JUnit 4 tests (360 classes, run by the JUnit Vintage engine) and JUnit Jupiter
tests (233 classes, JUnit 6.1.3); both engines run in the same JVM, Jupiter first. Sessions nest
like this:

```
process     the test JVM (Gradle test worker)          key  process:dmtools-core
├── container   Jupiter test class                     key  [engine:junit-jupiter]/[class:…KBOrchestratorTest]
│   ├── test        one test method                    key  …/[method:testSourceCleanupIsInvoked()]
│   ├── container   @ParameterizedTest method          key  …/[test-template:parsePath(java.lang.String)]
│   │   └── test        one invocation                 key  …/[test-template-invocation:#1]
│   └── container   @Nested class                      key  …/[nested-class:Inner]
└── container   JUnit 4 test class                     key  [engine:junit-vintage]/[runner:…JiraClientCoverageTest]
    └── test        one test method                    key  …/[test:testGetTicket(…JiraClientCoverageTest)]
```

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, test discovery), `container` (class-level, parameterised method, nested class), `test` (one test including its set-up / tear-down). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeAll` / `@BeforeClass` / `@AfterAll` / `@AfterClass`. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread while the node was running; `none` at process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after a class (or parameterised / nested container) started, before its first test finished: class initialisation, `@BeforeAll`, `@BeforeClass` |
| `before_each` | after a test started, before its body: instance creation, `@TempDir`, Mockito extension, `@BeforeEach` / `@Before` |
| `test_body` | inside the test method |
| `after_each` | after the body returned or threw: `@AfterEach` / `@After` |
| `after_all` | after at least one test of the container finished: between tests, `@AfterAll` / `@AfterClass` |

The boundaries between `before_each`, `test_body` and `after_each` come from two harness parts
(section 10, decision 2): for Jupiter tests the auto-detected `PhaseExtension`
(before / after test-execution callbacks, which run immediately around the test method); for JUnit 4
tests the `Junit4PhaseAgent` Java agent, which marks the `@Test` method's call in
`FrameworkMethod#invokeExplosively`. When a JUnit 4 `@Before` fails, `after_each` starts with the
first `@After` method; when a Jupiter `@BeforeEach` fails, the `@AfterEach` output stays in
`before_each` (section 11). With `PHASE_AGENT=false` every JUnit 4 test is recorded entirely in
`test_body`.

Tests run **sequentially** in one JVM (Gradle's defaults: `maxParallelForks = 1`, `forkEvery = 0`;
no JUnit parallel execution is configured), so exactly one node is active at a time and every
record, whatever its thread, is attached to it. Background threads exist: HTTP stub servers
(`com.sun.net.httpserver.HttpServer`) and their handlers, OkHttp dispatchers, executor pools of the
Xray and Confluence clients (`pool-N-thread-M`, `confluence-parallel-N`), the OAuth2 browser flow's
thread. In the reference run 8 application records (the browser authentication flow that
`OAuth2AuthenticationFlowTest` starts on a `Thread-N`) have
`attribution = "concurrent"`; all others are on the test thread. A background thread that outlives
its test is attributed to whatever runs next; filter on `attribution = "test_thread"` for strict
causality.

In the reference run, the 3,594 application records fall in 96 sessions: 2,797 records in
`test_body` and 797 in `before_each` (`@BeforeEach` methods building the job runner's JavaScript
bridge and Dagger components).

**Joining logs with outcomes.** An application record does not carry its test's result (it is not
known yet when the line is logged). Take the `test_finished` records from `harness-logs.jsonl` and
join `lifecycle.status` onto `app-logs.jsonl` by `session.id` (test level), or the
`container_finished` records by `session.class_session_id` (class level).
[USAGE.md](USAGE.md#6-reading-the-logs) has ready-made `jq` and pandas snippets.

## 7. Lifecycle events

Written by the harness into `harness-logs.jsonl`, each in the session of the node it describes.

| `lifecycle.event` | Scope | `status` | Notes |
|---|---|---|---|
| `process_started` | process | null | `seq` 1 of the JVM; `details`: `runtime_version`, `runtime_vendor`, `os`, `log_level` |
| `plan_started` | process | null | `details.tests_found` |
| `container_started` | container | null | test class, parameterised method, nested class |
| `test_started` | test | null | |
| `phase_started` | test | null | on entering `test_body` and `after_each`; `details.phase` |
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; a failed assumption gives `ABORTED` with its message in `reason` |
| `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception` (e.g. a failing `@BeforeAll`) |
| `skipped` | skipped node | `SKIPPED` | `reason` (the `@Disabled` / `@Ignore` text); the node gets its own session holding only this record |
| `reporting_entry` | any | null | Jupiter `TestReporter` entries; dmtools-core publishes none |
| `plan_finished` | process | `FAILED` if a test or class failed, else `SUCCESSFUL` | once; `details`: `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

One test produces, with its application records at the `seq` positions in between:

```
test_started    (phase before_each)
phase_started   (phase test_body)
phase_started   (phase after_each)
test_finished   SUCCESSFUL | FAILED | ABORTED
```

In the reference run: 714 tests (235 Jupiter, 479 JUnit 4): 708 `SUCCESSFUL`, 6 `skipped`
(5 `@Disabled` in `GitHubWorkflowIntegrationTest`, 1 `@Ignore` in `LLMOptimizedJsonTest`);
27 containers (12 Jupiter classes, 9 JUnit 4 classes, 6 `@ParameterizedTest` methods). The probe classes of check
V7 also produced `ABORTED` tests, a failed `@BeforeEach`, a failed `@BeforeAll` (FAILED container)
and a nested class, each in the expected place.

## 8. Extension fields

The `dm-ai/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for timelines. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

The `markers` field of other extensions is not defined: dmtools-core uses no Log4j 2 or
SLF4J markers. `logging_backend` (atlasmap) is not needed either: there is one backend, Log4j 2;
SLF4J calls (`RetryUtil`, `JavaScriptExecutor`, `LabelAnalysisGenerator`) are bridged to it by
`log4j-slf4j2-impl`.

**Why `location_id`.** dmtools-core builds many messages by string concatenation
(`logger.debug("Stored in simple cache for key: " + key)`). For those, `message_template` is the
rendered text, so the standard's `statement_id` changes with the data. In the reference run 871 of
the 1,757 application `log` records have no argument; the 1,757 records come from **109 code
locations** but **128 distinct `statement_id` values**. Use `location_id` as the event key; use
`statement_id` only when the template matters.

## 9. run.json

Written once, after the test JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `1.7.291`, the `version=` line of `gradle.properties`, recorded when the image is built (`PROJECT_VERSION` overrides it); commit from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor (Temurin 17.0.21.1), OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `gradle_offline`, `root_log_level`, `phase_agent`, `preserve_log_levels`, `test_engines` (`junit-jupiter`, `junit-vintage`), `max_parallel_forks` (1), `fork_every` (0). |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if the JVM did not reach `plan_finished`, Gradle failed or no test JVM started. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}`: one entry, the Gradle test worker. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | The Gradle invocation: `label` (`selected`, `all`, `unit`), `tests_filter` (the Gradle test filter, `null` for the whole suite) and `gradle_exit_code`. Empty when the run stopped before Gradle (bad variable). |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from upstream's unit-test command
(`.github/workflows/unit-tests.yml`: `./gradlew :dmtools-core:test --no-daemon -x integrationTest`
on JDK 17), and why. Everything below happens inside the image only, through the Gradle init script
[docker/logextract.init.gradle](docker/logextract.init.gradle) and the arguments of
[docker/run-tests.sh](docker/run-tests.sh); no file of the repository is changed.

1. **Only dmtools-core.** dm.ai has three Gradle projects; `dmtools-mcp-annotations` and
   `dmtools-annotation-processor` have no tests. The harness runs dmtools-core's `test` task, the
   suite upstream's CI runs. Its `integrationTest` source set (52 classes against live Jira,
   Confluence, GitHub, AI providers… with credentials) is not part of that command and is not run:
   `TEST_SCOPE=it` ends with exit code 2. `TEST_SCOPE=unit` and `all` are the same suite.
   Upstream's exclusion of `*CliJarSmokeTest` (it needs the shadow jar) stays.
2. **Phase boundaries.** Both engines already run on the JUnit Platform upstream
   (`useJUnitPlatform()`, `junit-vintage-engine` declared in `build.gradle`), so the
   `TestExecutionListener` sees every test without changing the engines. For the phases:
   Jupiter extension auto-detection is turned on
   (`junit.jupiter.extensions.autodetection.enabled=true`) so that `PhaseExtension` is registered;
   dmtools-core's test classpath has no other auto-detectable extension. For JUnit 4 the extractor
   jar is loaded as a Java agent (`-javaagent:logextract.jar`); with ByteBuddy (shaded) it adds
   advice to `org.junit.runners.model.FrameworkMethod#invokeExplosively`. `PHASE_AGENT=false` turns
   the agent off.
3. **Logging configuration.** Upstream, Log4j 2 finds `dmtools-core/src/main/resources/log4j2.xml`
   on the test classpath (`src/test/resources` has no Log4j 2 file): console appender, root at
   `DEBUG`. The harness passes [docker/log4j2-extract.xml](docker/log4j2-extract.xml) with
   `-Dlog4j2.configurationFile`: the same console appender and pattern, root at `DEBUG`
   (`LOGEXTRACT_ROOT_LEVEL`), `com.github.istin` at `LOG_LEVEL` (default `DEBUG`, the same as
   upstream), plus the JSONL appender. Run-time level changes by the code under test are kept
   (section 11): by default the run logs exactly what upstream logs.
4. **`LOGEXTRACT_PRESERVE_LOG_LEVELS` (opt-in, default `false`).** `McpCliHandler`'s constructor
   calls `configureCLILogging()`, which sets every Log4j 2 level to `OFF` for the rest of the JVM
   unless `log4j2.configurationFile` contains `debug` (the CLI's `--debug` mode). With `true`, the
   harness passes the same Log4j 2 file under a path that contains `debug`
   (`/opt/logextract/debug-mode/log4j2-extract.xml`), so levels stay as configured; the handler
   then logs one `ERROR` line "[DEBUG] Debug mode enabled, preserving log configuration" each time
   it is created. On the selection: the same 714 outcomes, 6,797 instead of 3,594 application
   records (`output/checks/preserve-log-levels`). **On the whole suite the outcomes are not the
   same:** the handler's debug mode also makes error messages include stack traces, so three
   `McpCliHandlerTest` tests (`testErrorMessagesWithoutStackTrace`, `testVerboseFlagExplicitlyIgnored`,
   `testUnifiedJsonParsing`) fail with `true` and pass with `false` (checked with
   `TEST_CLASSES=McpCliHandlerTest,CliCommandExecutorTest`: 9 failures with `false`, 12 with `true`).
   The determinism study ran with `true`.
5. **How tests are started.** Classes are compiled when the image is built; a run executes
   `./gradlew --offline --no-daemon -I logextract.init.gradle :dmtools-core:test` with every
   compile task excluded (`-x compileJava -x processResources -x classes -x compileTestJava
   -x processTestResources -x testClasses`) and `-x jacocoTestReport`. The init script makes the
   `test` task never up to date, sets `ignoreFailures` (the exit code is computed from the records),
   turns off `failOnNoMatchingTests` (unmatched names are reported by the harness, exit 2) and
   applies the selection with Gradle test filters (`TEST_CLASSES`, `Class#method` becomes
   `Class.method`).
6. **JVM options.** Upstream's stay: `-Djava.awt.headless=true -Dnet.bytebuddy.experimental=true
   -Xmx1536m`. The harness adds `-javaagent:logextract.jar`, `-Dlog4j2.configurationFile=…`, the
   Jupiter auto-detection property and `RUNTIME_OPTS` (default empty), after upstream's options, so
   an `-Xmx` there wins.
7. **JaCoCo off.** The `jacoco` plugin attaches its agent to the test JVM and `test` is
   `finalizedBy jacocoTestReport`, for coverage. The harness disables both; coverage does not
   change logging.
8. **One test JVM.** Gradle's defaults, which dm.ai keeps: one test worker
   (`maxParallelForks = 1`), never restarted (`forkEvery = 0`). No build cache, configuration cache,
   Develocity or test-retry plugin is used (lessons L1, L2), so nothing else was removed.
9. **Runtime and tools.** JDK 17 (Temurin 17.0.21.1), the JDK of upstream's unit-test CI; Gradle
   9.9.2 from the wrapper. `git` is installed and given an identity, as upstream's CI does before
   the tests (`PreCommitHookTest`, `SkillInstallerScriptsTest` and the shell-wrapper tests run git
   and shell scripts).
10. **Clean state per run.** The image build ends with a warm-up run (`ChangelogTest`,
    `AIPromptConfigTest`, `ConversationObserverTest`); its output and Gradle's test reports are
    deleted afterwards (it leaves no other file in the workspace). Each container starts from the
    image, so files the tests write (`dmtools-core/temp/`, `dmtools-core/.dmtools-logs/`,
    `/root/.dmtools/cache`, `/tmp/junit*`) never carry over to the next run.

11. **One recorder per JVM, whatever the class loader.** `VacationsCoverageTest` builds a child
    `URLClassLoader` with the whole classpath, which loads a second copy of the extractor and of
    Log4j 2 (with the JSONL appender). That copy would open a second "process" with the same `pid`,
    never see `plan_finished`, and `run.json` would say `complete: false` (exit 3; seen in the first
    whole-suite series). The first `Recorder` therefore sets the JVM-wide system property
    `logextract.recorder.owner`, and a `Recorder` created later in another class loader disables
    itself. The few records that code logs inside that child loader (Apache POI, 4 records) are
    not captured (section 11).

## 11. Known gaps

- **Logging switched off part-way through the run (order-dependent, as upstream).** The first
  `McpCliHandler` created in the JVM (directly by `McpCliHandler*Test` and `UpgradeCommandTest`,
  or through `JobRunner` / `JobJavaScriptBridge` code paths) sets every Log4j 2 level to `OFF` for the
  rest of the JVM (section 10, decision 4). The Jupiter engine runs first, in package order, then
  the Vintage engine; so after the switch, **every remaining Jupiter class and all JUnit 4 classes
  log nothing through Log4j 2** (console lines and lifecycle records are still captured). In the
  reference run `McpCliHandlerCoverageTest` switches logging off; the one Jupiter class after it
  (`AbstractRestClientRetryTest`) and the 9 JUnit 4 classes — including the REST-client classes that log the most when logging is on
  (`JiraClientCoverageTest`: 951 records, `XrayRestClientCoverageTest`: 829 in an earlier run of
  their packages) — produce no application `log` record. In the whole suite, at most about 2,300 of
  the ~8,000 tests (the Jupiter classes in packages before `job`) can run before the switch. Upstream's own
  runs behave the same way. `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` keeps the levels (decision 4).
  Other tests change single logger levels and restore them (`CommandLineUtilsTest`,
  `CliCommandExecutorTest`, `OAuth2AuthenticationFlowTest`, `JobJavaScriptBridgeTest`).
- **Jupiter `@AfterEach` after a failing `@BeforeEach`.** Jupiter does not call the after-test-
  execution callback when the test method never ran, so that `@AfterEach` output is recorded in
  `before_each` (probe check V7). JUnit 4 `@After` methods are recognised by the agent.
- **Failing `@BeforeAll` / `@BeforeClass`.** The class is a FAILED container; Jupiter does not
  report its tests at all, the Vintage engine reports them as one failure.
- **`java.util.logging` output is console output.** `SourceCodeReader` logs through JUL, the JUnit
  Platform reports discovery issues through JUL, Truffle logs through its own stream handler. These
  reach `System.err` and become `stderr` records (with the emitting class as `caller`, no level, no
  template), not `log` records.
- **Output of child commands in files.** `CommandLineUtils` stores the full output of the shell
  commands it runs under `.dmtools-logs/cli/` (`DMTOOLS_CLI_LOG_DIR`); those files are command
  output, not log statements, and are not captured. What `CommandLineUtils` logs about the commands
  is captured.
- **Concatenated messages.** For statements that build their text with `+`, `message_template`
  equals the rendered message and `message_arguments` is `[]`; see section 8 for the stable key.
- **Run-specific values in messages.** Temp directories (`/tmp/junit-…`), timestamps in file names,
  ports of the stub servers, durations and object hashes appear in message texts. Mask them
  ([standard masks](../../log-record-standard/docs/comparing-runs.md)) when comparing texts. `LLMOptimizedJsonTest` prints timing comparisons
  ("…% faster" / "…% slower") whose wording changes between runs (check V4).
- **`timestamp_order` warning.** A log event's timestamp is taken by Log4j 2 when the event is
  created; `seq` is assigned when the record is written. When a worker thread (the Xray client's
  `pool-N-thread-1`) and the test thread log within microseconds, the later `seq` can carry a
  timestamp a few microseconds earlier (2 such pairs in a run of the selection with
  `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`, 1 in the exploratory run; none in the reference run).
  Order records by `seq`, never by `timestamp`.
- **Pruned stack traces of test failures.** The JUnit Platform removes framework frames from
  failure stack traces; the `exception` of a `test_finished` record holds only the frames down to
  the test method. Logged exceptions are not affected.
- **Timeouts.** A Jupiter `@Timeout(threadMode = SEPARATE_THREAD)` or JUnit 4 `@Test(timeout=…)`
  runs the body on another thread (`concurrent` attribution, no phase boundaries).
- **Native JVM output** (crash reports, GC logs) is not captured; Gradle's own output is in
  `raw/console.log`.
- **Whole suite.** The harness was checked (PROCEDURE.md Phase 3) on a fixed selection of 21
  classes, 714 tests ([scripts/sample-classes.txt](scripts/sample-classes.txt)), on throw-away
  probe classes and on the single runs listed in [USAGE.md §7](USAGE.md#7-how-it-works). The
  **whole suite (593 classes, 8,034 tests) was run** six times for the determinism study
  ([DETERMINISM.md](DETERMINISM.md)), with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`: 8,015 passed, 12
  failed, 1 aborted, 6 skipped in every run, exit code 1, `complete: true`.
- **The 12 failures.** Nine are `CliCommandExecutorTest` tests that run `git` and fail with "not a
  git repository": the image has no `.git` directory (`Dockerfile.dockerignore` excludes it), upstream's
  CI runs in a checkout. The same nine fail with `LOGEXTRACT_PRESERVE_LOG_LEVELS=false`. Three are
  `McpCliHandlerTest` tests that fail only with `true` (section 10, decision 4).
- **Logging inside a test's own class loader.** Records logged by a second copy of the code (decision
  11) are not captured. In the first whole-suite series this was 4 Apache POI `DEBUG` lines of
  `VacationsCoverageTest` (and the second recorder's own `process_started` record).
- **Many `timestamp_order` reversals on the whole suite.** The validator warns in every
  whole-suite run (107–170 reversals per run, the same cause as above: worker threads of
  `TestCasesGenerator`, `JobJavaScriptBridge` and the Xray client). Order records by `seq`.
