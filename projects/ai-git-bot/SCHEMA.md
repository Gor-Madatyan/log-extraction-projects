# ai-git-bot log record schema

Every line of `app-logs.jsonl` and `harness-logs.jsonl` is one JSON object. Both files use the
**same schema**: the **LogPath log-record standard 1.0.0** (shared by every LogPath project), plus
the **ai-git-bot extension 1.0.0** described here.

| Source | Role |
|---|---|
| `log-record-standard/README.md` (at the root of this repository) | Authoritative definition of the base record, sessions, lifecycle events, `statement_id`, `run.json` and invariants. |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable ai-git-bot schema (JSON Schema 2020-12). It `$ref`s the base schema `https://logpath.local/schemas/log-record/1.0.0/base.schema.json`. |
| This page | The records as ai-git-bot writes them, and everything the extension decides on top of the standard (the standard's §12 "extension document"). |

How to produce the files: [USAGE.md](USAGE.md).

Contents:
[1 Design goals](#1-design-goals) ·
[2 Files](#2-files) ·
[3 Example](#3-example) ·
[4 Fields](#4-fields) ·
[5 Which file a record goes to](#5-which-file-a-record-goes-to) ·
[6 Sessions: grouping and correlation](#6-sessions-grouping-and-correlation) ·
[7 Lifecycle events](#7-lifecycle-events) ·
[8 Extension fields](#8-extension-fields) ·
[9 run.json](#9-runjson) ·
[10 Decisions within the standard](#10-decisions-within-the-standard) ·
[11 Known gaps](#11-known-gaps)

## 1. Design goals

1. **Sessions.** Every record names the test-execution node that was running when it was emitted
   (`session`): one test method or parameterised invocation, a test class (including its Spring
   context start-up), or the JVM itself outside any test. Grouping by `session.id` rebuilds per-test batches of log lines.
2. **Correlating application logs with test executions.** The same `session.id` appears in both
   files. `harness-logs.jsonl` holds the test's start, phase changes, end, status, duration and
   failure; `app-logs.jsonl` holds what ai-git-bot logged meanwhile. A join on `session.id` (test
   level) or `session.class_session_id` (class level) attaches the test outcome to every
   application line.
3. **Comparing runs.** `session.key` is the JUnit unique id, identical from run to run, and
   `statement_id` identifies the log statement in the source code. Runs are kept apart by `run_id`.
4. **Log parsing ground truth.** Each log record keeps the raw template (`message_template`), its
   arguments, and the exact source location (`caller`), so the event type is known without
   template mining.
5. **Mixable with other projects.** Field names, meanings and file layout are those of the shared
   standard; only `ext` is project-specific.

## 2. Files

```
OUTPUT_DIR/
├── app-logs.jsonl       log / console records of ai-git-bot code and its runtime libraries
├── harness-logs.jsonl   records of test classes, test tooling, the JDK alone, and lifecycle events
├── run.json             run manifest (§9), written last
└── raw/                 console.log (container output) and surefire-reports/
```

UTF-8, one JSON object per line, no blank lines. Every field is present on every record: a value
that does not apply is `null`, an empty map `{}`. Lines are in emission order. The two files share
one `seq` counter per process, so merging them and sorting by `(process.started_at, seq)` gives the
exact global order. Never order by `timestamp`.

## 3. Example

One application record (pretty-printed here; one line in the file):

```json
{
  "schema_version": "1.0.0", "schema_extension": "ai-git-bot/1.0.0",
  "record_id": "5faeb2ed-671e-4484-99b1-d0fc77162407:142",
  "run_id": "2ace383a-12f1-41b1-8b26-45b62ac5b164", "project": "ai-git-bot",
  "process": {"id": "5faeb2ed-671e-4484-99b1-d0fc77162407", "pid": 85, "module": "ai-git-bot",
              "started_at": "2026-11-27T12:59:13.398783Z"},
  "seq": 142, "timestamp": "2026-11-27T12:59:20.631581Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "ai-git-bot", "artifact": "classes", "resolution": "code_source"},
  "level": "ERROR", "logger": "org.remus.giteabot.admin.GitIntegrationController",
  "message": "Failed to configure SSH for Git Integration 2",
  "message_template": "Failed to configure SSH for Git Integration {}",
  "message_arguments": ["2"],
  "exception": null, "context": {},
  "statement_id": "a011366e6b9a716a",
  "caller": {"class": "org.remus.giteabot.admin.GitIntegrationController", "method": "confirmSshSetup",
             "file": "GitIntegrationController.java", "line": 111},
  "thread": {"name": "main", "id": 1},
  "session": {"id": "3eeae50f-6b3d-4034-b24f-32d034cf7054",
              "key": "[engine:junit-jupiter]/[class:org.remus.giteabot.admin.ManagedSshPersistenceTest]/[method:registrationMarkerIsCommittedBeforeRequestAndSurvivesLostResponse(org.springframework.boot.test.system.CapturedOutput)]",
              "scope": "test", "parent_id": "57a2f098-cf95-467a-98df-2bb2ee845f3e",
              "class_session_id": "57a2f098-cf95-467a-98df-2bb2ee845f3e",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "org.remus.giteabot.admin.ManagedSshPersistenceTest",
           "class_key": "[engine:junit-jupiter]/[class:org.remus.giteabot.admin.ManagedSshPersistenceTest]",
           "method": "registrationMarkerIsCommittedBeforeRequestAndSurvivesLostResponse",
           "display_name": "registrationMarkerIsCommittedBeforeRequestAndSurvivesLostResponse(CapturedOutput)"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 7232.798, "trace": null, "key_values": {}, "markers": []}
}
```

The harness records of the same test have the same `session.id`, `record_type = "lifecycle"`, and
come in this order, with the application records at the `seq` positions in between (the ERROR is
expected here: the test provokes a failed SSH set-up and passes):

```
seq  file                 record                                         session.phase  lifecycle.status
140  harness-logs.jsonl   lifecycle test_started                         before_each
141  harness-logs.jsonl   lifecycle phase_started (details.phase=test_body) test_body
142  app-logs.jsonl       log  GitIntegrationController  ERROR  (above)  test_body
143  harness-logs.jsonl   lifecycle phase_started (details.phase=after_each) after_each
144  harness-logs.jsonl   lifecycle test_finished                        after_each     SUCCESSFUL
```

## 4. Fields

| Field | Type | Content in ai-git-bot |
|---|---|---|
| `schema_version` | string | `"1.0.0"` (base standard) |
| `schema_extension` | string | `"ai-git-bot/1.0.0"` |
| `record_id` | string | `<process.id>:<seq>`, globally unique |
| `run_id` | string | One container run; `RUN_ID` or a random UUID |
| `project` | string | Always `"ai-git-bot"` |
| `process` | object | `{id, pid, module, started_at}` of the Surefire test JVM. `id` random UUID, `module` always `"ai-git-bot"` |
| `seq` | integer | 1, 2, 3… within the process, without gaps, shared by both files |
| `timestamp` | string | Emission time, RFC 3339 UTC, microseconds. Informative only |
| `stream` | `app` \| `harness` | The file the record is in (§5) |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | Logback event (JUL, JCL and JBoss logging are bridged), one console line, or a harness event |
| `origin` | object | `{category, module, artifact, resolution}`: whose code produced the record and how that was decided (§5) |
| `level` | string \| null | `TRACE` … `ERROR` for log records; `null` for console lines; lifecycle `INFO`, `WARN` (skipped / aborted), `ERROR` (failed) |
| `logger` | string \| null | Logger name (Lombok `@Slf4j` loggers are named after their class); `logpath.lifecycle` for lifecycle records; `null` for console lines |
| `message` | string | Rendered message, placeholders substituted, stack trace excluded, never truncated |
| `message_template` | string \| null | The message as written in the code, e.g. `Webhook received for {} PR #{}`. `null` for console and lifecycle records |
| `message_arguments` | string[] \| null | `String.valueOf` of each argument; `[]` when there is none; `null` iff the template is `null` |
| `exception` | object \| null | `{class, message, stack_trace, frames_omitted}`: the logged throwable, or the failure on `test_finished` / `container_finished`. `stack_trace` is `printStackTrace()` text with causes |
| `context` | object | The MDC map; `{}` when empty (ai-git-bot sets no MDC keys itself) |
| `statement_id` | string \| null | First 16 hex chars of SHA-1 of `<caller.class>#<caller.method>:<caller.line>\|<message_template>`. The log key for sequence models. `null` iff `caller` is `null` |
| `caller` | object \| null | `{class, method, file, line}` of the log or print statement. `null` for lifecycle records |
| `thread` | object | `{name, id}` of the emitting thread |
| `session` | object | `{id, key, scope, parent_id, class_session_id, phase, attribution}` (§6) |
| `test` | object \| null | `{engine, class, class_key, method, display_name}` of the session's node; `class` is the outermost test class. `null` at process scope |
| `lifecycle` | object \| null | `{event, status, duration_ms, reason, details}` (§7); non-null iff `record_type = lifecycle` |
| `ext` | object | `{elapsed_ms, trace, key_values, markers}` (§8) |

## 5. Which file a record goes to

`stream` follows from `origin.category`, which is decided from **where the emitting class was
loaded from** (its code source), never from the package or logger name: ai-git-bot's test classes
live in the same `org.remus.giteabot` packages as its production code.

| `origin.category` | Code location in ai-git-bot | `origin.artifact` | File |
|---|---|---|---|
| `app` | `target/classes` (compiled `src/main`) | `classes` | `app-logs.jsonl` |
| `app_library` | A jar on the **runtime** classpath: Spring Framework / Boot / Security / Data, Hibernate, H2, Flyway, Tomcat, Thymeleaf, HttpClient 5, MCP SDK, Micrometer… | jar name | `app-logs.jsonl` |
| `test` | `target/test-classes` (compiled `src/test`) | `test-classes` | `harness-logs.jsonl` |
| `test_library` | A jar found **only** on the test classpath: JUnit, Surefire, Mockito, AssertJ, Spring Test / Boot Test, MockMvc, ArchUnit, JsonPath, Byte Buddy agent… | jar name | `harness-logs.jsonl` |
| `platform` | JDK code with no non-JDK caller on the stack (e.g. the JVM warning printed when Mockito attaches its agent) | `null` | `harness-logs.jsonl` |
| `harness` | The extractor (`logextract.jar`) and every lifecycle record | `logextract.jar` | `harness-logs.jsonl` |
| `unknown` | Code without a code source whose logger name cannot be resolved either | `null` | `harness-logs.jsonl` |

- **Runtime vs test-only libraries.** The image runs `mvn dependency:build-classpath
  -DincludeScope=runtime` once at build time. A jar on that list is `app_library`, any other jar
  `test_library`. H2 is a runtime dependency of ai-git-bot (it is the default database outside the
  `docker` profile), so H2 and Hibernate output go to `app-logs.jsonl`, as they would in a
  deployment that uses them.
- **Platform callers** (`origin.resolution = platform_caller`). When the statement is inside JDK
  code (a `java.util.logging` logger, `Thread.dispatchUncaughtException`, the JDK `HttpServer`),
  the first non-JDK frame on the stack is classified instead. An HTTP call made by ai-git-bot code
  therefore lands in `app-logs.jsonl`, one made by a test stub in `harness-logs.jsonl`.
- **Logger-name fallback** (`origin.resolution = logger_name`), only when the emitting class has no
  code source (generated proxies): the logger name is loaded as a class and classified; otherwise
  `org.remus.giteabot.*` → `app`, known test-tool prefixes (`org.junit.`, `org.mockito.`,
  `org.springframework.test.`, `com.tngtech.archunit.`…) → `test_library`, anything else →
  `app_library`.
- **Spring application start-up** (banner, `Starting … using Java`, Hibernate / Tomcat / Security
  initialisation, H2 / Flyway / Hikari) is emitted by runtime libraries, so it is in
  `app-logs.jsonl`, attributed to the test class or test that caused the context to load. Spring
  Boot names its start-up logger after the "main class", which in a test is the test class: such a
  record has e.g. `logger = "org.remus.giteabot.integration.WebhookIntegrationTest"` but
  `origin.category = "app_library"` (`spring-boot-4.0.9.jar`). The category, not the logger name,
  is what counts.

## 6. Sessions: grouping and correlation

A session is the innermost JUnit node active when the record was emitted. Sessions nest:

```
process     session.id = process.id      key process:ai-git-bot
└── container  test class                key [engine:junit-jupiter]/[class:org.remus.giteabot.admin.BotWebhookServiceTest]
    ├── container  @Nested class / @ParameterizedTest template
    │   └── test   one invocation        key …/[test-template:parse(String)]/[test-template-invocation:#1]
    └── test   one @Test method          key …/[method:handlesPush()]
```

| `session` field | Purpose |
|---|---|
| `id` | Random id of **this execution** of the node, unique in the run. **Group by it to rebuild sessions; join the two files on it.** Equals `process.id` at process scope. |
| `key` | Stable JUnit unique id; `process:ai-git-bot` at process scope. **Align runs on it.** |
| `scope` | `process` (JVM start-up, discovery, shutdown hooks), `container` (class, nested class, parameterised template) or `test` (one test including its `@BeforeEach` / `@AfterEach`). |
| `parent_id` | Session id of the enclosing node; a top-level class points to the process session; `null` at process scope. |
| `class_session_id` | Session id of the outermost test class. Group by it for class-level sessions, which include Spring context start-up and `@BeforeAll` / `@AfterAll`. `null` at process scope. |
| `phase` | Where in the node's lifecycle the record was emitted (table below). `null` at process scope. |
| `attribution` | `test_thread`: emitted on the thread running the node. `concurrent`: emitted on another thread (Tomcat request threads of a `RANDOM_PORT` test, `@Async` executors, HTTP stub servers) while the node was active. `none`: process scope. |

| `phase` | Emitted… |
|---|---|
| `before_all` | after the class started and before its first test finished: class init, `@BeforeAll`, **Spring test-context load** (Spring Framework 7 loads it in `beforeAll`) |
| `before_each` | after a test started and before its body: instance creation, dependency injection, `@BeforeEach`, `@MockitoBean` reset |
| `test_body` | inside the test method |
| `after_each` | after the method returned, before the test is reported finished: `@AfterEach`, `@DirtiesContext` teardown |
| `after_all` | after at least one test of the class finished: between tests and in `@AfterAll` |

**Attribution rule.** ai-git-bot runs its tests sequentially in one JVM (no JUnit parallel
execution), so at most one node is active at a time and every record is attached to it, whatever
its thread. A background thread that outlives its test is attributed to whatever is active when it
logs; filter on `attribution = "test_thread"` for strict causality.

**Spring test-context caching.** Spring caches application contexts between test classes with the
same configuration. The context start-up logs therefore appear only in the **first** class that
needs that context, in its class session (`scope = container`, `phase = before_all`); later classes
reuse it silently. To keep start-up logs with a class, group by `session.class_session_id`.
Cached contexts are closed by a JVM shutdown hook, so their shutdown logs are at **process scope**
after `plan_finished`. Running a class alone (`TEST_CLASSES`) always includes its start-up.

**Joining logs with outcomes.** Application records do not carry the test result, which is only
known when the test ends. Take the `test_finished` records from `harness-logs.jsonl` and join their
`lifecycle.status` onto `app-logs.jsonl` by `session.id` (test level) or `session.class_session_id`
(class level). Examples in [USAGE.md](USAGE.md#6-reading-the-logs).

## 7. Lifecycle events

Written by the harness into `harness-logs.jsonl` with `record_type = "lifecycle"`,
`logger = "logpath.lifecycle"`, `origin.category = "harness"`. Each carries the session of the
node it describes.

| `event` | Session scope | `status` | `details` |
|---|---|---|---|
| `process_started` | process (always `seq` 1) | – | `runtime_version`, `runtime_vendor`, `os`, `log_level` |
| `plan_started` | process | – | `tests_found` |
| `container_started` / `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` on finish | – |
| `test_started` / `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` on finish | – |
| `phase_started` | test | – | `phase`: `test_body` or `after_each` |
| `skipped` | own session of the skipped node | `SKIPPED` | – (`reason` holds the skip reason) |
| `reporting_entry` | the publishing node | – | the entry's key / values |
| `plan_finished` | process, once | `FAILED` if a test or container failed, else `SUCCESSFUL` | `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

`duration_ms` is set on `*_finished` and `plan_finished`. A failed test's assertion error or
exception is in the record's top-level `exception`; for `ABORTED` (failed assumption, e.g.
`python3 is not installed`), `reason` holds the message.

## 8. Extension fields

The only project-specific data, under `ext`. All four keys are always present.

| Field | Type | Purpose |
|---|---|---|
| `ext.elapsed_ms` | number | Milliseconds between `process.started_at` and `timestamp`, microsecond precision. |
| `ext.trace` | `{trace_id, span_id}` \| null | Micrometer / OpenTelemetry ids read from the MDC keys `traceId` / `trace_id` and `spanId` / `span_id`. ai-git-bot has no tracing bridge today, so it is `null`; the field is kept so datasets align with other Spring projects. |
| `ext.key_values` | object | SLF4J 2 fluent-API key / value pairs (`log.atInfo().addKeyValue(...)`), values as strings; `{}` when none. |
| `ext.markers` | string[] | SLF4J marker names; `[]` when none. |

The extension also fixes `project = "ai-git-bot"`, `schema_extension = "ai-git-bot/1.0.0"` and
`process.module = "ai-git-bot"` (schema `const`s).

## 9. run.json

Written once after the test JVM ends (schema: `log-record-standard/schema/run-manifest.schema.json`).

| Field | Content |
|---|---|
| `schema_version`, `schema_extension`, `run_id`, `project` | Same as the records |
| `run_label` | `RUN_LABEL` |
| `project_version` | `<version>` of `pom.xml` (e.g. `1.32.0`) |
| `git_commit` | `GIT_COMMIT` build argument (`.git` is not in the build context), else `null` |
| `harness` | `{name: "logextract", version: "1.0.0"}` |
| `selection` | `{mode: suite \| explicit, scope, requested[], resolved[]}`. `resolved` = outermost test classes that actually ran |
| `environment` | `{runtime: "java", runtime_version, runtime_vendor, os, arch}` |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, and ai-git-bot specifics: `runtime_opts`, `maven_offline`, `harness_log_level`, `root_log_level` |
| `started_at`, `finished_at` | Run boundaries |
| `complete` | `true` when the JVM reached `plan_finished`, every line parsed and Maven returned 0. **Discard incomplete runs.** |
| `exit_code` | 0 / 1 / 2 / 3 (see [USAGE.md](USAGE.md#4-exit-codes)) |
| `processes[]` | `{id, pid, module, started_at, records}` |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |
| `ext.phases[]` | The Surefire invocation: `{label, test, maven_exit_code}`. `label` is `selected`, `all`, `unit` or `it`; `test` the `-Dtest` value |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no executed class; non-empty means exit code 2 |

## 10. Decisions within the standard

- **Process model.** One Maven module, one Surefire fork (`forkCount=1`, `reuseForks=true`, the
  defaults): a run has exactly **one process**, `process.module = "ai-git-bot"`,
  `session.key = "process:ai-git-bot"` at process scope. `process.started_at` is when the
  extractor initialised in the JVM (first log event or test-plan start).
- **`message_template`** is Logback's raw message (`ILoggingEvent.getMessage()`), and
  `message_arguments` the `String.valueOf` of `getArgumentArray()`. Messages from bridged frameworks
  (JUL, JCL, JBoss logging used by Hibernate) arrive pre-formatted: the template is the final string.
- **`caller`** is the first stack frame outside the logging plumbing (Logback, SLF4J, JUL, JCL,
  Spring / JBoss logging adapters). For console lines, the first frame outside `java.io` /
  `PrintStream` plumbing and `Throwable.printStackTrace`.
- **Levels.** `org.remus.giteabot` at `LOG_LEVEL` (default `DEBUG`, as `application.properties`
  sets it in production), everything else at the root level (default `INFO`) with Spring Boot's
  default overrides. Records below those levels are not produced at all.
- **Logback configuration.** The extractor's Logback file is Spring Boot's default configuration
  (`defaults.xml` + console appender) plus the JSONL appender. The console appender is kept because
  several tests (`BotServiceTest`, `ConfigImportRunnerTest`, `AiUsagePropertiesTest`…) use
  `OutputCaptureExtension` and assert on what is logged to the console. Console lines written by
  Logback are not recorded a second time as `stdout` records: a console line issued from inside
  Logback / SLF4J is ignored. Spring Boot's `OutputCapture` wrapper is skipped when looking for the
  code that printed a line.
- **Phases.** A Jupiter extension auto-detected through
  `junit.jupiter.extensions.autodetection.enabled=true` writes `phase_started` from
  `BeforeTestExecutionCallback` (→ `test_body`) and `AfterTestExecutionCallback` (→ `after_each`).
  A test whose `@BeforeEach` fails never reaches `test_body`. `@TestFactory` dynamic tests get no
  such callbacks: they start in `test_body`, with `phase_started` right after `test_started`.
- **Skipped nodes** (`@Disabled`, `@EnabledIfEnvironmentVariable` not met, a failed assumption in
  a container) get their own session holding only the `skipped` record. The tests of a skipped class
  are not reported individually by JUnit.

## 11. Known gaps

- **Native JVM output** written directly to file descriptors 1 / 2 (HotSpot warnings, crash
  reports) bypasses `System.out` / `System.err` and is only in `raw/console.log`.
- **Before initialisation.** Console output written before the extractor initialises in the JVM
  (Surefire's own start-up) is not captured.
- **Outside the test JVM.** Maven's and Surefire's own output, and the output of child processes
  the tests start (git, ssh, python3, ctags) are not records. A child process's output is captured
  only when ai-git-bot or the test reads it and then logs or prints it.
- **Logback-internal status** messages are silenced.
- **Mocked or replaced loggers.** Code that logs through a mocked logger produces no record.
- **Concurrency.** Records from background threads are attached to the node active when they log
  (`attribution = concurrent`), which may be a later test than the one that caused them. ai-git-bot
  processes webhooks on `@Async` executor threads (`task-N`): when that work outlives the last test,
  its records are at **process scope** (seen in the sample run: `WebhookIntegrationTest`'s review
  workflow finishing after the class ended).
- **Timestamps** are taken before a record acquires its `seq`, so with concurrent threads
  `timestamp` can go backwards in `seq` order (validator warning `timestamp_order`). Order by `seq`.
- **Environment-dependent tests.** Tests that need an external Gitea (`GiteaSshEndToEndTest`,
  `GITEA_E2E_URL` / `GITEA_E2E_TOKEN`), a real PostgreSQL (`TEST_POSTGRES_URL`), or the execute-code
  sandbox pool are skipped / aborted in the image, exactly as in the project's own CI; their skip
  is still recorded.
