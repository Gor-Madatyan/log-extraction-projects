# Reading pf4j's log records

`app-logs.jsonl` and `harness-logs.jsonl` follow the **LogPath log-record standard 1.0.0** with the extension
`pf4j/1.0.0`. The standard defines every field. Its README, `log-record-standard/README.md` in the LogPath workspace
at the root of this repository, is the field-by-field reference, and its `schema/log-record.base.schema.json` is
authoritative. This page is a short guide to pf4j's output. What pf4j adds to the standard is in
[EXTENSION.md](../EXTENSION.md). The formal schema of this harness is
[`log-record.schema.json`](log-record.schema.json), which references the base schema.

## The three files

| File | What goes in it |
|---|---|
| `app-logs.jsonl` | Log statements of pf4j's main code (`origin.category: app`) and of its runtime libraries (`app_library`). |
| `harness-logs.jsonl` | Everything else: lifecycle events, lines printed by tests, output of JUnit and other test libraries. |
| `run.json` | Written last: what ran, with which settings, the outcome counts, and whether the run is `complete`. |

Both JSONL files share one `run_id`, one `process` and one `seq` counter. Sorting both by `seq` gives the exact
emission order.

## Example

A real application record from a full run (`data/pf4j/output/std-full`), with the stack trace shortened. pf4j logged an error while the test
`DefaultPluginFactoryTest.testCreateFailNotFound` ran its test method.

```json
{
  "schema_version": "1.0.0", "schema_extension": "pf4j/1.0.0",
  "record_id": "239f5d7c-a3c6-4cb3-ad99-1e9ed38b4eb3:937",
  "run_id": "6a5a8c32-f49c-4e27-930e-23b5926f7918", "project": "pf4j",
  "process": {"id": "239f5d7c-a3c6-4cb3-ad99-1e9ed38b4eb3", "pid": 1, "module": "pf4j", "started_at": "2026-11-27T12:37:26.674127839Z"},
  "seq": 937, "timestamp": "2026-11-27T12:37:27.816875632Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "pf4j", "artifact": "classes", "resolution": "code_source"},
  "level": "ERROR", "logger": "org.pf4j.DefaultPluginFactory",
  "message": "org.pf4j.plugin.NotFoundTestPlugin",
  "message_template": "org.pf4j.plugin.NotFoundTestPlugin", "message_arguments": [],
  "exception": {"class": "java.lang.ClassNotFoundException", "message": "org.pf4j.plugin.NotFoundTestPlugin",
                "stack_trace": "java.lang.ClassNotFoundException: org.pf4j.plugin.NotFoundTestPlugin\n\tat ...", "frames_omitted": 0},
  "context": {},
  "statement_id": "15ac1c0d68c93136",
  "caller": {"class": "org.pf4j.DefaultPluginFactory", "method": "create", "file": "DefaultPluginFactory.java", "line": 46},
  "thread": {"name": "main", "id": 1},
  "session": {"id": "15e311e3-b1a0-4f90-80ef-cb0a373812cd",
              "key": "[engine:junit-jupiter]/[class:org.pf4j.DefaultPluginFactoryTest]/[method:testCreateFailNotFound()]",
              "scope": "test", "parent_id": "8240da69-8116-4068-80ec-f82ea7f8cd7d",
              "class_session_id": "8240da69-8116-4068-80ec-f82ea7f8cd7d", "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "org.pf4j.DefaultPluginFactoryTest",
           "class_key": "[engine:junit-jupiter]/[class:org.pf4j.DefaultPluginFactoryTest]",
           "method": "testCreateFailNotFound", "display_name": "testCreateFailNotFound()"},
  "lifecycle": null,
  "ext": {}
}
```

## The fields you will use most

| Need | Field |
|---|---|
| Event key for sequence models | `statement_id`: a hash of `caller` and `message_template`, stable across runs while the source line is unchanged. |
| Parsing ground truth | `message_template` (the SLF4J pattern, e.g. `Plugin '{}' is disabled`) and `message_arguments`. |
| Group into sessions | `session.id` (one test execution, including its `@BeforeEach` / `@AfterEach`); `session.class_session_id` for whole classes. |
| Align the same test across runs | `session.key` (JUnit unique id); `test.class_key` for the class. |
| Separate what a test does from its set-up | `session.phase`: `before_all`, `before_each`, `test_body`, `after_each`, `after_all`. |
| Label sessions with the test result | `lifecycle.status` of the `test_finished` record with the same `session.id`, in `harness-logs.jsonl`. |
| Restore order | `seq`. Never `timestamp`. |

One test produces this sequence in `harness-logs.jsonl`, with its application records at the `seq` positions in
between:

```
test_started    phase before_each
phase_started   phase test_body
phase_started   phase after_each
test_finished   status SUCCESSFUL | FAILED | ABORTED
```

The run starts with `process_started` and `plan_started`, and `plan_finished` carries the counts. A test that is
skipped has a session of its own with a single `skipped` record (level `WARN`, `lifecycle.reason` says why).

## Changes from the pre-standard pf4j format

Output written by the harness before it adopted the standard (pf4j schema `1.0.0`, e.g. the runs under
`data/pf4j/output/full` and `data/pf4j/output/determinism`) can be converted with `log-record-standard/tools/migrate_legacy.py pf4j`.
`log-record-standard/MIGRATION.md` maps every old field. In short:

| Old | Standard |
|---|---|
| `source_type: slf4j` | `record_type: log` |
| `origin: "app"`, `"third_party"`, `"jvm"`... | `origin: {category, module, artifact, resolution}`; `third_party` split into `app_library` / `test_library`, JUnit is `test_library`, `jvm` is `platform` |
| `template`, `params`, `mdc` | `message_template`, `message_arguments`, `context` |
| `session.session_id`, `session.scope: run / class` | `session.id`, `session.scope: process / container` |
| `test.unique_id`, `test.class_unique_id` | `session.key`, `test.class_key` |
| `test.test_execution_id`, `test.class_execution_id` | `session.id`, `session.class_session_id` |
| `test.phase` | `session.phase` |
| `run_started` / `run_finished`, `class_started` / `class_finished`, `test_skipped` | `process_started` / `plan_finished`, `container_started` / `container_finished`, `skipped` |
| `harness.lifecycle` logger | `logpath.lifecycle` |
| run metadata in `run_started.details` | `run.json` |

`statement_id` values are unchanged: a native full-suite run and the converted reference run have the same 3,115
application `statement_id` values in the same order, per test session.
