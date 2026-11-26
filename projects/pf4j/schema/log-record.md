# Log record format

This page explains, in plain language, what is in `app-logs.jsonl` and `harness-logs.jsonl`. The formal definition is [`log-record.schema.json`](log-record.schema.json) (JSON Schema 2020-12, version `1.0.0`). Where the two disagree, the JSON file is authoritative.

## The two files

One test run produces two files. Each line in either file is one JSON object, called a **record**. Both files use the same record format.

| File                 | What goes in it                                                                                                                                                                 |
| -------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `app-logs.jsonl`     | Only log messages written by pf4j's own code: the classes under `pf4j/src/main`.                                                                                                |
| `harness-logs.jsonl` | Everything else that happened during the run. This includes the test runner's start and finish events, lines printed by test classes, and output from JUnit or other libraries. |

The split follows one rule: a record goes to `app-logs.jsonl` only if `origin` is `app`.

The two files belong together. They share one run id and one sequence counter, so they can be merged back into a single, correctly ordered stream at any time.

## Kinds of record

Every record has the same fields. What they hold depends on where the record came from. The field `source_type` tells you which kind it is.

| `source_type`       | What it is                                                                                                                                            | Found in                                                                      |
| ------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------- |
| `slf4j`             | A call to a logger, such as `log.debug("Found plugin '{}'", id)`.                                                                                     | Mostly `app-logs.jsonl`. Also `harness-logs.jsonl` if a test or library logs. |
| `stdout` / `stderr` | One line printed with `System.out` or `System.err`.                                                                                                   | `harness-logs.jsonl`                                                          |
| `lifecycle`         | An event written by the test runner, such as "test started" or "test finished". These mark where sessions begin and end, and they carry test results. | `harness-logs.jsonl`                                                          |

## Example

This is a real record from `app-logs.jsonl`, with the stack trace shortened. pf4j logged an error while the test `DefaultPluginFactoryTest.testCreateFailNotFound` was running its test method.

```json
{
  "schema_version": "1.0.0",
  "record_id": "e9b1c78e-9b90-4202-a31e-6b196ac82bcd:936",
  "seq": 936,
  "timestamp": "2026-11-26T09:58:15.640583172Z",
  "run_id": "e9b1c78e-9b90-4202-a31e-6b196ac82bcd",
  "project": "pf4j",
  "stream": "app",
  "origin": "app",
  "source_type": "slf4j",
  "level": "ERROR",
  "logger": "org.pf4j.DefaultPluginFactory",
  "message": "org.pf4j.plugin.NotFoundTestPlugin",
  "template": "org.pf4j.plugin.NotFoundTestPlugin",
  "params": [],
  "statement_id": "15ac1c0d68c93136",
  "caller": { "class": "org.pf4j.DefaultPluginFactory", "method": "create", "file": "DefaultPluginFactory.java", "line": 46 },
  "thread": { "name": "main", "id": 1 },
  "exception": {
    "class": "java.lang.ClassNotFoundException",
    "message": "org.pf4j.plugin.NotFoundTestPlugin",
    "stack_trace": "java.lang.ClassNotFoundException: org.pf4j.plugin.NotFoundTestPlugin\n\tat java.base/..."
  },
  "mdc": {},
  "session": { "session_id": "f21e3e19-c67d-438b-a742-5e1c56ea8575", "scope": "test" },
  "test": {
    "engine": "junit-jupiter",
    "class": "org.pf4j.DefaultPluginFactoryTest",
    "class_execution_id": "8d4e2ea8-e3e6-40cd-b51f-e92caa36da18",
    "class_unique_id": "[engine:junit-jupiter]/[class:org.pf4j.DefaultPluginFactoryTest]",
    "method": "testCreateFailNotFound",
    "display_name": "testCreateFailNotFound()",
    "unique_id": "[engine:junit-jupiter]/[class:org.pf4j.DefaultPluginFactoryTest]/[method:testCreateFailNotFound()]",
    "test_execution_id": "f21e3e19-c67d-438b-a742-5e1c56ea8575",
    "phase": "test_body"
  },
  "lifecycle": null
}
```

Every field is always present. A field that does not apply is `null`; it is never left out.

## Fields

### Identity and order

| Field            | Meaning                                                                                                                                                                           |
| ---------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `schema_version` | Version of this format, currently `1.0.0`.                                                                                                                                        |
| `run_id`         | Identifies one run of the container. Every record from that run has the same value. It is a random UUID, unless you set `RUN_ID` yourself.                                        |
| `seq`            | Position of the record in the run: 1, 2, 3, … The counter is **shared by both files**, so sorting the two files together by `seq` gives the exact order in which things happened. |
| `record_id`      | Unique name of the record, made of the run id and `seq` (`<run_id>:<seq>`).                                                                                                       |
| `timestamp`      | When the record was written, in UTC (ISO-8601). Use `seq` rather than the time for ordering; two records can share a timestamp.                                                   |
| `project`        | Name of the project under test (`pf4j`). It lets logs from several projects be mixed.                                                                                             |

### Where the record came from

| Field         | Meaning                                                                                                    |
| ------------- | ---------------------------------------------------------------------------------------------------------- |
| `stream`      | Which file the record is in: `app` or `harness`.                                                           |
| `origin`      | Whose code produced it (see below).                                                                        |
| `source_type` | How it was produced: `slf4j`, `stdout`, `stderr` or `lifecycle` (see [Kinds of record](#kinds-of-record)). |

`origin` is decided by **where the calling class was loaded from**, not by its package name. pf4j's main code and test code both use the `org.pf4j` packages, so only the location tells them apart.

| `origin`      | Meaning                                                                                                 |
| ------------- | ------------------------------------------------------------------------------------------------------- |
| `app`         | pf4j's main code (`target/classes` or the pf4j jar). The only origin that goes to `app-logs.jsonl`.     |
| `test`        | pf4j's test code (`target/test-classes`), and test plugins that the tests build and load while running. |
| `harness`     | The test runner itself: JUnit and the log-capture code. All `lifecycle` records have this origin.       |
| `third_party` | Other libraries used by the tests, such as Mockito or compile-testing.                                  |
| `jvm`         | The Java runtime itself, or output whose caller could not be identified.                                |

### The message

| Field      | Meaning                                                                                                                                                                                                      |
| ---------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `level`    | `TRACE`, `DEBUG`, `INFO`, `WARN` or `ERROR`. Printed lines (`stdout`/`stderr`) have no level, so it is `null` for them. Lifecycle records use `INFO`, or `ERROR` for a failure and `WARN` for an abort.      |
| `logger`   | Name of the logger, usually the class name. `harness.lifecycle` for lifecycle records, `null` for printed lines.                                                                                             |
| `message`  | The final text, with all placeholders filled in.                                                                                                                                                             |
| `template` | The message **as written in the source code**, before the placeholders were filled in. For example, `Enabled plugins: {}`. Only logger calls have one; it is `null` for printed lines and lifecycle records. |
| `params`   | The values that replaced the `{}` placeholders, in order, as strings. For `Enabled plugins: {}` with the message `Enabled plugins: []`, this is `["[]"]`. `null` when there is no template.                  |

`template` and `params` together are the exact answer to log parsing: they show which part of a message is fixed and which part varies, without guessing.

Sometimes code passes a ready-made text to the logger, as in `log.error(e.getMessage(), e)`. The template is then just that text, and `params` is empty. The example record above shows such a case.

### Where in the code

| Field          | Meaning                                                                                                                                                                                                                                                                                |
| -------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `caller`       | The line of code that wrote the record: `class`, `method`, `file` and `line`. For a logger call, this is the `log.…(…)` statement. For a printed line, it is the `println` call. `null` for lifecycle records.                                                                         |
| `statement_id` | A short fingerprint of that log statement. It is made from the class, method, line and template, so it stays the same across runs as long as that source line is unchanged. It is useful as an event id: all records from the same statement share it. `null` when there is no caller. |
| `thread`       | Name and numeric id of the thread that wrote the record.                                                                                                                                                                                                                               |

### Extra data

| Field       | Meaning                                                                                                                                                                                                                                                                           |
| ----------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `exception` | The error attached to the record: its `class`, `message` and full `stack_trace` (including causes). For a logger call, this is the exception passed to the logger. For a `test_finished` or `class_finished` record, it is the reason the test or class failed. Otherwise `null`. |
| `mdc`       | SLF4J's MDC: extra key/value context a thread may attach to its log calls. pf4j does not use it, so this is normally `{}`.                                                                                                                                                        |

### Test context: what was running

These fields make it possible to group records into sessions and to link application logs to the test that caused them.

#### `test`

Describes the test class and test method that were running when the record was written. It is `null` only outside any test class: at start-up and at the very end of the run.

| Field                | Meaning                                                                                                                   |
| -------------------- | ------------------------------------------------------------------------------------------------------------------------- |
| `engine`             | The JUnit engine, `junit-jupiter`.                                                                                        |
| `class`              | Full name of the test class.                                                                                              |
| `class_execution_id` | A random id for this one run of the test class. All records written while the class was running share it.                 |
| `class_unique_id`    | JUnit's own id for the class. Unlike `class_execution_id`, it is the same in every run.                                   |
| `method`             | Name of the test method. `null` if no test method was running (before the first test or after the last one in the class). |
| `display_name`       | The test's name as JUnit shows it, e.g. `testCreateFailNotFound()`. `null` like `method`.                                 |
| `unique_id`          | JUnit's own id for the test method, the same in every run. Use it to compare one test across runs. `null` like `method`.  |
| `test_execution_id`  | A random id for this one run of the test method. All records written while it was running share it. `null` like `method`. |
| `phase`              | Which part of the test was running (see below).                                                                           |

A test runs in steps, and `phase` says which step a record belongs to:

| `phase`       | When                                                                                                                                                                                                         |
| ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `before_all`  | Inside the test class, before its first test. This covers class set-up such as `@BeforeAll` methods.                                                                                                         |
| `before_each` | A test has started, but its test method has not: the test object is being created and `@BeforeEach` methods run.                                                                                             |
| `test_body`   | The `@Test` method itself is running.                                                                                                                                                                        |
| `after_each`  | The test method has returned; `@AfterEach` methods run.                                                                                                                                                      |
| `after_all`   | Inside the test class, after at least one test has finished. This covers `@AfterAll` methods. A class in which no test finished (for example, all of them were skipped) stays in `before_all` until it ends. |

The phase separates what a test **does** (`test_body`) from what it **prepares** and **cleans up**. The same pf4j code often runs in set-up for many tests, so this matters when looking for logs that belong to a specific behaviour.

#### `session`

Gives one ready-made grouping key, so you do not have to choose between the ids above.

| Field        | Meaning                                                                                                                                                                           |
| ------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `scope`      | How narrow the context was: `test` (inside a test method, including its set-up and clean-up), `class` (inside a test class but between tests), or `run` (outside any test class). |
| `session_id` | The matching id: `test.test_execution_id` for `test`, `test.class_execution_id` for `class`, `run_id` for `run`.                                                                  |

The three levels nest like this:

```
run          run_id                       one container run
└── class    test.class_execution_id      one test class
    └── test test.test_execution_id       one test method, with its @BeforeEach/@AfterEach
```

Grouping by `session.session_id` puts each record into the narrowest session it belongs to. To group more coarsely, for example a whole test class, group by `test.class_execution_id` instead.

### `lifecycle`: test events

Only records with `source_type` `lifecycle` have this field; for all others it is `null`. These records are written by the test runner and always go to `harness-logs.jsonl`.

| Field         | Meaning                                                                                                                                                                  |
| ------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `event`       | What happened (see the list below).                                                                                                                                      |
| `status`      | The result, for events that end something: `SUCCESSFUL`, `FAILED`, `ABORTED` (the test stopped itself, e.g. a failed assumption), or `SKIPPED`. `null` for start events. |
| `duration_ms` | How long the test, class or run took, in milliseconds. `null` for start events.                                                                                          |
| `reason`      | Why a test was skipped, e.g. `Disabled on operating system: Linux`.                                                                                                      |
| `details`     | Extra data for some events (see below).                                                                                                                                  |

The events, in the order they occur:

| `event`          | Written when                                                                            | `details`                                                                                                                                            |
| ---------------- | --------------------------------------------------------------------------------------- | ---------------------------------------------------------------------------------------------------------------------------------------------------- |
| `run_started`    | The run begins. Always the first record.                                                | What was run (`selection`: whole suite or the requested classes), `project_version`, `git_commit`, `java_version`, `java_vendor`, `os`, `log_level`. |
| `class_started`  | A test class begins.                                                                    | –                                                                                                                                                    |
| `test_started`   | A test begins (phase `before_each`).                                                    | –                                                                                                                                                    |
| `phase_started`  | A test moves to `test_body`, and later to `after_each`.                                 | `phase`: the new phase.                                                                                                                              |
| `test_finished`  | A test ends. `status` holds its result; `exception` holds the failure, if any.          | –                                                                                                                                                    |
| `test_skipped`   | A test or class is skipped without running.                                             | `kind` (`test` or `class`), `class`, `method`, `unique_id`, `display_name` of the skipped item.                                                      |
| `class_finished` | A test class ends.                                                                      | –                                                                                                                                                    |
| `run_finished`   | The run ends. Always the last record. `status` is `FAILED` if any test or class failed. | Counts: `tests_found`, `tests_succeeded`, `tests_failed`, `tests_aborted`, `tests_skipped`, `classes_failed`, `containers_found`.                    |

So one test produces this sequence in `harness-logs.jsonl`, with the application's records for that test in between (in `app-logs.jsonl`, at the `seq` positions that fall between them):

```
test_started    phase before_each
phase_started   phase test_body
phase_started   phase after_each
test_finished   status SUCCESSFUL / FAILED / ABORTED
```

A lifecycle record carries the test context of the thing it describes. `test_started` and `test_finished` therefore have the same `test.test_execution_id` as the application records in between.

## Linking application logs to test results

Application records do not contain the test result: it is only known once the test ends. To label them:

1. From `harness-logs.jsonl`, take the `test_finished` records. Each gives a `test.test_execution_id` and a `lifecycle.status`.
2. Join the records in `app-logs.jsonl` on `test.test_execution_id`.

Every application record that ran inside a test then has that test's result. For example, logs from tests that failed can be separated from logs from tests that passed.

## Guarantees

The following hold for every complete run. `validate_logs.py` checks them.

- Every line in both files matches the schema.
- All records have the same `run_id`.
- The `seq` values of both files together are 1, 2, 3, … with no gaps or repeats.
- `app-logs.jsonl` holds exactly the records whose `origin` is `app`.
- The first record is `run_started` and the last is `run_finished`.
- Every test session that appears in a record has a `test_started` and a `test_finished` record. Every class session has a `class_started` and a `class_finished` record.
- `session.session_id` always matches the id that its `scope` names.

## Known gaps

- **Background threads.** The test context is shared by all threads, not tracked per thread. This is correct for pf4j because its tests run one at a time. A record from a background thread gets the context of whichever test is running at that moment.
- **Output the JVM writes itself.** Some messages are written by the Java runtime directly to the error output, bypassing `System.err`. One example is the warning printed when Mockito loads its agent. These are not captured.
- **Mocked loggers.** `LoggingPluginStateListenerTest` replaces the logger with a test double, so the one log statement it checks produces no record.
