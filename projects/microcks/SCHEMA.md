# Log record schema

Every line in `app-logs.jsonl` and `harness-logs.jsonl` is one JSON object. Both files use the same
schema. The machine-readable definition (JSON Schema 2020-12) is
[schema/log-record.schema.json](schema/log-record.schema.json). This page explains it.

Schema version: **1.0** (`schema_version`).

## Design goals

1. **Session grouping.** Every record says which test execution it belongs to. A *session* is the
   innermost JUnit node that was running when the record was emitted: a test method (or one
   parameterized invocation), a test class, or the JVM fork itself when no test was running.
2. **Correlation between the two files.** `session.id` is the same in both files for the same
   test execution. Joining on it lines up what the application logged with what the test did and
   how it ended (pass, fail, skip, duration, failure stack).
3. **Comparing runs.** `session.key` is the JUnit unique id. It stays the same from one run to
   the next, so the same test can be lined up across runs. `run_id` keeps runs apart.
4. **Log-template mining.** Each log record keeps the raw message pattern (`message_template`),
   its arguments, and the exact source location (`source.class/method/file/line`) of the log
   statement. The template and location together identify the event type without guesswork.

## Which file a record goes to

`stream` is derived from `origin.category`. The category depends on **where the code that issued
the log or print statement lives**. It is read from that class' code source at runtime, not
guessed from the logger name.

| `origin.category` | Meaning | File |
|---|---|---|
| `application` | Microcks production code: a module's `target/classes`, or a `microcks-*` jar (commons modules) | `app-logs.jsonl` |
| `library` | Third-party jar on the module's **runtime** classpath (Spring, MongoDB driver, protoc-jar...) | `app-logs.jsonl` |
| `jdk` | JDK code with no non-JDK caller on the stack (for example JVM warnings printed from an attach thread) | `app-logs.jsonl` |
| `test_class` | Class compiled from `src/test` (`target/test-classes`) | `harness-logs.jsonl` |
| `test_library` | Jar found only on the **test** classpath (JUnit, Spring Test, Mockito, Testcontainers, mongo-java-server, Surefire...) | `harness-logs.jsonl` |
| `harness` | Lifecycle records written by the extraction listener | `harness-logs.jsonl` |

The runtime/test split comes from `mvn dependency:build-classpath -DincludeScope=runtime`. It runs
once per module when the image is built.

Notes:

- When the log statement is inside a JDK class, such as a `java.util.logging` logger in the HTTP
  client, the first non-JDK caller on the stack is classified instead, and
  `origin.resolution = "jdk_caller"`. So an HTTP call made by application code lands in
  `app-logs`, and one made by a test lands in `harness-logs`.
- Test classes share Java packages with application classes (`io.github.microcks.*`), so the
  logger name alone cannot tell them apart. The code source can.
- The in-memory MongoDB (`mongo-java-server`) used by repository tests is a test-scoped dependency.
  Its logs go to `harness-logs`. The MongoDB driver is a runtime dependency, so its logs go to
  `app-logs`.

## Fields

### Envelope

| Field | Type | Description |
|---|---|---|
| `schema_version` | `"1.0"` | Schema version. |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | `log`: logging framework (SLF4J/Logback, JUL, JCL bridged). `stdout`/`stderr`: one line written to `System.out`/`System.err`. `lifecycle`: test-execution event written by the harness. |
| `stream` | `app` \| `harness` | Target file (see above). |
| `run_id` | string | One container execution. Shared by all forks and both files. |
| `run_label` | string \| null | Free-form label (`RUN_LABEL`). |
| `seq` | integer | Monotonic counter per JVM fork, shared by both files. Gives an exact order even when timestamps collide. |
| `timestamp` | ISO-8601 UTC, microseconds | Emission time. |
| `elapsed_ms` | number | Milliseconds since the fork started capturing. |
| `level` | `TRACE`..`ERROR` | Log level. `stdout` → `INFO`, `stderr` → `WARN`. Lifecycle: `INFO`, `WARN` (skipped/aborted), `ERROR` (failed). |
| `logger` | string | Logger name. `STDOUT`/`STDERR` for console lines, `logextract.lifecycle` for lifecycle records. |
| `message` | string | Formatted message. |
| `message_template` | string \| null | Raw pattern before substitution, e.g. `"Importing service {} from {}"`. Null for console and lifecycle records. |
| `arguments` | string[] \| null | `toString()` of each argument. |
| `throwable` | object \| null | `{class, message, stack[], frames_omitted, cause}`. Stacks are cut at 64 frames by default (`LOGEXTRACT_MAX_STACK_DEPTH`). |
| `thread` | `{name, id}` | Emitting thread. |
| `source` | `{class, method, file, line}` \| null | Location of the log or print statement: the first stack frame outside the logging and console plumbing. |
| `origin` | `{category, module, artifact, resolution}` | Where that code lives. `module` is the Maven artifactId (`microcks-app`, `microcks-util`...) when known. `artifact` is the jar name or `classes`/`test-classes`. `resolution` is `code_source`, `jdk_caller`, `logger_name` (fallback) or `harness`. |
| `jvm` | `{fork_id, pid, module, started_at}` | Surefire fork that produced the record. By default, unit tests run in one fork per Maven module and each `*IT` class runs in its own fork. |
| `trace` | `{trace_id, span_id}` \| null | OpenTelemetry/Micrometer ids, when present in the MDC. |
| `mdc` | object \| null | Full MDC map. |
| `key_values` | object \| null | SLF4J 2 fluent key/value pairs. |
| `markers` | string[] \| null | SLF4J marker names. |
| `lifecycle` | object \| null | Only for `record_type = lifecycle` (see below). |

### `session`: grouping and correlation

| Field | Description |
|---|---|
| `id` | Random id of the session, unique within the run. **Group by this field to rebuild sessions.** Identical across both files. |
| `key` | Stable JUnit unique id, e.g. `[engine:junit-jupiter]/[class:io.github.microcks.util.URIBuilderTest]/[method:testBuildURIFromPattern()]`. `fork:<module>` at fork scope. **Use it to align sessions across runs.** |
| `type` | `test`, `container` (class, nested class, parameterized template) or `fork`. |
| `parent_id` | Session id of the enclosing container. |
| `class_session_id` | Session id of the outermost test class. Use it for class-level grouping, which includes the class's `@BeforeAll`/`@AfterAll` output. |
| `test_class`, `test_method`, `display_name` | Human-readable identity of the node. |
| `phase` | Where in the JUnit lifecycle the record was emitted (table below). |
| `attribution` | `test_thread`: emitted on the thread running the test. `concurrent`: emitted on another thread (async executor, embedded server, Mongo driver monitor, Testcontainers log consumer) while the session was active. `none`: fork scope. |

| `phase` | Emitted... |
|---|---|
| `class_setup` | after the class container started and before its first child: class init, `@BeforeAll`, static Testcontainers start-up |
| `before_each` | after a test started and before its method body: instance creation, Spring context load or injection, `@BeforeEach` |
| `test` | inside the test method body |
| `after_each` | after the method body returned and before the test is reported finished: `@AfterEach`, `@DirtiesContext` teardown |
| `class_teardown` | after at least one child of the class finished: between tests and in `@AfterAll` |
| `fork` | outside any JUnit node: JVM start-up, test-plan discovery, shutdown hooks such as Spring context close at JVM exit |

The phase boundaries `before_each → test → after_each` come from a global Jupiter extension
(`BeforeTestExecutionCallback`/`AfterTestExecutionCallback`). Those callbacks run right around the
test method invocation.

**How records are tied to sessions.** Microcks runs tests sequentially (no JUnit parallel
execution), so at any instant at most one test node is active per JVM. Every record, whatever
thread emits it, is attached to the node active at emission time, and `attribution` tells you
whether it came from the test thread. A background thread that keeps running after its test ends
(for example a Mongo driver heartbeat) is attributed to whichever test is active when it logs.
Filter on `attribution = "test_thread"` when you need strict causality.

### `lifecycle`: test-execution events (harness file only)

| Field | Description |
|---|---|
| `event` | `fork_started`, `plan_started`, `container_started`, `test_started`, `test_finished`, `container_finished`, `skipped`, `reporting_entry`, `plan_finished` |
| `status` | `SUCCESSFUL`, `FAILED`, `ABORTED`, `SKIPPED` (finish and skip events) |
| `duration_ms` | Wall time of the node (finish events) |
| `reason` | Skip reason or reporting-entry content |
| `tests_found` | `plan_started` only: number of tests discovered in the fork |
| `counts` | `plan_finished` only: outcome counters for the fork |

On failure, the assertion or exception is in the record's top-level `throwable`.

## Example

One application record, abridged:

```json
{
  "schema_version": "1.0", "record_type": "log", "stream": "app",
  "run_id": "e9565f0c-…", "run_label": "run-1", "seq": 25,
  "timestamp": "2026-11-26T19:50:40.600652Z", "elapsed_ms": 274.844,
  "level": "DEBUG", "logger": "io.github.microcks.util.ReferenceResolver",
  "message": "Downloading a reference file at https://raw.githubusercontent.com/…/weather-forecast-common.yaml",
  "message_template": "Downloading a reference file at {}",
  "arguments": ["https://raw.githubusercontent.com/…/weather-forecast-common.yaml"],
  "throwable": null,
  "thread": {"name": "main", "id": 3},
  "source": {"class": "io.github.microcks.util.ReferenceResolver", "method": "getReferenceContent",
             "file": "ReferenceResolver.java", "line": 139},
  "origin": {"category": "application", "module": "microcks-app", "artifact": "classes", "resolution": "code_source"},
  "jvm": {"fork_id": "bc5d3f1b-…", "pid": 82, "module": "microcks-app", "started_at": "2026-11-26T19:50:40.325808Z"},
  "session": {"id": "2789d2db-…",
              "key": "[engine:junit-jupiter]/[class:io.github.microcks.util.openapi.OpenAPIImporterTest]/[method:testExternalAbsoluteReferenceWithJSONPointerOpenAPIImport()]",
              "type": "test", "parent_id": "18209bf6-…", "class_session_id": "18209bf6-…",
              "test_class": "io.github.microcks.util.openapi.OpenAPIImporterTest",
              "test_method": "testExternalAbsoluteReferenceWithJSONPointerOpenAPIImport",
              "display_name": "testExternalAbsoluteReferenceWithJSONPointerOpenAPIImport()",
              "phase": "test", "attribution": "test_thread"},
  "trace": null, "mdc": null, "key_values": null, "markers": null, "lifecycle": null
}
```

The matching harness record for the end of that test has the same `session.id`, with
`record_type = "lifecycle"` and `lifecycle = {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 41.2, ...}`.

## Typical queries

```bash
# All application logs of one test, in emission order
jq -c 'select(.session.test_method=="testSimpleOpenAPIImportYAML")' app-logs.jsonl

# Outcome of every test session
jq -c 'select(.lifecycle.event=="test_finished") | {id:.session.id, key:.session.key, status:.lifecycle.status}' harness-logs.jsonl

# Application log sessions of failed tests only
jq -r 'select(.lifecycle.event=="test_finished" and .lifecycle.status=="FAILED") | .session.id' harness-logs.jsonl > failed.txt
jq -c --rawfile ids failed.txt 'select(.session.id as $s | $ids | contains($s))' app-logs.jsonl
```

To get a total order across both files, merge them and sort by `jvm.started_at`, then `seq`.
Forks run one after another and `seq` is shared by both files within a fork.
