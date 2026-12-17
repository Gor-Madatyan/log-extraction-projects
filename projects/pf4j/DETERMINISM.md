# pf4j: how deterministic are the extracted logs?

The whole pf4j test suite was run five times with the same Docker image, and the logs of the five
runs were compared record by record ([procedure, Step 8](../../PROCEDURE.md#step-8-run-repeatedly-and-analyse)).

> These runs were made with the pre-standard harness, so the field names in sections 2–4 are the
> old ones; [section 1](#field-names-of-these-runs) maps them to the standard.

**Short answer:** the logs are structurally deterministic. What varies is the text inside some
messages.

- **Outcomes:** the same in all five runs: 341 tests found, 339 passed, 2 skipped (Windows-only),
  0 failed.
- **Harness stream:** the same lifecycle events, outcomes and printed lines in every run; only the
  per-run fields (ids, timestamps, durations) differ.
- **Application stream:** the same records, in the same order, from the same statements, in the
  same tests and phases (4,571 of 4,571 positions across both files); the `statement_id` sequence of
  every test session is identical. The message text differs in 1,377 of 3,115 application records
  (44%); after masking temporary directories and UUIDs, in 149 (4.8%), and 188 of the 195 test
  sessions with application logs have identical message sequences.
- **What the variation depends on:** random values that the tests generate (temporary directory
  names, UUIDs), and, in 7 tests, the order in which pf4j finds plugins, which depends on a tie
  between file modification times.
- **Whole suite:** run in full; there is no estimate to make.

## 1. Setup

| | |
|---|---|
| System under test | pf4j, module `pf4j`, commit `beb5980` |
| Harness | capture code from branch `log-extraction` (`cb04467`), pre-standard record format |
| Image | `pf4j-test-logs`, one build used for all runs; digest not recorded |
| Host | Docker Desktop 29.9.3 on an Apple-silicon Mac; Linux 7.0.14-linuxkit aarch64 VM; Temurin JDK 17.0.21 |
| Selection | the whole suite: 341 tests in 47 test classes |
| Runs and date | 5 runs back to back, one container each, on 2026-11-26; `LOG_LEVEL=DEBUG`, `RUN_ID=det-run-1` … `det-run-5` |
| Duration | about 4.2–4.5 s per run |
| Validation | not recorded; the runs are in the pre-standard format, to which the standard validator does not apply |
| Analysis | [compare_runs.py](compare_runs.py) on the five runs ([section 7](#7-reproducing)) |
| Per-test metrics | a separate series with the standard harness: 3 runs of the whole suite back to back in one container (`tools/run-repeated.sh`), `data/pf4j/runs/run-1` … `run-3`, 2026-12-17, image `sha256:ac076b704dd1…`, default variables (`LOG_LEVEL=DEBUG`); each run validated `OK`, `complete: true`, exit 0 |

### Field names of these runs

The harness wrote pf4j's own record format before it adopted the standard. In sections 2–4:

| Pre-standard | Standard |
|---|---|
| `source_type: slf4j` | `record_type: log` |
| `origin: "app"`, `"third_party"`, `"jvm"`… | `origin: {category, module, artifact, resolution}`; `third_party` split into `app_library` / `test_library` (JUnit is `test_library`), `jvm` is `platform` |
| `template`, `params`, `mdc` | `message_template`, `message_arguments`, `context` |
| `session.session_id`, `session.scope: run / class` | `session.id`, `session.scope: process / container` |
| `test.unique_id`, `test.class_unique_id` | `session.key`, `test.class_key` |
| `test.test_execution_id`, `test.class_execution_id` | `session.id`, `session.class_session_id` |
| `test.phase` | `session.phase` |
| `run_started` / `run_finished`, `class_started` / `class_finished`, `test_skipped` | `process_started` / `plan_finished`, `container_started` / `container_finished`, `skipped` |
| `harness.lifecycle` logger | `logextract.lifecycle` |
| run metadata in `run_started.details` | `run.json` |

`statement_id` values are unchanged: a native whole-suite run and the converted reference run have
the same 3,115 application `statement_id` values in the same order, per test session. A native run
has one more harness record (`plan_started`), and its two skip records have level `WARN`.

## 2. Method

[compare_runs.py](compare_runs.py) loads the runs and, because each run has one process, aligns
their records by `seq`; tests are matched by `test.unique_id`. It checks, in increasing strictness:

1. the same tests in the same order;
2. the same structure at every position: stream, origin, record type, level, `statement_id`, test,
   phase and lifecycle event;
3. which fields differ at the same position;
4. the message text of each record, raw and after masking;
5. the message sequence of each test session with application logs, raw and after masking.

Masks, in the order the script applies them
([standard: comparing runs](../../log-record-standard/docs/comparing-runs.md)):

| Mask | Pattern | Placeholder | Standard level |
|---|---|---|---|
| Temporary directories | `/tmp/[A-Za-z0-9_.-]*?\d{6,}` | `<TMP>` | L3 (narrower: only the random directory name) |
| UUIDs | `8-4-4-4-12` hex | `<UUID>` | L2 |

Identity hash codes (`@[0-9a-f]{4,8}`) are counted, not masked. No filtered view (by
`attribution` or by timing-dependent records) was computed.

## 3. Results

### Tests and volume per run

| | Every run |
|---|---|
| Tests found / passed / skipped / failed | 341 / 339 / 2 / 0 |
| `app-logs.jsonl` records | 3,115 |
| `harness-logs.jsonl` records | 1,456 |
| Duration | 4.2–4.5 s |
| Test classes and tests, in execution order | identical |

### Per-test metrics

The metrics of the [determinism study, 8.3](../../procedure/determinism-study.md#83-per-test-metrics),
from the `per_test` section that `compare_runs.py --json` writes, on the separate three-run series of
the standard harness ([section 1](#1-setup)). The unit is one test method (its `session.key`); a
test produces logs when at least one `app-logs.jsonl` record is attributed to its session in every
run; it is deterministic raw when its application messages, unmasked, form the same sequence in
every run, and deterministic by template when its `statement_id` sequence does.

On the whole suite, three runs:

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---|---|---|
| Tests executed | 339 | 100 % | |
| Tests that produce logs | 195 | 57.52 % | 100 % |
| Deterministic, raw | 78 | 23.01 % | 40.00 % |
| Deterministic, template | 195 | 57.52 % | 100 % |

The 2 skipped tests (Windows-only) did not execute. No test produces logs in some runs only. The
117 tests that are not deterministic raw have the same `statement_id` sequence and record count in
every run; their messages differ in values only: temporary directory names (4.1), UUIDs (4.2) and,
in a few tests, the order of the plugins in one message (4.3). The new series gives the same session
figures as the five runs of the pre-standard harness: 78 of the 195 test sessions with application
logs raw-identical, all 195 identical by `statement_id`.

### Session level

| Stream | Check | Test sessions equal in all five runs |
|---|---|---|
| app | `statement_id` sequence | all |
| app | message sequence, raw | 78 of 195 |
| app | message sequence, masked | 188 of 195 |
| harness | lifecycle events, outcomes, printed lines | all; only the per-run fields differ |

### Record level

The structure matches at every position (4,571 of 4,571), so the same `seq` points to the same log
statement in every run. Records, out of 4,571, where a field was not the same in all five runs:

| Field | Records that differ | Why |
|---|---|---|
| `run_id`, `record_id`, `timestamp` | 4,571 (all) | Different for every run by design |
| `class_execution_id`, `test_execution_id`, `session_id` | all records with test context | Random per execution by design |
| `lifecycle.duration_ms` | 387 (all finish events) | Wall-clock timing |
| `message`, `params` | 1,377 (all in `app-logs.jsonl`) | [Section 4](#4-sources-of-non-determinism) |
| `stream`, `origin`, `source_type`, `level`, `logger`, `template`, `statement_id`, `caller`, `thread`, `exception`, `mdc`, other `lifecycle` fields | **0** | Deterministic, including the complete stack traces of all logged exceptions |

Message text:

| | Count |
|---|---|
| App records whose message differs between runs | 1,377 of 3,115 (44%) |
| … still differing after masking | 149 (4.8%) |
| App statements (distinct `statement_id`) | 91 |
| … with identical text in every run | 67 |
| … identical after masking | 78 |
| Test sessions with app logs | 195 |
| … with an identical message sequence in every run | 78 |
| … identical after masking | 188 |
| … still different after masking | 7 |

### Experiments B and C

Not run: the study adds them only when it runs on a selection
([determinism study](../../procedure/determinism-study.md#81-runs)), and this one ran the whole
suite.

## 4. Sources of non-determinism

### 4.1 Temporary directories

- **Cause:** most tests work in fresh temporary directories (JUnit's `@TempDir` or
  `Files.createTempDirectory`) whose names end in a random number, and every pf4j message that
  mentions a plugin path includes it:

  ```
  run 1: Lookup plugins in '[/tmp/junit12071674339028080238]'
  run 2: Lookup plugins in '[/tmp/junit10226937939291519383]'
  ```

  Prefixes seen: `junit`, `junit-pf4j-`, `test`, `zipSlip`, `legitimate`.
- **Kind:** value. **Affected:** most of the 1,377 records whose message differs.
- **Removed by:** the `<TMP>` mask: all names match `/tmp/<letters, digits, - _ .>…<6+ digits>`.

### 4.2 UUIDs

- **Cause:** some tests use `UUID.randomUUID()` as a plugin id, for example
  `Finding extensions from plugin 'b1da4b99-2be6-…'`.
- **Kind:** value. **Removed by:** the `<UUID>` mask.

### 4.3 Plugin discovery order

The only real non-determinism. It affected 7 tests: 149 records from 13 statements.

| Test | Runs 1–5 (same letter = same output) |
|---|---|
| `DefaultPluginManagerTest#deletePluginWithDependency` | A A A A B |
| `DefaultPluginManagerTest#shouldFailToStartPluginWhenRequiredDependencyFailsToStart` | A A A B A |
| `DefaultPluginManagerTest#shouldHandleCascadingDependencyFailures` | A B A B B |
| `DefaultPluginManagerTest#shouldStartPluginWhenOptionalDependencyFailsToStart` | A A B A A |
| `DefaultPluginManagerTest#stopPluginsDoesNotThrowConcurrentModificationException` | A B B B B |
| `IndexedExtensionFinderTest#shouldFindTheExtensionsOfAPluginLoadedWithAnotherClassLoader` | A A A B A |
| `IndexedExtensionFinderTest#shouldNotReadTheExtensionsOfADependency` | A A B A B |

Each of these tests has exactly two variants. They differ only in the order in which the plugins
are found, for example:

```
A: Found 3 possible plugins: [<TMP>/plugin-b-1.0.0, <TMP>/plugin-a-1.0.0, <TMP>/plugin-c-1.0.0]
B: Found 3 possible plugins: [<TMP>/plugin-a-1.0.0, <TMP>/plugin-b-1.0.0, <TMP>/plugin-c-1.0.0]
```

pf4j then processes the plugins in that order: it finds descriptors, loads, resolves and starts
them, so every per-plugin message that follows appears in the swapped order too. The statement at
every position stays the same; only the plugin each message names is swapped. The test outcome did
not change.

- **Cause:** `BasePluginRepository.getPluginPaths()` sorts the plugin files with
  `Comparator.comparingLong(File::lastModified)`, and `lastModified` has millisecond resolution. The
  plugin files are written one after another, close together in time:
  - for **jar plugins**, the test writes the jars itself;
  - for **zip plugins**, `DefaultPluginRepository` first extracts each zip into a directory, in the
    order `File.listFiles()` returns the zips, then sorts the extracted directories.

  If the writes cross a millisecond boundary, the times differ and the plugins come out in the
  **order they were written**. If two writes fall in the same millisecond, the times tie and the
  stable sort keeps the order of `File.listFiles()`: the **directory listing order**. Whether a tie
  happens depends on timing, so it changes from run to run.

  This was checked inside the container. `/tmp` is overlayfs; its listing order depends only on the
  names, so it is the same every time. File timestamps advance in whole-millisecond steps, and
  entries written in a row by a shell loop were 1–3 ms apart. For every affected test, the two
  observed variants are exactly the write order and the listing order:

  | Plugins | Written order (zips: zip listing order; jars: creation order) | Listing order of the plugin entries |
  |---|---|---|
  | `my-first/second/third-plugin` | first, second, third | first, third, second |
  | `dependent`, `failing-dep` | dependent, failing-dep | failing-dep, dependent |
  | `dependent-optional`, `failing-optional-dep` | dependent-optional, failing-optional-dep | failing-optional-dep, dependent-optional |
  | `plugin-a/b/c-1.0.0` (zips) | a, b, c | b, a, c |
  | `plugin-a.jar`, `plugin-b.jar` | a, b | b, a |

- **Kind:** order. **Affected:** 7 test sessions, 149 records, 13 statements.
- **Other tests at risk:** 32 tests list two or more plugins; 25 of them gave the same order in all
  five runs. They go through the same sort, so five runs do not show that they are stable: their
  write order may match the listing order, in which case a tie changes nothing, or they may have been
  lucky. Examples: most tests in `SecurePluginManagerWrapperTest`,
  `PluginDependencyTest#dependentStop`, `LoadPluginsTest#deletePlugin`.
- **Removed by:** no mask. Compare these sessions per plugin or as a multiset, or accept both orders.

### 4.4 Identity hash codes: stable here, but not in general

- **Cause:** 441 records contain an object's identity hash, such as
  `org.pf4j.JarPluginLoader@402e37bc` or `PluginClassLoader@6a01e23`. They were **identical in all
  five runs**: HotSpot's default hash generator is a per-thread pseudo-random sequence with a fixed
  seed, which repeats when the same objects ask for hashes in the same order on the same JVM build.
  Any change to the JVM version, JVM flags, test selection or test order shifts them.
- **Kind:** value (not observed). **Removed by:** an `@<HASH>` mask (below).

### Not a source

- **Threads:** pf4j starts none ([FINDINGS.md](FINDINGS.md#2-concurrency)); the `thread` field was
  identical in every run.
- **Test order:** the same in every run. The runner finds test classes by scanning the class files
  in the image, which stay fixed for one build.
- **Statements, levels, loggers, callers and stack traces:** identical at every position.

## 5. Estimate for the whole suite

The whole suite was run, so there is nothing to estimate. No cost-gate estimate
([Step 7](../../PROCEDURE.md#step-7-decide-what-to-run-repeatedly)) was recorded before the runs.

## 6. Recommendations for using these logs

- **Match tests across runs by `session.key`** (and `session.phase`), not by `seq` or time. `seq`
  lined up here only because the suite, image and order were identical.
- **Use statement sequences as they are.** The `statement_id` sequence of every test session was
  identical in all runs, so sequence models on statement ids see no run-to-run noise.
- **Mask message text before comparing it.** Replace at least:

  | Pattern | Placeholder |
  |---|---|
  | `/tmp/[A-Za-z0-9_.-]*?\d{6,}` | `<TMP>` |
  | UUIDs (`8-4-4-4-12` hex) | `<UUID>` |
  | `@[0-9a-f]{4,8}` after a class name | `@<HASH>` (stable here, but not in general) |

  After this, 188 of 195 sessions and 2,966 of 3,115 application records (95.2%) are identical
  across runs.
- **Expect plugin order to vary.** In tests that load several plugins, the order of per-plugin
  messages can swap between runs. If content matters, compare these sessions per plugin or as a
  multiset, not as an ordered sequence; neither order is an anomaly.
- **Results depend on the environment.** The listing order comes from the filesystem, and the chance
  of a timestamp tie from the machine's speed. On another host or filesystem the listing order may
  differ, and flips may be more or less frequent.

## 7. Reproducing

The commands used, from the repository root. The runs were made with a `docker run` loop, one
container per run, not with `tools/run-repeated.sh`.

```bash
tools/build.sh pf4j
```

```bash
for i in 1 2 3 4 5; do mkdir -p data/pf4j/det/run-$i && docker run --rm -v "$PWD/data/pf4j/det/run-$i:/output" -e RUN_ID=det-run-$i -e RUN_LABEL=det-run-$i pf4j-test-logs; done
```

```bash
python3 projects/pf4j/compare_runs.py data/pf4j/det/run-1 data/pf4j/det/run-2 data/pf4j/det/run-3 data/pf4j/det/run-4 data/pf4j/det/run-5
```

The per-test metrics ([section 3](#per-test-metrics)), with the standard harness: three runs of the
whole suite in one container, each validated, then the comparison with its JSON report:

```bash
tools/run-repeated.sh pf4j --suite --validate
```

```bash
python3 projects/pf4j/compare_runs.py --json data/pf4j/runs/determinism-report.json data/pf4j/runs/run-{1,2,3}
```

- **Run times:** about 4.2–4.5 s per run.
- **Where:** the runs are in `data/pf4j/det/run-1` … `run-5`. `compare_runs.py` prints its report
  to the console (the counts above, and every difference left after masking, by test, with each
  run's variant); no report file was kept. The three-run series of the per-test metrics is in
  `data/pf4j/runs/run-1` … `run-3`, with the report `data/pf4j/runs/determinism-report.json`
  (git-ignored).
- The runs it compares must contain the same tests, because it aligns records by `seq`.
- `compare_runs.py` reads the standard format ([its header](compare_runs.py)); the numbers above
  come from the pre-standard runs.
