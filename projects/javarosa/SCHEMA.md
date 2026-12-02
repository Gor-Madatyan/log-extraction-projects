# javarosa log record schema

Every log line produced while JavaRosa's tests run is written as one JSON object (one line) to one
of two files. This page describes what a record contains, which file it goes to, and how records are
grouped into **sessions** and joined with the test executions that produced them.

The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`javarosa/1.0.0` extension**, which only adds two fields under `ext`. Logs of JavaRosa can
therefore be loaded and compared with the same code as every other LogPath project.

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

1. **Two streams, one schema.** `app-logs.jsonl` holds what JavaRosa itself logs (and the libraries
   it runs with); `harness-logs.jsonl` holds everything caused by testing. Both use the same record
   layout and share one sequence counter per test JVM, so they can be merged back into the exact
   emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method (or one parameterised row), one test class (or parameter-set container), or the
   JVM itself. Grouping by `session.id` gives batches of related log entries.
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
├── app-logs.jsonl       stream = app      JavaRosa code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), test-results/ (Gradle's JUnit XML reports)
```

Both JSONL files are UTF-8, one record per line, written and flushed line by line as events happen.
In the reference run of the representative selection (15 classes, 261 tests;
[scripts/sample-classes.txt](scripts/sample-classes.txt)) `app-logs.jsonl` holds 65,500 records
(112 MB) and `harness-logs.jsonl` 1,656 records (3.0 MB).

## 3. Example

An application record from the reference run (`log-extraction/output/sample`): a warning of the
form parser, logged while a test of `TriggerableDagTest` builds its form.

```json
{
  "schema_version": "1.0.0",
  "schema_extension": "javarosa/1.0.0",
  "record_id": "a2e60b95-21c9-4d04-a329-4ebeb3782fb9:751",
  "run_id": "76b0ad1a-814e-4bce-955d-0f7de5ac5b5e",
  "project": "javarosa",
  "process": {"id": "a2e60b95-21c9-4d04-a329-4ebeb3782fb9", "pid": 166, "module": "javarosa",
              "started_at": "2026-12-01T13:40:16.351419Z"},
  "seq": 751,
  "timestamp": "2026-12-01T13:40:17.356998Z",
  "stream": "app",
  "record_type": "log",
  "origin": {"category": "app", "module": "javarosa", "artifact": "classes", "resolution": "code_source"},
  "level": "WARN",
  "logger": "org.javarosa.xform.parse.FormInstanceParser",
  "message": "repeated nodes [node] detected that have no repeat binding in the form; DO NOT bind questions to these nodes or their children!",
  "message_template": "repeated nodes [{}] detected that have no repeat binding in the form; DO NOT bind questions to these nodes or their children!",
  "message_arguments": ["node"],
  "exception": null,
  "context": {},
  "statement_id": "719d2dca33f30d50",
  "caller": {"class": "org.javarosa.xform.parse.FormInstanceParser", "method": "checkDuplicateNodesAreRepeatable",
             "file": "FormInstanceParser.java", "line": 201},
  "thread": {"name": "Test worker", "id": 1},
  "session": {"id": "ea4c148c-fc35-4973-b9ea-6e8092ddc7ea",
              "key": "[engine:junit-vintage]/[runner:org.javarosa.core.model.TriggerableDagTest]/[test:non_relevant_nodes_are_excluded_from_nodeset_evaluation(org.javarosa.core.model.TriggerableDagTest)]",
              "scope": "test", "parent_id": "42ca14de-4f1f-4372-92af-75a728f52323",
              "class_session_id": "42ca14de-4f1f-4372-92af-75a728f52323",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-vintage", "class": "org.javarosa.core.model.TriggerableDagTest",
           "class_key": "[engine:junit-vintage]/[runner:org.javarosa.core.model.TriggerableDagTest]",
           "method": "non_relevant_nodes_are_excluded_from_nodeset_evaluation",
           "display_name": "non_relevant_nodes_are_excluded_from_nodeset_evaluation"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 1005.579, "location_id": "8e72644999646b75"}
}
```

A lifecycle record from the same run, in `harness-logs.jsonl`: the end of one test.

```json
{
  "schema_version": "1.0.0",
  "schema_extension": "javarosa/1.0.0",
  "record_id": "a2e60b95-21c9-4d04-a329-4ebeb3782fb9:12",
  "run_id": "76b0ad1a-814e-4bce-955d-0f7de5ac5b5e",
  "project": "javarosa",
  "process": {"id": "a2e60b95-21c9-4d04-a329-4ebeb3782fb9", "pid": 166, "module": "javarosa",
              "started_at": "2026-12-01T13:40:16.351419Z"},
  "seq": 12,
  "timestamp": "2026-12-01T13:40:16.694413Z",
  "stream": "harness",
  "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO",
  "logger": "logpath.lifecycle",
  "message": "Test finished: org.javarosa.core.form.api.test.TextFormTests#testSelectChoiceIDsNoLocalizer [testSelectChoiceIDsNoLocalizer] -> SUCCESSFUL",
  "message_template": null,
  "message_arguments": null,
  "exception": null,
  "context": {},
  "statement_id": null,
  "caller": null,
  "thread": {"name": "Test worker", "id": 1},
  "session": {"id": "0b7ed782-cf72-4429-9d64-12e0e3beabc1",
              "key": "[engine:junit-vintage]/[runner:org.javarosa.core.form.api.test.TextFormTests]/[test:testSelectChoiceIDsNoLocalizer(org.javarosa.core.form.api.test.TextFormTests)]",
              "scope": "test", "parent_id": "8e23f6e0-ca98-4e7b-8fa8-a729a408866e",
              "class_session_id": "8e23f6e0-ca98-4e7b-8fa8-a729a408866e",
              "phase": "after_each", "attribution": "test_thread"},
  "test": {"engine": "junit-vintage", "class": "org.javarosa.core.form.api.test.TextFormTests",
           "class_key": "[engine:junit-vintage]/[runner:org.javarosa.core.form.api.test.TextFormTests]",
           "method": "testSelectChoiceIDsNoLocalizer", "display_name": "testSelectChoiceIDsNoLocalizer"},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 137.954, "reason": null,
                "details": {}},
  "ext": {"elapsed_ms": 342.995, "location_id": null}
}
```

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"javarosa/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"javarosa"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM (Gradle's test worker). `module` is always `javarosa`: the build has one Gradle project. |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC, µs | Wall-clock time of the event. Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | `"javarosa"` \| null | Set for JavaRosa's main and test code. |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `resources` (main source set), `test-classes` / `test-resources`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logger name; `logpath.lifecycle` for lifecycle records, `null` for console lines. Most JavaRosa loggers are named after their class (`org.javarosa.test.Scenario`); six classes use the **simple** class name (`XPathEqExpr`, `XFormParser`, `ReferenceManager`, `XPathPathExpr`, `XPathFuncExprGeo`, `XFormAnswerDataParser`). |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`repeated nodes [{}] detected…`); `null` for console and lifecycle records. When the code passes a ready-made string, the template is that string (section 8). |
| `message_arguments` | String value of each argument, in order; `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | SLF4J MDC of the thread; `{}` when empty. JavaRosa sets none. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code (including Gradle's output redirection). `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, so it is also stable for statements that concatenate values into their message (section 8). |
| `thread` | `{name, id}` of the emitting thread. Tests run on Gradle's `Test worker` thread. |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `engine` is always `junit-vintage`, `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what JavaRosa would log in production; everything caused by
testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was
loaded from** (its class's code source), never from package or logger names: JavaRosa's tests
share the `org.javarosa` packages with the code they test.

The emitting code is the `caller` frame. If that frame is JDK code, the first non-JDK frame below
it is classified instead (`platform_caller`). The classpaths are recorded when the image is built
(Gradle init script [docker/classpaths.init.gradle](docker/classpaths.init.gradle)) into
`/opt/logextract/`.

| Code location | `origin.category` | File |
|---|---|---|
| `build/classes/java/main`, `build/resources/main`: the single production project `javarosa` (`/opt/logextract/app-modules.txt`) | `app` | **app** |
| Jar on the compile or runtime classpath of the main source set, or a jar of the test classpath that resolves one of those modules in another version (`/opt/logextract/app-classpath.txt`): kxml2, Jackson, Joda-Time, commons-csv, commons-io, Bouncy Castle, kotlin-stdlib, JetBrains annotations, slf4j-api (1.7.33 for main, 2.0.18 on the test classpath, both listed) | `app_library` | **app** |
| `build/classes/java/test`, `build/resources/test`, and anything loaded from `src/test` at run time | `test` | harness |
| Jar found only on the test classpath: JUnit 4, Hamcrest, Logback, the JUnit Platform and vintage engine the harness adds, Gradle's test-worker jars | `test_library` | harness |
| JDK code with no non-JDK caller | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`org.javarosa.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

Consequences worth knowing:

- **`org.javarosa.test.Scenario` is application code.** `Scenario`, `XFormsElement`,
  `TempFileUtils` and the other classes of the package `org.javarosa.test` live in `src/main/java`
  and ship in the published library jar (for client applications' tests). Their output, e.g.
  `Scenario`'s `Answer … at /data/…` lines and the form XML it prints with `System.out`, goes to
  `app-logs.jsonl`. In the reference run `Scenario` produced 3,337 log and 83 `stdout` records.
- A JavaRosa class called **by a test** still logs to `app-logs.jsonl`; that is the point: those are
  the application's logs for that test.
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the
  `println` call site.
- Console lines written by the Logback console appender are not recorded twice: the logging event
  itself is the record.

Distribution in the reference run (V5 of [PROCEDURE.md](../../PROCEDURE.md#phase-3-verify-the-harness)):
65,500 `app` records (all `origin.category = app`, `code_source`), 1,089 harness lifecycle
records and 567 `test` records (`ExternalizableTest` logging serialised bytes). No record was
`unknown` / `unresolved`, and no test class appears as a caller in `app-logs.jsonl`. The selection
reaches no code path in which a library logs, so `app_library` records do not occur in it.

## 6. Sessions: grouping and correlation

A **session** is the innermost test-execution node that was running when the record was emitted.
JavaRosa's tests are JUnit 4 tests run by the JUnit Vintage engine; sessions nest like this:

```
process     the test JVM (Gradle test worker)    key  process:javarosa
└── container   test class                       key  [engine:junit-vintage]/[runner:org.javarosa.xpath.expr.DigestTest]
    ├── container   parameter set (Parameterized)    key  …/[test:%5BMD5%5D%5B0%5D]
    │   └── test        one row of one method         key  …/[test:%5BMD5%5D%5B0%5D]/[test:generates_a_digest%5BMD5%5D(org.javarosa.xpath.expr.DigestTest)]
    └── test        one test method                   key  …/[runner:…TriggerableDagTest]/[test:non_relevant_nodes_are_excluded_from_nodeset_evaluation(org.javarosa.core.model.TriggerableDagTest)]
```

`@RunWith(Enclosed.class)` inner classes (not used by JavaRosa, checked with a probe) are nested
containers in the same way.

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, test discovery), `container` (class-level, parameter set), `test` (one test including its `@Before` / `@After`). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeClass` / `@AfterClass`. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread while the node was running; `none` at process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after a class started, before its first test finished: class initialisation, `@BeforeClass`, `@ClassRule` |
| `before_each` | after a test started, before its body: instance creation, `@Rule` set-up, `@Before` |
| `test_body` | inside the `@Test` method |
| `after_each` | after the body returned or threw: `@After`, `@Rule` tear-down and verification (`ExpectedException`) |
| `after_all` | after at least one test of the class finished: between tests, `@AfterClass` |

JUnit 4 has no callback around the test method, so the boundaries between `before_each`,
`test_body` and `after_each` come from the harness's Java agent (section 10, decision 2): it marks
`test_body` when JUnit invokes the `@Test` method and `after_each` when that call returns or throws.
When `@Before` fails, the body never runs and `after_each` starts with the first `@After` method.
With `PHASE_AGENT=false` every JUnit 4 test is recorded entirely in `test_body`.

Tests run **sequentially** in one JVM (Gradle's defaults: `maxParallelForks = 1`,
`forkEvery = 0`; JavaRosa changes neither), so exactly one node is active at a time and every
record, whatever its thread, is attached to it. JavaRosa's library has two background threads,
`CacheTable`'s cleaner and `ProgramFlow.die`'s, which log only on errors; in the reference run
every application record has `attribution = "test_thread"`. A probe test that
logs from a second thread got `concurrent` as expected. A background thread that outlives its test
would be attributed to whatever runs next; filter on `attribution = "test_thread"` for strict
causality.

In the reference run, the 65,500 application records fall in 146 sessions: 65,437 records in
`test_body`, 40 in `before_each` and 23 in `before_all` (form parsing in `@BeforeClass` of
`TextFormTests`).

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
| `container_started` | container | null | test class, `Parameterized` parameter set |
| `test_started` | test | null | |
| `phase_started` | test | null | on entering `test_body` and `after_each`; `details.phase` |
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; a failed JUnit assumption gives `ABORTED` with its message in `reason` |
| `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception` (e.g. a failing `@BeforeClass`) |
| `skipped` | skipped node | `SKIPPED` | `reason` (the `@Ignore` text); the node gets its own session holding only this record |
| `reporting_entry` | any | null | not produced by JUnit 4 tests |
| `plan_finished` | process | `FAILED` if a test or class failed, else `SUCCESSFUL` | once; `details`: `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

One test produces, with its application records at the `seq` positions in between:

```
test_started    (phase before_each)
phase_started   (phase test_body)
phase_started   (phase after_each)
test_finished   SUCCESSFUL | FAILED | ABORTED
```

In the reference run: 261 tests (251 `SUCCESSFUL`, 10 `skipped` by `@Ignore`), 36 containers
(15 classes, 21 parameter sets).

## 8. Extension fields

The `javarosa/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for timelines. Slightly negative for a log event Logback stamped before the recorder started (section 11). |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

The `markers` field of other LogPath extensions is not defined: JavaRosa uses no SLF4J markers.

**Why `location_id`.** JavaRosa builds many messages by string concatenation. The busiest
statements are `XPathEqExpr.eval`'s debug lines, `logger.debug(this + ".eval starting. model: " + …)`,
which put the expression object (`XPathEqExpr@1237cade`) and the compared values into the text,
and `XFormParser`'s timing lines (`Reading XML and parsing with kXML2 finished in 5.102 ms`). For
those, `message_template` is the rendered text, so the standard's `statement_id` changes with the
data. In the reference run the application's 65,500 records come from **29 code locations** but
**1,898 distinct `statement_id` values**. Between two identical runs of the selection, the
`location_id` sequence was identical in 145 of 145 test sessions, the `statement_id` sequence in
only 11 (7.6%; the timings differ). Use `location_id` as the event key; use `statement_id` only
when the template matters.

## 9. run.json

Written once, after the test JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `56a1a55-SNAPSHOT`, computed like `build.gradle` does outside a release tag (7-char commit + `-SNAPSHOT`; `PROJECT_VERSION` overrides it); commit from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor, OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `gradle_offline`, `root_log_level`, `phase_agent`, `test_engine` (`junit-vintage`), `max_parallel_forks` (1), `fork_every` (0). |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if the JVM did not reach `plan_finished`, Gradle failed or no test JVM started. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}`: one entry, the Gradle test worker. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | The Gradle invocation: `label` (`selected`, `all`, `unit`), `tests_filter` (the Gradle test filter, `null` for the whole suite) and `gradle_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from JavaRosa's own `./gradlew test` (CI runs
`./gradlew check jacocoTestReport javadoc jar`), and why. Everything below happens inside the
image only, through the Gradle init script [docker/logextract.init.gradle](docker/logextract.init.gradle);
no file of the repository is changed.

1. **JUnit Platform with the Vintage engine.** Upstream, Gradle runs the JUnit 4 tests with its
   own JUnit 4 runner (no `useJUnitPlatform()`). The harness calls `useJUnitPlatform()` and adds
   `junit-vintage-engine` 5.14.4 and `junit-platform-launcher` 1.14.4 to the test runtime
   classpath, so the LogPath `TestExecutionListener` (shared with the other harnesses) sees every
   class, parameter set and test. The Vintage engine executes the same JUnit 4 runners
   (`BlockJUnit4ClassRunner`, `Parameterized`); on the representative selection the test cases
   and outcomes in Gradle's reports are identical with and without the harness (261 test cases,
   10 skipped; check V8). One visible side effect: the JUnit Platform prunes test-framework frames
   from the stack traces of test failures (section 11).
2. **Phase agent.** JUnit 4 offers no hook between `@Before`, the test method and `@After`. The
   extractor jar is loaded as a Java agent (`-javaagent:logextract.jar`); with ByteBuddy (shaded
   into the jar) it adds advice to `org.junit.runners.model.FrameworkMethod#invokeExplosively`,
   through which JUnit 4 calls every `@Before`, `@Test`, `@After`, `@BeforeClass` and `@AfterClass`
   method, and writes `phase_started` records at the `@Test` method's boundaries. It changes no
   behaviour of the tests (V8). `PHASE_AGENT=false` turns it off.
3. **Logging configuration.** JavaRosa has no `logback-test.xml` (only
   `src/test/resources/logback-test.xml.example`), so upstream tests use Logback's default
   configuration: a console appender and root level `DEBUG`. The harness passes
   [docker/logback-extract.xml](docker/logback-extract.xml) with `-Dlogback.configurationFile`: the
   same console appender and pattern, the JSONL appender, `org.javarosa` at `LOG_LEVEL` and the
   root at `LOGEXTRACT_ROOT_LEVEL`, which defaults to `LOG_LEVEL` because six classes log under
   their simple class name (section 4, `logger`). With the default `DEBUG` this is exactly
   upstream's level.
4. **How tests are started.** Classes are compiled when the image is built; a run executes
   `./gradlew --offline --no-daemon -I logextract.init.gradle test` with every compile task
   excluded (`-x compileJava -x processResources -x classes -x compileTestJava
   -x processTestResources -x testClasses`). The init script makes the `test` task never
   up to date, sets `ignoreFailures` (the exit code is computed from the records), turns off
   `failOnNoMatchingTests` (unmatched names are reported by the harness, exit 2), applies the
   selection with Gradle test filters (`TEST_CLASSES`, `Class#method` becomes `Class.method`) and
   adds the JVM options (`RUNTIME_OPTS`, default `-Xmx1g`; upstream sets none).
5. **JaCoCo off.** The `jacoco` plugin attaches its agent to the test JVM, for CI's coverage
   report. The harness disables it on the `test` task; coverage does not change logging.
6. **Test output on the console.** `testLogging.showStandardStreams = true`, so
   `raw/console.log` contains what the tests printed (Gradle hides it by default). It changes only
   the container console, not the records.
7. **One test JVM.** Gradle's defaults, which JavaRosa keeps: one test worker
   (`maxParallelForks = 1`), never restarted (`forkEvery = 0`). JavaRosa has no build cache,
   configuration cache, Develocity plugin or test-retry plugin (lessons L1, L2), so nothing else
   was removed.
8. **Runtime.** JDK 17 (Temurin 17.0.21), the toolchain version of `build.gradle` and the CI's
   JDK; Gradle 9.3.1 from the wrapper. The image has `git` because `build.gradle` runs
   `git describe` to compute the version (without a repository it falls back to `-SNAPSHOT`; without
   the binary the build fails). The project directory is `/javarosa`, because JavaRosa has no
   `settings.gradle` and the root project is named after its directory.
9. **Clean state per run.** The image build ends with a warm-up run that downloads the Vintage
   engine and launcher; its output and Gradle's test reports are deleted afterwards.

## 11. Known gaps

- **Concatenated messages.** For statements that build their text with `+` (`XPathEqExpr`,
  `XFormParser` timings, `ReferenceManager`…), `message_template` equals the rendered message and
  `message_arguments` is `[]`; see section 8 for the stable key.
- **Object hashes and dates in messages.** `XPathEqExpr` prints `XPathEqExpr@<identity hash>`; in
  the five whole-suite runs the hashes were the same, and they differ when the container has
  another CPU count (`--cpus=1`, DETERMINISM.md §4.4), so they are not guaranteed to be. Some compared values come from the current date (`a: 2026.0, b: 2020`),
  so they change with the day the tests run. Mask them (standard §13) when comparing message texts.
- **Parameter discovery at process scope.** `Parameterized` evaluates `@Parameters` methods while
  the test plan is discovered, before any class starts, so anything they log is at process scope
  (seen with a probe; the `@Parameters` methods of the selection do not log, but in the whole suite
  21 `XPathEqExpr` records of the first process-scope session come from discovery, identical in
  every run).
- **Failing `@BeforeClass`.** The Vintage engine reports the class as a FAILED container but does
  not report its tests at all: they count in `tests_found` but get no session and no outcome
  (Gradle's report shows one `initializationError`). No JavaRosa class fails this way.
- **Pruned stack traces of test failures.** The JUnit Platform removes framework frames from
  failure stack traces (`junit.platform.stacktrace.pruning.enabled`, on by default); the
  `exception` of a `test_finished` record holds only the frames down to the test method. Logged
  exceptions are not affected.
- **`timestamp_order` warning.** The first log event of the JVM is stamped by Logback before the
  recorder exists; it gets `seq` 2 after `process_started` but an earlier timestamp (−15 ms in a
  probe run). This only happens when a log statement runs before the test plan starts (e.g. in a
  `@Parameters` method; this happens in the whole suite, one warning per run). Order records by `seq`, never by `timestamp`.
- **Timeouts.** A test with `@Test(timeout=…)` or a `Timeout` rule runs its body on another thread
  (`concurrent` attribution, no phase boundaries). JavaRosa has none.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Gradle's own output
  is in `raw/console.log`.
- **Whole suite.** The harness was checked (PROCEDURE.md Phase 3) on a fixed selection of 15
  classes, 261 tests ([scripts/sample-classes.txt](scripts/sample-classes.txt)), on throw-away
  probe classes, and on the single classes listed in [USAGE.md §7](USAGE.md#7-how-it-works). The
  **whole suite was then run** for the determinism study: 937 tests (927 run, 10 `@Ignore`), 273
  containers, 504 application and 1,211 harness sessions, 69,330 application and 9,559 harness
  records per run, validated `OK` in 7 runs ([DETERMINISM.md](DETERMINISM.md)). The identity hashes
  in `XPathEqExpr` messages are identical in repeated runs with the same container settings and
  differ with `--cpus=1` (DETERMINISM.md §4.4).
