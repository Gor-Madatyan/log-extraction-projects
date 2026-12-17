# metastore2: determinism of the extracted logs

Question: if the same tests run again, do the extracted logs come out the same, and where they do
not, why? ([Step 8](../../procedure/determinism-study.md) of the [procedure](../../PROCEDURE.md).)

## Short answer

- **A selection was run, not the whole suite:** 17 test classes, 130 tests (list in
  [`scripts/sample-classes.txt`](scripts/sample-classes.txt)). The whole suite (82 classes, 942
  tests) was not run: the [Step 7](../../procedure/cost-gate.md) estimate was 6–9 minutes per run,
  above the 5-minute limit, and it needs live network (json-schema.org meta-schemas, httpbin.org,
  www.example.org). Estimate (section 5): as stable as the selection at `test_thread` attribution,
  with more value variation and more `concurrent` records, and not comparable record by record with
  a selection run (order effect, 4.3).
- **Outcomes: fully deterministic.** In all 5 runs the same 130 tests give 129 `SUCCESSFUL`, 1
  `SKIPPED` (`@Ignore`), none failed, in the same execution order.
- **Volume: nearly deterministic.** Harness records: 24,493 in every run; harness sessions: 148 in
  every run with the same record count (100 %). Application records: 5,038 in four runs and 5,037 in
  `run-3` (one scheduler record absent, section 4.2); 78 sessions in every run, 98.72 % with the same
  record count.
- **Harness stream (`harness-logs.jsonl`): 94.59 % of sessions are identical in template
  sequence** (140 of 148); the other 8 sessions are the Spring MockMvc `print()` and Prometheus
  scrape output of five tests, where a hash-valued `ETag`, random UUIDs and metric values change.
  Raw-identical: 80.41 %; with timestamps and ids masked (L2): 94.59 %.
- **Application stream (`app-logs.jsonl`): 98.72 % of sessions are identical in template sequence**
  (77 of 78; the exception is `ActuatorPrometheusTest`) and **100 % of sessions at `test_thread` attribution** are.
  Only 65.38 % are byte-identical: Spring Boot logs `Starting <Class> using Java 23.0.2 with PID n`
  with a process id that differs by run (194 vs 195), and several records contain object hashes and
  dates. With numbers masked (L4) 98.72 % (all sessions, `concurrent` records included) and 100 %
  (`test_thread` only) are identical.
- **What the variation depends on:** run-time values (PID, current date, UUIDs, object hashes,
  ETags, metric values) and one **timing-dependent record**: a scheduled monitoring job that fires
  every second during `ActuatorPrometheusTest`. No test changes outcome, no session disappears, no
  order of tests changes.
- **Stable event key:** `ext.location_id` is identical in 100 % of the sessions of both streams
  that belong to a test; `statement_id` in 100 % of the harness sessions and 88.46 % of the
  application sessions (the rest contain the PID or the date in the template).
- **Biggest source of difference is not repetition but selection and order:** a test that runs
  alone logs up to 2.3 times more than the same test after a Spring test (experiment C, section
  4.3): the root log level is switched off when the first Spring context starts.

## 1. Setup

| Item | Value |
|---|---|
| System under test | MetaStore2 `2.1.3-SNAPSHOT`, commit `7c8dec28896e310937a1e5b5f4d9621edbda2f96` (`run.json`) |
| Image | `metastore2-test-logs`, id `sha256:6e4f7ace80919af292999e260a6661ee8e390c2ade7309efb23a45f7dea71fc9` (`docker image inspect --format '{{.Id}}'`), built once and used for every run |
| Host | Docker Desktop on macOS (Darwin 27.2.0), container `Linux 7.0.14-linuxkit`, `aarch64`, Eclipse Adoptium Java 23.0.2 |
| Selection | **Representative selection**: 17 classes, 130 tests (129 run, 1 `@Ignore`), `CLASSES_FILE=projects/metastore2/scripts/sample-classes.txt`; one test JVM (`max_parallel_forks` 1) |
| Settings | `LOG_LEVEL=DEBUG` (default), console capture on, `-Xmx` as set by the harness |
| Runs | 1 discarded warm-up, then `run-1` … `run-5` back to back on 2026-12-01, starting 18:43:45 UTC, fresh container each. Experiment B: `slow-1`, `slow-2` (`--cpus=1`) at 18:50 and 18:52. Experiment C: 17 containers, one class each, 18:54–18:59 |
| Duration | 77.8–83.3 s per run (`started_at`/`finished_at` in `run.json`); `slow-1/2`: 122 and 132 s (wall clock from the script); isolated classes 7–33 s each |
| Exit code / completeness | 0 and `complete: true` in all 8 runs, including the warm-up, and in the 17 isolated runs |
| Validation | `validate.py` prints `OK` for `run-1` … `run-5`, `slow-1`, `slow-2`. One `timestamp_order` warning per run (1–2 backwards steps in the single process; expected, see [SCHEMA.md §8](SCHEMA.md#8-known-gaps)). The isolated runs were not validated one by one (only checked for `complete: true` and exit code 0 by the script) |
| Analysis | `projects/metastore2/analysis/determinism.py` and `isolation.py`; commands in section 7 (reports: `runs/determinism-report.json`, `runs/determinism-report-slow.json`, `runs/isolation-report.json`) |
| Per-test metrics | a separate, later series: 3 runs of the same selection back to back in one container (`tools/run-repeated.sh`), `run-1` … `run-3`, 2026-12-17 15:53–15:59 UTC, image `sha256:6888e022b420…`; exit 0 and `complete: true` in each, 129 tests passed, 1 skipped; `validate.py` prints `OK` for each, with one `timestamp_order` warning |

`isolation.py` had a bug when this study was run (`KeyError: 'markers'`: it read
`r["ext"]["markers"]`, which the metastore2 records do not carry); it now reads
`r["ext"].get("markers") or ()`. The reports in `runs/` come from the fixed script.

## 2. Method

`determinism.py` aligns the sessions of the runs on `session.key` (the JUnit unique id, the same in
every run) and compares, per session and per stream, in increasing strictness: record count;
multiset of event templates; ordered template sequence; ordered event keys (`statement_id`,
`ext.location_id`); and rendered messages at the mask levels of the [standard](../../log-record-standard/docs/comparing-runs.md): L0 raw, L1
timestamps, L2 ids (UUID, hex, object hash), L3 temp paths and ports, L4 every remaining number. The
project's L2 patterns are the `ids` entry of `MASKS` in [analysis/determinism.py](analysis/determinism.py).

Filtered views, computed for both streams: `test_thread_only` (drops `concurrent` attribution),
`by_test_class` (sessions merged per class) and the combination. A view without rate-limited
records does not exist here: metastore2 records carry no markers (`ext.markers` is absent).

`isolation.py` (experiment C) compares, per test session, the records of `run-1` with the records
of the same session when its class ran alone in a container: record count, `location_id` and
`statement_id` sequences, and messages at L0–L4.

## 3. Results

### 3.1 Tests and volume per run

| Run | Duration | Tests (successful / skipped / failed) | App records | Harness records | App sessions | Harness sessions | Size (app + harness) |
|---|---|---|---|---|---|---|---|
| run-1, 2, 4, 5 | 78.6–83.3 s | 129 / 1 / 0 | 5,038 | 24,493 | 78 | 148 | 10.1 MB + 45.3 MB, plus `raw/` 5.5 MB |
| run-3 | 77.8 s | 129 / 1 / 0 | 5,037 | 24,493 | 78 | 148 | same |
| slow-1, slow-2 | 122, 132 s | 129 / 1 / 0 | 5,038 | 24,493 | 78 | 148 | same |

Application records (run-1): 4,975 `log` and 63 `stdout`; 2,716 `app_library` (Spring, KIT Data
Manager libraries) and 2,322 `app`. Levels: 3,420 `DEBUG`, 1,343 `INFO`, 150 `ERROR`, 62 `WARN`.
Attribution: 5,020 `test_thread`, 13 `concurrent`, 5 `none`. 204 distinct templates, all of them in
every run (203 with the same frequency; the exception is the record in 4.2). Harness records:
23,338 `stdout` (of which 1,012 are MockMvc `print()` `Headers = [` lines and 355 Prometheus metric lines), 554 lifecycle, 474
`stderr`, 127 `log`. 1,081 distinct templates.

### 3.2 Per-test metrics

The metrics of the [determinism study, 8.3](../../procedure/determinism-study.md#83-per-test-metrics),
from the `per_test` section of `determinism.py`'s report, on the separate three-run series of
section 1, not on runs 1–5. The unit is one test method (its `session.key`); a test produces logs
when at least one `app-logs.jsonl` record is attributed to its session in every run; it is
deterministic raw when its application messages, unmasked, form the same sequence in every run, and
deterministic by template when its template sequence does.

On the representative selection only (17 classes), three runs:

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---|---|---|
| Tests executed | 129 | 100 % | |
| Tests that produce logs | 68 | 52.71 % | 100 % |
| Deterministic, raw | 49 | 37.98 % | 72.06 % |
| Deterministic, template | 67 | 51.94 % | 98.53 % |

The `@Ignore` test did not execute. No test produces logs in some runs only. Of the 19 tests that
are not deterministic raw, 18 have the same template sequence and record count in every run and
differ in values only: their messages are equal at L4 (4.1). They are the documentation, OAI-PMH, Elasticsearch-indexer, migration, filter
and authentication tests of `SchemaRegistryControllerDocumentationTest`, `OaiPmhControllerTest`,
`ElasticIndexerRunnerTest`, `Migrate2DataciteTest`, `MetadataControllerFilterTest` and
`SchemaRegistryControllerTestAccessWithAuthenticationEnabled`. The one test that is not
deterministic by template is `ActuatorPrometheusTest#testActuator` (7, 9 and 7 records), the
every-second monitoring job (4.2).

### 3.3 Session level (runs 1–5)

Share of sessions identical in all 5 runs:

| Check | App (78 sessions) | Harness (148 sessions) |
|---|---|---|
| Present in every run | 100 % | 100 % |
| Same record count | 98.72 % | 100 % |
| Same template multiset | 98.72 % | 94.59 % |
| Same template sequence | 98.72 % | 94.59 % |
| Messages identical, L0 (raw) | 65.38 % | 80.41 % |
| L1 (timestamps) | 65.38 % | 86.49 % |
| L2 (ids) | 65.38 % | 94.59 % |
| L3 (paths, ports) | 65.38 % | 94.59 % |
| L4 (numbers masked) | 98.72 % | 94.59 % |
| Event key `ext.location_id` (test sessions) | 100 % | 100 % |
| Event key `statement_id` (test sessions) | 100 % | 100 % |
| Event key `statement_id` (all sessions, incl. process / class scope) | 88.46 % | 100 % |

Order-only variation: 0 sessions in the normal runs. Value-only variation: 26 application sessions
need L4 to become equal (PID, creation date), 12 harness sessions need L2 and 9 need L1.

Views: `test_thread_only` makes the application stream identical in 100 % of the sessions at L4
(the scheduler records of 4.2 are the `concurrent` ones). The harness stream does not change in
`test_thread_only`. Per test class (15 application and 18 harness classes): 93.33 % (app, 100 % with
`test_thread_only`) and 66.67 % (harness) of the classes have the same template sequence. Records
in template-stable harness sessions are only 29.2 % of all harness records, because one session
(`OaiPmhControllerTest.testProcessRequestListAllIdentifiersWithSchemaEntries`, 14,335 records)
contains a varying line.

### 3.4 Record level

Records aligned position by position inside the sessions whose template sequence is identical
(4,972 application records; 7,151 harness records of the sessions the check can align):

| | App | Harness |
|---|---|---|
| Messages identical | 79.47 % | 99.17 % |
| Equalised by L1 (timestamps) | 67 records | 32 records |
| Equalised by L2 (ids) | 271 records | 27 records |
| Equalised by L3 (paths, ports) | 36 records | 0 |
| Equalised by L4 (numbers) | 647 records | 0 |
| Same thread name (digits masked) | 100 % | 100 % |

### 3.5 Experiment B: slowed down (`--cpus=1`)

`run-1`, `run-2`, `slow-1`, `slow-2` compared (report `runs/determinism-report-slow.json`).
Outcomes (129 / 1 / 0), execution order and record totals (5,038 and 24,493) are the same as in the
normal runs, and the template sequence is as stable as before (98.72 % app, 94.59 % harness; L0 to
L4 values are equal to section 3.3). Two differences:

- Order: one application session changes the order of its records, `ActuatorPrometheusTest`
  (4.2). In the normal runs the same session varies by count.
- The varying sessions are the same as in the normal runs (the same 8 harness sessions).

So timing changes neither outcomes nor record counts here; it only changes when the scheduled
monitoring job fires inside `ActuatorPrometheusTest`.

### 3.6 Experiment C: every class alone

Each of the 17 classes ran alone in its own container; its tests were compared with the same tests
in `run-1` (report `runs/isolation-report.json`):

| | Test sessions (129) | Class-level sessions (17) |
|---|---|---|
| Missing in the isolated runs | 0 | 0 |
| Same record count / `location_id` sequence | 81.40 % (105) | 82.35 % (14) |
| Messages identical, L0 / L4 | 67.44 % / 81.40 % | 47.06 % / 82.35 % |
| Records in sessions that differ | 1.21 % | 32.82 % |

The 24 test sessions that differ all gain records when the class runs alone, 109 records in total
(isolated minus combined):

| Class | Differing tests (of its tests) | Records gained when alone | Missing records |
|---|---|---|---|
| `JsonUtilsTest` | 18 of 38 | 93 | `RestTemplate` / `HttpAccessor` / `HttpMessageConverterExtractor` DEBUG lines |
| `DownloadUtilTest` | 3 of 16 | 11 | same |
| `MetaStoreMonitoringServiceTest` | 2 of 4 | 3 | `LocationAwareSlf4JLogger.log` |
| `MonitoringSchedulerTest` | 1 of 1 | 2 | `ExecutorConfigurationSupport.initialize` / `shutdown` |

Class-level sessions (hooks, context start-up outside a test): `IUrl2PathDaoTest` and
`OaiPmhControllerTest` gain 2 `LocalFolderValidator.isValid` records (62 → 64), `ActuatorPrometheusTest`
one `MetaStoreMonitoringService.updateMetrics` record (66 → 67, the timing-dependent record of 4.2).
Cause: 4.3.

## 4. Sources of non-determinism

### 4.1 Process id, current date, object hashes, ETags and metric values (value)

- **PID.** Spring Boot logs `Starting <Class> using Java 23.0.2 with PID 195 (started by root in
  /metastore2)` for each context. The PID of the test JVM was 195 in `run-1` and 194 in `run-2`
  (it depends on how many processes Gradle started before). One record per Spring context; kind
  **value**; removed by L4.
- **Current date.** `Adding current date 2026-12-01T18:44:04.106Z as creation date.` (not traced
  to its class) differs by run; kind **value**; removed by L1 (timestamps).
  `DataResourceRecordUtil` logs a number that differs by run (`getRecordByIdAndVersion 173560, 4, 4`
  vs `252092, 4, 4`; the first number looks time-derived, not traced); removed by L4. These kinds
  make up the 647 + 67 records equalised by L4 / L1 in section 3.4.
- **Object hashes.** `------edu.kit.datamanager.metastore2.configuration.MetastoreConfiguration@2c75e84a`
  (`OaiPmhControllerTest`, `ElasticIndexerRunnerTest`: the configuration object's default
  `toString()`) differs by run; 271 records equalised by L2. Unlike some other projects, the hash is
  **not** stable between repeated runs here (the Spring contexts allocate objects in a different
  order).
- **Hash-valued `ETag` and UUIDs in MockMvc `print()` output (harness).** Spring Test prints
  `Headers = [Location:"http://:<PORT>/api/v<N>/metadata/<UUID>?version=<N>", ETag:""-<N>"", …]`.
  The ETag is `DataResource.getEtag()` of the KIT Data Manager library, a number whose **sign**
  differs from run to run, so the template (`ETag:""<N>""` against `ETag:""-<N>""`) changes. The
  record exists in every run, so the effect is on the template, not on the count. 8 harness sessions
  in `SchemaRegistryControllerDocumentationTest.documentSchemaRegistry`,
  `OaiPmhControllerTest` (2 tests) and `ElasticIndexerRunnerTest` (2 tests) and others; the report
  lists the 5 with the most varying templates. Kind **value** in nature, **structural** for the
  template check. The cause of the sign was not traced into the library code. Removed for
  comparison by dropping the `Headers = [` lines of MockMvc `print()` or by masking the sign.
- **Prometheus scrape output (harness).** `ActuatorPrometheusTest` prints the actuator's
  `/actuator/prometheus` text to stdout. Metrics such as `system_cpu_usage <N>`,
  `jvm_memory_usage_after_gc{…} <N>` and
  `spring_data_repository_invocations_seconds_sum{…} <N>E-<N>` change in value and number format
  (`0.0`, `1.2E-4`), and some lines appear only when the counter is non-zero. about 20 of the 24 templates that are not present in every run (harness) are of this kind. Kind **value** and **structural**; filter: ignore the stdout of the
  scrape or compare it by `ext.location_id` only.

### 4.2 The every-second monitoring job (structural, order)

`ActuatorPrometheusTest` sets `metastore.monitoring.cron4schedule=* * * * * *`
(`ActuatorPrometheusTest.java` line 73), so `MonitoringScheduler` calls
`MetaStoreMonitoringService.updateMetrics` every second while the test context is open. The
service logs `Monitoring is disabled. Skipping metric update.` at `INFO`
(`MetaStoreMonitoringService.java` line 119) when monitoring is off. How often it fires during the
test depends on how long the test takes: 66 records in four runs and 65 in `run-3` (the template
`Monitoring is disabled…` 1, 1, 0, 1, 1 times). With `--cpus=1` the record count was the same but
the job's records moved relative to the test's own records (the order change in 3.5). This is the
only application session that differs in the template sequence; kind **structural** (count) and
**order** (slowed down), tied to timing; the scheduler's records are attributed `concurrent` (13 records in `run-1`: 6 in
`MonitoringSchedulerTest`, 7 in `ActuatorPrometheusTest`, from `MonitoringScheduler`,
`MetaStoreMonitoringService`, `DataResourceRecordUtil`), which is why `test_thread_only`
removes the variation (100 % identical at L4). Filter: drop `concurrent` records.

### 4.3 Order dependence: log level switched off after the first Spring context (selection / order effect, not run-to-run)

Upstream's `src/test/resources/test-config/application-test.properties` (line 63) sets
`logging.level.root: OFF`, which Spring Boot applies when the first Spring test context starts;
`docker/logback-extract.xml` reproduces this (root at `DEBUG` until then). Before the first
context the root logger is at `DEBUG` and library loggers such as Spring's `RestTemplate` are
logged; afterwards only the `edu.kit.datamanager` loggers (at `LOG_LEVEL`) are. The execution order in these runs (identical in all 5 runs) is:

`IIpMonitoringDaoTest`, `IUrl2PathDaoTest`, `SchemaRegistryControllerDocumentationTest`,
`AclEntryTest`, `OaiPmhControllerTest`, `ElasticIndexerRunnerTest`, `Migrate2DataciteTest`,
`MonitoringSchedulerTest`, `MetaStoreMonitoringServiceTest`, `ActuatorPrometheusTest`,
`MetadataControllerFilterTest`, `SchemaRegistryControllerTestAccessWithAuthenticationEnabled`,
`DownloadUtilTest`, `JsonUtilsTest`, `SchemaUtilsTest`, `XmlValidatorTest`, `VerbTypeTest`.

`JsonUtilsTest` and `DownloadUtilTest` run after nine Spring classes. Alone they produce 165 and 14
application records; in the combined run 72 and 3 (the `RestTemplate` DEBUG lines of the downloads
are missing). The same classes always produce the same records *in a given run order*, so this does
not show up between repeated runs; it shows up when the selection or the order changes
(experiment C, section 3.6). Kind **structural** (records disappear), caused by order and by
shared JVM state (logging configuration).

### 4.4 Not sources of variation

- **No clock in messages** other than the creation date (4.1). Lifecycle timestamps differ (always
  expected); order is by `seq`.
- **Tests and their order:** the same 130 tests in the same order in all runs (single JVM, tests run
  sequentially); no re-runs of failed tests.
- **No network variation in the logs of this selection:** `DownloadUtilTest` and `JsonUtilsTest`
  download from live hosts (httpbin.org, www.example.org, json-schema.org). All 8 runs passed the same
  tests with the same record counts, so the sites were available and answered the same way; **a
  host that is down or answers differently would change these logs**. This is a risk that the study
  measured only for the time it ran (about 20 minutes on 2026-12-01).
- **Threads outliving tests:** only the scheduler of 4.2 (13 `concurrent` records); the thread names
  are identical in 100 % of aligned records. The scheduler that `IIpMonitoringDaoTest` starts (hourly
  cron) also outlives its class ([FINDINGS.md §2](FINDINGS.md#2-concurrency)); no run of this study
  spanned minute 3 of an hour (section 1), so it never fired.
- **No rate-limited loggers** (no markers).
- **CPU count:** with `--cpus=1` the logs are as stable as with all CPUs (3.5).

## 5. Estimate for the whole suite

The whole suite is every class `gradle test` runs: 82 test classes with 942 test methods (2
`@Ignore`d; no parameterised tests), of which 39 classes / 666 tests start a Spring Boot application
context. Its cost was estimated in [Step 7](../../procedure/cost-gate.md) without running it, from
the reference run and from two classes timed alone: about **6–9 minutes** and **250–450 MB** per run
at `LOG_LEVEL=DEBUG` (0.7–1 GB at `TRACE`). Gradle's start-up and the JVM take about 8 seconds of a
run (a 17-test plain unit class ran in 9 s). It needs network access; the tests that cannot run
reproducibly are listed in [SCHEMA.md §8](SCHEMA.md#8-known-gaps).

| Aspect | Measured on the selection | Estimate for the whole suite (82 classes, 942 tests) |
|---|---|---|
| Outcomes | identical in 5 runs | Likely identical for the classes that need no network; not measured. Classes that call live services (json-schema.org meta-schemas, httpbin.org, www.example.org) depend on those services |
| Application records and test-thread sessions | 100 % same template sequence at L4 | Same, as long as the sessions are not affected by 4.3 |
| Value variation | 26 application sessions (PID, date) | Every Spring context start logs the PID: about 39 contexts, so about 39 more sessions need L4 |
| Timing-dependent records | 1 session (`ActuatorPrometheusTest`) | Expect more `concurrent` records. Every class that starts the monitoring scheduler is in the selection, but `IIpMonitoringDaoTest`'s hourly scheduler logs in any run that spans minute 3 of an hour, which a longer run does more often; `MetadataControllerTest` and `MetadataControllerTestV2`, not in the selection, make the application log on Tomcat request threads ([FINDINGS.md §2](FINDINGS.md#2-concurrency)). Filtering on `test_thread` removes them |
| Order dependence (4.3) | Up to 2.3 times more records when a class runs alone | **Large**: after the first Spring context nearly all later classes lose their DEBUG lines. A whole-suite run is not comparable to a selection run at the record level, only at the test-outcome level |
| Duration, size | 78–83 s, about 56 MB (10 + 45) | 6–9 min and 250–450 MB per run at DEBUG (Step 7 estimate; not run) |

## 6. Recommendations for using these logs

- Align sessions on `session.key`; it exists in every run for every test.
- Use `ext.location_id` as the event key (identical in 100 % of test sessions in both streams);
  `statement_id` is also stable for test sessions, but not for sessions at process and class scope.
- Mask at **L4** before comparing message texts; L2 alone leaves the PID and date. Do not compare
  the object hashes (`MetastoreConfiguration@…`) across runs.
- Use `attribution = test_thread` only, to leave out the scheduler records of
  `ActuatorPrometheusTest` (4.2).
- Treat `Headers = [` lines of MockMvc `print()` and the Prometheus scrape of
  `ActuatorPrometheusTest` as run-dependent data; drop them or compare by count.
- **Fix the selection and its order** when comparing runs (4.3): records of one test depend on the
  classes that ran before it in the same JVM. `LOGEXTRACT_ROOT_LEVEL` (e.g. `OFF`) sets the same
  root level for the whole run and should remove this effect; that setting was not part of this
  study.
- Check that the live hosts used by `DownloadUtilTest` and `JsonUtilsTest` are reachable before a
  run; a failing download changes both the logs and the outcome.

## 7. Reproducing

All commands from the repository root (`log-extraction-projects/`). The image is
built once (see [USAGE.md §1](USAGE.md#1-build-the-image)). The series of this study was run with
the per-project run scripts that these `tools/` commands replaced, with a fresh container for each
run (section 1); how [tools/run-repeated.sh](../../tools/run-repeated.sh) places runs in containers
is described in its header.

```bash
docker image inspect --format '{{.Id}}' metastore2-test-logs
```

Five runs (about 8 minutes):

```bash
tools/run-repeated.sh metastore2
```

Experiment B (about 4.5 minutes):

```bash
tools/run-repeated.sh metastore2 -n 2 --prefix slow -- --cpus=1
```

Experiment C (17 containers, about 4.5 minutes):

```bash
for c in $(grep -v '^\s*#' projects/metastore2/scripts/sample-classes.txt); do
  tools/run.sh metastore2 --out data/metastore2/runs/isolated/${c##*.} TEST_CLASSES=$c RUN_LABEL=isolated-${c##*.}
done
```

The series of the per-test metrics (section 3.2), three runs in one container, each validated, then
its analysis (this overwrites `run-1` … `run-3` and `runs/determinism-report.json`):

```bash
tools/run-repeated.sh metastore2 --classes-file projects/metastore2/scripts/sample-classes.txt --validate
```

```bash
python3 projects/metastore2/analysis/determinism.py data/metastore2/runs/run-{1,2,3} --json data/metastore2/runs/determinism-report.json
```

Validation of every run (needs `pip install jsonschema referencing`; run from `log-extraction-projects`,
one run at a time):

```bash
python3 log-record-standard/tools/validate.py data/metastore2/runs/run-1 --extension projects/metastore2/schema/log-record.schema.json
```

Analysis (a few seconds each):

```bash
python3 projects/metastore2/analysis/determinism.py data/metastore2/runs/run-{1,2,3,4,5} --json data/metastore2/runs/determinism-report.json
```

```bash
python3 projects/metastore2/analysis/determinism.py data/metastore2/runs/run-1 data/metastore2/runs/run-2 data/metastore2/runs/slow-1 data/metastore2/runs/slow-2 --json data/metastore2/runs/determinism-report-slow.json
```

```bash
python3 projects/metastore2/analysis/isolation.py data/metastore2/runs/run-1 data/metastore2/runs/isolated --json data/metastore2/runs/isolation-report.json
```

The runs (`runs/warmup`, `run-1` … `run-5`, `slow-1`, `slow-2`, about 60 MB each, and
`runs/isolated/`, 63 MB for the 17 classes) and the three reports are in `data/metastore2/runs/`;
they are git-ignored and excluded from the Docker build context. The series of the per-test metrics
writes to the same `run-1` … `run-3` and `runs/determinism-report.json`, so it replaces those runs
and that report of the five-run series.
