# Migrating the existing harnesses to standard 1.0.0

The base standard was derived from the two pre-standard harnesses:

| Harness | Legacy schema | Docs |
|---|---|---|
| pf4j | `1.0.0` | [schema/log-record.md](../pf4j-test-extraction/log-extraction/schema/log-record.md) |
| microcks | `1.0` | [SCHEMA.md](../microcks-test-extraction/log-extraction/SCHEMA.md) |

This page maps every legacy field to the standard, lists what changes in meaning, and lists what each
harness must still change to write the standard natively. Until then, existing output can be
converted with [tools/migrate_legacy.py](tools/migrate_legacy.py).

## Converting and checking existing output

```bash
pip install jsonschema
```

```bash
python3 log-record-standard/tools/migrate_legacy.py pf4j pf4j-test-extraction/log-extraction/output/full std/pf4j-full
```

```bash
python3 log-record-standard/tools/migrate_legacy.py microcks microcks-test-extraction/log-extraction/runs/run-1 std/microcks-run-1
```

```bash
python3 log-record-standard/tools/validate.py std/pf4j-full
```

The converter never adds or drops a record and keeps `seq`, so every converted record traces back to
its legacy line.

Results on the existing reference output (2026-11-27):

| Input | Records | Result |
|---|---|---|
| pf4j `output/full` (whole suite, 341 tests) | 4,571 | **OK**: schema and every invariant |
| pf4j `test-logs` (2 classes) | 1,439 | **OK** |
| microcks `runs/run-1`, `run-2`, `run-3` (744 tests, 14 JVM forks) | 9,325 – 9,417 each | Schema and every invariant hold **except `phase_events`**: the harness writes no `phase_started` records (1,134 errors per run). See microcks gap 1. |

## Field mapping

| Standard 1.0.0 | pf4j 1.0.0 | microcks 1.0 |
|---|---|---|
| `schema_version` = `"1.0.0"` | `schema_version` | `schema_version` (`"1.0"`) |
| `schema_extension` | *new*: `"pf4j/1.0.0"` | *new*: `"microcks/1.0.0"` |
| `record_id` = `<process.id>:<seq>` | `record_id` (unchanged: `process.id` = `run_id`) | *new* |
| `run_id` | `run_id` | `run_id` |
| `project` | `project` | *new*: `"microcks"` |
| `process.id` | *new*: `run_id` (one JVM per run) | `jvm.fork_id` |
| `process.pid` | *new*: null (not recorded) | `jvm.pid` |
| `process.module` | *new*: `"pf4j"` | `jvm.module` |
| `process.started_at` | *new*: timestamp of `seq` 1 | `jvm.started_at` |
| `seq` | `seq` (per run = per process) | `seq` (per fork) |
| `timestamp` | `timestamp` | `timestamp` |
| `stream` | `stream` | `stream`, recomputed from the new category (see behaviour change 2) |
| `record_type` | `source_type` (`slf4j` → `log`) | `record_type` |
| `origin.category` | `origin`: `app` → `app`; `test` → `test`; `third_party` → `test_library`; `harness` → `harness` for lifecycle and capture code, `test_library` for JUnit; `jvm` → `platform` (caller known) or `unknown` | `origin.category`: `application` → `app`; `library` → `app_library`; `jdk` → `platform`; `test_class` → `test`; `test_library`, `harness` unchanged |
| `origin.module` | *new*: `"pf4j"` for app / test code | `origin.module` |
| `origin.artifact` | *new*: null | `origin.artifact` |
| `origin.resolution` | *new*: `code_source` / `harness` / `unresolved` | `origin.resolution` (`jdk_caller` → `platform_caller`) |
| `level` | `level` | `level`, but `null` for stdout / stderr (was `INFO` / `WARN`) |
| `logger` | `logger` (`harness.lifecycle` → `logpath.lifecycle`) | `logger` (`STDOUT` / `STDERR` → null; `logextract.lifecycle` → `logpath.lifecycle`) |
| `message` | `message` | `message` |
| `message_template` | `template` | `message_template` |
| `message_arguments` | `params` | `arguments` (`[]` instead of `null` when a template has no placeholder) |
| `exception` | `exception` + `frames_omitted: 0` | `throwable` rendered to `stack_trace` text; `frames_omitted` summed over the cause chain |
| `context` | `mdc` | `mdc` (`null` → `{}`) |
| `statement_id` | `statement_id` (same algorithm, same values) | *new*, computed from `source` + template |
| `caller` | `caller` | `source` |
| `thread` | `thread` | `thread` |
| `session.id` | `session.session_id` | `session.id` (`fork-<fork_id>` → `process.id`) |
| `session.key` | *new*: `test.unique_id` / `test.class_unique_id` / `process:pf4j` | `session.key` (`fork:<module>` → `process:<module>`) |
| `session.scope` | `session.scope` (`run` → `process`, `class` → `container`) | `session.type` (`fork` → `process`) |
| `session.parent_id` | *new*: class session for tests, process for classes | `session.parent_id` (top-level containers: `null` → `process.id`) |
| `session.class_session_id` | `test.class_execution_id` | `session.class_session_id` |
| `session.phase` | `test.phase` | `session.phase` (`class_setup` → `before_all`, `test` → `test_body`, `class_teardown` → `after_all`, `fork` → null) |
| `session.attribution` | *new*: inferred (runner thread → `test_thread`, other → `concurrent`) | `session.attribution` |
| `test.engine` | `test.engine` | parsed from `session.key` |
| `test.class` | `test.class` | outermost `[class:…]` of `session.key` |
| `test.class_key` | `test.class_unique_id` | prefix of `session.key` up to the outermost class |
| `test.method` | `test.method` | `session.test_method` |
| `test.display_name` | `test.display_name` | `session.display_name` |
| `lifecycle.event` | `run_started` → `process_started`; `run_finished` → `plan_finished`; `class_started/finished` → `container_started/finished`; `test_skipped` → `skipped` | `fork_started` → `process_started`; others unchanged |
| `lifecycle.details` | `details` (`null` → `{}`); `run_finished` counts: `tests_succeeded` → `tests_successful`, `classes_failed` → `containers_failed` | `tests_found` → `details.tests_found`; `counts` → `details`; `containers_found` counted from `container_started` |
| `ext` | `{}` | `{elapsed_ms, trace, key_values, markers}` (`null` → `{}` / `[]`) |
| `run.json` | built from `run_started` / `run_finished` details | `run-info.json` |
| — | — | `run_label` on every record → `run.json.run_label` only |

## Behaviour changes

1. **Console lines have no level or logger.** microcks used `INFO` / `WARN` and `STDOUT` / `STDERR`.
   A console line carries neither, and invented severities pollute level-based features.
2. **Pure-JDK output goes to `harness-logs.jsonl`.** microcks routed `jdk` records to `app-logs`. In
   the reference runs these are 48 records per run: 12 copies of the 4-line JVM warning that a Java
   agent was loaded dynamically, triggered by Mockito's byte-buddy agent. That is test tooling, not the application. JDK code
   called by the application (HTTP client, JUL) is still attributed to its caller and stays in `app`.
3. **The process is explicit.** pf4j had one JVM, microcks one per module and per `*IT` class. Both
   now name it in `process`, and `seq` is defined per process, so a single reader handles both.
4. **The session tree is complete.** Top-level containers point to the process session instead of
   `null`, and every session has a stable `key`.
5. **Skipped nodes get their own session** (pf4j put the skip record in the class session).
6. **Run metadata lives in `run.json`**, not in the first record (pf4j) or only partially (microcks).

## pf4j: changes needed in the harness

The converted output already passes every check; these changes make the harness write it directly.

1. Emit the standard field names and objects (`process`, `origin` object, `message_template`,
   `message_arguments`, `context`, `session.key/parent_id/class_session_id/phase/attribution`,
   `test.class_key`, `ext`, `schema_extension`).
2. Record `session.attribution` from the emitting thread instead of leaving it to be inferred.
3. Split third-party code into `app_library` (pf4j's runtime dependencies) and `test_library`
   (test-only). Today every library is `third_party` → harness. No such record exists in the
   reference runs, so no data changes, but a library log would currently be misrouted.
4. Classify JUnit / launcher output as `test_library`, keep `harness` for the capture code.
5. Give skipped tests and classes their own session.
6. Record `process.pid`, write `run.json`.
7. Variables: `LOG_OUTPUT_DIR` (`/logs`) → `OUTPUT_DIR` (`/output`); `JAVA_OPTS` → `RUNTIME_OPTS`; add
   `TEST_SCOPE`, `RUN_LABEL`, `CAPTURE_CONSOLE`, `MAX_STACK_DEPTH`. `LOG_ECHO` stays as a pf4j-specific
   variable. Exit codes 0 / 1 / 2 already match; add 3.
8. Move `schema/log-record.md` content that is now in the standard out, and keep the pf4j specifics
   in `EXTENSION.md`; point `schema/log-record.schema.json` at the base (`extensions/pf4j.schema.json`).

## microcks: changes needed in the harness

1. **Emit `phase_started` records.** `PhaseExtension` already sees the
   `before_each → test_body → after_each` transitions; it only updates `session.phase`. This is the
   one invariant the converted output fails.
2. Emit the standard field names and objects (see the mapping table), `statement_id`, and
   `exception.stack_trace` as text.
3. Console lines: `level` and `logger` null.
4. Route `jdk` (now `platform`) records to `harness-logs.jsonl`.
5. `run-info.json` → `run.json`, with `project_version`, `git_commit`, `harness`, `environment` and the
   requested selection, which the converter cannot recover today (they are `null` in converted
   output). Move `console.log` and `surefire-reports/` under `raw/`.
6. Exit codes: the container returns Maven's code, `0` even when tests fail. Return 0 / 1 / 2 / 3.
7. Variables: `LOGEXTRACT_APP_LEVEL` → `LOG_LEVEL`; `LOGEXTRACT_CAPTURE_CONSOLE` → `CAPTURE_CONSOLE`;
   `LOGEXTRACT_MAX_STACK_DEPTH` → `MAX_STACK_DEPTH`; `TEST_JVM_OPTS` → `RUNTIME_OPTS`. `TEST_MODULES`,
   `DOCKER_MODE`, `REUSE_FORKS`, `LOGEXTRACT_HARNESS_LEVEL`, `LOGEXTRACT_ROOT_LEVEL` and
   `MAVEN_OFFLINE` stay as microcks-specific variables.
8. Keep `ext.elapsed_ms`, `ext.trace`, `ext.key_values`, `ext.markers` (`extensions/microcks.schema.json`).

The validator also warns that `timestamp` goes backwards in `seq` order a few dozen times per run.
That is expected: threads take their timestamp before acquiring the sequence counter. The standard
orders by `seq` only.

## Not covered

`../hdfs_log_event.schema.json` (HDFS, schema 2.0.0) predates both harnesses and has no harness in
this folder. Its fields map onto the standard (`test_id` → `session.key`, `ts` → `timestamp`,
`src` → `caller`, `stream: system` → `app`), but its `seq` is per test and it has no session tree or
lifecycle records, so it is not converted here.
