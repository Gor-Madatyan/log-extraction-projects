# Determinism of the extracted logs

Question: when the same tests run several times in the same image, do the extracted logs come out
the same?

**Short answer: almost entirely, once run-specific values are masked.**

- **Test outcomes and execution order were identical in all 5 runs** (791 passed, 2 aborted by
  design, every time, in the same order).
- **`harness-logs.jsonl` was 100 % identical:** same 3,572 records per run, same event sequence in
  every session, same message text, raw and unmasked. (Fields that are timings by nature, such as
  `timestamp`, `lifecycle.duration_ms` and `ext.elapsed_ms`, differ.)
- **`app-logs.jsonl`: 98.1 % of sessions have the same event sequence in all 5 runs; 99.8 % when
  only records emitted on the test thread are kept.** The test thread emitted exactly 2,644
  application records in every run. All structural variation comes from 9 sessions affected by
  background threads (async webhook processing, a deliberate concurrency test, a scheduler at JVM
  shutdown).
- **Message text carries run-specific values.** Even in sessions with an identical event sequence,
  8.9 % of application messages differ in raw text: random ids and temp directories, durations,
  random ports, one absolute timestamp, Mockito mock class names, and one genuine application-level
  source of variation (`HashMap` iteration order over enum keys). After the standard's masks, 94.0 %
  of application sessions are identical message by message.

The method and masks are the same as in the microcks study ([projects/microcks/DETERMINISM.md](../microcks/DETERMINISM.md)),
so the numbers can be compared directly. ai-git-bot is far more deterministic than microcks
(application sessions 98.1 % vs 83.4 %), because only 2 % of its application records come from
non-test threads (microcks: 54 %, Testcontainers-based integration tests over HTTP).

## 1. Setup

| | |
|---|---|
| Image | `ai-git-bot-test-logs` (`sha256:3287b7f9…`), built once from commit `a2f91a35` (ai-git-bot 1.32.0), harness `logextract` 1.0.0. The same image was used for every run. |
| Selection | 68 test classes, 794 tests ([scripts/determinism-classes.txt](scripts/determinism-classes.txt)): all 40 Spring application-context classes (`@SpringBootTest` / `@WebMvcTest`), 22 unit classes that use threads, executors, child processes or HTTP stub servers, and 6 plain unit classes as a baseline. The full suite (~350 classes, ~3,100 test methods) was not run, to keep each run short; the selection contains every class type where variation can arise. |
| Execution | One test JVM per run (Surefire defaults), tests sequential, Maven offline |
| Host | Docker Desktop 29.9.3, Linux VM 7.0.14-linuxkit aarch64, 6 vCPU, 4 GB RAM |
| Runs | 1 discarded warm-up, then 5 measured runs back to back (`runs/run-1..5`), 2026-11-27 13:11–13:17 UTC, with `scripts/run-repeated.sh` |
| Duration | 66–72 s per container run (test plan 62.6–72.4 s) |
| Validation | Every run passes `log-record-standard/tools/validate.py` (`OK`; at most one expected `timestamp_order` warning) |
| Analysis | `python3 analysis/determinism.py runs/run-{1..5} --json runs/determinism-report.json` |

## 2. Method

Sessions are aligned across runs by `session.key` (the JUnit unique id, identical from run to
run). Each session is compared stream by stream across all 5 runs at increasingly strict levels:

| Level | "Same in all 5 runs" means… |
|---|---|
| count | same number of records |
| multiset | same bag of *event templates*, order ignored |
| template sequence | same ordered sequence of event templates |
| L4 … L0 | same ordered sequence of messages after masking (standard §13): L4 every number, L3 temp paths, host:port and IPs, L2 UUIDs, hex ids and object hashes, L1 timestamps, L0 raw text |

The event template is `logger | message_template` (numbers and ids masked inside the template too,
since libraries such as Flyway and Hibernate log pre-formatted strings). Console lines use the
fully masked line, lifecycle records `event:status`.

Three extra views separate behavioural variation from attribution effects: `test_thread_only`
(drop `attribution = concurrent`), `by_test_class` (group by outermost test class instead of by
session), and both combined. A record-level pass aligns records position by position inside
sessions whose template sequence is identical and classifies each differing message by the first
mask that equalises it.

## 3. Results

### 3.1 Tests and volume

| | run-1 | run-2 | run-3 | run-4 | run-5 |
|---|---|---|---|---|---|
| passed / aborted / failed | 791 / 2 / 0 | 791 / 2 / 0 | 791 / 2 / 0 | 791 / 2 / 0 | 791 / 2 / 0 |
| `harness-logs.jsonl` records | 3,572 | 3,572 | 3,572 | 3,572 | 3,572 |
| … of which lifecycle | 3,380 | 3,380 | 3,380 | 3,380 | 3,380 |
| `app-logs.jsonl` records | 2,723 | 2,727 | 2,723 | 2,727 | 2,733 |
| … on the test thread | **2,644** | **2,644** | **2,644** | **2,644** | **2,644** |
| … on other threads (`concurrent`) | 58 | 62 | 57 | 62 | 61 |
| … at process scope | 21 | 21 | 22 | 21 | 28 |
| distinct app statements (`statement_id`) | 375 | 377 | 376 | 378 | 384 |

- The 2 aborted tests are `ProcessPythonExecutionServiceTest` cases that need the execute-code
  sandbox pool, which the image (like the project's CI) does not provision. `GiteaSshEndToEndTest`
  is skipped as a class (no `GITEA_E2E_URL`).
- **Execution order of the 793 test nodes was identical in all runs.**
- The JVM had PID 85 in every run (fresh container), so `Starting … with PID 85` is stable here.

### 3.2 Session-level determinism

| Stream / view | Sessions | Same count | Same multiset | Same template seq. | Same msgs (L4) | Same msgs (raw, L0) |
|---|---|---|---|---|---|---|
| **app**, all records | 482 | 98.1 % | 98.1 % | **98.1 %** | 94.0 % | 74.9 % |
| app, test-thread only | 479 | – | – | **99.8 %** | 95.4 % | 75.4 % |
| app, by test class | 54 | – | – | 90.7 % | 75.9 % | 33.3 % |
| app, by class, test-thread only | 52 | – | – | 98.1 % | 78.9 % | 34.6 % |
| **harness**, all records | 907 | 100 % | 100 % | **100 %** | 100 % | **100 %** |

Masking ladder for app sessions (identical messages): L0 74.9 % → L1 76.1 % → L2 83.6 % →
L3 84.9 % → L4 94.0 %. No session differs only by order: whenever the multiset is equal, the
sequence is too. 1 app session (an async spill-over into a class container) exists in only 1 run.

By kind of test (app sessions):

| App sessions | Sessions | Same template seq. | Raw identical | App records (run 1) |
|---|---|---|---|---|
| unit tests | 309 test + 1 class | **100 %** | 84 % | 1,490 |
| Spring-context tests, per test | 147 | 96.6 % | 67 % | 370 |
| Spring-context classes (context start-up, between tests) | 24 | 87.5 % | 4 % | 842 |
| process scope | 1 | 0 % | 0 % | 21 |

Grouping by class is *less* stable than grouping by session: the class view puts start-up logs
(durations in every message) and the async spill-overs of §4.1 into fewer, larger groups, and a
single varying record makes the whole group differ.

**Template vocabulary:** 382 distinct app templates over the 5 runs; 379 appear in every run and
377 with identical frequency. Harness: 93 templates, all in every run with identical frequency.

### 3.3 Record-level variation (inside template-stable app sessions)

| | app |
|---|---|
| aligned records (per run) | 2,602 |
| message identical in all runs | 91.1 % |
| … equalised by number masking (durations, counters) | 123 |
| … equalised by id masking (UUIDs, random temp-dir suffixes) | 59 |
| … equalised by timestamp masking | 10 |
| … equalised by path / port masking | 8 |
| … not equalised by any mask (§4.3) | 32 |
| same thread pool (thread name, index masked) | 100 % |

Harness: 3,572 aligned records, 100 % identical.

## 4. Sources of non-determinism

### 4.1 Background threads: same records, different session (main structural source)

ai-git-bot processes webhooks and event-hook deliveries on `@Async` executor threads (`task-N`).
Tests that trigger them do not always wait for the work to finish, so its log records are attached
to whichever node is active when they are emitted (`attribution = concurrent`). **The records
themselves are conserved:** in every run `task-2` emitted exactly the same 31 records (same loggers,
same counts). Only their session differs:

- **`WebhookIntegrationTest#perBotWebhook_triggersReview`** starts an asynchronous code-review
  workflow (enrichers → AI client → `CodeReviewService` → `GiteaApiClient` → `PrAuditEventService`).
  Its last records (*Code review completed for PR #{}*, *Review comment posted successfully*,
  *Session {} has {} messages*, *Audit event persisted*) land in the test itself (runs 1, 2, 4), or
  partly in the class's `after_all` and partly in the gap between classes, at process scope
  (runs 3, 5). In every run, 3–5 further *Audit event persisted* records reach the next class,
  `ReviewCommentPropertiesTest`. The test session has 25–28 records.
- **`EventHookControllerTest`**: an event-hook delivery to a closed local port fails
  (*Webhook delivery {} failed (attempt 1)*), and the worker's later row update hits an
  `ObjectOptimisticLockingFailureException` because the test already removed the row
  (*Unexpected exception occurred invoking async method …deliverAsync*). Both happen in every run
  but land in `listRendersEndpoints()`, `saveIgnoresDirectBindingOfEncryptedFields()`,
  `deleteRemovesEndpoint()` or the class session, depending on timing.

Removing concurrent records raises app session stability from 98.1 % to 99.8 %.

### 4.2 Races exercised on purpose

`WorkflowFeedbackContractTest#simultaneousDeliveriesOfOneCommentRecordOneAssessment` submits the
same feedback from 6 threads at once and asserts that exactly one assessment is stored. The losers
hit the unique index, and Hibernate logs each collision (*Unique index or primary key violation:
"PUBLIC.UK_WORKFLOW_FEEDBACK_SOURCE…"* plus its *SQL Error* line). How many threads collide at the
database, rather than being turned away earlier, depends on scheduling: 3 collisions in runs 1 and 3,
5 in runs 2, 4 and 5 (9 vs 13 records). This accounts for the ±4 in `concurrent` records.

### 4.3 Values that no mask equalises (32 aligned records)

- **`HashMap` iteration order (application code).** `RepositoryProviderRegistry` collects the
  repository providers into a `HashMap<RepositoryType, …>` and logs `providers.keySet()`. Enum
  hash codes are identity hashes, which change from one JVM to the next, so the order is constant
  within a run but differs between runs:
  `[GITEA, GITHUB, AZURE_DEVOPS, BITBUCKET, GITLAB]` (runs 1, 3, 4), `[GITLAB, GITEA, …]` (run 2),
  `[AZURE_DEVOPS, GITLAB, …]` (run 5). It is logged at every context start-up (9 records per run).
  This is a genuine, if harmless, application-level non-determinism; an `EnumMap` would make it
  stable.
- **Mockito mock class names in application messages.** `AgentLoop` logs the AI client's class
  name, which in tests is a Mockito mock with a random suffix:
  `provider=aiclient$mockitomock$znaxkfzk` vs `…$nk1qp9wc` (24 records per run, 2 templates).
  This is a test artefact: in production the class name is fixed.

### 4.4 Run-specific values (equalised by masks)

| Kind | Examples |
|---|---|
| Durations (numbers) | Flyway *Successfully validated 65 migrations (execution time 00:00.003s)*, *Successfully applied 55 migrations … (execution time 00:00.033s)*; `TestDispatcherServlet` *Completed initialization in 0 ms / 1 ms*; Spring *Started X in 0.66 seconds*; `AgentToolRouter` *execute-code: finished in 17 ms* |
| Random ids (ids) | Test repositories named with a UUID (`acme/web-bad1a2f0-e66a-…`) in `StructuredReviewService`; random temp-directory suffixes of agent workspaces (`/tmp/agent-workspace-14241721205104223952/repository`, matched by the long-id mask); event-hook delivery UUIDs |
| Wall clock (timestamps) | `RetryAiClient` *retrying at 2026-11-27T13:12:32.802208835Z (in 10s)* |
| Ports (paths / ports) | Random ports of JDK `HttpServer` / stub servers started by tests (`http://127.0.0.1:33765/hook`, `apiUrl=http://localhost:36873`) |

### 4.5 Process scope: shutdown timing

21–28 application records per run are emitted outside any test: mostly the JVM shutdown hook
closing each cached Spring context (*Closing JPA EntityManagerFactory*, *HikariPool-N - Shutdown*).
Two things make it vary:

- async work still running after the last test (§4.1);
- in run 5, **`EventHookRetrySweeper`**, a `@Scheduled` task (first run after 15 s), fired in one
  cached context after another context had already dropped the shared in-memory H2 schema
  (`create-drop`, one `jdbc:h2:mem:testdb` for every context): *Event-hook sweep failed: … Table
  "EVENT_HOOK_DELIVERY" not found* (6 extra records). A shutdown-ordering race between test
  contexts, not something production would show.

The process session is therefore never stable.

### 4.6 What is *not* a source of variation here

- No external network: no test reached a remote service, and Maven ran offline.
- No flaky test: no outcome changed.
- No order-only differences: within a session, records never changed order without also changing
  count.
- Thread pools: every aligned record came from the same thread pool in every run.

## 5. Recommendations for using these logs

1. **Mask before comparing or mining messages**, with the standard's masks (§13 of the standard,
   `MASKS` in [analysis/determinism.py](analysis/determinism.py)), plus two for this project:
   Mockito mock names (`(?i)\$mockitomock\$\w+` → `$MockitoMock$<ID>`) and, if message text
   matters, the provider-set order (sort list contents). Prefer `statement_id` (or `logger` +
   `message_template`) as the event key: it needs no masking.
2. **Use test-thread records for strict per-test sequences** (`attribution = "test_thread"`:
   99.8 % of sessions identical across runs). Treat `concurrent` records of
   `WebhookIntegrationTest`, `EventHookControllerTest` and `WorkflowFeedbackContractTest` as weakly
   attributed: they belong to the async work of a nearby test, not necessarily to the session they
   are in.
3. **Ignore or separate the process session** (`session.scope = "process"`): its content depends on
   shutdown timing.
4. **Know where Spring start-up logs live:** in the class session (`before_all`) of the first class
   that needs a given context. They are stable as long as the selection and order are the same; a
   different `TEST_CLASSES` selection moves them to another class. Compare runs made with the same
   selection.
5. **Use `session.key` to align runs, `session.id` to join the two files**, and the lifecycle
   `status` of `test_finished` to label sessions.

## 6. Reproducing

```bash
WARMUP=true projects/ai-git-bot/scripts/run-repeated.sh 5 data/ai-git-bot/runs
```

```bash
python3 projects/ai-git-bot/analysis/determinism.py data/ai-git-bot/runs/run-{1..5} --json data/ai-git-bot/runs/determinism-report.json
```

`run-repeated.sh` runs the image once per run with the class list of
[scripts/determinism-classes.txt](scripts/determinism-classes.txt) (or `TEST_CLASSES` if set) and
prints each run's exit code and counts. The runs and the JSON report (with examples for every
category) are in `data/ai-git-bot/runs/`, which is git-ignored.
