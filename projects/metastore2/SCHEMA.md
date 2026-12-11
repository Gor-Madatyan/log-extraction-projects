# metastore2 log record schema

Every log line produced while MetaStore2's tests run is written as one JSON object (one line) to one
of two files. This page describes what a record contains, which file it goes to, and how records are
grouped into **sessions** and joined with the test executions that produced them.

The format is the **log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`metastore2/1.0.0` extension**, which only adds two fields under `ext`. Logs of MetaStore2 can
therefore be loaded and compared with the same code as every other project.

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

1. **Two streams, one schema.** `app-logs.jsonl` holds what MetaStore2 itself logs (and the
   libraries it runs with: KIT Data Manager's `repo-core` and `service-base`, Spring); `harness-logs.jsonl`
   holds everything caused by testing. Both use the same record layout and share one sequence
   counter per test JVM, so they can be merged back into the exact emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method, one test class, or the JVM itself. Grouping by `session.id` gives batches of
   related log entries.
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
├── app-logs.jsonl       stream = app      MetaStore2 code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), test-results/ (Gradle's JUnit XML reports)
```

Both JSONL files are UTF-8, one record per line, written and flushed line by line as events happen.
In the reference run of the representative selection (17 classes, 130 tests;
[scripts/sample-classes.txt](scripts/sample-classes.txt)) `app-logs.jsonl` holds 5,037 records
(10 MB) and `harness-logs.jsonl` 24,493 records (44 MB). The harness file is the larger one because
MetaStore2's controller tests print every MockMvc request and response
(`MockMvcResultHandlers.print()`): 23,126 console lines in the reference run.

## 3. Example

An application record from the reference run (`data/metastore2/output/sample`): a debug line of the
schema-record utilities, logged while the REST Docs test reads a schema through the controller.

```json
{
  "schema_version": "1.0.0",
  "schema_extension": "metastore2/1.0.0",
  "record_id": "e79ea6db-108a-4612-85e3-40adff1a25fb:393",
  "run_id": "84a3454d-f808-4665-bd43-7865956a2023",
  "project": "metastore2",
  "process": {"id": "e79ea6db-108a-4612-85e3-40adff1a25fb", "pid": 196, "module": "metastore2",
              "started_at": "2026-12-01T17:45:15.849559Z"},
  "seq": 393,
  "timestamp": "2026-12-01T17:45:30.152515Z",
  "stream": "app",
  "record_type": "log",
  "origin": {"category": "app", "module": "metastore2", "artifact": "classes", "resolution": "code_source"},
  "level": "DEBUG",
  "logger": "edu.kit.datamanager.metastore2.util.MetadataSchemaRecordUtil",
  "message": "findByIDAndVersion my_first_xsd,1",
  "message_template": "findByIDAndVersion {},{}",
  "message_arguments": ["my_first_xsd", "1"],
  "exception": null,
  "context": {},
  "statement_id": "2e22c422b55700c3",
  "caller": {"class": "edu.kit.datamanager.metastore2.util.MetadataSchemaRecordUtil",
             "method": "migrateToMetadataSchemaRecord", "file": "MetadataSchemaRecordUtil.java", "line": 481},
  "thread": {"name": "Test worker", "id": 1},
  "session": {"id": "9b94b00a-b93d-490f-afe7-2f4e7e6d7ca7",
              "key": "[engine:junit-vintage]/[runner:edu.kit.datamanager.metastore2.documentation.SchemaRegistryControllerDocumentationTest]/[test:documentSchemaRegistry(edu.kit.datamanager.metastore2.documentation.SchemaRegistryControllerDocumentationTest)]",
              "scope": "test", "parent_id": "04104150-a4a2-4486-876b-aaaec573d6d3",
              "class_session_id": "04104150-a4a2-4486-876b-aaaec573d6d3",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-vintage",
           "class": "edu.kit.datamanager.metastore2.documentation.SchemaRegistryControllerDocumentationTest",
           "class_key": "[engine:junit-vintage]/[runner:edu.kit.datamanager.metastore2.documentation.SchemaRegistryControllerDocumentationTest]",
           "method": "documentSchemaRegistry", "display_name": "documentSchemaRegistry"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 14302.955, "location_id": "94c1b39e7720c71c"}
}
```

A lifecycle record from the same run, in `harness-logs.jsonl`: the end of one test.

```json
{
  "schema_version": "1.0.0",
  "schema_extension": "metastore2/1.0.0",
  "record_id": "e79ea6db-108a-4612-85e3-40adff1a25fb:211",
  "run_id": "84a3454d-f808-4665-bd43-7865956a2023",
  "project": "metastore2",
  "process": {"id": "e79ea6db-108a-4612-85e3-40adff1a25fb", "pid": 196, "module": "metastore2",
              "started_at": "2026-12-01T17:45:15.849559Z"},
  "seq": 211,
  "timestamp": "2026-12-01T17:45:24.630883Z",
  "stream": "harness",
  "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO",
  "logger": "logextract.lifecycle",
  "message": "Test finished: edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest#testCleanUp [testCleanUp] -> SUCCESSFUL",
  "message_template": null,
  "message_arguments": null,
  "exception": null,
  "context": {},
  "statement_id": null,
  "caller": null,
  "thread": {"name": "Test worker", "id": 1},
  "session": {"id": "8c290cb4-3fcf-45ef-b150-97d9e65ee60e",
              "key": "[engine:junit-vintage]/[runner:edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest]/[test:testCleanUp(edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest)]",
              "scope": "test", "parent_id": "29262034-6a37-49e9-892e-b00c7721e427",
              "class_session_id": "29262034-6a37-49e9-892e-b00c7721e427",
              "phase": "after_each", "attribution": "test_thread"},
  "test": {"engine": "junit-vintage", "class": "edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest",
           "class_key": "[engine:junit-vintage]/[runner:edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest]",
           "method": "testCleanUp", "display_name": "testCleanUp"},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 260.887, "reason": null,
                "details": {}},
  "ext": {"elapsed_ms": 8781.324, "location_id": null}
}
```

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"metastore2/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"metastore2"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM (Gradle's test worker). `module` is always `metastore2`: the build has one Gradle project. |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC, µs | Wall-clock time of the event. Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | `"metastore2"` \| null | Set for MetaStore2's main and test code. |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `resources` (main source set), `test-classes` / `test-resources`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logger name; `logextract.lifecycle` for lifecycle records, `null` for console lines. MetaStore2's loggers are named after their class (`edu.kit.datamanager.metastore2.util.MetadataSchemaRecordUtil`). |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`findByIDAndVersion {},{}`); `null` for console and lifecycle records. When the code passes a ready-made string, the template is that string (section 8). |
| `message_arguments` | String value of each argument, in order; `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | SLF4J MDC of the thread; `{}` when empty. MetaStore2 sets none. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code (including Spring's and Gradle's logging / output plumbing). `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, so it is also stable for statements that concatenate values into their message (section 8). |
| `thread` | `{name, id}` of the emitting thread. Tests run on Gradle's `Test worker` thread; the monitoring scheduler logs on `monitoring-scheduler-N`. |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `engine` is always `junit-vintage`, `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what MetaStore2 would log in production; everything caused by
testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was
loaded from** (its class's code source), never from package or logger names: MetaStore2's tests
share the `edu.kit.datamanager.metastore2` packages with the code they test, and the KIT Data Manager
libraries share the `edu.kit.datamanager` prefix.

The emitting code is the `caller` frame. If that frame is JDK code, the first non-JDK frame below
it is classified instead (`platform_caller`). The classpaths are recorded when the image is built
(Gradle init script [docker/classpaths.init.gradle](docker/classpaths.init.gradle)) into
`/opt/logextract/`.

| Code location | `origin.category` | File |
|---|---|---|
| `build/classes/java/main`, `build/resources/main`: the single production project `metastore2` (`/opt/logextract/app-modules.txt`), including the OAI-PMH JAXB classes in `org.openarchives.oai._2` | `app` | **app** |
| Jar on the compile or runtime classpath of the main source set, or a jar of the test classpath that resolves one of those modules in another version (`/opt/logextract/app-classpath.txt`): `repo-core`, `service-base`, Spring Framework / Boot / Data / Security / Cloud, Hibernate, H2, JaVers, Tomcat, json-schema-validator, Xerces, Tika, Logback (Spring Boot's logging starter is a runtime dependency) | `app_library` | **app** |
| `build/classes/java/test`, `build/resources/test`, and anything loaded from `src/test` at run time | `test` | harness |
| Jar found only on the test classpath: Spring Test / Boot Test (MockMvc), REST Docs, Mockito, AssertJ, system-lambda, Guava, the JUnit Platform and vintage engine the harness adds, Gradle's test-worker jars; and JUnit 4 and Hamcrest (one exception, below) | `test_library` | harness |
| JDK code with no non-JDK caller (e.g. the JVM warning about `--illegal-access`) | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`edu.kit.datamanager.metastore2.*`, `org.openarchives.oai._2.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

**One exception to the classpath rule: JUnit 4 and Hamcrest.** `json-simple` 1.1.1, a production
dependency, declares `junit:junit:4.10` as a compile dependency (a known error in its POM), so
`junit-4.13.2.jar`, `hamcrest-core` and `hamcrest` are on the main runtime classpath although
MetaStore2's production code never uses them. Left there, JUnit's own frames would count as
`app_library`. [docker/classpaths.init.gradle](docker/classpaths.init.gradle) leaves these three
modules out of `app-classpath.txt`, and fails the image build if JUnit stops arriving through
`json-simple` (so the exception is reviewed if the dependency changes).

Consequences worth knowing:

- **`repo-core` and `service-base` are libraries.** They are KIT Data Manager's base service
  libraries (data-resource service, versioning, access control, JWT filter), on the main runtime
  classpath, so their records are `app_library` in `app-logs.jsonl`: 2,583 of the 5,037
  application records of the reference run (`DataResourceUtils` alone 1,532). Filter on
  `origin.category = "app"` for MetaStore2's own statements only (2,321 records).
- **MockMvc's `print()` is test tooling.** The controller tests call `.andDo(print())`, which writes
  each request and response to `System.out` from `spring-test`; these 23,126 lines are
  `test_library` in `harness-logs.jsonl`.
- **The Spring Boot banner** is printed by `spring-boot.jar` (`SpringBootBanner`) when a context
  starts: 63 `stdout` records per reference run, `app_library` in `app-logs.jsonl`.
- A MetaStore2 class called **by a test** still logs to `app-logs.jsonl`; that is the point: those
  are the application's logs for that test.
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the
  `println` call site.
- Console lines written by the Logback console appender are not recorded twice: the logging event
  itself is the record.

Distribution in the reference run (V5 of [PROCEDURE.md](../../PROCEDURE.md#phase-3-verify-the-harness)):
2,321 `app` and 2,716 `app_library` records in `app-logs.jsonl` (all `code_source`); in
`harness-logs.jsonl` 23,252 `test_library` (MockMvc output and Spring Test's own logging), 687
`test` (test classes printing) and 554 lifecycle records. No record was `unknown` / `unresolved`,
and no test class appears as a caller in `app-logs.jsonl`. The top application loggers are
`repo-core`'s `DataResourceUtils` (1,532), `DataResourceService` (571), and MetaStore2's
`MetadataSchemaRecordUtil` (563), `MetastoreOAIPMHRepository` (444) and
`AbstractOAIPMHRepository` (290).

## 6. Sessions: grouping and correlation

A **session** is the innermost test-execution node that was running when the record was emitted.
MetaStore2's tests are JUnit 4 tests (most with `SpringRunner`) run by the JUnit Vintage engine;
sessions nest like this:

```
process     the test JVM (Gradle test worker)    key  process:metastore2
└── container   test class                       key  [engine:junit-vintage]/[runner:edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest]
    └── test        one test method               key  …/[runner:…IIpMonitoringDaoTest]/[test:testCleanUp(edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest)]
```

MetaStore2 has no `Parameterized` or `Enclosed` classes; both nest as further containers (checked
with probes, V7).

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, test discovery), `container` (class-level), `test` (one test including its `@Before` / `@After`). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeClass` / `@AfterClass`. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread while the node was running; `none` at process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after a class started, before its first test finished: class initialisation, `@BeforeClass`, `@ClassRule`, **Spring application-context start-up** (Spring Test loads the context in its before-class callbacks: banner, configuration, controllers; seen in the reference run and with a probe) |
| `before_each` | after a test started, before its body: instance creation, dependency injection, `@Rule` set-up, `@Before` (in MetaStore2 often test data created through the controllers) |
| `test_body` | inside the `@Test` method |
| `after_each` | after the body returned or threw: `@After`, `@Rule` tear-down, Spring's `@DirtiesContext(AFTER_EACH_TEST_METHOD)` context close |
| `after_all` | after at least one test of the class finished: between tests, `@AfterClass`, Spring's class-level `@DirtiesContext` context close |

JUnit 4 has no callback around the test method, so the boundaries between `before_each`,
`test_body` and `after_each` come from the harness's Java agent (section 10, decision 2): it marks
`test_body` when JUnit invokes the `@Test` method and `after_each` when that call returns or throws.
`SpringJUnit4ClassRunner` calls test methods through the same JUnit 4 method
(`FrameworkMethod#invokeExplosively`), so Spring tests get the same boundaries. When `@Before`
fails, the body never runs and `after_each` starts with the first `@After` method. With
`PHASE_AGENT=false` every JUnit 4 test is recorded entirely in `test_body`.

Tests run **sequentially** in one JVM (Gradle's defaults: `maxParallelForks = 1`,
`forkEvery = 0`; MetaStore2 changes neither), so exactly one node is active at a time and every
record, whatever its thread, is attached to it. Each Spring test class starts its own application
context (each uses its own H2 database name and folders via `@TestPropertySource`); most close it
again through `@DirtiesContext`. Background threads exist: the monitoring scheduler
(`monitoring-scheduler-N`, `MonitoringScheduler`), Tomcat when a class uses
`webEnvironment = RANDOM_PORT`, H2 and Hikari housekeeping. In the reference run 12 application
records (the monitoring scheduler) have `attribution = "concurrent"`; all others are on the test
thread. A background thread that outlives its test is attributed to whatever runs next; filter on
`attribution = "test_thread"` for strict causality.

In the reference run, the 5,037 application records fall in 78 sessions: 2,960 records in
`test_body`, 1,491 in `before_each` (`@Before` methods that create test data through the
controllers), 578 in `before_all` (application-context start-up of the 9 Spring classes), 3 in
`after_each` and 5 at process scope (section 11).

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
| `container_started` | container | null | test class (nested / parameter-set containers when a class uses them) |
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

In the reference run: 130 tests (129 `SUCCESSFUL`, 1 `skipped` by `@Ignore` in
`SchemaRegistryControllerTestAccessWithAuthenticationEnabled`), 17 containers (the 17 classes).

## 8. Extension fields

The `metastore2/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for timelines. Slightly negative for a log event Logback stamped before the recorder started (section 11). |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

The `markers` field of other extensions is not defined: MetaStore2 uses no SLF4J markers.

**Why `location_id`.** MetaStore2 and `repo-core` build some messages by string concatenation
(`LOG.trace("Get ETag of " + id)`, `LOG.info("Migration for metadata document with ID: '" + id + …)`).
For those, `message_template` is the rendered text, so the standard's `statement_id` changes with
the data. In the reference run the application's 4,974 log records come from **142 code locations**
but **271 distinct `statement_id` values**. Use `location_id` as the event key; use `statement_id`
only when the template matters.

## 9. run.json

Written once, after the test JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `2.1.3-SNAPSHOT`, the `version=` line of `gradle.properties`, recorded when the image is built (`PROJECT_VERSION` overrides it); commit from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor (Temurin 23.0.2), OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `gradle_offline`, `root_log_level`, `phase_agent`, `test_engine` (`junit-vintage`), `max_parallel_forks` (1), `fork_every` (0). |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if the JVM did not reach `plan_finished`, Gradle failed or no test JVM started. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}`: one entry, the Gradle test worker. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | The Gradle invocation: `label` (`selected`, `all`, `unit`), `tests_filter` (the Gradle test filter, `null` for the whole suite) and `gradle_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from MetaStore2's own `./gradlew test` (CI runs
`./gradlew clean build`, and `./gradlew clean check jacocoTestReport` for coverage), and why.
Everything below happens inside the image only, through the Gradle init script
[docker/logextract.init.gradle](docker/logextract.init.gradle) and the arguments of
[docker/run-tests.sh](docker/run-tests.sh); no file of the repository is changed.

1. **JUnit Platform with the Vintage engine.** Upstream, Gradle runs the JUnit 4 tests with its
   own JUnit 4 runner (no `useJUnitPlatform()`). The harness calls `useJUnitPlatform()` and adds
   `junit-vintage-engine` and `junit-platform-launcher` to the test runtime classpath, in the
   version Spring Boot 3.5.8's dependency management gives them (the JUnit release of
   `spring-boot-starter-test`), so the `TestExecutionListener` (shared with the other
   harnesses) sees every class and test. The Vintage engine executes the same JUnit 4 runners
   (`SpringJUnit4ClassRunner`, `BlockJUnit4ClassRunner`); check V8 compares the test cases and
   outcomes with and without the harness. One visible side effect: the JUnit Platform prunes
   test-framework frames from the stack traces of test failures (section 11).
2. **Phase agent.** JUnit 4 offers no hook between `@Before`, the test method and `@After`. The
   extractor jar is loaded as a Java agent (`-javaagent:logextract.jar`, next to upstream's Mockito
   agent); with ByteBuddy (shaded into the jar) it adds advice to
   `org.junit.runners.model.FrameworkMethod#invokeExplosively`, through which JUnit 4 and
   `SpringJUnit4ClassRunner` call every `@Before`, `@Test`, `@After`, `@BeforeClass` and
   `@AfterClass` method, and writes `phase_started` records at the `@Test` method's boundaries.
   `PHASE_AGENT=false` turns it off.
3. **Logging configuration.** MetaStore2 ships no `logback-test.xml` / `logback.xml`. Upstream,
   Logback's default configuration (console, root `DEBUG`) is in force until the first Spring Boot
   context starts; Spring Boot then configures Logback with its own default configuration and the
   levels of `src/test/resources/test-config/application-test.properties`:
   `logging.level.root: OFF`, `logging.level.edu.kit.datamanager: TRACE`. These levels stay for the
   rest of the JVM. The harness passes [docker/logback-extract.xml](docker/logback-extract.xml) with
   `-Dlogback.configurationFile` (JVM start-up) and `-Dlogging.config` (Spring Boot): Spring Boot's
   console appender and patterns, the JSONL appender, root at `DEBUG` (the pre-Spring default;
   `LOGEXTRACT_ROOT_LEVEL`) — Spring Boot then applies `root OFF` exactly as upstream.
   **`edu.kit.datamanager` is set to `LOG_LEVEL`, default `DEBUG`** (the standard's default), passed
   as `-Dlogging.level.edu.kit.datamanager`, which wins over the property file's `TRACE`.
   `LOG_LEVEL=TRACE` reproduces upstream's level (USAGE.md §3 gives its volume).
4. **How tests are started.** Classes are compiled when the image is built; a run executes
   `./gradlew --offline --no-daemon -I logextract.init.gradle test` with every compile task
   excluded (`-x compileJava -x processResources -x classes -x compileTestJava
   -x processTestResources -x testClasses`) and three tasks that need nothing from the tests:
   `generateGitProperties` (needs `.git`, which is not in the image; it only feeds the actuator's
   `info` endpoint, which no test reads), `bootBuildInfo` and `jacocoTestReport`. The init script
   makes the `test` task never up to date, sets `ignoreFailures` (the exit code is computed from
   the records), turns off `failOnNoMatchingTests` (unmatched names are reported by the harness,
   exit 2) and applies the selection with Gradle test filters (`TEST_CLASSES`, `Class#method`
   becomes `Class.method`).
5. **JVM options.** Upstream's stay: Mockito agent, `--add-opens=java.base/java.io=ALL-UNNAMED`,
   `--illegal-access=permit` (ignored by the JVM since 17, with a warning), `maxHeapSize = 8192m`,
   the environment variable `spring.config.location=classpath:/test-config/`. `RUNTIME_OPTS`
   (default empty) is added; an `-Xmx` in it replaces `maxHeapSize`.
6. **JaCoCo off.** The `jacoco` plugin attaches its agent to the test JVM, for CI's coverage
   report. The harness disables it on the `test` task; coverage does not change logging.
7. **One test JVM.** Gradle's defaults, which MetaStore2 keeps: one test worker
   (`maxParallelForks = 1`), never restarted (`forkEvery = 0`). MetaStore2 has no build cache,
   configuration cache, Develocity plugin or test-retry plugin (lessons L1, L2), so nothing else
   was removed. The default `complete` profile is used (all tests), not the `minimal` one.
8. **Runtime.** JDK 23 (Temurin 23.0.2), the newest JDK of MetaStore2's CI matrix (21, 23); the
   code is compiled for Java 17 as `build.gradle` says. Gradle 9.2.1 from the wrapper.
9. **Clean state per run.** The image build ends with a warm-up run that downloads the Vintage
   engine and launcher; its output, Gradle's test reports, the REST Docs snippets and the files
   the tests store under `/tmp/metastore2` are deleted afterwards. Each container starts with an
   empty `/tmp/metastore2`, as a fresh CI runner.

## 11. Known gaps

- **Root level depends on the order of the classes.** Upstream's logging levels switch when the
  first Spring Boot context starts (section 10, decision 3): before it, every logger is at `DEBUG`
  (root); after it, only `edu.kit.datamanager` logs. A plain unit test therefore logs more when it
  runs before any Spring test of the same JVM (e.g. alone, or early in Gradle's class order) than
  after one. The harness keeps this behaviour, as upstream has it. Set `LOGEXTRACT_ROOT_LEVEL`
  (e.g. `OFF`) to make the root level the same throughout the run. The same switch silences, after
  the first context, every logger outside `edu.kit.datamanager`: Spring, Hibernate and Tomcat, and
  test loggers in other packages (a probe in package `logextractprobe` logged before, not after).
- **Timing-dependent scheduler records.** `ActuatorPrometheusTest` sets the monitoring cron to every
  second (`metastore.monitoring.cron4schedule=* * * * * *`); `MonitoringScheduler` then logs on
  `monitoring-scheduler-N` threads as often as the class lasts long enough for it to fire. These
  records are `concurrent` and their number varies between runs (one record of difference between
  the two reference runs, check V4). Filter on `attribution = "test_thread"` to remove them.
- **Network.** Several tests and code paths fetch live resources: `JsonUtils` validation downloads
  the JSON Schema meta-schemas from `json-schema.org` (used by most JSON tests and by the controller
  tests that register JSON schemas); `DownloadUtilTest` reads `httpbin.org` and `www.example.org`;
  `JsonSchemaRegistryControllerTest` and `MetadataControllerWithWrongRegistryTest` refer to
  `zenodo.org` and unreachable hosts. Without network, 31 of the selection's 130 tests fail (V11).
  The fetched content is static, but its availability is not under the harness's control.
- **Spring test-context set-up at process scope.** The Vintage engine constructs each class's
  runner while the test plan is discovered; `SpringJUnit4ClassRunner`'s constructor resolves the
  test context configuration and logs (`SpringBootTestContextBootstrapper`, `ProfileValueUtils`,
  component scanning) before any class starts: 127 process-scope records in the reference run (5
  in `app-logs.jsonl`, from Spring's `ClassPathScanningCandidateComponentProvider`).
- **Concatenated messages.** For statements that build their text with `+`, `message_template`
  equals the rendered message and `message_arguments` is `[]`; see section 8 for the stable key.
- **Run-specific values in messages.** Record ids (UUIDs, random numeric ids), temp paths,
  ETags, timestamps and JWTs appear in message texts. Mask them ([standard masks](../../log-record-standard/docs/comparing-runs.md)) when comparing texts.
- **Failing `@BeforeClass`.** The Vintage engine reports the class as a FAILED container but does
  not report its tests at all: they count in `tests_found` but get no session and no outcome
  (Gradle's report shows one `initializationError`).
- **Pruned stack traces of test failures.** The JUnit Platform removes framework frames from
  failure stack traces (`junit.platform.stacktrace.pruning.enabled`, on by default); the
  `exception` of a `test_finished` record holds only the frames down to the test method. Logged
  exceptions are not affected.
- **`timestamp_order` warning.** The first log event of the JVM (Spring's test-context bootstrap,
  during discovery) is stamped by Logback before the recorder exists; it gets `seq` 2 after
  `process_started` but an earlier timestamp (−18 ms in the reference run). One warning per run.
  Order records by `seq`, never by `timestamp`.
- **Timeouts.** A test with `@Test(timeout=…)` or a `Timeout` rule runs its body on another thread
  (`concurrent` attribution, no phase boundaries). MetaStore2 has none.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Gradle's own output
  is in `raw/console.log`.
- **Whole suite.** The harness was checked (PROCEDURE.md Phase 3) on a fixed selection of 17
  classes, 130 tests ([scripts/sample-classes.txt](scripts/sample-classes.txt)), on throw-away
  probe classes, and on the single classes listed in [USAGE.md §7](USAGE.md#7-how-it-works). The
  **whole suite (82 classes, 942 tests) has not been run** with the harness; USAGE.md §2 gives its
  estimated cost.
