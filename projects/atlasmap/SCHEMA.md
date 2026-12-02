# AtlasMap log record schema

Every log line produced while AtlasMap's tests run is written as one JSON object (one line) to one
of two files. This page describes what a record contains, which file it goes to, and how records
are grouped into **sessions** and joined with test outcomes.

The format is the **LogPath log-record standard 1.0.0** (`../../log-record-standard/README.md`),
used unchanged, plus the **`atlasmap/1.0.0` extension**, which only adds four fields under `ext`.
Logs of AtlasMap can therefore be loaded and compared with the same code as every other LogPath
project.

| File | Content |
|---|---|
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema 2020-12 of one record (base standard + extension). **Authoritative** where it and this page disagree. |
| `../../log-record-standard/schema/run-manifest.schema.json` | JSON Schema of `run.json`. |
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

1. **Two streams, one schema.** `app-logs.jsonl` holds what AtlasMap itself logs; `harness-logs.jsonl`
   holds everything caused by testing. Both use the same record layout and share one sequence
   counter per JVM, so they can be merged back into exact emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method, one test class (or nested / parameterised container), or the JVM itself. Grouping
   by `session.id` gives batches of related log entries; the test outcome joins onto them.
3. **Correlation with test executions.** Application records carry the same `session.id`,
   `session.key` and `test` fields as the lifecycle events of the test they belong to.
4. **Ground truth for log parsing.** Each log call keeps its raw `message_template`, its
   `message_arguments`, its exact source location (`caller`) and two hashed statement keys.
5. **Comparable across runs.** Random ids (`*_id`) join records within a run; stable keys
   (`*_key`, `statement_id`, `ext.location_id`) align the same test and statement across runs.
6. **Nothing omitted.** Every field is present on every record; `null`, `{}` or `[]` when it does
   not apply. Messages are never truncated or masked.

## 2. Files

```
OUTPUT_DIR/
├── app-logs.jsonl       stream = app      AtlasMap code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), surefire-reports/<module>/
```

- UTF-8, one JSON object per line, `\n` line ends.
- Files are written in emission order. The **total order** of a run is
  `(process.started_at, seq)`; never order by `timestamp` (threads can make it go backwards).
- A run has one **process** (test JVM) per Maven module whose tests ran. JVMs run one after another.

## 3. Example

An application record from a real run (`atlas-core`, test `ADMArchiveHandlerTest#testExportLoadEmpty`),
reformatted:

```json
{
  "schema_version": "1.0.0", "schema_extension": "atlasmap/1.0.0",
  "record_id": "c008f602-5d79-4ee3-a4ea-d4d5191a6cd7:6",
  "run_id": "a522d6e2-0935-4fc9-817c-38afb90c91ff", "project": "atlasmap",
  "process": {"id": "c008f602-5d79-4ee3-a4ea-d4d5191a6cd7", "pid": 145, "module": "atlas-core",
              "started_at": "2026-11-27T14:24:47.159415Z"},
  "seq": 6, "timestamp": "2026-11-27T14:24:47.435493Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "atlas-core", "artifact": "classes", "resolution": "code_source"},
  "level": "DEBUG", "logger": "io.atlasmap.core.ADMArchiveHandler",
  "message": "Creating ADM archive file for ID:'0'",
  "message_template": "Creating ADM archive file for ID:'{}'", "message_arguments": ["0"],
  "exception": null, "context": {},
  "statement_id": "0fa0e02245d1f6f2",
  "caller": {"class": "io.atlasmap.core.ADMArchiveHandler", "method": "export",
             "file": "ADMArchiveHandler.java", "line": 167},
  "thread": {"name": "main", "id": 1},
  "session": {"id": "70046ac1-8ca1-4005-b554-d0dc344645c1",
              "key": "[engine:junit-jupiter]/[class:io.atlasmap.core.ADMArchiveHandlerTest]/[method:testExportLoadEmpty()]",
              "scope": "test", "parent_id": "b70fcd75-5107-4c1a-9988-bc5eb5537dcd",
              "class_session_id": "b70fcd75-5107-4c1a-9988-bc5eb5537dcd",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "io.atlasmap.core.ADMArchiveHandlerTest",
           "class_key": "[engine:junit-jupiter]/[class:io.atlasmap.core.ADMArchiveHandlerTest]",
           "method": "testExportLoadEmpty", "display_name": "testExportLoadEmpty()"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 276.079, "logging_backend": "log4j2", "markers": [], "location_id": "6a5b1f159aefb229"}
}
```

Two `seq` numbers later, `harness-logs.jsonl` holds the outcome of the same test. It carries the
**same `session.id`**, which is how application logs are joined with their test:

```json
{ "...": "...", "seq": 8, "stream": "harness", "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO", "logger": "logpath.lifecycle",
  "message": "Test finished: io.atlasmap.core.ADMArchiveHandlerTest#testExportLoadEmpty [testExportLoadEmpty()] -> SUCCESSFUL",
  "session": {"id": "70046ac1-8ca1-4005-b554-d0dc344645c1", "scope": "test", "phase": "after_each", "...": "..."},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 242.859, "reason": null, "details": {}},
  "ext": {"elapsed_ms": 284.936, "logging_backend": null, "markers": [], "location_id": null} }
```

## 4. Fields

All fields of the base standard, in record order. "Std" = defined by the standard, "Ext" = AtlasMap
extension.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"atlasmap/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"atlasmap"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM. `module` is the Maven artifactId whose tests it runs (`atlas-core`, `camel-atlasmap`, `atlasmap-standalone`…; the schema lists the allowed values). |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC | Wall-clock time of the event. Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | string \| null | AtlasMap module (artifactId) of the emitting code. |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `test-classes`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR` `FATAL`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logger name; `logpath.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`Creating ADM archive file for ID:'{}'`); `null` for console and lifecycle records. When the code passes a ready-made string, the template is that string (section 11). |
| `message_arguments` | String value of each argument, in order; `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | Diagnostic context of the thread (Log4j ThreadContext / SLF4J MDC); `{}` when empty. AtlasMap itself sets none. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code. `null` for lifecycle records. |
| `statement_id` | Std: first 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | Ext: the same hash **without the template**, so it is also stable for statements that concatenate values into their message (section 8). |
| `thread` | `{name, id}` of the emitting thread. |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what AtlasMap would log in production; everything caused by
testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was
loaded from** (its class's code source), never from package or logger names: AtlasMap's tests share
the `io.atlasmap` packages with the code they test.

The emitting code is the `caller` frame. If that frame is JDK code (a JUL handler, an uncaught
exception handler…), the first non-JDK frame below it is classified instead (`platform_caller`).

| Code location | `origin.category` | File |
|---|---|---|
| `target/classes` or jar of an AtlasMap **production** module (`atlas-core`, `atlas-json-module`, `camel-atlasmap`, `atlasmap-standalone`…; every module that is not a test fixture, listed in the image in `/opt/logextract/app-modules.txt`) | `app` | **app** |
| Third-party jar on the compile, runtime or provided classpath of at least one production module (Jackson, Camel, Daffodil, Spring Boot, Kafka clients / Connect…; `/opt/logextract/app-classpath.txt`) | `app_library` | **app** |
| `target/test-classes` and `*-tests.jar` of any module; classes of the **test-fixture** modules (`*-test-model`, `atlas-java-core-test`, `atlas-itests-*`, `atlasmap-maven-plugin-tests`) | `test` | harness |
| Third-party jar found only on test classpaths (JUnit, Mockito, Camel test support, Spring Test, the embedded Kafka broker and ZooKeeper of kafka-junit, maven-verifier…) | `test_library` | harness |
| JDK code with no non-JDK caller | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`io.atlasmap.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

Consequences worth knowing:

- An AtlasMap production class called **by a test** still logs to `app-logs.jsonl`; that is the
  point: those are the application's logs for that test.
- A log line of Kafka's **client** (used by the SMT) is `app_library`; one of the embedded **broker**
  started by the test is `test_library`.
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the `println`
  call site. `RestTest` prints every REST response, so most `stdout` records are in the harness file.
- Console lines written by the Log4j 2 / Logback console appenders are not recorded twice: the
  logging event itself is the record.

## 6. Sessions: grouping and correlation

A **session** is the innermost test-execution node that was running when the record was emitted.
Sessions nest:

```
process     one test JVM (= one Maven module)       key  process:<artifactId>
└── container   top-level test class                key  [engine:junit-jupiter]/[class:io.atlasmap.core.DefaultAtlasContextTest]
    ├── container   @Nested class / parameterised template
    │   └── test        one invocation
    └── test        one test method                 key  …/[method:testProcess()]
```

JUnit 4 tests (camel) run through the JUnit Vintage engine and have keys like
`[engine:junit-vintage]/[runner:org.apache.camel.component.atlasmap.AtlasMapComponentTest]/[test:testMocksAreValid(…)]`.

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, discovery, shutdown), `container` (class-level), `test` (one test including its `@BeforeEach` / `@AfterEach`). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeAll` / `@AfterAll` and Spring / Camel context start-up. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread (Kafka, Camel, Tomcat threads) while the node was running; `none` at process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after a class started, before its first test finished: class initialisation, `@BeforeAll`, context start-up |
| `before_each` | after a test started, before its body: instance creation, `@BeforeEach` |
| `test_body` | inside the test method |
| `after_each` | after the body: `@AfterEach` |
| `after_all` | after at least one test of the class finished: between tests, `@AfterAll` |

Tests of one JVM run **sequentially** (AtlasMap configures no parallel execution), so exactly one
node is active at a time and every record, whatever its thread, is attached to it. A background
thread that outlives its test is attributed to whatever runs next; filter on
`attribution = "test_thread"` for strict causality.

**Joining logs with outcomes.** An application record does not carry its test's result (it is not
known yet when the line is logged). Take the `test_finished` records from `harness-logs.jsonl` and
join `lifecycle.status` onto `app-logs.jsonl` by `session.id` (test level), or the
`container_finished` records by `session.class_session_id` (class level). [USAGE.md](USAGE.md#6-reading-the-logs)
has ready-made `jq` and pandas snippets.

## 7. Lifecycle events

Written by the harness into `harness-logs.jsonl`, each in the session of the node it describes.

| `lifecycle.event` | Scope | `status` | Notes |
|---|---|---|---|
| `process_started` | process | null | `seq` 1 of every JVM; `details`: `runtime_version`, `runtime_vendor`, `os`, `log_level` |
| `plan_started` | process | null | `details.tests_found` |
| `container_started` | container | null | |
| `test_started` | test | null | |
| `phase_started` | test | null | on entering `test_body` and `after_each`; `details.phase` |
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; abort reason in `reason` |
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

JUnit 4 (vintage) tests and dynamic tests have no hook around the method body: their whole
execution is `test_body` (`test_started` is followed directly by `phase_started test_body`).

## 8. Extension fields

The `atlasmap/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for per-JVM timelines. |
| `logging_backend` | `log4j2` \| `logback` \| null | Framework that delivered a `log` record: Log4j 2 for every module except the Spring Boot ones (`standalone`, `mock-embedded`), which use Logback. `null` for console and lifecycle records. |
| `markers` | string[] | SLF4J / Log4j marker names of the event; `[]` when none. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

**Why `location_id`.** About half of AtlasMap's debug statements build their message by string
concatenation (`LOG.debug("Loading FieldAction class: " + name)`), so their `message_template` is
the rendered text and contains run-specific values such as identity hashes
(`…TargetClass@6e1d4137`). The standard's `statement_id` then differs between runs for the same
statement. In two identical runs of the representative selection, 65 of 77 test sessions had the
same `statement_id` sequence, and 75 of 77 the same `location_id` sequence (the other two differ
because of Kafka and thread timing). Use `location_id` as the event key when comparing runs or
training sequence models; use `statement_id` when the template matters.

## 9. run.json

Written once, after the last JVM ended (schema: `log-record-standard/schema/run-manifest.schema.json`).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `2.6.0-SNAPSHOT`; commit from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor, OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `maven_offline`, `root_log_level`, `slf4j_binding_fix`, `fork_count` (1), `reuse_forks` (true), `test_modules`. |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if any JVM did not reach `plan_finished`. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}` per JVM, in start order. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | One entry per Maven invocation (`<label>-log4j2`, `<label>-logback`): `test` pattern and `maven_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from AtlasMap's own `mvn test`, and why. Everything below happens
inside the image only; no file of the repository is changed.

1. **Working SLF4J binding (`SLF4J_BINDING_FIX=true`, default).** AtlasMap code logs through
   SLF4J, and its dependency management pins `slf4j-api` 2.0.6, but the test classpaths carry SLF4J
   1.x bindings (`log4j-slf4j-impl`, Logback 1.2). SLF4J 2 ignores those and prints
   `No SLF4J providers were found … Defaulting to no-operation (NOP) logger`: **in AtlasMap's own
   test runs, its log statements are discarded.** The harness gives each test JVM the binding the
   project evidently intends:
   - Log4j 2 modules: `log4j-slf4j-impl` is removed from the test classpath and `log4j-slf4j2-impl`
     of the same Log4j version (2.19.0) is added, with `log4j-api` / `log4j-core` for modules that
     have no backend at all.
   - Spring Boot modules (`standalone`, `mock-embedded`): `slf4j-api` and `jul-to-slf4j` 2.0.6 are
     replaced by 1.7.36, the version Spring Boot 2.7 and Logback 1.2 are built for.

   On the representative selection this is the difference between 696 and 6,459 application records.
   `atlas-itests-core` already has a working binding and logs either way.
2. **Logging configuration.** The test JVMs use [docker/log4j2-extract.xml](docker/log4j2-extract.xml)
   or [docker/logback-extract.xml](docker/logback-extract.xml) instead of each module's
   `src/test/resources/log4j2.xml` / `logback-test.xml`. They keep the same console pattern and
   levels (root `INFO`), drop the file appenders, add the JSONL appender, and set `io.atlasmap` to
   `LOG_LEVEL` (default `DEBUG`, so AtlasMap's many debug statements are captured).
3. **One test JVM at a time.** AtlasMap's parent POM sets Surefire `forkCount=2`: two JVMs per
   module run side by side and receive test classes in a random split. The image sets
   `forkCount=1` (`reuseForks` stays true): one JVM per module, JVMs one after another, and the same
   classes share a JVM in every run.
4. **JUnit 4 tests on the JUnit Platform.** `camel`'s tests are JUnit 4. The image adds
   `junit-vintage-engine` (test scope) to `camel/pom.xml`, so Surefire runs them through the JUnit
   Platform and they get sessions and lifecycle events like every other test.
5. **Modules whose tests never run are left out.** `lib/expression`, `lib/modules/csv/core`,
   `lib/modules/java/core-test` and the `examples/*` modules have test classes but no JUnit engine on
   their classpath, so AtlasMap's own build runs zero tests there. The harness keeps that behaviour
   and does not run them (they can be forced with `TEST_MODULES`, with the same zero result).
6. **No web UI.** `ui/` (TypeScript, Yarn) is not built; empty stand-ins of its two zip artifacts
   are installed, so `standalone` and `mock-embedded` serve no UI. Their REST tests are unaffected;
   their Selenium `E2ETest`s are aborted by their own assumption (no Chrome), as in any environment
   without Chrome.

## 11. Known gaps

- **Concatenated messages.** For statements that build their text with `+`, `message_template`
  equals the rendered message and `message_arguments` is `[]`; see section 8 for the stable key.
- **Kafka log prefixes.** Kafka prepends a context prefix (`[Worker clientId=…, groupId=…]`) to
  its format string before logging, so those templates carry run-specific ids.
- **Nested Maven builds.** `atlasmap-maven-plugin-tests` runs the plugin in a separate Maven
  process (maven-verifier). That process's own logs are not captured; only the test's records are.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Surefire's
  `raw/surefire-reports/<module>/*.dumpstream` files hold what Surefire saw.
- **Threads that outlive their test** are attributed to the node running when they log
  (`attribution = "concurrent"`).
- **JUnit 4 phases.** `@Before` / `@After` of the camel tests are inside `test_body`.
- **Validated runs.** The harness was developed on a fixed selection of 26 classes (191 tests, 24
  JVMs, [scripts/sample-classes.txt](scripts/sample-classes.txt)). The whole suite (207 classes,
  1,646 tests, 27 JVMs) was then run 5 times for [DETERMINISM.md](DETERMINISM.md); every run
  passes the standard's validator.
