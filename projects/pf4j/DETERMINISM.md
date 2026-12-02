# How deterministic are the extracted logs?

> These runs were made with the pre-standard harness (pf4j record format 1.0.0), so field names below are the old
> ones: `test.unique_id` is now `session.key`, `template` / `params` are `message_template` / `message_arguments`,
> `source_type` is `record_type`, `mdc` is `context`, and `test.phase` is `session.phase`
> (see [schema/log-record.md](schema/log-record.md#changes-from-the-pre-standard-pf4j-format)). The harness now
> writes the LogPath standard, and `statement_id` values are unchanged. A native run has one more harness record
> per run (`plan_started`), and the two skip records have level `WARN`.

The full pf4j test suite was run five times with the same Docker image, and the logs of the five runs were compared record by record.

**Short answer:** the logs are structurally deterministic. Every run produced the same records, in the same order, from the same log statements, in the same tests and phases. What varies is the text inside some messages:

- **Random values.** Temporary directory names and UUIDs that the tests generate. Replacing them with placeholders removes almost all of the variation.
- **Plugin discovery order.** In 7 of the 195 tests that produce application logs, the order in which plugins were found changed between runs. The cause is a timing-dependent tie when pf4j sorts plugin files by modification time.

## Setup

| | |
|---|---|
| Date | 2026-11-26 |
| Code | pf4j at commit `beb5980`, capture code from branch `log-extraction` (`cb04467`) |
| Image | `pf4j-test-logs`, one build used for all runs |
| Runtime | Docker Desktop 29.9.3 on an Apple-silicon Mac; Linux 7.0.14-linuxkit aarch64 VM; Temurin JDK 17.0.21 |
| Runs | 5 × entire suite, back to back, `LOG_LEVEL=DEBUG`, `RUN_ID=det-run-1` … `det-run-5` |
| Comparison | [`compare_runs.py`](compare_runs.py); records aligned by `seq` |

All five runs had the same result: 341 tests found, 339 passed, 2 skipped (Windows-only), 0 failed. Each took about 4.2–4.5 s.

## Results

### Volume and structure: identical

| | Every run |
|---|---|
| `app-logs.jsonl` records | 3,115 |
| `harness-logs.jsonl` records | 1,456 |
| Test classes and tests, in execution order | identical |
| Positions (by `seq`) with the same statement, level, logger, origin, test, phase and lifecycle event | 4,571 of 4,571 |

The structure matches at every position, so the same `seq` points to the same log statement in every run. Two consequences:

- The **sequence of log statements** (`statement_id`) of every test session is identical across runs. That includes the 7 tests whose message text changes order.
- Tests run in the same order each time. The runner finds test classes by scanning the class files in the image, which stay fixed for one build.

### Fields: what differs

Number of records, out of 4,571, where a field was not the same in all five runs:

| Field | Records that differ | Why |
|---|---|---|
| `run_id`, `record_id`, `timestamp` | 4,571 (all) | Different for every run by design. |
| `class_execution_id`, `test_execution_id`, `session_id` | all records with test context | Random per execution by design. Use `test.unique_id` / `test.class_unique_id` to match tests across runs. |
| `lifecycle.duration_ms` | 387 (all finish events) | Wall-clock timing. |
| `message`, `params` | 1,377 (all in `app-logs.jsonl`) | See below. |
| `stream`, `origin`, `source_type`, `level`, `logger`, `template`, `statement_id`, `caller`, `thread`, `exception`, `mdc`, other `lifecycle` fields | **0** | Fully deterministic. That includes the complete stack traces of all logged exceptions. |

`harness-logs.jsonl` differed only in the per-run fields above. Its lifecycle events, test outcomes and the lines printed by tests were the same every time.

### Message text: what varies inside messages

| | Count |
|---|---|
| App records whose message differs between runs | 1,377 of 3,115 (44%) |
| … still differing after replacing temp directories and UUIDs | 149 (4.8%) |
| App statements (distinct `statement_id`) | 91 |
| … with identical text in every run | 67 |
| … identical after normalisation | 78 |
| Test sessions with app logs | 195 |
| … with an identical message sequence in every run | 78 |
| … identical after normalisation | 188 |
| … still different after normalisation | 7 |

The variation has three sources.

#### 1. Temporary directories (random by design)

Most tests work in fresh temporary directories: JUnit's `@TempDir` or `Files.createTempDirectory`. Their names end in a random number, and every pf4j message that mentions a plugin path includes it:

```
run 1: Lookup plugins in '[/tmp/junit12071674339028080238]'
run 2: Lookup plugins in '[/tmp/junit10226937939291519383]'
```

Prefixes seen: `junit`, `junit-pf4j-`, `test`, `zipSlip`, `legitimate`. All match `/tmp/<letters, digits, - _ .>…<6+ digits>`.

#### 2. UUIDs (random by design)

Some tests use `UUID.randomUUID()` as a plugin id, for example `Finding extensions from plugin 'b1da4b99-2be6-…'`.

#### 3. Plugin discovery order (timing-dependent)

This is the only real nondeterminism. It affected 7 tests: 149 records from 13 statements.

| Test | Runs 1–5 (same letter = same output) |
|---|---|
| `DefaultPluginManagerTest#deletePluginWithDependency` | A A A A B |
| `DefaultPluginManagerTest#shouldFailToStartPluginWhenRequiredDependencyFailsToStart` | A A A B A |
| `DefaultPluginManagerTest#shouldHandleCascadingDependencyFailures` | A B A B B |
| `DefaultPluginManagerTest#shouldStartPluginWhenOptionalDependencyFailsToStart` | A A B A A |
| `DefaultPluginManagerTest#stopPluginsDoesNotThrowConcurrentModificationException` | A B B B B |
| `IndexedExtensionFinderTest#shouldFindTheExtensionsOfAPluginLoadedWithAnotherClassLoader` | A A A B A |
| `IndexedExtensionFinderTest#shouldNotReadTheExtensionsOfADependency` | A A B A B |

Each of these tests has exactly two variants. They differ only in the order in which the plugins are found, for example:

```
A: Found 3 possible plugins: [<TMP>/plugin-b-1.0.0, <TMP>/plugin-a-1.0.0, <TMP>/plugin-c-1.0.0]
B: Found 3 possible plugins: [<TMP>/plugin-a-1.0.0, <TMP>/plugin-b-1.0.0, <TMP>/plugin-c-1.0.0]
```

pf4j then processes the plugins in that order: it finds descriptors, loads, resolves and starts them. So every per-plugin message that follows appears in the swapped order too. The log statements stay the same at every position; only the plugin each message names is swapped. The test outcome did not change.

**Cause.** `BasePluginRepository.getPluginPaths()` sorts the plugin files with `Comparator.comparingLong(File::lastModified)`, and `lastModified` has millisecond resolution. The plugin files are written one after another, close together in time:

- For **jar plugins**, the test writes the jars itself.
- For **zip plugins**, `DefaultPluginRepository` first extracts each zip into a directory. It extracts them in the order `File.listFiles()` returns the zips, then sorts the extracted directories.

Two outcomes follow:

- If the writes cross a millisecond boundary, the times differ, and the plugins come out in the **order they were written**.
- If two writes fall in the same millisecond, the times tie. The stable sort then keeps the order of `File.listFiles()`: the **directory listing order**.

Whether a tie happens depends on timing, so it changes from run to run.

This was checked inside the container. `/tmp` is overlayfs. Its listing order depends only on the names, so it is the same every time. File timestamps advance in whole-millisecond steps (the sub-millisecond digits never change), and entries written in a row by a shell loop were 1–3 ms apart. For every affected test, the two observed variants are exactly the write order and the listing order:

| Plugins | Written order (zips: zip listing order; jars: creation order) | Listing order of the plugin entries |
|---|---|---|
| `my-first/second/third-plugin` | first, second, third | first, third, second |
| `dependent`, `failing-dep` | dependent, failing-dep | failing-dep, dependent |
| `dependent-optional`, `failing-optional-dep` | dependent-optional, failing-optional-dep | failing-optional-dep, dependent-optional |
| `plugin-a/b/c-1.0.0` (zips) | a, b, c | b, a, c |
| `plugin-a.jar`, `plugin-b.jar` | a, b | b, a |

**Other tests at risk.** 32 tests list two or more plugins. 25 of them gave the same order in all five runs. They go through the same sort, so five runs do not show that they are stable. Their write order may match the listing order, in which case a tie changes nothing, or they may have been lucky. Examples are most tests in `SecurePluginManagerWrapperTest`, `PluginDependencyTest#dependentStop`, and `LoadPluginsTest#deletePlugin`.

### Identity hash codes: stable here, but don't rely on it

441 records contain an object's identity hash, such as `org.pf4j.JarPluginLoader@402e37bc` or `PluginClassLoader@6a01e23`. These were **identical in all five runs**. HotSpot's default hash generator is a per-thread pseudo-random sequence with a fixed seed. It repeats when the same objects ask for hashes in the same order on the same JVM build. Any change to the JVM version, JVM flags, test selection or test order shifts them, so treat them as random.

## What this means for using the logs

- **Match tests across runs by `test.unique_id`** (and `test.phase`), not by `seq` or time. `seq` happens to line up here only because the suite, image and order were identical.
- **Statement sequences can be used as they are.** The `statement_id` sequence of every test session was identical in all runs. Sequence models that work on statement ids (log keys) see no run-to-run noise.
- **Normalise message text before comparing it.** Replace at least:

  | Pattern | Placeholder |
  |---|---|
  | `/tmp/[A-Za-z0-9_.-]*?\d{6,}` | `<TMP>` |
  | UUIDs (`8-4-4-4-12` hex) | `<UUID>` |
  | `@[0-9a-f]{4,8}` after a class name | `@<HASH>` (stable here, but not in general) |

  After this, 188 of 195 sessions and 2,966 of 3,115 app records (95.2%) are identical across runs.
- **Expect plugin order to vary.** In tests that load several plugins, the order of per-plugin messages can swap between runs. If content matters, compare these sessions per plugin or as a multiset, not as an ordered sequence. Alternatively, accept both orders as normal; neither is an anomaly.
- **Results depend on the environment.** The listing order comes from the filesystem, and the chance of a timestamp tie depends on machine speed. On another host or filesystem, the listing order may differ, and flips may be more or less frequent.

## Reproducing

```bash
docker build -f log-extraction/Dockerfile --build-arg GIT_COMMIT=$(git rev-parse HEAD) -t pf4j-test-logs .
```

```bash
for i in 1 2 3 4 5; do mkdir -p det/run-$i && docker run --rm -v "$PWD/det/run-$i:/output" -e RUN_ID=det-run-$i -e RUN_LABEL=det-run-$i pf4j-test-logs; done
```

```bash
python3 log-extraction/compare_runs.py det/run-1 det/run-2 det/run-3 det/run-4 det/run-5
```

`compare_runs.py` prints the counts above and lists every difference left after normalisation, by test, with each run's variant. The runs it compares must contain the same tests, because it aligns records by `seq`.
