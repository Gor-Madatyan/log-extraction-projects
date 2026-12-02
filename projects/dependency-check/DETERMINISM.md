# Determinism of the extracted logs

Does running the same tests again produce the same logs? This page answers that for
dependency-check by running **every unit test of the five modules five times** in identical
containers and comparing the output, session by session.

**Short answer.**

- **Test outcomes and execution order: identical** in all 5 runs (3,853 tests, all passing apart
  from 3 that need `dotnet` and 5 `@Disabled` ones).
- **`harness-logs.jsonl`: 100 % identical**, raw text included (15,781 records per run).
- **`app-logs.jsonl`: everything emitted on the test's own thread is identical** in event
  sequence in all 5 runs (7,753 records per run); its text is identical once run-specific values
  (temp-directory names, lock ids, temp-file suffixes, timestamps) are masked.
- **The only structural variation** comes from one source: `CveDB.finalize()`, which the JVM's
  garbage collector runs on its `Finalizer` thread at unpredictable moments. Its records land in
  whichever test happens to be running, and their number can change from run to run. Drop
  `thread.name == "Finalizer"` (or keep `session.attribution == "test_thread"`) and every session
  matches.

Contents:
[1 Setup](#1-setup) ·
[2 Method](#2-method) ·
[3 Results](#3-results) ·
[4 Sources of non-determinism](#4-sources-of-non-determinism) ·
[5 Recommendations](#5-recommendations-for-using-these-logs) ·
[6 Reproducing](#6-reproducing)

## 1. Setup

| | |
|---|---|
| System under test | OWASP dependency-check `13.0.1-SNAPSHOT`, commit `d6c51356` |
| Image | `dependency-check-test-logs` ([Dockerfile](Dockerfile)), JDK 25.0.1 (Eclipse Adoptium), Go 1.22.2, Maven offline, Go module cache only (`GOPROXY=off`) |
| Host | Docker Desktop 29.9.3, aarch64, 6 vCPU, 4 GB |
| Selection | `TEST_SCOPE=unit`: every unit-test class of `utils`, `core`, `cli`, `ant`, `maven` (Surefire's default includes; the `*IT` integration tests are not included, see §5) |
| Runs | 5, back to back, fresh container each, all other variables at their defaults (`LOG_LEVEL=DEBUG`) |
| Duration | 28–89 s per run (§4.5) |

The full unit suite was used because it is fast (about half a minute to a minute and a half per
run). The integration tests were left out because many of them download live NVD data, which
would vary by itself and needs an API key.

An earlier series of 5 runs on the image **before `go` was added** gave the same conclusions;
where its numbers differ they are mentioned below as "first series".

## 2. Method

[analysis/determinism.py](analysis/determinism.py) loads the 5 runs and aligns their sessions on
`session.key` (the JUnit unique id, stable across runs). For each session and stream it checks, in
increasing strictness:

| Check | Same in all 5 runs… |
|---|---|
| count | number of records |
| multiset | multiset of event templates (`logger` + `message_template`, order ignored) |
| template sequence | ordered sequence of event templates |
| event keys | ordered sequence of `statement_id` / `ext.location_id` (what sequence-based detectors consume; no masking) |
| L0 … L4 | ordered sequence of rendered messages: L0 raw, then masking timestamps (L1), ids (L2), temp paths / ports / IPs (L3), all numbers (L4) |

The masks are those of the LogPath standard
([README §13](../../log-record-standard/README.md#13-comparing-runs-normalisation-masks)), plus one
dependency-check rule at L2: `dctemp<UUID>` temp-directory names (§4.4). Where a session varies,
the tool finds which templates differ in count, which only change order, and which mask level first
makes the messages equal. It also recomputes everything for three filtered views: test-thread
records only, records grouped by test class, and both.

## 3. Results

### 3.1 Tests and volume

| | Run 1 | Run 2 | Run 3 | Run 4 | Run 5 |
|---|---|---|---|---|---|
| Exit code | 0 | 0 | 0 | 0 | 0 |
| Tests passed / failed / aborted / skipped | 3,845 / 0 / 3 / 5 | same | same | same | same |
| `app-logs.jsonl` records | 7,865 | 7,865 | 7,865 | 7,865 | 7,865 |
| … on the test thread | 7,753 | 7,753 | 7,753 | 7,753 | 7,753 |
| … on other threads (`concurrent`) | 112 | 112 | 112 | 112 | 112 |
| … of which `Finalizer` thread | 53 | 53 | 53 | 53 | 53 |
| App sessions with records | 585 | 584 | 584 | 588 | 587 |
| `harness-logs.jsonl` records | 15,781 | 15,781 | 15,781 | 15,781 | 15,781 |
| `validate.py` | OK | OK | OK | OK | OK |

- Every test has the same outcome in every run, and the execution order is identical. The 3
  aborted tests are `AssemblyAnalyzerTest` (needs `dotnet`, by its own assumption), the 5 skipped
  ones are `@Disabled` in the source.
- Record counts are equal in this series, but the number of application **sessions** is not: the
  same finalizer records fall into different tests (§4.1). In the first series even the counts
  differed (7,836 or 7,862 records: 27 or 53 `Finalizer` records).
- Application logs: 595 sessions across all runs (583 present in every run), 381 distinct event
  templates, 223 code locations, 400 `statement_id` values. All 381 templates occur in every run,
  with the same frequency.
- Harness logs: 4,036 sessions; 15,768 lifecycle records and 13 `stdout` lines of test code.

### 3.2 Session level

Share of application-log sessions that are the same in all 5 runs:

| Check | All records | Test thread only | By test class, test thread only |
|---|---|---|---|
| Sessions | 595 | 583 | 99 |
| Same record count | 93.1 % | 100 % | 100 % |
| Same template sequence | 93.1 % | **100 %** | **100 %** |
| Same `ext.location_id` sequence | 93.1 % | **100 %** | – |
| Same `statement_id` sequence | 92.9 % | 99.8 % (1 session, §4.3) | – |
| Identical raw text (L0) | 76.8 % | 81.0 % | 71.7 % |
| … after masking timestamps (L1) | 76.8 % | 81.0 % | 71.7 % |
| … + ids (L2) | 91.3 % | 96.9 % | 93.9 % |
| … + paths, ports (L3) | 92.4 % | 98.8 % | 96.0 % |
| … + numbers (L4) | 93.1 % | **100 %** | **100 %** |

All 41 sessions that vary structurally do so because of `Finalizer`-thread records (§4.1); 12 of
them exist only in some runs because their only application records are such lines. Without the
`Finalizer` thread (but keeping the Engine's analyzer threads), every session has the same
`location_id` sequence. (First series: 35 varying sessions, same cause.)

The harness stream needs no table: all 4,036 sessions are identical in every check, including raw
text, in every view. Lifecycle messages carry no durations or ids in their text (`duration_ms` is a
separate field), and the 13 `stdout` lines of test code are constant.

### 3.3 Record level

Inside the 554 application sessions whose template sequence is the same in every run, 6,213
records were aligned position by position across the 5 runs:

| | Records |
|---|---|
| Identical message text in all 5 runs | 5,876 (94.6 %) |
| Equal after masking ids (L2) | 316 |
| Equal after masking temp paths (L3) | 8 |
| Equal after masking numbers (L4) | 8 |
| Equal after masking timestamps (L1) | 5 |
| Not equalised by any mask | 0 (93 with the standard masks only, §4.4) |
| Same thread (pool numbers masked) | 100 % |

## 4. Sources of non-determinism

### 4.1 GC finalizer: `CveDB.finalize()` (the only structural source)

`CveDB` (the vulnerability-database access class) overrides `finalize()`:

```java
protected void finalize() throws Throwable {     // CveDB.java:355
    LOGGER.debug("Entering finalize");
    close();
    super.finalize();
}
```

The JVM runs finalizers on its `Finalizer` thread whenever the garbage collector has found an
unreachable `CveDB`, which depends on heap pressure and GC timing, not on the test. Consequences:

- **Where** they appear varies: each record lands in whichever test session is active at that
  moment (`session.attribution = "concurrent"`, `thread.name = "Finalizer"`). In run 1 most of
  them fall into `AbstractSuppressionAnalyzerTest` and `CpeMemoryIndexTest`; in run 3 into
  `VersionFilterAnalyzerTest` and `NvdApiDataSourceTest`.
- **How many** appear before the JVM ends can vary: 41 `Entering finalize` lines in every run of
  this series, but 15 or 41 in the first series (the 26-record difference between its runs).
- **Two `CveDB` instances per run are never closed by their test.** For those, `finalize()` runs
  the full close sequence (`Closing database`, `Cache cleared`, `Connection closed`,
  `Resources released`, `DriverLoader`'s `Begin/End deregister driver`): 12 records per run, always
  present, but in different tests (`CpeMemoryIndexTest` in runs 1, 2 and 4; `NvdApiDataSourceTest`
  in run 3; `CpeMemoryIndexTest` and `UrlEcosystemMapperTest` in run 5). This is a real resource
  leak in the tests (a database opened and not closed), and the logs show it.

No other thread varies in what it logs: the Engine's analyzer pools (`pool-N-thread-M`, in
`EngineTest` and `HintAnalyzerTest`), the HTTP client's dispatcher (`NvdApiDataSourceTest`) and
the thread that reads the `go` process's output (`GolangModAnalyzerTest`) emit the same 59 events
(same templates, same sessions) in every run; only pool numbers and run-specific values (§4.4)
differ.

### 4.2 Analyzer thread pool: order between two dependencies

`HintAnalyzerTest#testAnalyze` makes the Engine analyse two dependencies (Guice, Spring) on two
pool threads. Their CPE search queries are logged in either order: Guice first in runs 1–4,
Spring's and Guice's interleaved differently in run 5 (and in the first series).
Both queries come from the same statement, so the `ext.location_id` sequence is identical anyway;
the `statement_id` sequence shows the swap because each query is concatenated into the message
(§4.3). This is one of the two sessions whose `statement_id` sequence varies once the finalizer is
removed. The other pool-thread records were in the same order in all runs, but nothing guarantees
that.

### 4.3 Concatenated messages: `statement_id` changes, `location_id` does not

Some statements build their message with `+`, so `message_template` contains data. One of them
contains a **run-specific** value:

```java
LOGGER.debug("ZipSlip detected\n-Destination: " + destPath + "\n-Path: " + file);   // ExtractionUtil.java:180
```

`destPath` is a random temp directory, so `ExtractionUtilTest#testExtractFilesUsingFilter` gets a
different `statement_id` for this record in every run, while its `ext.location_id`
(`70087b2b4737bcbd`) is the same. This is the 1 test-thread session in §3.2 whose `statement_id`
sequence varies. Overall the application logs used 400 `statement_id` values for 223 code
locations.

### 4.4 Run-specific values (equalised by masks)

| Value | Example | Records | Mask |
|---|---|---|---|
| Write-lock id (32 hex) | `Lock file created (main) 14a6c6e2…25e4 @ 2026-11-27 17:54:14.414` (`WriteLock`) | 224 | L2 hex |
| Temp directory `dctemp<UUID>` | ``Temporary directory is `/workspace/core/target/temp/dctempbbe18bf1-…` `` (`FileUtils`, `Settings`, `RetireJsAnalyzer`, `Engine`, `GolangModAnalyzer`…) | 88, + 8 that also need L4 | L2, project rule |
| OSS Index cache id | `OSS Index Cache: …` | 4 | L2 |
| Temp-file suffix | `copying hosted suppressions file … to /tmp/dc-basesuppressions16485196445607602947.xml` | 8 | L3 `/tmp` path |
| Timestamps | `RetireJSDataSource last updated: 2026-11-27T17:54:05.091Z, now: …` (`LocalDataSource`) | 5 | L1 |
| Port of a test's local mock HTTP server | `ex-0000000008 http://localhost:41523 responded with status 503; …` (HttpClient, `NvdApiDataSourceTest`) | 2 per run | L3 port |
| Durations | `Check for updates complete (8 ms)` (`Engine`) | 2 per run | L4 |

The "Records" column counts aligned records of template-stable sessions (§3.3); the port and
duration lines sit in sessions that the finalizer already makes unstable in this series. The
`dctemp<UUID>` names defeat the standard's UUID mask, which requires a word boundary before the
UUID: with the standard masks only, 93 records are not equalised by any level
([runs/determinism-report-standard-masks.json](runs/determinism-report-standard-masks.json)).

### 4.5 Run time (does not affect the logs)

Runs took 28–89 s. Almost all of the difference is one live request to Maven Central in
`CentralSearchTest` that sometimes takes about 30 s instead of under 1 s (`testMultipleReturns`
and `testValidSha1` in run 3, `testMissingSha1` in run 4). Those tests passed and logged the same
records every time. Tests that call remote services (Maven Central, OSS Index, NVD) can however fail
or skip when the service is unreachable, which would change their sessions; in these runs that did
not happen. The Go analyzer does not use the network in a run (`GOPROXY=off`, module cache filled
at image build).

### 4.6 What is *not* a source of variation here

- Test outcomes, test order, and the number of test JVMs.
- The harness itself: lifecycle records, session structure, phases, routing to app / harness.
- Thread assignment: every aligned record ran on the same thread (pool numbers aside).
- Library logging: the 10 `app_library` records (Lucene, open-vulnerability-clients, HttpClient,
  Maven's `SystemStreamLog`) are the same events in every run; only the mock-server port differs.
- The Go analyzer: `GolangModAnalyzerTest` logged the same 108 records in every run.
- Hash-ordered collections and identity hashes: none showed up in the application logs.

## 5. Recommendations for using these logs

1. **Filter the finalizer.** Drop records with `thread.name == "Finalizer"` before building
   sessions or comparing runs. They are triggered by the garbage collector, not by the test that
   happens to contain them. Alternatively keep only `session.attribution == "test_thread"`, which
   also drops the (deterministic) analyzer-pool records.
2. **Use `ext.location_id` as the event key** for sequence models and cross-run comparison. It was
   stable in every session once the finalizer is removed; `statement_id` additionally changes with
   concatenated data (§4.2, §4.3).
3. **Mask before comparing text.** Apply the standard's masks L1–L3 plus the `dctemp<UUID>` rule;
   L4 (all numbers) is only needed for durations and numbered temp files.
4. **Group by `session.id` or `session.class_session_id`; align runs by `session.key`.** All
   sessions exist in every run once finalizer lines are removed.
5. **Treat network tests separately.** `CentralSearchTest`, `NexusV3SearchTest`,
   `OssIndex*`, `NodeAuditSearchTest` and the `*DataSource*` tests depend on remote services and
   are the most likely to change between runs over time, even though they did not here.
6. **Integration tests were not studied.** Many download live NVD data; their logs will depend on
   the data downloaded and on rate limiting, so expect more variation there.

## 6. Reproducing

From the repository root (`log-extraction-projects/`), after building the image ([USAGE.md §1](USAGE.md#1-build-the-image)):

```bash
projects/dependency-check/scripts/run-repeated.sh 5 data/dependency-check/runs
```

```bash
python3 projects/dependency-check/analysis/determinism.py data/dependency-check/runs/run-{1,2,3,4,5} --json data/dependency-check/runs/determinism-report.json > /dev/null
```

`run-repeated.sh` runs `TEST_SCOPE=unit` by default; set `CLASSES_FILE=projects/dependency-check/scripts/sample-classes.txt`
(or `TEST_CLASSES=…`) for a smaller selection. The report holds every number on this page:
`tests`, then per stream the session-level checks, `event_keys`, `record_level`, `views` and
examples. Each run directory also passes the standard's validator.
