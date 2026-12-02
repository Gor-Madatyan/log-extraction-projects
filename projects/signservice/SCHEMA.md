# signservice log record schema

Every log line produced while Sweden Connect SignService's tests run is written as one JSON object
(one line) to one of two files. This page describes what a record contains, which file it goes to,
and how records are grouped into **sessions** and joined with the test executions that produced
them.

The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`signservice/1.0.0` extension**, which only adds two fields under `ext`. Logs of signservice can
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

1. **Two streams, one schema.** `app-logs.jsonl` holds what signservice itself logs (and the
   libraries it runs with: OpenSAML, credentials-support, ca-engine, the signservice-commons
   libraries…); `harness-logs.jsonl` holds everything caused by testing. Both use the same record
   layout and share one sequence counter per test JVM, so they can be merged back into the exact
   emission order.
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
   not apply. Messages are never truncated or masked; multi-line messages (XML documents, ASN.1
   dumps) stay one record.

## 2. Files

```
OUTPUT_DIR/
├── app-logs.jsonl       stream = app      signservice code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), surefire-reports/<module dir>/
```

- UTF-8, one JSON object per line, `\n` line ends.
- Files are written in emission order. The **total order** of a run is
  `(process.started_at, seq)`; never order by `timestamp`.
- A run has one **process** (test JVM) per Maven module whose tests ran, at most seven (`core`,
  `authn/saml`, `protocol/dss-ext11`, `signhandler`, `keycert/base`, `keycert/simple`, `engine`).
  JVMs run one after another.

## 3. Example

An application record from the reference run (`output/sample/`, module `signservice-engine`, test
`DefaultSignServiceEngineTest#testProcessSignRequestInitAuthnFailedUnsupportedAuthnContext`),
reformatted:

```json
{
  "schema_version": "1.0.0", "schema_extension": "signservice/1.0.0",
  "record_id": "29846c5c-5710-4762-a053-ecc8ab874671:47",
  "run_id": "a16851cc-0a38-41c1-aa6e-77df32aaddcd", "project": "signservice",
  "process": {"id": "29846c5c-5710-4762-a053-ecc8ab874671", "pid": 484, "module": "signservice-engine",
              "started_at": "2026-12-02T06:00:00.406083Z"},
  "seq": 47, "timestamp": "2026-12-02T06:00:01.306664Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "signservice-engine", "artifact": "classes", "resolution": "code_source"},
  "level": "INFO", "logger": "se.swedenconnect.signservice.engine.DefaultSignServiceEngine",
  "message": "Engine: Authentication error: UNSUPPORTED_AUTHNCONTEXT - msg [id: '175e09d7-79d8-4b60-8c6e-0908ad62619c', request-id: 'REQUEST_ID']",
  "message_template": "{}: Authentication error: {} - {} [id: '{}', request-id: '{}']",
  "message_arguments": ["Engine", "UNSUPPORTED_AUTHNCONTEXT", "msg", "175e09d7-79d8-4b60-8c6e-0908ad62619c", "REQUEST_ID"],
  "exception": null, "context": {},
  "statement_id": "2c9d90a817ab0078",
  "caller": {"class": "se.swedenconnect.signservice.engine.DefaultSignServiceEngine", "method": "initAuthentication",
             "file": "DefaultSignServiceEngine.java", "line": 521},
  "thread": {"name": "main", "id": 1},
  "session": {"id": "ab9e8017-31cc-484f-a389-9f6a8e362d9f",
              "key": "[engine:junit-jupiter]/[class:se.swedenconnect.signservice.engine.DefaultSignServiceEngineTest]/[method:testProcessSignRequestInitAuthnFailedUnsupportedAuthnContext()]",
              "scope": "test", "parent_id": "86b95276-cbab-4d1e-a0ca-b593d8f79307",
              "class_session_id": "86b95276-cbab-4d1e-a0ca-b593d8f79307",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "se.swedenconnect.signservice.engine.DefaultSignServiceEngineTest",
           "class_key": "[engine:junit-jupiter]/[class:se.swedenconnect.signservice.engine.DefaultSignServiceEngineTest]",
           "method": "testProcessSignRequestInitAuthnFailedUnsupportedAuthnContext",
           "display_name": "testProcessSignRequestInitAuthnFailedUnsupportedAuthnContext()"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 900.581, "location_id": "24e9e96297075394"}
}
```

Two `seq` numbers later, `harness-logs.jsonl` holds the outcome of the same test. It carries the
**same `session.id`**, which is how application logs are joined with their test:

```json
{ "...": "...", "seq": 49, "stream": "harness", "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO", "logger": "logpath.lifecycle",
  "message": "Test finished: se.swedenconnect.signservice.engine.DefaultSignServiceEngineTest#testProcessSignRequestInitAuthnFailedUnsupportedAuthnContext [testProcessSignRequestInitAuthnFailedUnsupportedAuthnContext()] -> SUCCESSFUL",
  "session": {"id": "ab9e8017-31cc-484f-a389-9f6a8e362d9f", "scope": "test", "phase": "after_each", "...": "..."},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 197.546, "reason": null, "details": {}},
  "ext": {"elapsed_ms": 902.995, "location_id": null} }
```

The whole session in emission order (`seq`, merged from both files):

```
40 harness  test_started    phase before_each
41 harness  phase_started   phase test_body
42 app      DEBUG  Engine: Received request [url: 'null', client-ip: '187.11.12.45']
43 app      DEBUG  A SignServiceContext with ID '…' was created
44 app      DEBUG  Engine: Decoding sign request message ... [id: '…']
45 app      DEBUG  Engine: Successfully decoded incoming sign request message. [id: '…', …]
46 app      DEBUG  Engine: Initializing authentication ... [id: '…', …]
47 app      INFO   Engine: Authentication error: UNSUPPORTED_AUTHNCONTEXT - msg [id: '…', …]
48 harness  phase_started   phase after_each
49 harness  test_finished   SUCCESSFUL
```

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"signservice/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"signservice"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM. `module` is the Maven artifactId whose tests it runs: `signservice-core`, `-authn-saml`, `-protocol-dssext11`, `-signhandler`, `-keycert-base`, `-keycert-simple` or `-engine`. |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC, µs | Wall-clock time of the event. Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | string \| null | signservice module (artifactId) of the emitting code. |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `test-classes`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logger name; `logpath.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`{}: Authentication error: {} - {} [id: '{}', request-id: '{}']`); `null` for console and lifecycle records. When the code passes a ready-made string, the template is that string (section 8). |
| `message_arguments` | String value of each argument, in order; `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | SLF4J MDC of the thread; `{}` when empty. signservice sets none. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code. `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, so it is also stable for statements that log ready-made strings containing data (section 8). |
| `thread` | `{name, id}` of the emitting thread. |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what signservice would log in production; everything caused by
testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was loaded
from** (its class's code source), never from package or logger names: signservice's tests share the
`se.swedenconnect.signservice` packages with the code they test, and test classes such as
`DefaultSignatureHandlerTest` log through SLF4J themselves.

The emitting code is the `caller` frame. If that frame is JDK code, the first frame below it that
was not loaded by the JDK's own class loaders is classified instead (`platform_caller`). Example
from the reference run: the JDK's XML parser prints `[Fatal Error] :1:1: Content is not allowed in
prolog.` on `System.err` when `signservice-commons` parses an invalid document; the line is
attributed to `signservice-commons-2.3.1.jar` (`app_library`), the code that called the parser.

| Code location | `origin.category` | File |
|---|---|---|
| `target/classes` or jar of a signservice module (`se.swedenconnect.signservice` group): the seven modules in scope and the signservice modules they depend on, `signservice-authn-base` and `signservice-audit-base` (in the image: `/opt/logextract/app-modules.txt`) | `app` | **app** |
| Third-party jar on the compile, provided or runtime classpath of at least one of the seven modules (93 entries in `/opt/logextract/app-classpath.txt`: OpenSAML 5, opensaml-security-ext / -addons / -swedish-eid, credentials-support, algorithm-registry, ca-engine, signservice-commons / -xml-commons / -pdf-commons, PDFBox, Santuario, Bouncy Castle, Spring Core / Beans / Context, Jackson, JAXB…) | `app_library` | **app** |
| `target/test-classes` of any module, and anything loaded from a module's `src/test` or `target/test-classes` at run time | `test` | harness |
| Third-party jar found only on test classpaths (JUnit, Mockito, AssertJ, Surefire, Spring Test, `signservice-integration-*` and `print-cert` used by tests, Logback added by the harness…) | `test_library` | harness |
| JDK code with no non-JDK caller | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`se.swedenconnect.signservice.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

Consequences worth knowing:

- A signservice class called **by a test** still logs to `app-logs.jsonl`; that is the point: those
  are the application's logs for that test.
- OpenSAML, credentials-support or ca-engine lines triggered by signservice code are `app_library`
  (in the app file): they run in production too. In the reference run they are 313 of the 1,320
  application records (`algorithm-registry` 146, `ca-engine` 74, `opensaml-saml-impl` 42,
  `credentials-support` 36…).
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the
  `println` call site.
- Console lines written by Logback's console appender are not recorded twice: the logging event
  itself is the record.

## 6. Sessions: grouping and correlation

A **session** is the innermost test-execution node that was running when the record was emitted.
Sessions nest:

```
process     one test JVM (= one Maven module)       key  process:signservice-engine
└── container   top-level test class                key  [engine:junit-jupiter]/[class:se.swedenconnect.signservice.engine.DefaultSignServiceEngineTest]
    ├── container   @Nested class / parameterised template
    │   └── test        one invocation              key  …/[test-template:…]/[test-template-invocation:#1]
    └── test        one test method                 key  …/[method:testProcessSignRequest()]
```

**Process model.** Surefire runs each module's tests in its own JVM (`forkCount=1`,
`reuseForks=true`, upstream's defaults), so a run has one process per module, started one after
another in reactor order: `signservice-core`, `-authn-saml`, `-protocol-dssext11`, `-signhandler`,
`-keycert-base`, `-keycert-simple`, `-engine`. `process.module` is the module's artifactId and the
process session key is `process:<artifactId>`.

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, discovery, shutdown), `container` (class-level), `test` (one test including its `@BeforeEach` / `@AfterEach`). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeAll` / `@AfterAll`. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread while the node was running; `none` at process scope. |

**Session mapping.** signservice's suite is plain JUnit 5 Jupiter: every test class is a
container, every `@Test` method a test. The suite has no `@Nested`, parameterised, dynamic,
disabled or assumption-based tests; the harness handles them (check V7 in [USAGE.md](USAGE.md#7-how-it-works))
but they do not occur. Set-up hooks fall into phases like this:

| `phase` | Emitted… | In signservice |
|---|---|---|
| `before_all` | after a class started, before its first test finished: class initialisation, `@BeforeAll` | OpenSAML initialisation (`OpenSamlTestBase`), key-store loading (signhandler), CA set-up (keycert); 24 application records in the reference run |
| `before_each` | after a test started, before its body: instance creation, `@BeforeEach` | mock set-up in `DefaultSignServiceEngineTest`, `DefaultSamlAuthenticationHandlerTest` |
| `test_body` | inside the test method | 1,296 of the reference run's 1,320 application records |
| `after_each` | after the body: `@AfterEach` | none in the suite |
| `after_all` | after at least one test of the class finished: between tests, `@AfterAll` | CA directory clean-up (keycert/simple) |

Tests of one JVM run **sequentially** (signservice configures no parallel test execution), so
exactly one node is active at a time and every record, whatever its thread, is attached to it. No
test of the suite logs from another thread: every record of the reference run has
`attribution = "test_thread"` (or `none` at process scope) and `thread.name = "main"`.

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
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; abort reason (failed assumption) in `reason` |
| `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception` (e.g. a failing `@BeforeAll`) |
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

A test whose `@BeforeEach` fails has no `phase_started` records: it ends with `test_finished
FAILED` in phase `before_each`.

## 8. Extension fields

The `signservice/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for per-JVM timelines. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

Fields other LogPath extensions have and this one does not: `markers` (no signservice code or
library reached by the tests uses SLF4J markers), `key_values` and `trace` (no SLF4J key-value pairs,
no tracing), `logging_backend` (one backend).

**Why `location_id`.** A few statements log a ready-made string that contains data, so their
`message_template` (and the standard's `statement_id`) changes with what they printed. In the
application stream of the reference run, 1,320 records come from 176 code locations but 185
distinct `statement_id` values: ca-engine's `AbstractExtensionModel#getExtensions` logs the encoded
extension as text (9 templates for one location), and `DssProtocolHandler#decodeRequest` logs a
JAXB error message (2 templates). In the harness stream the test classes log signature values and
signed documents as ready-made strings: 117 statement ids from 68 locations, and between two runs of
the selection the `statement_id` sequence of one test session (`PDFTBSDataProcessorTest#getTBSData`,
which logs a CMS structure containing the signing time) differs while its `location_id` sequence is
identical. Use `location_id` as the event key when the data may differ; use `statement_id` when the
template matters.

## 9. run.json

Written once, after the last JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `1.2.0`; commit from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor, OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `maven_offline`, `root_log_level` (`null` = each module's own level, section 10.2), `slf4j_backend` (`logback-classic 1.5.18 (slf4j-simple excluded)`), `fork_count` (1), `reuse_forks` (true), `test_modules`. |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if any JVM did not reach `plan_finished`. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}` per JVM, in start order. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | The Maven invocation (a run has one): `label` (`selected`, `all`, `unit` or `it`), `test` pattern (`null` for the whole suite) and `maven_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from signservice's own `mvn verify`, and why. Everything below
happens inside the image only; no file of the repository is changed.

1. **Modules in scope.** The seven modules chosen in [MODULES.md](../MODULES.md) (selected:
   `engine`, `protocol/dss-ext11`, `authn/saml`, `signhandler`; optional: `core`, `keycert/base`,
   `keycert/simple`). The tests of `authn/base`, `audit/base`, `audit/actuator`, `keycert/cmc` and
   `config/*` are not run; the code of `authn/base` and `audit/base` is still `app` when the seven
   modules call it (section 5).
2. **Logback instead of slf4j-simple.** Every module logs through SLF4J 2 into slf4j-simple, which
   has no appender API. The harness removes slf4j-simple from the test classpath
   (`-Dmaven.test.dependency.excludes=org.slf4j:slf4j-simple`), adds Logback 1.5.18 and selects it
   with `-Dslf4j.provider=ch.qos.logback.classic.spi.LogbackServiceProvider` (lesson L4: the
   captured backend wins by construction, not by classpath order).
   [docker/logback-extract.xml](docker/logback-extract.xml) reproduces each module's
   `src/test/resources/simplelogger.properties`: it reads that file from the test classpath, so the
   root level is the module's own (`INFO`; `DEBUG` in `keycert/base` and `keycert/simple`), and it
   prints on `System.out` with slf4j-simple's default layout (`[thread] LEVEL logger - message`).
   Every log line of the console therefore looks as upstream. Stack traces are printed by Logback's
   converter instead of `printStackTrace()` (same frames; Logback shortens repeated cause frames to
   `... n common frames omitted`). `-Dslf4j.internal.verbosity=WARN` keeps SLF4J from announcing
   the explicitly chosen provider on the console, a line upstream does not print.
3. **Level of signservice's loggers.** Upstream sets `se.swedenconnect.signservice` to `TRACE` in
   every module. The harness sets it to `LOG_LEVEL`, default `DEBUG` (the LogPath standard's
   default, as in the other harnesses). `LOG_LEVEL=TRACE` gives upstream's level. The difference is
   204 of the 2,125 log lines of the whole suite in upstream's own run (171 of them from
   `AbstractHandlerConfiguration`), and 25 vs 47 application records for `DssProtocolHandlerTest`
   (check V10).
4. **How tests are started.** Classes are compiled and installed (`mvn install -DskipTests`) when
   the image is built; a run executes `mvn -o -pl <modules> surefire:test` (upstream CI runs
   `mvn verify`). JaCoCo's `prepare-agent` goal only runs in a lifecycle build, so with
   `surefire:test` alone no JaCoCo agent is attached; no module sets `<argLine>`, so `-DargLine` carries the
   harness's JVM options. Javadoc and source jars are skipped at build time.
5. **Whole suite = upstream's selection.** With empty `TEST_CLASSES` no `-Dtest` is passed, so
   Surefire runs its default includes exactly as `mvn verify` does. signservice has no `*IT`
   classes and no Failsafe configuration: `TEST_SCOPE=unit` is the same as `all`, and
   `TEST_SCOPE=it` selects nothing (exit 2).
6. **One test JVM per module, one after another.** Upstream's Surefire setup (`forkCount=1`,
   `reuseForks=true`, no parallel execution); nothing is changed.
7. **Runtime.** JDK 17 (Temurin, `maven:3.9.11-eclipse-temurin-17`), the only JDK signservice's CI
   uses and its `java.version`.
8. **JUL not bridged.** As upstream, `java.util.logging` is not routed to SLF4J. No code reached by
   the tests logs through JUL; if some did, its output would appear as `stderr` records (two lines
   per call: JUL's header and message, no `level`). Commons Logging (Spring's `spring-jcl`, Commons
   Logging 1.3 used by PDFBox) already forwards to SLF4J and so to the JSONL files (check V7).
9. **Clean state per run.** The image build ends with a warm-up run (one class per module); its
   output and Surefire reports are deleted, so every container starts from the state of a fresh
   build.

## 11. Known gaps

- **One test reads live network data.**
  `SamlAuthenticationHandlerFactoryTest#testSeveralMetadataProviders` configures an HTTP metadata
  provider for `https://eid.svelegtest.se/metadata/mdx/role/idp.xml` and OpenSAML downloads it.
  The test passes with or without network (the resolver is not fail-fast), but its application
  logs differ: online, OpenSAML logs `New metadata successfully loaded…` (and whatever the remote
  metadata contains); with `docker run --network none`, three `ERROR` / `WARN` records about the
  failed download replace it (check V11). Every other test runs offline unchanged. Use
  `--network none` when runs must not depend on a remote server.
- **Time-dependent message values.** OpenSAML's metadata resolvers log their next refresh time
  (`Next refresh cycle for metadata provider … will occur on '<timestamp>'`), the engine logs
  random context ids (UUIDs), and signature values, signing times and certificates appear in
  DEBUG messages and in the test classes' own logs. The masks of standard §13 (L1 timestamps, L2
  UUIDs) equalise the application stream; signature values in the test logs are not maskable.
  The refresh itself is scheduled hours later and never happens during a run.
- **Concatenated / ready-made messages.** For statements that log a ready-made string,
  `message_template` equals the rendered message and `message_arguments` is `[]`; see section 8 for
  the stable key.
- **Native JVM output.** HotSpot prints `OpenJDK 64-Bit Server VM warning: Sharing is only
  supported for boot loader classes because bootstrap classpath has been appended` once per test
  JVM (when an agent appends to the bootstrap class path, as Mockito's inline mock maker does;
  upstream prints it too). It is written by
  the JVM directly, not through `System.out`, so it is only in `raw/console.log`, not in the JSONL
  files.
- **Test class without tests.** `MetadataProviderConfigurationTest` (authn/saml) has all its tests
  commented out; JUnit reports nothing for it, so naming it in `TEST_CLASSES` gives exit 2.
- **No concurrency in the suite.** No test logs from a background thread, so the `concurrent`
  attribution and the `timestamp_order` warning of the validator never occur in signservice runs;
  they were only seen with the V7 probes.
- **Whole suite run through the harness.** The harness was checked on a fixed selection of 19
  classes from all seven modules (231 of the 468 tests, [scripts/sample-classes.txt](scripts/sample-classes.txt))
  and on the whole `engine` module (44 tests). The whole suite (96 classes, 468 tests) was then run
  five times plus a warm-up with `--network none`, and twice more with `--cpus=1`: every run passes
  the standard's validator, all tests pass, 1,485 application and 2,525 harness records per run
  ([DETERMINISM.md](DETERMINISM.md)).
