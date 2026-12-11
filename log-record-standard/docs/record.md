# Record fields

Example, a pf4j application record converted from a real run (stack trace shortened). pf4j runs in a
single JVM, so its migrated output reuses `run_id` as `process.id`:

```json
{
  "schema_version": "1.0.0", "schema_extension": "pf4j/1.0.0",
  "record_id": "e9b1c78e-9b90-4202-a31e-6b196ac82bcd:936",
  "run_id": "e9b1c78e-9b90-4202-a31e-6b196ac82bcd", "project": "pf4j",
  "process": {"id": "e9b1c78e-9b90-4202-a31e-6b196ac82bcd", "pid": null, "module": "pf4j", "started_at": "2026-11-26T09:58:14.551024130Z"},
  "seq": 936, "timestamp": "2026-11-26T09:58:15.640583172Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "pf4j", "artifact": null, "resolution": "code_source"},
  "level": "ERROR", "logger": "org.pf4j.DefaultPluginFactory",
  "message": "org.pf4j.plugin.NotFoundTestPlugin",
  "message_template": "org.pf4j.plugin.NotFoundTestPlugin", "message_arguments": [],
  "exception": {"class": "java.lang.ClassNotFoundException", "message": "org.pf4j.plugin.NotFoundTestPlugin",
                "stack_trace": "java.lang.ClassNotFoundException: org.pf4j.plugin.NotFoundTestPlugin\n\tat ...", "frames_omitted": 0},
  "context": {},
  "statement_id": "15ac1c0d68c93136",
  "caller": {"class": "org.pf4j.DefaultPluginFactory", "method": "create", "file": "DefaultPluginFactory.java", "line": 46},
  "thread": {"name": "main", "id": 1},
  "session": {"id": "f21e3e19-c67d-438b-a742-5e1c56ea8575",
              "key": "[engine:junit-jupiter]/[class:org.pf4j.DefaultPluginFactoryTest]/[method:testCreateFailNotFound()]",
              "scope": "test", "parent_id": "8d4e2ea8-e3e6-40cd-b51f-e92caa36da18",
              "class_session_id": "8d4e2ea8-e3e6-40cd-b51f-e92caa36da18", "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "org.pf4j.DefaultPluginFactoryTest",
           "class_key": "[engine:junit-jupiter]/[class:org.pf4j.DefaultPluginFactoryTest]",
           "method": "testCreateFailNotFound", "display_name": "testCreateFailNotFound()"},
  "lifecycle": null,
  "ext": {}
}
```

## Identity and order

| Field | Type | Purpose |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"<project>/<semver>"` \| null | Extension the record also follows. |
| `record_id` | string | Globally unique name of the record: `<process.id>:<seq>`. |
| `run_id` | string | One container run. Random UUID unless `RUN_ID` is set. |
| `project` | string | System under test, so logs of several projects can be mixed. |
| `process` | `{id, pid, module, started_at}` | Emitting process. `id` is a random UUID; `module` is the build module whose tests the process runs. |
| `seq` | integer ≥ 1 | Emission order within the process: 1, 2, 3… without gaps, one counter for both files. |
| `timestamp` | UTC instant | Wall-clock emission time. Informative only: two records can share it, and concurrent threads can make it go backwards in `seq` order. |

## Classification

| Field | Values | Purpose |
|---|---|---|
| `stream` | `app` \| `harness` | File the record is in. Always derived from `origin.category` ([routing](#routing-app-vs-harness)). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | Channel: a logging-framework call, one console line, or a harness event. |
| `origin.category` | see [routing](#routing-app-vs-harness) | Whose code produced the record. |
| `origin.module` | string \| null | Build module of the emitting code, when it is one of the project's. |
| `origin.artifact` | string \| null | Jar / wheel name or classes directory (`classes`, `test-classes`) of the emitting code. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided ([routing](#routing-app-vs-harness)). |

## Content

| Field | Type | Purpose |
|---|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR` `FATAL` \| null | Normalised severity. `null` for stdout / stderr: a console line has no level, and the harness must not invent one. Lifecycle: `INFO`; `WARN` for skipped / aborted; `ERROR` for failed. Other frameworks map onto this scale (Python `CRITICAL` → `FATAL`, JUL `FINE` → `DEBUG`, `FINER`/`FINEST` → `TRACE`, `SEVERE` → `ERROR`). |
| `logger` | string \| null | Logger name. `logextract.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | string | Rendered text, placeholders substituted, stack trace excluded. Never masked or truncated. |
| `message_template` | string \| null | The message as written in the statement, before substitution (`Plugin '{}' is disabled`). **Ground truth for log parsing.** `null` for console and lifecycle records. When code logs a ready-made string, the template is that string. |
| `message_arguments` | string[] \| null | String value of each substituted argument, in order. `[]` when the template has no placeholder; `null` iff the template is `null`. |
| `exception` | object \| null | `{class, message, stack_trace, frames_omitted}`. The throwable of a log call, or the failure on a `test_finished` / `container_finished` record. `stack_trace` is the runtime's native rendering (Java `printStackTrace()`), causes included. `frames_omitted` counts frames dropped by `MAX_STACK_DEPTH`; 0 means complete. |
| `context` | object | Diagnostic context of the thread (SLF4J MDC, Log4j ThreadContext, Python contextvars). `{}` when empty. |

## Code location

| Field | Type | Purpose |
|---|---|---|
| `caller` | `{class, method, file, line}` \| null | The statement that produced the record: the first stack frame outside logging, console and capture code. For a console line, the `println` call. `null` for lifecycle records or when unresolvable. |
| `statement_id` | 16 hex chars \| null | Stable id of the statement ([statement_id](#statement_id)). **The event key for sequence models.** `null` iff `caller` is `null`. |
| `thread` | `{name, id}` | Emitting thread. `id` is `null` if the runtime gives none. |

## Correlation

| Field | Type | Purpose |
|---|---|---|
| `session` | object | Grouping and joining keys ([sessions](sessions-and-lifecycle.md#sessions)). |
| `test` | `{engine, class, class_key, method, display_name}` \| null | Readable identity of the session's node. `class` and `class_key` name the **outermost** test class. `null` iff `session.scope = process`. |

## Lifecycle and extension

| Field | Type | Purpose |
|---|---|---|
| `lifecycle` | `{event, status, duration_ms, reason, details}` \| null | Harness event ([lifecycle events](sessions-and-lifecycle.md#lifecycle-events)). Non-null iff `record_type = lifecycle`. |
| `ext` | object | Project-specific fields, defined by the extension schema. `{}` when the project has none. |

## Routing: app vs harness

`app-logs.jsonl` is meant to hold what the **system under test** would log in production: its own
code and the libraries it runs with. Everything caused by testing goes to `harness-logs.jsonl`.

The harness decides `origin.category` from **where the emitting code was loaded from** (class code
source, module file path), never from package or logger names: main and test code of one project
usually share packages.

| `origin.category` | Code | Stream |
|---|---|---|
| `app` | The project's production code (`target/classes`, the project's own jars, `src/` package). | **app** |
| `app_library` | Third-party code on the project's **runtime** classpath / dependencies. | **app** |
| `platform` | The language runtime (JDK, CPython stdlib) with no non-platform caller, e.g. a JVM warning printed by an attach thread. | harness |
| `test` | The project's test code (`target/test-classes`, `tests/`), and fixtures that tests build and load at run time (test plugins). | harness |
| `test_library` | Third-party code found **only** on the test classpath: JUnit, Surefire, Mockito, Spring Test, Testcontainers, in-memory databases... | harness |
| `harness` | The extraction harness itself. All lifecycle records. | harness |
| `unknown` | The emitting code could not be located. | harness |

Resolution rules, in order:

1. Lifecycle record → `harness`, resolution `harness`.
2. Locate the class / module of `caller`. If it is platform code, walk up the stack to the first
   non-platform frame and classify that one (resolution `platform_caller`). So an HTTP-client log
   line issued by app code lands in `app`, and one issued by a test lands in `harness`. If no
   non-platform frame exists, category `platform`.
3. Otherwise classify the located code (resolution `code_source`). The runtime-vs-test classpath
   split comes from the build tool (`mvn dependency:build-classpath -DincludeScope=runtime`,
   Gradle `runtimeClasspath`, installed requirements vs test extras).
4. If nothing can be located, the harness may fall back on the logger name (resolution
   `logger_name`), otherwise category `unknown`, resolution `unresolved`.

The project's `SCHEMA.md` must state which locations count as `app` and which libraries are
runtime vs test-only ([writing an extension](harness-interface.md#writing-an-extension)).

## statement_id

```
statement_id = first 16 hex chars of SHA-1( UTF-8( "<caller.class>#<caller.method>:<caller.line>|<message_template>" ) )
```

`null` parts are written as the empty string. `null` iff `caller` is `null`. Console lines use their
`println` location and an empty template. Reference implementation: `statement_id()` in
[tools/validate.py](../tools/validate.py); the validator recomputes it for every record.

The id is identical across runs while the source line is unchanged, so the sequence of
`statement_id` values of a session is the log-key sequence used by sequence-based anomaly detectors.
Moving a statement to another line changes its id; use `message_template` + `logger` to match
statements across source versions.
