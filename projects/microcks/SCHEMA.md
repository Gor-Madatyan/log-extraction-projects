# Log record schema

Every line in `app-logs.jsonl` and `harness-logs.jsonl` is one JSON object following the **LogPath
log-record standard 1.0.0** with the **microcks extension 1.0.0**. Both files use the same schema.

- The standard (`log-record-standard/README.md`, at the root of this repository) is the authoritative
  definition of every field, the session model, the lifecycle events, `statement_id` and `run.json`.
- [schema/log-record.schema.json](schema/log-record.schema.json) is the machine-readable extension
  schema (JSON Schema 2020-12). It `$ref`s the base schema of the standard.
- [EXTENSION.md](EXTENSION.md) lists what microcks adds: origin rules, process model, `ext` fields,
  known gaps.

This page explains the records as microcks writes them, with microcks examples.

## Design goals

1. **Session grouping.** Every record says which test execution it belongs to. A *session* is the
   innermost JUnit node that was running when the record was emitted: a test method (or one
   parameterised invocation), a test class, or the JVM process itself when no test was running.
2. **Correlation between the two files.** `session.id` is the same in both files for the same
   test execution. Joining on it lines up what the application logged with what the test did and
   how it ended (pass, fail, skip, duration, failure stack).
3. **Comparing runs.** `session.key` is the JUnit unique id. It stays the same from one run to
   the next, so the same test can be lined up across runs. `run_id` keeps runs apart.
4. **Log-template mining.** Each log record keeps the raw message pattern (`message_template`), its
   arguments, the exact source location of the statement (`caller`) and a stable statement id
   (`statement_id`), so the event type is known without guesswork.

## Which file a record goes to

`stream` is derived from `origin.category`, which depends on **where the code that issued the log
or print statement lives**. It is read from that class' code source at runtime, not guessed from
the logger name: Microcks test classes share the `io.github.microcks` packages with production code.

| `origin.category` | Code | File |
|---|---|---|
| `app` | Microcks production code: a module's `target/classes`, or a `microcks-*` jar (commons modules) | `app-logs.jsonl` |
| `app_library` | Third-party jar on the module's **runtime** classpath (Spring, MongoDB driver, protoc-jar...) | `app-logs.jsonl` |
| `platform` | JDK code with no non-JDK caller on the stack (for example the JVM warning printed when Mockito attaches its agent) | `harness-logs.jsonl` |
| `test` | Class compiled from `src/test` (`target/test-classes`) | `harness-logs.jsonl` |
| `test_library` | Jar found only on the **test** classpath (JUnit, Spring Test, Mockito, Testcontainers, mongo-java-server, Surefire...) | `harness-logs.jsonl` |
| `harness` | The extractor itself: every lifecycle record | `harness-logs.jsonl` |
| `unknown` | Code that could not be located | `harness-logs.jsonl` |

The runtime/test split comes from `mvn dependency:build-classpath -DincludeScope=runtime`, run once
per module when the image is built. When the statement is inside JDK code, such as a
`java.util.logging` logger of the HTTP client, the first non-JDK caller on the stack is classified
instead (`origin.resolution = platform_caller`): an HTTP call made by application code lands in
`app-logs`, one made by a test in `harness-logs`. Details in [EXTENSION.md](EXTENSION.md).

## Example

One application record, as written (one line in the file):

```json
{
  "schema_version": "1.0.0", "schema_extension": "microcks/1.0.0",
  "record_id": "0c21e897-d4c4-4a02-9275-caa44fedec7a:679",
  "run_id": "eea645fe-8815-4522-94dc-ad869720035b", "project": "microcks",
  "process": {"id": "0c21e897-d4c4-4a02-9275-caa44fedec7a", "pid": 235, "module": "microcks-app",
              "started_at": "2026-11-27T12:40:17.953071Z"},
  "seq": 679, "timestamp": "2026-11-27T12:40:27.241572Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "microcks-app", "artifact": "classes", "resolution": "code_source"},
  "level": "DEBUG", "logger": "io.github.microcks.util.ReferenceResolver",
  "message": "Downloading a reference file at https://raw.githubusercontent.com/…/common.proto",
  "message_template": "Downloading a reference file at {}",
  "message_arguments": ["https://raw.githubusercontent.com/…/common.proto"],
  "exception": null, "context": {},
  "statement_id": "d301af079ce6d615",
  "caller": {"class": "io.github.microcks.util.ReferenceResolver", "method": "getReferenceContent",
             "file": "ReferenceResolver.java", "line": 139},
  "thread": {"name": "main", "id": 3},
  "session": {"id": "04ab4c89-dfb9-4e44-b438-eb94f1895b87",
              "key": "[engine:junit-jupiter]/[class:io.github.microcks.util.grpc.ProtobufImporterTest]/[method:testProtobufWithEnumDependenciesImport()]",
              "scope": "test", "parent_id": "2a2ca34b-66cd-46c4-b19f-a6fc5fb5d7a2",
              "class_session_id": "2a2ca34b-66cd-46c4-b19f-a6fc5fb5d7a2",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "io.github.microcks.util.grpc.ProtobufImporterTest",
           "class_key": "[engine:junit-jupiter]/[class:io.github.microcks.util.grpc.ProtobufImporterTest]",
           "method": "testProtobufWithEnumDependenciesImport",
           "display_name": "testProtobufWithEnumDependenciesImport()"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 9288.501, "trace": null, "key_values": {}, "markers": []}
}
```

The harness records of that test carry the same `session.id`, with `record_type = "lifecycle"`:
`test_started`, `phase_started` (`details.phase = "test_body"`), `phase_started` (`after_each`) and
`test_finished` with `lifecycle.status` and `lifecycle.duration_ms`.

## Fields

Every field is present on every record; a value that does not apply is `null`, an empty map `{}`,
an empty list `[]`. Short reference (the standard has the full definitions):

| Field | Content in microcks |
|---|---|
| `schema_version`, `schema_extension` | `"1.0.0"`, `"microcks/1.0.0"` |
| `record_id` | `<process.id>:<seq>`, unique across runs |
| `run_id`, `project` | One container run (`RUN_ID`); always `"microcks"` |
| `process` | `{id, pid, module, started_at}` of the Surefire test JVM. `module` is the Maven artifactId: `microcks-util`, `microcks-model`, `microcks-el`, `microcks-app` |
| `seq` | 1, 2, 3… per process, shared by both files. Total order of a run: `(process.started_at, seq)` |
| `timestamp` | Emission time, UTC, microseconds. Informative only; order by `seq` |
| `stream`, `record_type`, `origin` | See above. `record_type`: `log` (Logback; JUL, JCL and JBoss logging are bridged), `stdout`, `stderr`, `lifecycle` |
| `level` | `TRACE`..`ERROR` for log records; `null` for console lines; lifecycle `INFO` / `WARN` (skipped, aborted) / `ERROR` (failed) |
| `logger` | Logger name; `logpath.lifecycle` for lifecycle records; `null` for console lines |
| `message` | Formatted message, untruncated |
| `message_template`, `message_arguments` | Logback raw pattern and `String.valueOf` of each argument. `[]` when there is none; both `null` for console and lifecycle records |
| `exception` | `{class, message, stack_trace, frames_omitted}`: the logged throwable, or the failure on `test_finished` / `container_finished`. `stack_trace` is `printStackTrace()`-style text with causes; `MAX_STACK_DEPTH` (default 0 = no limit) cuts it |
| `context` | Full MDC map, `{}` when empty |
| `statement_id` | First 16 hex chars of SHA-1 of `<caller.class>#<caller.method>:<caller.line>|<message_template>`. The event key for sequence models |
| `caller` | `{class, method, file, line}` of the log or print statement: the first stack frame outside the logging and console plumbing |
| `thread` | `{name, id}` |
| `session`, `test` | See below |
| `lifecycle` | `{event, status, duration_ms, reason, details}` for lifecycle records |
| `ext` | `{elapsed_ms, trace, key_values, markers}`: time since `process.started_at`; OpenTelemetry / Micrometer ids from the MDC; SLF4J 2 key/value pairs; SLF4J markers |

### `session` and `test`: grouping and correlation

| Field | Description |
|---|---|
| `session.id` | Random id of this execution of the node, unique within the run. **Group by it to rebuild sessions; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable JUnit unique id, e.g. `[engine:junit-jupiter]/[class:io.github.microcks.util.URIBuilderTest]/[method:testBuildURIFromPattern()]`; `process:<module>` at process scope. **Use it to align sessions across runs.** |
| `session.scope` | `test`, `container` (class, nested class, parameterised template) or `process`. |
| `session.parent_id` | Session id of the enclosing node; a top-level class points to the process session. |
| `session.class_session_id` | Session id of the outermost test class. Use it for class-level grouping, which includes the class's `@BeforeAll` / `@AfterAll` output. |
| `session.phase` | Where in the JUnit lifecycle the record was emitted (table below). |
| `session.attribution` | `test_thread`: emitted on the thread running the node. `concurrent`: emitted on another thread (async executor, embedded server, Mongo driver monitor, Testcontainers log consumer) while the node was active. `none`: process scope. |
| `test` | `{engine, class, class_key, method, display_name}` of the node; `class` / `class_key` name the outermost test class. `null` at process scope. |

| `phase` | Emitted... |
|---|---|
| `before_all` | after the class container started and before its first child finished: class init, `@BeforeAll`, static Testcontainers start-up |
| `before_each` | after a test started and before its method body: instance creation, Spring context load or injection, `@BeforeEach` |
| `test_body` | inside the test method body |
| `after_each` | after the method body returned and before the test is reported finished: `@AfterEach`, `@DirtiesContext` teardown |
| `after_all` | after at least one child of the class finished: between tests and in `@AfterAll` |
| `null` | process scope: JVM start-up, test-plan discovery, shutdown hooks such as Spring context close at JVM exit |

The `before_each → test_body → after_each` boundaries come from a global Jupiter extension
(`BeforeTestExecutionCallback` / `AfterTestExecutionCallback`) that runs right around the test
method invocation and writes a `phase_started` record at each transition.

**How records are tied to sessions.** Microcks runs tests sequentially (no JUnit parallel
execution), so at any instant at most one node is active per JVM. Every record, whatever thread
emits it, is attached to the node active at emission time, and `attribution` tells you whether it
came from the test thread. A background thread that keeps running after its test ends (for example
a Mongo driver heartbeat) is attributed to whichever test is active when it logs. Filter on
`attribution = "test_thread"` when you need strict causality.

### `lifecycle`: test-execution events (harness file only)

| `event` | Session scope | `status` | `details` |
|---|---|---|---|
| `process_started` | process (always `seq` 1) | – | `runtime_version`, `runtime_vendor`, `os`, `log_level` |
| `plan_started` | process | – | `tests_found` |
| `container_started` / `container_finished` | container | `SUCCESSFUL`, `FAILED`, `ABORTED` on finish | – |
| `test_started` / `test_finished` | test | `SUCCESSFUL`, `FAILED`, `ABORTED` on finish | – |
| `phase_started` | test | – | `phase`: `test_body` or `after_each` |
| `skipped` | own session of the skipped node | `SKIPPED` | – (`reason` holds the skip reason) |
| `reporting_entry` | the publishing node | – | the entry's key/value pairs |
| `plan_finished` | process (once per JVM) | `FAILED` if a test or container failed | `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

`duration_ms` is set on the `*_finished` events. On failure, the assertion or exception is in the
record's top-level `exception`; for `ABORTED`, `reason` holds the failed assumption's message.

## Typical queries

```bash
# All application logs of one test, in emission order
jq -c 'select(.test.method=="testSimpleOpenAPIImportYAML")' app-logs.jsonl

# Outcome of every test session
jq -c 'select(.lifecycle.event=="test_finished") | {id:.session.id, key:.session.key, status:.lifecycle.status}' harness-logs.jsonl

# statement_id sequence of every test session (log-key sequences for sequence models)
jq -r 'select(.session.scope=="test") | [.session.id, .statement_id] | @tsv' app-logs.jsonl

# Application log sessions of failed tests only
jq -r 'select(.lifecycle.event=="test_finished" and .lifecycle.status=="FAILED") | .session.id' harness-logs.jsonl > failed.txt
jq -c --rawfile ids failed.txt 'select(.session.id as $s | $ids | contains($s))' app-logs.jsonl
```

To get a total order across both files, merge them and sort by `process.started_at`, then `seq`.
Processes run one after another and `seq` is shared by both files within a process.

## Changes from the pre-standard format (schema `1.0`)

Output written before the move to the standard (for example the reference runs of
[DETERMINISM.md](DETERMINISM.md)) used the harness's own schema `1.0`. Its main differences:
`jvm.fork_id` → `process.id`; `source` → `caller`; `throwable` (structured frames) →
`exception.stack_trace` (text); `arguments` → `message_arguments`; `mdc` → `context`;
`trace` / `key_values` / `markers` / `elapsed_ms` → `ext.*`; `session.type` → `session.scope`
(`fork` → `process`); phases `class_setup` / `test` / `class_teardown` / `fork` → `before_all` /
`test_body` / `after_all` / `null`; origin categories `application` / `library` / `jdk` /
`test_class` → `app` / `app_library` / `platform` / `test`; console lines had `INFO` / `WARN` and
`STDOUT` / `STDERR`; `jdk` records went to `app-logs.jsonl`; `run-info.json` → `run.json`.
`log-record-standard/MIGRATION.md` has the full mapping, and
`log-record-standard/tools/migrate_legacy.py microcks IN_DIR OUT_DIR` converts old output.
