# Determinism study: hakunapi

Question: does running the same tests again produce the same logs, and where it does not, why?
Method and section order: [determinism study](../../procedure/determinism-study.md)
([Step 8](../../PROCEDURE.md#step-8-run-repeatedly-and-analyse) of the procedure).

**Short answer**

- **Outcomes: deterministic.** Three whole-suite runs give the same 31 tests, all passed, in the
  same execution order.
- **Harness stream (`harness-logs.jsonl`): deterministic up to timestamps.** 784 records and 40
  sessions in every run; 100 % of the sessions have the same template sequence, 92.5 % identical
  messages as written, 100 % after masking timestamps (L1). The only variable value is the
  `"timeStamp"` of the GeoJSON responses that `OgcApiFeaturesPart1CoreTest` logs.
- **Application stream (`app-logs.jsonl`): the events are deterministic, three tests' texts are
  not.** 318 records and 26 sessions in every run; 100 % of the sessions have the same record count
  and template sequence, and all 29 templates occur in every run with the same frequency. Of the 31
  tests, 26 produce application logs; all 26 have the same template sequence in all runs, 23
  (88.46 %) the same messages as written. Message texts are identical in 88.46 % of the sessions
  as written, 92.31 % after masking paths (L3), 100 % after masking numbers (L4).
- **What the variation depends on:** object identity hashes (HikariCP's statement proxies and the
  SQLite connection) and a JUnit `TemporaryFolder` path in the application stream, the time of the
  response in the harness stream. Nothing depends on threads (every record is on the test thread),
  on timing (slowed-down runs give the same logs), on the network or on the order of tests.
- **For anomaly detection:** use `ext.location_id` as the event key (100 % of the sessions
  identical), align sessions on `session.key`, and mask before comparing texts (section 6).
- **Whole suite:** run in full, so there is no estimate to extrapolate (section 5). Experiment B
  (slowed down) was run on the whole suite; experiment C (isolated classes) applies to a selection
  and was not run.

## 1. Setup

| Item | Value |
|---|---|
| System under test | hakunapi, modules `hakunapi-source-gpkg`, `hakunapi-simple-webapp-jakarta` and its integration tests in `hakunapi-simple-webapp-test-jakarta`, version 2.1.0-SNAPSHOT, upstream commit `8a24c0ee9e2649c4e4f81bd4aee40be2e0d1f3d0` |
| Image | `hakunapi-test-logs`, id `sha256:07c50fbd9c201b2ddd8d237fa97a4436b697478f682b47e367cd52e8a06ad5d3`, created 2026-12-17 08:07:28 UTC, JDK 25.0.1 (Eclipse Adoptium) |
| Host | Apple Silicon Mac, Docker Desktop with 6 CPUs and 4.1 GB; container `Linux 7.0.14-linuxkit aarch64` |
| Selection | The whole suite: empty `TEST_CLASSES`, `TEST_SCOPE=all`, the three modules of `TEST_MODULES`: 6 test classes, 31 tests, 3 test JVMs |
| Settings | defaults (`LOG_LEVEL=DEBUG`, `LOGEXTRACT_ROOT_LEVEL=INFO`, console captured, phase agent on) |
| Runs | three runs back to back in one container (`runs/run-1` … `runs/run-3`), 2026-12-17 08:32–08:33 UTC; experiment B: two runs with `--cpus=1` in one container (`runs/slow-1`, `runs/slow-2`), 08:33–08:35 UTC |
| Duration per run | 8.8, 7.8 and 8.2 s (`run.json` start to finish); 28 s for the series of three. Slowed down: 19.9 and 19.8 s |
| Validation | `validate.py` prints `OK` without warnings for all five runs; every `run.json` has `complete: true` and `exit_code: 0` |
| Analysis | `python3 projects/hakunapi/analysis/determinism.py data/hakunapi/runs/run-{1,2,3} --json data/hakunapi/runs/determinism-report.json`, from the repository root (section 7) |

`runs/` is `data/hakunapi/runs/` in the repository (git-ignored).

## 2. Method

`determinism.py` aligns sessions across runs on `session.key` (the JUnit unique id) and compares, per
session and per stream, in increasing strictness: record count; multiset of event templates;
template sequence (logger + `message_template`; console lines by record type and masked text);
event-key sequence (`statement_id`, `ext.location_id`); rendered messages at the mask levels of the
[standard's masks](../../log-record-standard/docs/comparing-runs.md): L0 raw, L1 timestamps, L2 ids
(UUID, object id, hex, hexadecimal `@hash`), L3 temp paths and ports, L4 every remaining number. The
L2 patterns this project uses are the `MASKS` list of [analysis/determinism.py](analysis/determinism.py).
A session is "equal" when it is equal in all runs compared.

Per-test metrics ([determinism study, 8.3](../../procedure/determinism-study.md#83-per-test-metrics))
come from the report's `per_test` section: the unit is one test method (its `session.key`); a test
"produces logs" when at least one `app-logs.jsonl` record is attributed to its session in every run;
it is deterministic raw when its application messages, unmasked, form the same sequence in every
run, and deterministic by template when its template sequence does.

Filtered views: **test thread only** (records with `session.attribution != "concurrent"`) and
**by test class** (all records of a class in one sequence). There is no rate-limited logger and no
SLF4J marker in hakunapi ([FINDINGS.md](FINDINGS.md#6-external-needs-and-timing-dependent-logging)),
so there is no "without ONCE" view.

## 3. Results

### 3.1 Tests and volume per run

| Run | Exit | Tests (passed / failed / aborted / skipped) | `app-logs.jsonl` records / MB | `harness-logs.jsonl` records / MB | Duration |
|---|---|---|---|---|---|
| run-1 | 0 | 31 (31 / 0 / 0 / 0) | 318 / 0.63 | 784 / 1.59 | 8.8 s |
| run-2 | 0 | 31 (31 / 0 / 0 / 0) | 318 / 0.63 | 784 / 1.59 | 7.8 s |
| run-3 | 0 | 31 (31 / 0 / 0 / 0) | 318 / 0.63 | 784 / 1.60 | 8.2 s |

The application stream holds 313 `app` and 5 `app_library` records (HikariCP), all `log` records
captured through Log4j 2: 258 in `before_each` (the start-up of the service that `JerseyTest` runs
for every test, [SCHEMA.md §4](SCHEMA.md#4-session-mapping)) and 60 in `test_body`. Every record of
both streams is on the test thread `main`; none is `concurrent`. Each run directory, with `raw/`,
is 3.2 MB.

### 3.2 Per-test metrics

On the whole suite, three runs:

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---|---|---|
| Tests executed | 31 | 100 % | |
| Tests that produce logs | 26 | 83.87 % | 100 % |
| Deterministic, raw | 23 | 74.19 % | 88.46 % |
| Deterministic, template | 26 | 83.87 % | 100 % |

No test produces logs in some runs only. The five tests without application logs are the three
tests of `ResultSetValueProviderDateTest` (plain unit tests against in-memory SQLite) and
`HakunaContextListenerTest#testApplyAppJson` and `#testOverrideWithAppJson`. The three tests that
are not deterministic raw differ in values only (section 4):
`GpkgSimpleSourceTest#testParsingFeatureType` and `#testReadingFeatures` (4.1, 4.2) and
`UnknownSridStartupTest#testCollectionSridMissingFromGlobalSridFailsStartup` (4.3).

### 3.3 Session level

| Check | Application: 26 sessions | Harness: 40 sessions |
|---|---|---|
| Present in all runs | 100 % | 100 % |
| Same record count | 100 % | 100 % |
| Same multiset of templates | 100 % | 100 % |
| Same template sequence | 100 % | 100 % |
| Identical messages, L0 (as written) | 88.46 % | 92.50 % |
| L1 (timestamps masked) | 88.46 % | 100 % |
| L2 (+ ids) | 88.46 % | 100 % |
| L3 (+ paths, ports) | 92.31 % | 100 % |
| L4 (+ numbers) | 100 % | 100 % |
| Same `ext.location_id` sequence | 100 % | 100 % of the 22 sessions that have one |
| Same `statement_id` sequence | 92.31 % | 86.36 % of the 22 sessions that have one |

`statement_id` is less stable than `location_id` where a statement logs a rendered string with no
placeholder, so its template is the data: `GpkgSimpleSource`'s `LOG.info(ps.toString())` in the
application stream (4.1) and the tests' `LOG.info(response)` in the harness stream (4.4)
([SCHEMA.md §5](SCHEMA.md#5-ext-fields-of-records)).

The filtered views change nothing: with the test thread only the figures are the ones above (there
are no `concurrent` records). By test class, the application stream has 5 sessions, all with the
same template sequence, 60 % identical as written, 80 % at L3 and 100 % at L4; the harness stream
has 9, all with the same template sequence and identical at L1.

### 3.4 Record level

In the application stream all 318 records align one to one across the runs. 98.43 % have identical
messages; the other 5 differ only in values: 3 in numbers (the decimal identity hashes of 4.1,
removed at L4), 1 in ids (4.2, L2) and 1 in a temp path (4.3, L3). In the harness stream 784
records align; 99.62 % are identical and the other 3 differ in timestamps (4.4, L1). The thread
name is the same in 100 % of the aligned records.

### 3.5 Experiments B and C

**B. Slowed down** (`--cpus=1`, `runs/slow-1`, `runs/slow-2`), compared with `run-1` and `run-2`
(`data/hakunapi/runs/determinism-report-slow.json`): each run takes about 20 s instead of 8, and
every figure of sections 3.1–3.4 is the same: 31 passed tests in the same order, 318 / 784 records,
100 % of the sessions with the same template sequence, the same per-test metrics, no `concurrent`
record. FINDINGS expected HikariCP's background threads to make the logs timing-dependent
([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)); at the default
levels they write nothing, so there is nothing for the timing to change.

**C. Isolated classes:** not run. It applies when the study uses a selection, and the whole suite
was run.

## 4. Sources of non-determinism

All four sources are values in otherwise identical records; no record appears, disappears, moves
or changes session between runs.

### 4.1 HikariCP statement proxies: decimal identity hashes (value)

`GpkgSimpleSource` logs the prepared statement it runs with `LOG.info(ps.toString())`
(`src/hakunapi-source-gpkg/.../GpkgSimpleSource.java`, line 550 at the pinned commit), and
`GpkgSimpleFeatureProducer` with `LOG.info("{}", ps.toString())` (line 67). The statement is
HikariCP's proxy, whose `toString()` is `HikariProxyPreparedStatement@` followed by
`System.identityHashCode` in **decimal**, then `wrapping` and the driver's rendering of the SQL. The
hash changes in every JVM. 3 records in the 2 `GpkgSimpleSourceTest` tests that read the GeoPackage.
The project's L2 pattern for hashes matches `@` with 4–8 hexadecimal characters, so this is removed
only at L4. Because the first statement has no placeholder, its `statement_id` changes too; its
`location_id` does not.

### 4.2 The SQLite connection in HikariCP's pool start-up (value)

When `GpkgSimpleSourceTest#testParsingFeatureType`, the first test of the class, opens the pool,
HikariCP logs `{} - Added connection {}` on the test thread with the SQLite driver's
`JDBC4Connection`, whose default `toString()` ends in a hexadecimal identity hash. 1 record.
Removed at L2.

### 4.3 `TemporaryFolder` path (value)

`UnknownSridStartupTest` writes its configuration into a JUnit `TemporaryFolder`
(`/tmp/junit<random>/junit<random>/`) and points `hakuna.config.path` at it;
`HakunaContextListener` logs `"{} = {}"` with the property and the path (line 285). 1 record in
`#testCollectionSridMissingFromGlobalSridFailsStartup`. Removed at L3.

### 4.4 Response time stamps logged by tests (value, harness stream)

`OgcApiFeaturesPart1CoreTest` logs every response body it receives (`LOG.info(response)`). The
GeoJSON writer ends each item or collection response with
`"timeStamp"` set to `Instant.now()` (`src/hakunapi-geojson/.../hakuna/HakunaGeoJSONWriter.java`,
line 84), so the three item tests (`testCollectionsAallonmurtajaItems`, `…Items1`, `…Items2`) log a
different text in every run: 3 records, 3 sessions. Removed at L1.

### 4.5 Not sources of variation

- **Outcomes and order of tests**: identical in all runs (one JVM per module, run one after another,
  no parallel execution, JUnit 4's fixed method order).
- **Threads**: every record is on the test thread. Jersey's in-memory connector serves each request
  on the test thread ([FINDINGS.md §2](FINDINGS.md#2-concurrency)), and HikariCP's and GeoTools'
  threads write nothing at the default levels.
- **Timing**: experiment B changes nothing (section 3.5); there are no rate-limited loggers,
  retries or timeouts.
- **Which events are logged**: the same 29 application templates with the same frequencies in
  every run, and the same harness templates.
- **The network**: none is used (check V11 ran the suite with `--network none`).
- **Files left in the container by earlier runs** (the SQLite native library, GeoTools' EPSG
  database, [SCHEMA.md §8](SCHEMA.md#8-known-gaps)): the first run of the series logs the same
  records as the later ones, at the captured levels.
- **System properties shared between tests** ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)):
  they make a test's logs depend on the tests before it, but that order is the same in every run of
  the whole suite.

## 5. Estimate for the whole suite

Not needed: the whole suite was run (section 1). One run takes about 8–9 s and writes 2.2 MB of
JSONL (3.2 MB with `raw/`).

Running it followed from the [cost gate](../../procedure/cost-gate.md)
([Step 7](../../PROCEDURE.md#step-7-decide-what-to-run-repeatedly)): the representative selection of
Step 6 ([scripts/sample-classes.txt](scripts/sample-classes.txt)) already holds every test class of
the three modules in scope, so the verification runs measured the whole suite itself (31 tests,
about 8 s, 2.2 MB of JSONL), far within the 5 minutes / 1 GB rule, and the suite needs no network.

## 6. Recommendations for using these logs

- **Align** application and test records on `session.key`; join outcomes on `session.id` /
  `session.class_session_id` ([USAGE.md, reading the logs](USAGE.md#6-reading-the-logs)).
- **Event key:** `ext.location_id` (100 % of the sessions identical as is, in both streams).
  `statement_id` only for statements that use `{}` placeholders.
- **Phases:** most application records of the integration tests are in `before_each`, because the
  service starts once per test there; do not filter on `test_body` alone.
- **Masks** before comparing texts: standard masks L0–L4
  ([comparing-runs.md](../../log-record-standard/docs/comparing-runs.md)) with this project's L2
  patterns from [analysis/determinism.py](analysis/determinism.py), plus one more L2 pattern for
  HikariCP's decimal hashes: `\b(HikariProxy\w+)@\d+` → `\1@<HASH>`. With it, application sessions
  are identical in 96.15 % at L2 and 100 % at L3, so the number mask (L4), which also hides real
  differences in counts and coordinates, is not needed.
- **Use the same log levels in every run you compare.** A lower `LOGEXTRACT_ROOT_LEVEL` lets
  HikariCP's background threads log, and their records vary in number and position
  ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)).
- **Order by `seq`**, not by `timestamp` ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)).

## 7. Reproducing

From the repository root. Build the image (about 3 minutes from scratch, a few seconds when every
layer is cached). A rebuild from the cache keeps the layers and the creation time of section 1 but
gets a new image id, so compare `docker image inspect --format '{{.Created}}'`, not the id:

```bash
tools/build.sh hakunapi
```

The series (about 30 s; selection, image and validator come from [run.env](run.env)):

```bash
tools/run-repeated.sh hakunapi --suite
```

Experiment B (about 40 s):

```bash
tools/run-repeated.sh hakunapi -n 2 --prefix slow --suite -- --cpus=1
```

Validate every run (a few seconds each):

```bash
for r in run-1 run-2 run-3 slow-1 slow-2; do uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/hakunapi/runs/$r --extension projects/hakunapi/schema/log-record.schema.json; done
```

Analyse:

```bash
python3 projects/hakunapi/analysis/determinism.py data/hakunapi/runs/run-{1,2,3} --json data/hakunapi/runs/determinism-report.json
```

```bash
python3 projects/hakunapi/analysis/determinism.py data/hakunapi/runs/run-1 data/hakunapi/runs/run-2 data/hakunapi/runs/slow-1 data/hakunapi/runs/slow-2 --json data/hakunapi/runs/determinism-report-slow.json
```

The runs are in `data/hakunapi/runs/`, the reports in `data/hakunapi/runs/determinism-report.json`
and `determinism-report-slow.json` (all git-ignored). The per-test metrics of section 3.2 are under
`per_test` in each report.
