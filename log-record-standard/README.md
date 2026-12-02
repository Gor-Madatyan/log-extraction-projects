# LogPath log-record standard 1.0.0

Every LogPath extraction harness runs a project's test suite in a container and writes the logs
produced during the run as JSON lines. This standard fixes **what those files are called, what each
record contains, what every field is for, and how the harness is driven**, so logs from any project
can be loaded, joined and compared with the same code.

Each project's harness **extends** the standard: it uses the base record unchanged and puts anything
project-specific under one field, `ext`, described by a small extension schema.

The standard was derived from the two existing harnesses
([pf4j](../projects/pf4j) and [microcks](../projects/microcks)):
their common fields became the base, their naming was unified, and each one's extra fields went to
its extension. [MIGRATION.md](MIGRATION.md) maps the old fields to the new ones and lists what each
harness still has to change.

| File | Content |
|---|---|
| [schema/log-record.base.schema.json](schema/log-record.base.schema.json) | JSON Schema 2020-12 of one record. **Authoritative** where it and this page disagree. |
| [schema/run-manifest.schema.json](schema/run-manifest.schema.json) | JSON Schema of `run.json`. |
| [schema/extension.template.schema.json](schema/extension.template.schema.json) | Starting point for a project's extension schema. |
| [extensions/](extensions) | Extension schemas of the existing projects (`pf4j`, `microcks`, `ai-git-bot`, `atlasmap`, `dependency-check`, `openapi-generator`). |
| [tools/validate.py](tools/validate.py) | Checks an output directory against the schemas and every invariant in [§10](#10-invariants). |
| [tools/migrate_legacy.py](tools/migrate_legacy.py) | Converts output of the pre-standard pf4j and microcks harnesses. |
| [MIGRATION.md](MIGRATION.md) | Field mapping from the old harnesses, and each one's conformance gaps. |

Contents:
[1 Terms](#1-terms) ·
[2 Output files](#2-output-files) ·
[3 Naming conventions](#3-naming-conventions) ·
[4 Record fields](#4-record-fields) ·
[5 Routing: app vs harness](#5-routing-app-vs-harness) ·
[6 Sessions](#6-sessions) ·
[7 Lifecycle events](#7-lifecycle-events) ·
[8 statement_id](#8-statement_id) ·
[9 run.json](#9-runjson) ·
[10 Invariants](#10-invariants) ·
[11 Harness interface](#11-harness-interface) ·
[12 Writing an extension](#12-writing-an-extension) ·
[13 Comparing runs: normalisation masks](#13-comparing-runs-normalisation-masks) ·
[14 Versioning](#14-versioning)

## 1. Terms

| Term | Meaning |
|---|---|
| **run** | One execution of the harness container. Identified by `run_id`. |
| **process** | One OS process of the run that executes tests (a JVM fork, a Python interpreter). A run has one or more; they run **one after another**. Identified by `process.id`. |
| **record** | One JSON object, one line. Everything the harness captures is a record: a logger call, one line of stdout / stderr, or a lifecycle event. |
| **stream** | Which of the two files a record is in: `app` (the system under test) or `harness` (everything else). |
| **session** | The test-execution node that was active when a record was emitted: a test, a container (class, nested class, parameterised template), or the process itself outside any test. |
| **statement** | One log / print statement in the source code. Identified across runs by `statement_id`. |

## 2. Output files

A run writes exactly these files into `OUTPUT_DIR`:

```
OUTPUT_DIR/
├── app-logs.jsonl       records with stream = app
├── harness-logs.jsonl   records with stream = harness
├── run.json             run manifest (§9), written last
└── raw/                 optional: anything else (console transcript, Surefire reports...)
```

- **Encoding.** UTF-8, one JSON object per line, `\n` line ends, no pretty printing, no blank lines.
- **Same schema in both files.** Both files share one `run_id` and, per process, one `seq` counter,
  so they can be merged back into the exact emission order at any time.
- **Order.** Lines are written in emission order. The total order of a run is
  `(process.started_at, seq)`. Never order by `timestamp`.
- **Every field is present on every record.** A value that does not apply is `null`. A map with no
  entries (`context`, `ext`, `lifecycle.details`) is `{}`, never `null`. No field is ever omitted.
- **Key order.** Writers should emit keys in the order of §4. Readers must not depend on it.
- **Existing files are replaced** at the start of a run.

## 3. Naming conventions

These rules hold for the base standard and for every extension.

| Rule | Example |
|---|---|
| Field names are `snake_case`, full words, singular for objects, plural for arrays and counts. | `message_arguments`, `tests_failed` |
| `*_id` is a **random, run-unique** identifier. It joins records within one run. | `session.id`, `run_id`, `process.id` |
| `*_key` is a **stable, run-independent** identifier. It aligns the same thing across runs. | `session.key`, `test.class_key` |
| `*_at` is an instant: RFC 3339, UTC, trailing `Z`, 0–9 fraction digits. (`timestamp` is the record's own instant.) | `started_at` |
| `*_ms` is a duration in milliseconds, a JSON number. | `duration_ms` |
| Enum values are `lower_snake_case`. Two exceptions keep their established spelling: `level` (`INFO`...) and `lifecycle.status` (`SUCCESSFUL`...). | `test_body`, `app_library` |
| Booleans read as statements. | `complete`, `capture_console` |
| The project identifier is lower-case letters, digits and `-`, and is the same everywhere: `project`, extension name, image name. | `microcks`, `microcks-test-logs` |
| Logger name of lifecycle records: `logpath.lifecycle`. | |
| Extension fields live only under `ext`, and follow the same rules. | `ext.elapsed_ms` |

## 4. Record fields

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

### 4.1 Identity and order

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

### 4.2 Classification

| Field | Values | Purpose |
|---|---|---|
| `stream` | `app` \| `harness` | File the record is in. Always derived from `origin.category` (§5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | Channel: a logging-framework call, one console line, or a harness event. |
| `origin.category` | see §5 | Whose code produced the record. |
| `origin.module` | string \| null | Build module of the emitting code, when it is one of the project's. |
| `origin.artifact` | string \| null | Jar / wheel name or classes directory (`classes`, `test-classes`) of the emitting code. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided (§5). |

### 4.3 Content

| Field | Type | Purpose |
|---|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR` `FATAL` \| null | Normalised severity. `null` for stdout / stderr: a console line has no level, and the harness must not invent one. Lifecycle: `INFO`; `WARN` for skipped / aborted; `ERROR` for failed. Other frameworks map onto this scale (Python `CRITICAL` → `FATAL`, JUL `FINE` → `DEBUG`, `FINER`/`FINEST` → `TRACE`, `SEVERE` → `ERROR`). |
| `logger` | string \| null | Logger name. `logpath.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | string | Rendered text, placeholders substituted, stack trace excluded. Never masked or truncated. |
| `message_template` | string \| null | The message as written in the statement, before substitution (`Plugin '{}' is disabled`). **Ground truth for log parsing.** `null` for console and lifecycle records. When code logs a ready-made string, the template is that string. |
| `message_arguments` | string[] \| null | String value of each substituted argument, in order. `[]` when the template has no placeholder; `null` iff the template is `null`. |
| `exception` | object \| null | `{class, message, stack_trace, frames_omitted}`. The throwable of a log call, or the failure on a `test_finished` / `container_finished` record. `stack_trace` is the runtime's native rendering (Java `printStackTrace()`), causes included. `frames_omitted` counts frames dropped by `MAX_STACK_DEPTH`; 0 means complete. |
| `context` | object | Diagnostic context of the thread (SLF4J MDC, Log4j ThreadContext, Python contextvars). `{}` when empty. |

### 4.4 Code location

| Field | Type | Purpose |
|---|---|---|
| `caller` | `{class, method, file, line}` \| null | The statement that produced the record: the first stack frame outside logging, console and capture code. For a console line, the `println` call. `null` for lifecycle records or when unresolvable. |
| `statement_id` | 16 hex chars \| null | Stable id of the statement (§8). **The event key for sequence models.** `null` iff `caller` is `null`. |
| `thread` | `{name, id}` | Emitting thread. `id` is `null` if the runtime gives none. |

### 4.5 Correlation

| Field | Type | Purpose |
|---|---|---|
| `session` | object | Grouping and joining keys (§6). |
| `test` | `{engine, class, class_key, method, display_name}` \| null | Readable identity of the session's node. `class` and `class_key` name the **outermost** test class. `null` iff `session.scope = process`. |

### 4.6 Lifecycle and extension

| Field | Type | Purpose |
|---|---|---|
| `lifecycle` | `{event, status, duration_ms, reason, details}` \| null | Harness event (§7). Non-null iff `record_type = lifecycle`. |
| `ext` | object | Project-specific fields, defined by the extension schema. `{}` when the project has none. |

## 5. Routing: app vs harness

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
runtime vs test-only (§12).

## 6. Sessions

A session is the innermost test-execution node active when a record was emitted. Sessions nest:

```
process        session.id = process.id           key  process:<module or project>
└── container  top-level test class              key  [engine:junit-jupiter]/[class:a.FooTest]
    ├── container  nested class / param. template  key  …/[nested-class:Bar]   …/[test-template:baz(int)]
    │   └── test   one invocation                  key  …/[test-template:baz(int)]/[test-template-invocation:#1]
    └── test   one test method                     key  …/[method:qux()]
```

| `session` field | Purpose |
|---|---|
| `id` | Random id of **this execution** of the node, unique in the run. **Group by it to rebuild sessions; join the two files on it.** At process scope it equals `process.id`. |
| `key` | Stable id of the node: the test framework's unique id (JUnit unique id, pytest node id). `process:<process.module or project>` at process scope. **Align runs on it.** (Several processes of one run can share a process key, e.g. one fork per `*IT` class of the same module.) |
| `scope` | `process` (start-up, discovery, shutdown hooks), `container`, or `test` (one test including its per-test set-up and tear-down). |
| `parent_id` | Session id of the enclosing node. A top-level container's parent is the process session. `null` only at process scope. |
| `class_session_id` | Session id of the outermost class. Group by it for class-level sessions, which include `@BeforeAll` / `@AfterAll` output. `null` at process scope. |
| `phase` | Where in the node's lifecycle the record was emitted (below). `null` at process scope. |
| `attribution` | `test_thread`: emitted on the thread executing the node. `concurrent`: emitted on another thread while the node was active (thread pools, server threads, log consumers). `none`: process scope. |

| `phase` | Scope | Emitted… |
|---|---|---|
| `before_all` | container | after the container started and before its first child finished: class init, `@BeforeAll`, shared fixtures |
| `before_each` | test | after the test started and before its body: instance creation, injection, `@BeforeEach` |
| `test_body` | test | inside the test method |
| `after_each` | test | after the body returned and before the test is reported finished: `@AfterEach` |
| `after_all` | container | after at least one child finished: between tests and in `@AfterAll` |

**Attribution rule.** The standard assumes tests of one process run **sequentially**, so at most one
node is active per process and every record, whatever its thread, is attached to it. A background
thread that outlives its test is attributed to whatever is active when it logs; filter on
`attribution = test_thread` for strict causality. A harness that runs tests in parallel must
attribute per thread instead and say so in its `SCHEMA.md`.

**Joining logs with outcomes.** Application records do not carry the test result, which is only known
when the test ends. Take the `test_finished` records from `harness-logs.jsonl` and join their
`lifecycle.status` onto `app-logs.jsonl` by `session.id` (test level) or `session.class_session_id`
(class level).

## 7. Lifecycle events

Lifecycle records are written by the harness into `harness-logs.jsonl`. Each one carries the session
of the node it describes, so `test_started` and `test_finished` have the same `session.id` as the
application records in between.

| `event` | Session scope | Required | `status` | `details` (standard keys) |
|---|---|---|---|---|
| `process_started` | process | yes, `seq` 1 of every process | null | optional: `runtime_version`, `runtime_vendor`, `os`, `log_level` |
| `plan_started` | process | optional | null | `tests_found` |
| `container_started` | container | yes | null | – |
| `test_started` | test | yes | null | – |
| `phase_started` | test | yes, on entering `test_body` and `after_each` | null | `phase`: `test_body` \| `after_each` |
| `test_finished` | test | yes | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | – (failure in `exception`) |
| `container_finished` | container | yes | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | – (failure in `exception`) |
| `skipped` | the skipped node | when a node is skipped | `SKIPPED` | – (`reason` holds the skip reason) |
| `reporting_entry` | any | optional | null | the reported key / values |
| `plan_finished` | process | yes, once per process | `FAILED` if any test or container failed, else `SUCCESSFUL` | `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

- `duration_ms` is set on `*_finished` and `plan_finished`, `null` otherwise. `reason` holds a
  skip or abort reason.
- A **skipped** node never ran, but it still gets its own session (new `session.id`, its
  `session.key`, phase `before_all` / `before_each`) holding only the `skipped` record. So every
  test node of the plan appears exactly once with an outcome.
- After `plan_finished`, only process-scope records may follow (shutdown hooks, context close).
  There is no `process_finished`: a process can be killed, and its end is visible in `run.json`.

One test produces this sequence in `harness-logs.jsonl`, with the application's records for that
test at the `seq` positions in between:

```
test_started    phase before_each
phase_started   phase test_body
phase_started   phase after_each
test_finished   status SUCCESSFUL | FAILED | ABORTED
```

## 8. statement_id

```
statement_id = first 16 hex chars of SHA-1( UTF-8( "<caller.class>#<caller.method>:<caller.line>|<message_template>" ) )
```

`null` parts are written as the empty string. `null` iff `caller` is `null`. Console lines use their
`println` location and an empty template. Reference implementation: `statement_id()` in
[tools/validate.py](tools/validate.py); the validator recomputes it for every record.

The id is identical across runs while the source line is unchanged, so the sequence of
`statement_id` values of a session is the log-key sequence used by sequence-based anomaly detectors.
Moving a statement to another line changes its id; use `message_template` + `logger` to match
statements across source versions.

## 9. run.json

Written once, after the last process ends. It holds what is true of the whole run so records do not
repeat it. Schema: [schema/run-manifest.schema.json](schema/run-manifest.schema.json).

| Field | Purpose |
|---|---|
| `schema_version`, `schema_extension`, `run_id`, `project` | Same values as in the records. |
| `run_label` | `RUN_LABEL`, e.g. `det-run-3`. |
| `project_version`, `git_commit` | Exact version of the system under test. |
| `harness` | `{name, version}` of the capture code. |
| `selection` | `{mode: suite \| explicit, scope: all \| unit \| it, requested[], resolved[]}`: what ran. |
| `environment` | `{runtime, runtime_version, runtime_vendor, os, arch}`. |
| `config` | Effective settings that change what is captured: `log_level`, `capture_console`, `max_stack_depth`, plus harness-specific ones (fork strategy, Docker mode...). |
| `started_at`, `finished_at` | Run boundaries. |
| `complete` | `true` when every process reached `plan_finished` and both files were closed cleanly. **Discard incomplete runs from datasets.** |
| `exit_code` | Harness exit code (§11). |
| `processes[]` | `{id, pid, module, started_at, records}` for each process, in start order. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext` | Project-specific run data. |

## 10. Invariants

Every complete run satisfies these. `tools/validate.py OUTPUT_DIR` checks all of them (check name in
brackets); schema checks need `pip install jsonschema`.

1. Every record matches the extension schema (and so the base); `run.json` matches the manifest schema. [schema, manifest]
2. Each file holds only its own stream, and `stream = app` iff `origin.category ∈ {app, app_library}`. [routing]
3. `run_id`, `project`, `schema_extension` are the same on every record and in `run.json`. [run_identity]
4. Per process: `seq` is 1…n without gaps or repeats across both files; `record_id = <process.id>:<seq>`; `process` fields never change; no two processes share `started_at`. [seq, record_id, process]
5. Per process: `seq` 1 is `process_started`; exactly one `plan_finished`; only process-scope records after it. [process_bracketing]
6. A `session.id` always has the same key, scope, parent, class session and test; the process session has `id = process.id` and `key = process:<module or project>`. [session_identity]
7. Every non-process session's `parent_id` and `class_session_id` exist, and the class session is a top-level container of the same process. [session_tree]
8. Every container / test session has exactly one `*_started` first and one `*_finished`, or only a `skipped` record. Container events sit in container sessions, test events in test sessions, process events in the process session. [session_bracketing, lifecycle_scope]
9. A test session with records in `test_body` / `after_each` has the matching `phase_started`. [phase_events]
10. `statement_id` equals the §8 hash. [statement_id]
11. `run.json` counts and process list match the records. [manifest]

Warning only: `timestamp` going backwards in `seq` order (expected with concurrent threads). [timestamp_order]

## 11. Harness interface

### Layout in the project folder

Each harness lives in `projects/<project>/` of the log-extraction-projects repository. The
project's own sources are not committed: `upstream.env` names the upstream repository and the pinned
commit, and the build fetches that commit.

```
projects/<project>/
├── upstream.env                  UPSTREAM_URL, UPSTREAM_COMMIT (the pinned system under test)
├── README.md                     overview, quick start, results of the reference runs, limitations
├── SCHEMA.md                     the record in this project, including what it adds to the standard (§12)
├── USAGE.md                      build, run, variables, exit codes, validation, reading the logs
├── DETERMINISM.md                repeat-run study
├── Dockerfile                    image <project>-test-logs; context = this folder, upstream = named context
├── Dockerfile.dockerignore
├── schema/log-record.schema.json extension schema, $ref to the base
├── scripts/                      sample-classes.txt (representative selection), run-repeated.sh
├── analysis/                     determinism.py
└── <capture code>/
```

[PROCEDURE.md](../PROCEDURE.md) describes how a harness is built, checked and documented, including
the sections each of these documents must have. Harnesses built before it (pf4j, microcks) have
an `EXTENSION.md` instead of, or as well as, `SCHEMA.md`.

### Build and run

```bash
tools/build.sh <project>
```

```bash
docker run --rm -v "$PWD/data/<project>/out:/output" <project>-test-logs
```

The image must contain everything the tests need (dependencies, compiled classes) so that the run
itself needs no network access beyond what the tests themselves do.

### Environment variables

Every harness accepts these names with these meanings. Harness-specific variables are documented in
its README and must not reuse a standard name with another meaning.

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run, comma- or space-separated: simple or fully-qualified class names, `Class#method`. Empty = whole suite within `TEST_SCOPE`. Unknown names fail the run with exit 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all`, `unit` or `it` (integration tests). |
| `OUTPUT_DIR` | `/output` | Where the files of §2 are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Minimum level captured from the project's own loggers. |
| `CAPTURE_CONSOLE` | `true` | Capture stdout / stderr lines as records. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `frames_omitted`. |
| `RUNTIME_OPTS` | empty | Extra options for the test runtime (JVM options for Java projects). |

### Exit codes

| Code | Meaning | `run.json.complete` |
|---|---|---|
| `0` | All tests passed. | true |
| `1` | At least one test or container failed. The logs are complete. | true |
| `2` | Bad selection or no tests found. No test ran. | true |
| `3` | Harness error: output is incomplete. | false |

## 12. Writing an extension

1. Copy [schema/extension.template.schema.json](schema/extension.template.schema.json) to
   `projects/<project>/schema/log-record.schema.json` and replace `PROJECT`.
2. An extension may only:
   - fix `project` and `schema_extension` (`const`);
   - define the content of `ext` (with `additionalProperties: false`, every key required, same
     naming rules: values that do not apply are `null`, empty maps `{}`, empty lists `[]`);
   - narrow base enums or add constraints (e.g. the allowed `process.module` values).

   It never adds a top-level field, never widens a base constraint and never changes a field's
   meaning. Data that some projects have and others do not (tracing ids, SLF4J markers,
   elapsed time) belongs in `ext`.
3. Write `projects/<project>/SCHEMA.md` (full section list in [PROCEDURE.md](../PROCEDURE.md), Phase 4).
   Among its sections, these four describe the extension:
   - **Origin rules** (§5 *Which file a record goes to*): which code locations are `app`; how runtime and test-only libraries are told apart.
   - **Process model** (§6 *Sessions*): how many processes a run has and what `process.module` holds.
   - **Extension fields** (§8): each `ext` field and its purpose.
   - **Known gaps** (§11): anything the harness cannot capture (output written natively by the JVM, mocked loggers...).
4. Run `python3 <standard>/tools/validate.py OUTPUT_DIR --extension projects/<project>/schema/log-record.schema.json`
   on every reference run; it must print `OK`. A reference run covers the whole suite, or a
   representative selection when the whole suite is too large to run. The documents say which.
5. Copy the extension schema into [extensions/](extensions) as `<project>.schema.json`, so the
   validator finds it by `project`.

Extension versions follow §14. A new base version requires every extension to declare which base it
references (`$ref` URL contains the base version).

## 13. Comparing runs: normalisation masks

Raw messages carry run-specific values. To compare runs or mine templates from messages, mask them
**in this order**; each level includes the previous ones. Both existing determinism studies use
these masks.

| Level | Mask | Pattern (Python `re`) | Placeholder |
|---|---|---|---|
| L1 | timestamps | `\d{4}-\d{2}-\d{2}[T ]\d{2}:\d{2}:\d{2}(?:[.,]\d+)?(?:Z\|[+-]\d{2}:?\d{2})?` | `<TS>` |
| | time of day | `\b\d{2}:\d{2}:\d{2}(?:\.\d+)?\b` | `<TIME>` |
| | epoch millis | `\b1[6-9]\d{11}\b` | `<EPOCHMS>` |
| L2 | UUID | `\b[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}\b` | `<UUID>` |
| | Mongo ObjectId | `\b[0-9a-f]{24}\b` | `<OID>` |
| | long hex ids | `\b0x[0-9a-fA-F]+\b\|\b[0-9a-f]{16,}\b` | `<HEX>` |
| | identity hash | `@[0-9a-f]{4,8}\b` | `@<HASH>` |
| L3 | temp paths | `/tmp/[^\s,;\]\)"']+` | `<TMP>` |
| | host:port | `\b(?:localhost\|127\.0\.0\.1\|host\.docker\.internal):\d{2,5}\b` | `<HOST>:<PORT>` |
| | IPv4 | `\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}\b` | `<IP>` |
| L4 | numbers | `\d+(?:\.\d+)?` | `<N>` |

Match tests across runs by `session.key`, never by `seq` or time. Prefer `statement_id` sequences
over message text: they need no masking.

## 14. Versioning

- `schema_version` is the base version, semver. **Patch**: documentation only. **Minor**: a new
  optional enum value or `details` key that old readers can ignore. **Major**: anything else (field
  added, removed, renamed, or a meaning changed).
- The base schema's `$id` contains its version:
  `https://logpath.local/schemas/log-record/<version>/base.schema.json`.
- An extension has its own semver in `schema_extension` (`<project>/<version>`), bumped by the same
  rules for `ext` and project constraints.
- Datasets built from several projects should only mix records with the same base major version.
