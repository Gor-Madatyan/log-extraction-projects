# Sessions and lifecycle events

## Sessions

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

## Lifecycle events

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
