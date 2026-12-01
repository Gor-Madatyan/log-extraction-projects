# openapi-generator log record schema

Every log line produced while the tests of `modules/openapi-generator` run is written as one JSON
object (one line) to one of two files. This page describes what a record contains, which file it
goes to, and how records are grouped into **sessions** and joined with the test executions that
produced them.

The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`openapi-generator/1.0.0` extension**, which adds three fields under `ext` and narrows two enums.
Logs of openapi-generator can therefore be loaded and compared with the same code as every other
LogPath project.

| File | Content |
|---|---|
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema 2020-12 of one record (base standard + extension). **Authoritative** where it and this page disagree. |
| [log-record.base.schema.json](../../log-record-standard/schema/log-record.base.schema.json) | The base schema it references. |
| [run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json) | JSON Schema of `run.json`. |
| [USAGE.md](USAGE.md) | How to build the image, run tests and read the output. |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the records are across runs. |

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

1. **Two streams, one schema.** `app-logs.jsonl` holds what openapi-generator itself logs (and the
   libraries it runs with); `harness-logs.jsonl` holds everything caused by testing. Both use the
   same record layout and share one sequence counter, so they can be merged back into the exact
   emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method or data-provider row, one data-provider method, one test class, or the JVM
   itself. Grouping by `session.id` gives batches of related log entries.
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
├── app-logs.jsonl       stream = app      openapi-generator code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), surefire-reports/
```

- UTF-8, one JSON object per line, `\n` line ends.
- Files are written in emission order. The **total order** of a run is
  `(process.started_at, seq)`; never order by `timestamp` (section 11).
- A run has exactly one **process**: the Surefire test JVM of `modules/openapi-generator`.

## 3. Example

An application record from a real run: test `KotlinReservedWordsTest#testReservedWordsAsModels`,
data-provider row 5 (the model name `do`), reformatted:

```json
{
  "schema_version": "1.0.0", "schema_extension": "openapi-generator/1.0.0",
  "record_id": "fe093d40-acee-4487-98d7-6fa03fcf47bc:144",
  "run_id": "f60f72d3-15db-4e25-b68e-cda6c7f36861", "project": "openapi-generator",
  "process": {"id": "fe093d40-acee-4487-98d7-6fa03fcf47bc", "pid": 77, "module": "openapi-generator",
              "started_at": "2026-11-29T20:39:59.355988Z"},
  "seq": 144, "timestamp": "2026-11-29T20:40:00.295000Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "openapi-generator", "artifact": "classes", "resolution": "code_source"},
  "level": "INFO", "logger": "org.openapitools.codegen.languages.AbstractKotlinCodegen",
  "message": "Model do implements interface(s): []",
  "message_template": "Model {} implements interface(s): {}",
  "message_arguments": ["do", "[]"],
  "exception": null, "context": {},
  "statement_id": "24dcba6fee793dec",
  "caller": {"class": "org.openapitools.codegen.languages.AbstractKotlinCodegen", "method": "fromModel",
             "file": "AbstractKotlinCodegen.java", "line": 1127},
  "thread": {"name": "main", "id": 1},
  "session": {"id": "a84a15e8-0c9a-402e-a7b8-966650b61ce7",
              "key": "[engine:testng]/[class:org.openapitools.codegen.kotlin.KotlinReservedWordsTest]/[method:testReservedWordsAsModels(java.lang.String)]/[invoc:5]",
              "scope": "test", "parent_id": "d22303ff-daf5-49ce-9652-58c31836023e",
              "class_session_id": "bcfed988-3141-4350-a600-5b21db3e9517",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "testng", "class": "org.openapitools.codegen.kotlin.KotlinReservedWordsTest",
           "class_key": "[engine:testng]/[class:org.openapitools.codegen.kotlin.KotlinReservedWordsTest]",
           "method": "testReservedWordsAsModels", "display_name": "[5] do"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 939.011, "markers": [], "location_id": "f454f571fe39fe9f"}
}
```

Two `seq` numbers later, `harness-logs.jsonl` holds the outcome of the same test. It carries the
**same `session.id`**, which is how application logs are joined with their test:

```json
{ "...": "...", "seq": 146, "stream": "harness", "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO", "logger": "logpath.lifecycle",
  "message": "Test finished: org.openapitools.codegen.kotlin.KotlinReservedWordsTest#testReservedWordsAsModels [[5] do] -> SUCCESSFUL",
  "session": {"id": "a84a15e8-0c9a-402e-a7b8-966650b61ce7", "scope": "test", "phase": "after_each", "...": "..."},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 2.363, "reason": null, "details": {}},
  "ext": {"elapsed_ms": 940.313, "markers": [], "location_id": null} }
```

The whole session in emission order (`seq`, merged from both files):

```
142 harness  test_started    phase before_each
143 harness  phase_started   phase test_body
144 app      INFO  Model do implements interface(s): []
145 harness  phase_started   phase after_each
146 harness  test_finished   SUCCESSFUL
```

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"openapi-generator/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"openapi-generator"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM. `module` is always `openapi-generator` (the module's Maven artifactId). |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC | Wall-clock time of the event: milliseconds for log records (Logback 1.2), microseconds otherwise. Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | string \| null | openapi-generator module (artifactId) of the emitting code: `openapi-generator` or `openapi-generator-core`. |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `test-classes`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logger name; `logpath.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`Model {} implements interface(s): {}`); `null` for console and lifecycle records. When the code passes a ready-made string, the template is that string (section 8). |
| `message_arguments` | String value of each argument, in order; `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | SLF4J MDC of the thread; `{}` when empty. openapi-generator sets none. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code. Statements logged through `OnceLogger` point at the code that called `OnceLogger`, not at `OnceLogger` itself. `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, so it is also stable for statements that concatenate values into their message (section 8). |
| `thread` | `{name, id}` of the emitting thread. |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's node; `engine` is `testng` or `junit-jupiter`; `class` is the test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what openapi-generator would log in production; everything caused
by testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was
loaded from** (its class's code source), never from package or logger names: the tests share the
`org.openapitools.codegen` packages with the code they test.

The emitting code is the `caller` frame. If that frame is JDK code (a JUL logger, an uncaught
exception handler…), the first non-JDK frame below it is classified instead (`platform_caller`).

| Code location | `origin.category` | File |
|---|---|---|
| `target/classes` or jar of a production module: `openapi-generator` or `openapi-generator-core` (listed in the image in `/opt/logextract/app-modules.txt`) | `app` | **app** |
| Third-party jar on the compile or runtime classpath of one of those modules (swagger-parser, Jackson, jmustache, Handlebars, Guava, commons-*, javaparser, slf4j-simple…; `/opt/logextract/app-classpath.txt`) | `app_library` | **app** |
| `target/test-classes` of the module, and anything loaded from `src/test` or `target/test-classes` at run time | `test` | harness |
| Third-party jar found only on the test classpath (TestNG, testng-engine, JUnit, Mockito, AssertJ, ArchUnit, java-diff-utils, **Logback**, Surefire…) | `test_library` | harness |
| JDK code with no non-JDK caller | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`org.openapitools.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

Consequences worth knowing:

- A generator called **by a test** still logs to `app-logs.jsonl`; that is the point: those are
  the application's logs for that test.
- swagger-parser or Jackson lines triggered by openapi-generator code are `app_library` (in the app
  file): they run in production too.
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the
  `println` call site. The generators print a banner ("Thanks for using OpenAPI Generator…") from
  their `postProcess()`; those lines are `stdout` records of `app`.
- Console lines written by the Logback console appender are not recorded twice: the logging event
  itself is the record.
- Logback is only on the **test** classpath (in production the CLI binds SLF4J to slf4j-simple),
  so its own internal messages, if any, would be `test_library`. Records of `app` code are `app`
  whatever backend writes them.

## 6. Sessions: grouping and correlation

A **session** is the innermost test-execution node that was running when the record was emitted.
Sessions nest; the keys are the JUnit Platform unique ids reported by `testng-engine` and the
Jupiter engine:

```
process     the test JVM                           key  process:openapi-generator
└── container   test class                         key  [engine:testng]/[class:org.openapitools.codegen.DefaultGeneratorTest]
    ├── test        one test method                key  …/[method:testIgnoreFileProcessing()]
    └── container   data-provider method           key  …/[method:testReservedWordsAsModels(java.lang.String)]
        └── test        one data-provider row      key  …/[method:testReservedWordsAsModels(java.lang.String)]/[invoc:5]
```

Jupiter tests look the same with `[engine:junit-jupiter]` and Jupiter's segments
(`[method:…]`, `[test-template:…]/[test-template-invocation:#1]`).

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit Platform unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, discovery, shutdown), `container` (test class, data-provider method), `test` (one test or data-provider row, including its `@BeforeMethod` / `@AfterMethod`). |
| `session.parent_id` | Session of the enclosing node; a test class's parent is the process; a data-provider row's parent is its method's container. |
| `session.class_session_id` | Session of the test class. **Group by it for class-level batches**, which include `@BeforeClass` / `@AfterClass`. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread while the node was running; `none` at process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after a class (or data-provider method) started, before its first test finished: class initialisation, `@BeforeClass`, the data provider itself |
| `before_each` | after a test started, before its body: `@BeforeMethod` (TestNG), `@BeforeEach` (Jupiter) |
| `test_body` | inside the test method |
| `after_each` | after the body: `@AfterMethod`, `@AfterEach` |
| `after_all` | after at least one test of the container finished: between tests, `@AfterClass` |

Tests run **sequentially**: Surefire's JUnit Platform provider executes the TestNG engine, then the
Jupiter engine, and neither runs tests in parallel (the root pom's `parallel=classes` only applies
to Surefire's TestNG / JUnit 4 providers, which are not used). So exactly one node is active at a
time and every record, whatever its thread, is attached to it. The module's tests run on the test
thread only: in the representative selection every record is `test_thread` (or `none` at process
scope). Should a test start a thread that outlives it, its records are attributed to whatever runs
next; filter on `attribution = "test_thread"` for strict causality.

**TestNG timing corrections.** testng-engine reports a TestNG test as started only *after* its
`@BeforeMethod` methods have run, as finished *before* its `@AfterMethod` methods run, and a test
class as finished before its `@AfterClass` methods run. Taken literally, set-up output would land in
the previous test or the class, and `@AfterClass` output at process scope. The harness corrects
this so that the phases mean what the table above says:

- records emitted while a `@BeforeMethod` runs are held back and written, right after
  `test_started`, into the test they prepare (`before_each`);
- records of a data provider that TestNG evaluates during the run are written into the
  data-provider container that starts right after it (`before_all`);
- `test_finished` of a TestNG test is written once its `@AfterMethod` methods have run, and
  `container_finished` of a test class once its `@AfterClass` methods have run (at the next event of
  the run), so their output stays in `after_each` / `after_all`. `duration_ms` includes them.

Held-back records keep their emission `timestamp`; their `seq` is assigned when they are written,
so `seq` remains a total order without gaps.

**Joining logs with outcomes.** An application record does not carry its test's result (it is not
known yet when the line is logged). Take the `test_finished` records from `harness-logs.jsonl` and
join `lifecycle.status` onto `app-logs.jsonl` by `session.id` (test level), or the
`container_finished` records by `session.class_session_id` (class level).
[USAGE.md](USAGE.md#6-reading-the-logs) has ready-made `jq` and pandas snippets.

## 7. Lifecycle events

Written by the harness into `harness-logs.jsonl`, each in the session of the node it describes.

| `lifecycle.event` | Scope | `status` | Notes |
|---|---|---|---|
| `process_started` | process | null | `seq` 1; `details`: `runtime_version`, `runtime_vendor`, `os`, `log_level` |
| `plan_started` | process | null | `details.tests_found`: tests known before the run. testng-engine adds data-provider rows while running, so `plan_finished` (and `run.json`) holds the final count (311 vs 494 in the representative selection) |
| `container_started` | container | null | test class or data-provider method |
| `test_started` | test | null | |
| `phase_started` | test | null | on entering `test_body` and `after_each`; `details.phase` |
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; abort reason in `reason` |
| `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception` (e.g. a failing `@BeforeClass`) |
| `skipped` | skipped node | `SKIPPED` | `reason`; the node gets its own session holding only this record |
| `reporting_entry` | any | null | JUnit `TestReporter` entries in `details` |
| `plan_finished` | process | `FAILED` if a test or class failed, else `SUCCESSFUL` | once; `details`: `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

One test produces, with its application records at the `seq` positions in between:

```
test_started    (phase before_each)
phase_started   (phase test_body)
phase_started   (phase after_each)
test_finished   SUCCESSFUL | FAILED | ABORTED
```

The test-body boundary comes from TestNG itself for TestNG tests (`TestNgPhaseListener`, an
`IInvokedMethodListener` that TestNG calls immediately around every test-method invocation) and
from a Jupiter extension for Jupiter tests.

TestNG specifics:

- A TestNG test that does not run because a configuration method failed (a failing `@BeforeMethod`
  or `@BeforeClass`) is reported by testng-engine as `ABORTED`, with the configuration failure as
  `reason`. Its session holds `test_started`, any set-up output, and `test_finished`, but no
  `phase_started` (the body never ran). The class's `container_finished` is `FAILED`.
- TestNG methods with `@Test(enabled = false)` are not reported by testng-engine at all, so they get
  no session and no `skipped` record. `skipped` records come from Jupiter (`@Disabled`) only.

## 8. Extension fields

The `openapi-generator/1.0.0` extension defines exactly these keys under `ext`, present on every
record, and narrows `process.module` to `openapi-generator` and `test.engine` to `testng` /
`junit-jupiter`:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at`. Handy for per-JVM timelines. |
| `markers` | string[] | SLF4J marker names of a `log` event; `["ONCE"]` for statements logged through `OnceLogger` (below); `[]` when none. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

**Why `location_id`.** openapi-generator builds many messages by string concatenation
(`LOGGER.warn("Unknown type found in the schema: " + schema.getType())`). For those,
`message_template` is the rendered text, so the standard's `statement_id` changes with the data the
statement printed. In the representative selection, the application's 48,221 records come from
150 code locations but 191 distinct `statement_id` values. Between two identical runs the
`location_id` sequence of all 494 test sessions was the same, while the `statement_id` sequence
differed in 7: `DefaultGenerator`'s dry-run summary concatenates the paths of random temp
directories (`w /tmp/test1441937…/.github/workflows/maven.yml`) into its message. Use `location_id` as the event key when the data may differ
(other specs, other versions of the fixtures) or when training sequence models on statement
identity; use `statement_id` when the template matters.

**`markers` and OnceLogger.** `org.openapitools.codegen.utils.OnceLogger` wraps some loggers
(`OnceLogger.once(LOGGER)`) and drops a single-argument message it has already logged within a time
window (Surefire sets the window to 1,000 ms and the cache to 5,000 messages; production defaults
are 2,000 ms and 200). Messages it lets through carry the marker `ONCE`, so `ext.markers` tells
which records are subject to this de-duplication (section 11).

## 9. run.json

Written once, after the test JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `7.29.0-SNAPSHOT`; commit from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor, OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `maven_offline`, `root_log_level`, `fork_count` (1), `reuse_forks` (true), `rerun_failing_tests_count` (0), `slf4j_binding` (`logback`), `test_modules` (`["openapi-generator"]`). |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if the JVM did not reach `plan_finished`. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}` of the test JVM. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | The Maven invocation: label (`selected`, `all`, `unit` or `it`), `test` pattern, `maven_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class that ran (exit code 2). |

## 10. Decisions

What the harness does differently from the module's own `mvn test`, and why. Everything below
happens inside the image only; no file of the repository is changed.

1. **Logging configuration.** The test JVM uses
   [docker/logback-extract.xml](docker/logback-extract.xml) instead of the module's
   `src/test/resources/logback.xml`. It keeps the same console appender
   (`[%thread] %-5level %logger - %msg`) and root `INFO`, adds the JSONL appender, and sets
   `org.openapitools` to `LOG_LEVEL` (default `DEBUG`, so the generators' many debug statements are
   captured). The console appender only prints `INFO` and above, so `raw/console.log` shows what
   `mvn test` shows.
2. **SLF4J binding.** The module's test classpath has two SLF4J 1.7 bindings: `logback-classic`
   (test scope) and `slf4j-simple` (runtime scope, what the CLI uses in production). SLF4J 1.7 takes
   whichever comes first on the classpath, which is Logback, and prints a "multiple bindings"
   warning. The harness removes `slf4j-simple` from the test classpath
   (`-Dmaven.test.dependency.excludes`), so the binding is Logback by construction, not by order.
   Which statements log is unchanged; only Logback can feed the JSONL appender.
3. **Develocity extension removed.** `.mvn/extensions.xml` loads the Gradle Develocity Maven
   extension used by upstream CI (build scans, build cache). Its build cache can restore a goal's
   results instead of running it, which would replay tests without producing logs, and it contacts
   the network. The image deletes the file.
4. **No re-runs of failing tests.** The root pom sets `rerunFailingTestsCount` to 2. With the JUnit
   Platform provider a re-run is a second test plan in the same JVM: a failing test would appear in
   two or three sessions and the run would have several `plan_finished` records, which the standard
   forbids. The image removes that line from the root pom (explicit plugin configuration cannot be
   overridden with `-D`), so every test runs once and a failure is reported as it happened.
5. **JVM options.** The root pom's Surefire `<argLine>` is `@{argLine} -XX:+StartAttachListener`,
   where `@{argLine}` is filled by `jacoco:prepare-agent`. Surefire's late `@{…}` replacement only
   reads project properties, so a `-DargLine` from the command line cannot reach it. The image turns
   `@{argLine}` into `${argLine}`, which `run-tests.sh` sets to the harness options (`RUNTIME_OPTS`,
   the Logback configuration, Jupiter extension auto-detection). JaCoCo is not attached.
6. **How tests are started.** Classes are compiled when the image is built (`mvn install
   -DskipTests` of `openapi-generator` and `openapi-generator-core`); a run executes
   `mvn -o surefire:test` in the module. Without `TEST_CLASSES` no `-Dtest` is passed at all, so the
   selection is exactly Surefire's default includes, as in `mvn test`.
7. **One test JVM.** This is the module's own Surefire setup (`forkCount=1`, `reuseForks=true`);
   nothing is changed. The pom's `parallel=classes` / `threadCountClasses=3` belong to Surefire's
   TestNG and JUnit 4 providers; the module runs on the JUnit Platform provider, which ignores them,
   so tests run one after another, as in `mvn test`.
8. **Runtime.** JDK 17 (Temurin), the newest JDK of the module's CI build (`linux.yaml` builds on 11
   and 17). Surefire's own system properties for `OnceLogger` (expiry 1,000 ms, cache 5,000) come
   from the pom and are kept.

## 11. Known gaps

- **Concatenated messages.** For statements that build their text with `+`, `message_template`
  equals the rendered message and `message_arguments` is `[]`; see section 8 for the stable key.
- **OnceLogger is time-based.** Whether a repeated `OnceLogger` message is logged again depends on
  how much wall-clock time passed since it was last logged (1,000 ms window) and on which tests ran
  before it in the JVM. Measured: 2.4 % of sessions differed on a 1-CPU run, 3.6 % of tests when
  their class ran alone ([DETERMINISM.md §4.2](DETERMINISM.md#42-oncelogger-which-warnings-appear-time-and-neighbourhood)).
  Filter on `ext.markers` containing `ONCE` when comparing runs strictly.
- **Order from JDK immutable collections.** Code that logs while iterating a `Map.of` / `Set.of`
  emits its records in an order the JDK randomises per JVM; 4–6 of 382 application sessions of the
  representative selection reorder between runs ([DETERMINISM.md §4.1](DETERMINISM.md#41-jdk-immutable-collections-order-of-records-run-to-run)).
- **Millisecond timestamps of log records.** Logback 1.2 stamps events in milliseconds; lifecycle
  and console records are stamped in microseconds by the harness. A log record can therefore show
  an earlier `timestamp` than the record before it in `seq` order (the validator's
  `timestamp_order` warning). `seq` is always the true order.
- **Discovery and test-class construction at process scope.** testng-engine discovers tests by
  letting TestNG instantiate the test classes and evaluate their data providers before
  `plan_started`, and TestNG instantiates each class again before testng-engine reports it started.
  Output of test-class constructors, field initialisers and discovery-time data providers is
  therefore at process scope (`session.scope = "process"`). In the representative selection this
  is 18 application records, all before `plan_started` and all from `InlineModelResolver`.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Surefire's
  `raw/surefire-reports/*.dumpstream` files hold what Surefire saw.
- **Classes without active tests** (e.g. `GlobalSettingsTest`, whose only test is commented out)
  produce no records; selecting one by name ends with exit code 2.
- **Whole suite not run.** The harness was checked on a fixed selection of 26 classes
  ([scripts/sample-classes.txt](scripts/sample-classes.txt)), not on the whole suite (about 300
  classes); see [USAGE.md](USAGE.md#7-how-it-works). Reproducibility over repeated, slowed and
  isolated runs, and an estimate for the whole suite, are in [DETERMINISM.md](DETERMINISM.md).
