# microcks: determinism of the extracted logs

Question: if the same test suite runs several times in the same image, do the extracted logs come
out the same? ([procedure: determinism study](../../procedure/determinism-study.md))

> The study was run with the pre-standard harness (record schema `1.0`), whose field names appear in
> the figures below (`fork` scope, `test_class` category...; see [field names](#field-names-of-the-pre-standard-format)).
> The harness now writes the standard 1.0.0. `analysis/determinism.py` reads only the standard
> format, and the pre-standard runs were deleted, so the figures below can be reproduced only by
> repeating the study with the current harness ([Reproducing](#7-reproducing)).
>
> The study's selection included `webapp`, which is no longer in scope
> ([FINDINGS.md](FINDINGS.md#9-decision)): its integration-test sessions, background threads,
> Testcontainers and `REUSE_FORKS` setting below concern that module only. Repeating the study with
> the current harness covers only the modules in scope.

**Short answer:**

- **Outcomes:** test execution order was identical in every run. Three tests changed outcome, all
  for reasons outside the log pipeline: two GitLab download tests (external network) and one
  randomised-delay timing test.
- **Harness stream:** 99.4 % of sessions have the same event sequence in all 5 runs; almost fully
  deterministic once variable tokens are masked.
- **Application stream:** 83.4 % of sessions have the same event sequence. Unit-test sessions:
  99.1 %; integration-test sessions: 21.2 %. Keeping only test-thread records gives 98.8 %.
- **What the variation depends on:** in integration tests, the HTTP server, async and driver
  threads that emit most application records, whose number, order and session attribution depend
  on timing. In every population, raw messages carry run-specific values (ids, ports, PIDs,
  durations, clock values) that must be masked before comparing.
- **Whole suite:** the study ran the whole suite, so no estimate is needed.

## 1. Setup

| | |
|---|---|
| System under test | Microcks, upstream commit `dada0b44` ([upstream.env](upstream.env)) |
| Image and digest | `microcks-test-logs`, built once. The same image (verified by a fully cached rebuild) was used for all runs. The digest and the harness commit were not recorded. |
| Host | Docker Desktop 29.9.3, Linux VM 7.0.14-linuxkit aarch64, 6 vCPU, 4 GB RAM |
| Selection | Whole suite: 744 tests in `commons/util`, `commons/model`, `commons/util-el`, `webapp`. Unit tests in one JVM per module, then each `*IT` class in a fresh JVM (`REUSE_FORKS=auto`). Docker-in-Docker (`--privileged`), image cache volume pre-filled. |
| Runs and dates | 5 measured runs, `run-1` … `run-5`. Runs 1–2: 2026-11-26 20:28–20:36 UTC. Runs 3–5: 2026-11-27 05:10–05:20 UTC. The series was interrupted and resumed after a Docker Desktop restart. Each half was preceded by one discarded warm-up run. |
| Duration | 3 min 07 s – 3 min 48 s per run |
| Validation | Schema `1.0` of the pre-standard harness: 0 invalid records out of 46,766 |
| Analysis | `python3 analysis/determinism.py runs/run-{1..5} --json runs/determinism-report.json` |
| Per-test metrics | a separate, later series with the current harness (standard 1.0.0), which runs only the modules in scope, `commons/util` and `commons/util-el`: 3 runs of their whole suite back to back in one container (`tools/run-repeated.sh`), `run-1` … `run-3`, 2026-12-17, about 7 s per run, image `sha256:76a3ad890b4f…`; exit 0, `complete: true` and 151 of 151 passed in each; `validate.py` prints `OK` for each |

An earlier batch of 5 runs with every test in a single shared JVM per module (`runs-shared-jvm/`)
is used for comparison in [3.4](#35-comparison-batch-one-shared-jvm-per-module).

## 2. Method

Sessions are aligned across runs by the run-independent key `session.key` (the JUnit unique id).
Each session is compared stream by stream (`app`, `harness`), across all 5 runs, at increasingly
strict levels:

| Level | Same across the 5 runs means... |
|---|---|
| count | same number of records |
| multiset | same bag of *event templates* (order ignored) |
| template sequence | same ordered sequence of event templates |
| L4 … L0 | same ordered sequence of messages after masking: L4 every number, L3 temp paths, host:port and IPs, L2 UUIDs, Mongo ObjectIds, hex ids and object hashes, L1 timestamps, L0 raw text |

The mask levels are those of [standard: comparing runs](../../log-record-standard/docs/comparing-runs.md);
the L2 identifiers are microcks's own (`MASKS` in [analysis/determinism.py](analysis/determinism.py)).

The *event template* is `logger | message_template`, with numbers and ids masked inside the
template too. Masking is needed because some libraries log pre-formatted strings without
placeholders. For `stdout`/`stderr` lines the template is the fully masked line. Lifecycle records
use `event:status`.

Three extra **views** separate real behavioural variation from attribution effects:

- `test_thread_only`: drop records with `attribution = concurrent` (emitted by other threads).
- `by_test_class`: group by test class instead of by test, which absorbs cross-test spill-over.
- `by_test_class_test_thread_only`: both.

A **record-level** pass aligns records position by position inside sessions whose template
sequence is identical, and classifies each differing message by the first mask that makes it equal.

### Field names of the pre-standard format

The figures use the field names of schema `1.0`. Its main differences from the standard:
`jvm.fork_id` → `process.id`; `source` → `caller`; `throwable` (structured frames) →
`exception.stack_trace` (text); `arguments` → `message_arguments`; `mdc` → `context`;
`trace` / `key_values` / `markers` / `elapsed_ms` → `ext.*`; `session.type` → `session.scope`
(`fork` → `process`); phases `class_setup` / `test` / `class_teardown` / `fork` → `before_all` /
`test_body` / `after_all` / `null`; origin categories `application` / `library` / `jdk` /
`test_class` → `app` / `app_library` / `platform` / `test`; console lines had `INFO` / `WARN` and
`STDOUT` / `STDERR`; `jdk` records went to `app-logs.jsonl`; `run-info.json` → `run.json`.

## 3. Results

### 3.1 Test outcomes and volume

| | run-1 | run-2 | run-3 | run-4 | run-5 |
|---|---|---|---|---|---|
| successful / failed | 741 / 3 | 742 / 2 | **744 / 0** | 742 / 2 | 742 / 2 |
| `app-logs.jsonl` records | 6,685 | 6,696 | 6,756 | 6,712 | 6,692 |
| `harness-logs.jsonl` records | 2,640 | 2,640 | 2,661 | 2,645 | 2,639 |
| app records on test thread | 2,996 | 2,996 | 3,056 | 3,014 | 2,996 |
| app records on other threads | 3,625 | 3,636 | 3,632 | 3,631 | 3,629 |
| app records at fork scope | 64 | 64 | 68 | 67 | 67 |
| distinct app templates | 381 | 380 | 383 | 385 | 382 |

- **Execution order of the 744 tests was identical in all runs.**
- **3 tests changed outcome:**
  - `ServiceServiceTest#testImportServiceDefinitionFromGitLabURL` and `…GitLabURL2` download from
    `gitlab.com`. They failed in runs 1, 2, 4 and 5 and passed in run 3 (and in the second warm-up).
    This depends on the external service, not on Microcks.
  - `RestControllerIT#testDelayStrategyRangedRandom` failed once (run 1:
    `mocked response time delayed: 307ms ==> expected: <true>`). The test asserts on a *randomised*
    mock delay plus wall-clock timing, so it is inherently flaky.
- **Volume is stable to within ±1%.** Test-thread app volume (2,996) is *exactly* equal whenever the
  external downloads behave the same. The extra records in runs 3 and 4 are the GitLab import
  succeeding (run 3) and a remote `$ref` resolution failing once (run 4, see
  [4.5](#45-external-network-dependencies)). The number of background-thread records varies by
  only ±6.

### 3.2 Per-test metrics

The metrics of the [determinism study, 8.3](../../procedure/determinism-study.md#83-per-test-metrics),
from the `per_test` section of `determinism.py`'s report, on the separate three-run series of
section 1. They cover only the modules in scope (`commons/util`, `commons/util-el`), not the four
modules of runs 1–5. The unit is one test method (its `session.key`); a test produces logs when at
least one `app-logs.jsonl` record is attributed to its session in every run; it is deterministic raw
when its application messages, unmasked, form the same sequence in every run, and deterministic by
template when its template sequence does.

On the whole suite of the modules in scope, three runs:

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---|---|---|
| Tests executed | 151 | 100 % | |
| Tests that produce logs | 96 | 63.58 % | 100 % |
| Deterministic, raw | 95 | 62.91 % | 98.96 % |
| Deterministic, template | 96 | 63.58 % | 100 % |

No test produces logs in some runs only. The one test that is not deterministic raw is
`TemplateEngineTest#testRequestParams`: `VariableReferenceExpression` logs a map built with `Map.of`
in the test, whose iteration order the JDK randomises for each JVM (`{account-name=test, id=8}` in
runs 1 and 3, `{id=8, account-name=test}` in run 2; the unstable map order of 4.3).

### 3.3 Session-level determinism

| Stream / view | Sessions | Same count | Same multiset | Same template seq. | Same msgs (L4) | Same msgs (raw, L0) |
|---|---|---|---|---|---|---|
| **app**, all records | 404 | 95.8 % | 95.5 % | **83.4 %** | 83.2 % | 71.5 % |
| app, test-thread only | 336 | 99.1 % | 98.8 % | **98.8 %** | 98.5 % | 84.8 % |
| app, by test class | 80 | 93.8 % | 92.5 % | 83.8 % | 82.5 % | 60.0 % |
| app, by class, test-thread only | 79 | 97.5 % | 96.2 % | 96.2 % | 94.9 % | 59.5 % |
| **harness**, all records | 920 | 99.7 % | 99.5 % | **99.4 %** | 99.4 % | 91.5 % |
| harness, test-thread only | 920 | 99.9 % | 99.5 % | 99.5 % | 99.4 % | 96.1 % |

Masking ladder for app sessions (identical messages): L0 71.5 % → L1 71.5 % → L2 74.5 % → L3 76.7 % → L4 83.2 %.
For harness sessions: 91.5 % → 92.0 % → 92.0 % → 96.1 % → 99.4 %.

App sessions split by test type:

| App sessions | Sessions | Template-stable | App records / run | Records in stable sessions | Records on non-test threads |
|---|---|---|---|---|---|
| unit tests (`*Test`) | 323 | **99.1 %** | 2,935 | 99.3 % | 4.7 % |
| integration tests (`*IT`) | 80 | **21.2 %** | 3,706 | 5.0 % | 94.2 % |
| fork scope | 1 | 0 % | 66 | 0 % | n/a |

**Template vocabulary:** 387 distinct app templates over the 5 runs. 379 (97.9 %) appear in every
run and 353 (91.2 %) with identical frequency. Harness: 123 templates, 116 in every run.

### 3.4 Record-level variation (inside template-stable sessions)

| | app | harness |
|---|---|---|
| aligned records (per run) | 3,100 | 2,538 |
| message identical in all runs | 72.2 % | 92.5 % |
| … equalised by id masking (UUID / ObjectId / trace id / hash) | 725 | 30 |
| … equalised by number masking (PIDs, durations, counters, clock values) | 81 | 73 |
| … equalised by path / port masking | 54 | 84 |
| … equalised by timestamp masking | 0 | 4 |
| … not equalised by any mask (map iteration order, [4.3](#43-genuine-application-level-variation)) | 2 | 0 |
| same thread pool (thread name with index masked) | 98.6 % | 99.8 % |

### 3.5 Comparison batch: one shared JVM per module

In the comparison batch (`runs-shared-jvm/`), all tests ran in one reused JVM per module. That is
the plain `mvn test` default, but not what the project uses for ITs. Differences from the
reference batch:

- `TestControllerIT#testGRPCTesting` and `#testSoapUITesting` **failed in every run**, for
  example `expected: <2> but was: <4>` ([4.6](#46-fork-strategy)).
- Log determinism was the same: app template sequences 82.5 % (test-thread only 99.4 %), harness
  99.7 %.

Experiments B (slowed down) and C (isolated classes) of the procedure apply to a selection and were
not run.

## 4. Sources of non-determinism

### 4.1 Background threads in integration tests (main structural source)

In `*IT` classes, Microcks runs as a real Spring Boot server: the test calls it over HTTP. 94 % of
application records are then emitted on `tomcat-handler-N` request threads, `task-N` async event
listeners, `grpc-default-executor-N`, Mongo driver monitor threads, and so on
([FINDINGS.md](FINDINGS.md#2-concurrency)). Their logs are attached to the test active *at emission
time* (`attribution = concurrent`). That produces three effects:

- **Order changes (49 sessions):** the same records arrive in a different interleaving. The
  loggers involved are mostly `MessageService`, `RestController`, `DailyStatisticsFeeder`,
  `MockControllerCommons`, `TestConformanceMetricConfigurer` and `UploadArtifactController`.
  Example: an async `DailyStatisticsFeeder` update logged before or after the next request's
  `Servicing mock response …`.
- **Spill-over across session boundaries:** async listeners (`DailyStatisticsFeeder`,
  `TestConformanceMetricConfigurer`) sometimes finish after their test ended. Their remaining
  records are then counted in the next test or in the class-teardown session. Example:
  `UploadArtifactControllerIT#shouldCreateServiceFromPostmanCorrectly` imports a Postman
  collection, which publishes a `ServiceChangeEvent`. `TestConformanceMetricConfigurer` handles it
  on `task-1` and reads the stored messages of each of the 3 operations (`MessageService` *Found {}
  request(s) for operation {}*, *Found {} response(s)…*, *Emitting {} request/response pair(s)…*),
  then logs *Processing of ServiceChangeEvent done !*. The test does not wait for it. In run 1 all
  3 operations are logged inside the test. In run 3 the test ends after the first one, and the
  other 4 records land in the next test. Across the 5 runs the test logs *Found {} request(s)*
  3, 3, 2, 3, 3 times. Grouping by class does not remove this (83.8 %), because the spill-over
  also crosses class boundaries and timing-dependent counts remain inside a class.
- **Timing-dependent counts:** tests poll with Awaitility until a condition holds. For example,
  `TestControllerIT.waitForTestCompletion` calls `GET /api/tests/{id}` every 250 ms (after 500 ms,
  for at most 6 s) until the contract test is finished. Each poll is an HTTP call that logs
  `TestController` *Getting TestResult with id {}*, so the number of these records depends on how
  fast the async work completed. `McpController` *SSE connection timed out for session {}*
  appears in runs 3–5 only.

Kind: order, attribution and structural. Removing concurrent records (`test_thread_only` view)
raises app session stability from 83.4 % to 98.8 %. **Logs emitted on the test thread are close to
deterministic.**

### 4.2 Run-specific values in messages

Present even when the event sequence is identical (kind: value). Typical examples, and the mask
level that equalises them:

| Kind | Examples |
|---|---|
| Random ids (L2) | Mongo ObjectIds (`order:6b089257a0c633515ec34252`), service and test-result UUIDs, OpenTelemetry trace and span ids (`XTraceIdTextMapPropagator`), Testcontainers container ids, Netty channel ids, object identity hashes in library `toString()` (`MongoClient with metadata … @1a2b3c`) |
| Ports and hosts (L3) | `mongo-java-server` random port, Spring `RANDOM_PORT`, Testcontainers mapped ports, client ephemeral ports (`L:/127.0.0.1:38777 - R:/127.0.0.1:59748`) |
| Process and timing (L4) | PIDs (`Starting SoapControllerIT … with PID 576`), start-up durations (`Started SoapControllerIT in 2.823 seconds`), container start times (`started in PT0.105S`) |
| Wall clock | `DailyStatisticsFeeder` *minuteKey / hourKey for statistic is 1211*. These values come from the time of day, so the same test logs different keys, and different templates fire, depending on when it runs. |
| Temp paths (L3) | `protoc-jar` extraction directory (`/tmp/protocjar11218085016730254571/...`) |

### 4.3 Genuine application-level variation

- **Unstable JSON property order:** a mock script logs a serialized servlet `Cookie`
  (`JsScriptEngineBinder`, `log.info(str)`). Jackson's property order for unannotated beans follows
  reflection order, which differs between JVM runs:
  `…"comment":null,"maxAge":-1,"domain":null…` vs `…"comment":null,"domain":null,"maxAge":-1…`.
  The script passes no placeholders, so each ordering even shows up as a different template.
- **Unstable map iteration order:** `VariableReferenceExpression` (commons `util-el`) logs
  `variableValue: {account-name=test, id=8}` in some runs and `{id=8, account-name=test}` in
  others. These are the 2 aligned records that no mask equalises.
- **Race on test results:** `TestService` *Caught an OptimisticLockingFailureException, trying
  refreshing for {} times* appears in 4 of 5 runs. Concurrent updates of the same `TestResult`
  collide only sometimes.
- **GC-dependent warnings:** gRPC *Previous channel ManagedChannelImpl … was garbage collected
  without being shut down!* appears in 1 run. It is emitted only if a GC happens to collect the
  channel before the JVM exits.
- **Test-printed span dumps:** `TracingControllerIT` prints OpenTelemetry span lists to stdout
  (harness). Their content and attribute order differ in every run.

### 4.4 Fork-scope records

64–68 app records per run are emitted outside any test: JVM start-up, and Spring contexts and
schedulers shut down by JVM shutdown hooks (*Shutting down DailyStatisticsFeeder scheduler...*).
Their number depends on what was still running at exit, so the fork-scope session is never stable
(kind: structural).

### 4.5 External network dependencies

Some tests fetch live resources: GitLab API files and `raw.githubusercontent.com` `$ref` targets
in the OpenAPI/AsyncAPI importer tests. Their outcome and logs depend on the remote service
(kinds: outcome, structural):

- the GitLab tests failed in 4 of 5 runs;
- in run 4, a remote reference could not be resolved once (*IOException while trying to resolve
  reference {}*, *Found no resource for reference {}*, *Ignoring the reference {} …*).

### 4.6 Fork strategy

The ITs share a static MongoDB Testcontainer (`AbstractBaseIT`). In one reused JVM per module (the
comparison batch of [3.4](#35-comparison-batch-one-shared-jvm-per-module)), results imported by
earlier IT classes leak into later ones, so `TestControllerIT#testGRPCTesting` and
`#testSoapUITesting` fail. This is deterministic but wrong, and it disappears with one JVM per IT
class. Spring context start-up logs move to whichever class first needs the cached context, which is
stable as long as the test order is. So the fork strategy changes *which* logs and outcomes you get,
but not how reproducible they are. Always compare runs made with the same `REUSE_FORKS` setting.

### What is not a source

- **Test order.** Surefire's default filesystem order is fixed inside the image, and the execution
  order was identical in every run.
- **Build dependencies.** The image runs Maven fully offline and has the protoc binary cached, so
  no build dependency is fetched at test time.

## 5. Estimate for the whole suite

Not applicable: the study ran the whole suite ([Setup](#1-setup)).

## 6. Recommendations for using these logs

1. **Mask before comparing or mining.** At least ids (UUID, 24-hex ObjectId, ≥16-hex ids, `@hash`),
   ports/hosts, `/tmp` paths and numbers. Use `statement_id` (or `message_template` + `logger`)
   as the event key instead of the raw message. `analysis/determinism.py` (`MASKS`) has a working
   set of masks.
2. **Treat `attribution = concurrent` records as weakly attributed.** For per-test sequence models,
   either use `test_thread` records only (about 99 % stable), or treat concurrent records of IT
   sessions as a multiset over a time window rather than a strict sequence.
3. **Model unit and integration sessions separately.** Unit-test sessions are near-deterministic
   sequences. IT sessions are concurrent request-processing traces whose length depends on timing
   (polling).
4. **Exclude or flag known-variable tests** when building a "normal" baseline:
   `ServiceServiceTest#testImportServiceDefinitionFromGitLabURL*` (external network),
   `RestControllerIT#testDelayStrategyRangedRandom` (random delay + timing), and sessions that
   depend on the wall clock (`DailyStatisticsFeeder*`).
5. **Use `session.key` to align runs and `session.id` to join the two files.** Use the lifecycle
   `status` to label sessions: failing runs of a normally passing test are natural anomaly examples
   (for example, run 1 of `testDelayStrategyRangedRandom`).
6. **Ignore the process-scope session** (`session.scope = process`) or analyse it separately. Its
   contents depend on shutdown timing.

## 7. Reproducing

Commands used for the study, with the pre-standard harness:

- The runs: the harness's `run-repeated.sh` at the time, since replaced by
  [tools/run-repeated.sh](../../tools/run-repeated.sh).
- The analysis, from the harness folder at the time:
  `python3 analysis/determinism.py runs/run-{1..5} --json runs/determinism-report.json`.

Run times are in [Setup](#1-setup). The runs (`run-1` … `run-5`), the comparison batch
`runs-shared-jvm/` and the report `runs/determinism-report.json` were deleted after the harness
adopted the standard, so the figures above cannot be regenerated from them. Repeating the study with
the current harness and tools uses the series of the
[procedure](../../procedure/determinism-study.md#81-runs), with the selection, image and run
arguments of [run.env](run.env):

```bash
tools/run-repeated.sh microcks
```

```bash
python3 projects/microcks/analysis/determinism.py data/microcks/runs/run-{1..5} --json report.json
```

The series of the per-test metrics (section 3.2), three runs in one container, each validated, then
its analysis:

```bash
tools/run-repeated.sh microcks --suite --validate
```

```bash
python3 projects/microcks/analysis/determinism.py data/microcks/runs/run-{1,2,3} --json data/microcks/runs/determinism-report.json
```

The runs and the report are in `data/microcks/runs/` (git-ignored).
