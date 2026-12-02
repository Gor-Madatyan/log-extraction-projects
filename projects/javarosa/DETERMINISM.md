# javarosa: determinism of the extracted logs

Question: if the same tests run again, do the extracted logs come out the same, and where they do
not, why?

**The whole suite was run** (937 tests, 273 containers, about 18 s per run), not a selection.

## Short answer

- **Outcomes: fully deterministic.** In all 5 runs every test has the same outcome (927
  `SUCCESSFUL`, 10 `SKIPPED` by `@Ignore`, none failed), in the same execution order.
- **Volume: fully deterministic.** Every run has exactly 69,330 application records and 9,559
  harness records; all 504 + 1,211 sessions exist in every run and have the same record count (100 %).
- **Harness stream (`harness-logs.jsonl`): 99.92 % of sessions are identical at every level.** One
  session of 1,211 differs: `ExternalizableTest.doTests`, which prints the serialised form of
  `new Date()` (5 of its 459 records; 4.8 % of the harness records).
- **Application stream (`app-logs.jsonl`): the event sequence is 98.61 % identical** per session
  (template sequence), and **99.93 % of the records** are in such sessions. Only 5.16 % of the
  sessions (26) are byte-identical, because `XFormParser` and `Localizer` log how long they took
  (`… finished in 0.082 ms`). With numbers masked (L4) 98.61 % are identical; the other 1.39 % (7
  sessions, all `ExtractSignedTest`) print a form that contains a freshly generated key.
- **What the variation depends on:** run-time values only (elapsed milliseconds, random UUIDs and
  keys, temp-file names, the current date). No record appears or disappears, none changes thread or
  session, no order changes between normal runs. The one structural effect is the identity hash,
  which is the same in all runs *with the same container settings* and different with `--cpus=1`
  (experiment B).
- **Stable event key:** `ext.location_id` is identical in 100 % of the sessions in all runs;
  `statement_id` only in 5.16 % (the messages with timings are built by concatenation, so the
  template changes with the value).

## 1. Setup

| Item | Value |
|---|---|
| System under test | JavaRosa `56a1a55-SNAPSHOT`, commit `56a1a55fd67b2bd2dd66bb0730d6df6ca9ec3ab5` (`run.json`) |
| Image | `javarosa-test-logs`, id `sha256:533ffe4bba1e3346712431fd9f897541f5ffd6b951ba2a61aa075dee4866f705` (`docker image inspect --format '{{.Id}}'`), built once and used for every run |
| Host | Docker Desktop on macOS (Darwin 27.2.0), container `Linux 7.0.14-linuxkit`, `aarch64`, Eclipse Adoptium Java 17.0.21.1, `-Xmx1g` |
| Selection | **Whole suite**: `TEST_CLASSES` empty, `TEST_SCOPE=all`. 937 tests (927 run, 10 `@Ignore`), 273 containers, one test JVM (`max_parallel_forks` 1) |
| Settings | `LOG_LEVEL=DEBUG` (default), console capture on |
| Runs | 1 discarded warm-up, then `run-1` … `run-5` back to back on 2026-12-01, starting 16:10:24 UTC, fresh container each. Experiment B: `slow-1`, `slow-2` (`--cpus=1`) at 16:17 |
| Duration | 17.3–18.5 s per run (`started_at`/`finished_at` in `run.json`); `slow-1/2`: 41.8 and 44.0 s |
| Exit code / completeness | 0 and `complete: true` in all 8 runs, including the warm-up |
| Validation | `validate.py` prints `OK` for `run-1` … `run-5`, `slow-1`, `slow-2`. One `timestamp_order` warning per run (1–2 backwards steps in the single process; expected, see [SCHEMA.md §11](SCHEMA.md#11-known-gaps)) |
| Analysis | `log-extraction/analysis/determinism.py` (reports: `runs/determinism-report.json`, `runs/determinism-report-slow.json`) |

Experiment C (every class alone in its own container) is not part of this study: it is for studies
on a selection. The tests ran in one JVM exactly as `gradle test` runs them, so what is measured
is the suite as it is used.

## 2. Method

`determinism.py` aligns the sessions of the runs on `session.key` (the JUnit unique id, the same in
every run) and compares, per session and per stream, in increasing strictness: record count;
multiset of event templates; ordered template sequence; ordered event keys (`statement_id`,
`ext.location_id`); and rendered messages at the mask levels of the standard (§13): L0 raw, L1
timestamps, L2 ids (UUID, hex, object hash), L3 temp paths and ports, L4 every remaining number. For
a session whose template sequence is equal it reports which mask level makes the messages equal.

Filtered views, computed for both streams: `test_thread_only` (drops `concurrent` attribution),
`by_test_class` (sessions merged per class) and the combination. A view without rate-limited
records, used in other projects, does not exist here: JavaRosa has no `OnceLogger` and its records
carry no markers.

## 3. Results

### 3.1 Tests and volume per run

| Run | Duration | Tests (successful / skipped / failed) | App records | Harness records | App sessions | Harness sessions | Size (app + harness) |
|---|---|---|---|---|---|---|---|
| run-1 … run-5 | 17.3–18.5 s | 927 / 10 / 0 | 69,330 | 9,559 | 504 | 1,211 | 117 MB + 16 MB, plus `raw/` 20 MB |
| slow-1, slow-2 | 41.8, 44.0 s | 927 / 10 / 0 | 69,330 | 9,559 | 504 | 1,211 | same |

Application records: 68,994 `log` and 336 `stdout`; 62,186 of them (90 %) come from `XPathEqExpr`,
which logs two `DEBUG` lines per `=` / `!=` evaluation. Attribution: 69,309 `test_thread`, 21 `none`
(process scope, before the first class), none `concurrent`. Harness records: 4,265 lifecycle,
5,294 test-class logs. 816 distinct application templates, 583 harness templates.

### 3.2 Session level (runs 1–5)

Share of sessions identical in all 5 runs:

| Check | App (504 sessions) | Harness (1,211 sessions) |
|---|---|---|
| Present in every run | 100 % | 100 % |
| Same record count | 100 % | 100 % |
| Same template multiset | 98.61 % | 99.92 % |
| Same template sequence | 98.61 % | 99.92 % |
| Messages identical, L0 (raw) | 5.16 % | 99.92 % |
| L1 / L2 / L3 | 5.16 % | 99.92 % |
| L4 (numbers masked) | 98.61 % | 99.92 % |
| Event key `ext.location_id` | 100 % | 100 % |
| Event key `statement_id` | 5.16 % | 88.89 % of the 9 sessions that have one |

Order-only variation: 0 sessions in either stream. Value-only variation: 471 application sessions
need L4 to become equal (the timings); 0 in the harness stream.

Views: `test_thread_only` is identical to the full numbers (no record is `concurrent`). Per test
class (71 application classes, 125 harness classes): 98.59 % (app) and 99.2 % (harness) of the
classes have the same template sequence.

### 3.3 Record level

Records aligned position by position inside the sessions whose template sequence is identical (69,281 of
69,330 application records; 9,100 of 9,559 harness records):

| | App | Harness |
|---|---|---|
| Messages identical | 97.60 % | 100 % |
| Equalised by L2 (ids) | 4 records | 0 |
| Equalised by L3 (temp paths) | 4 records | 0 |
| Equalised by L4 (numbers) | 1,652 records | 0 |
| Same thread name (digits masked) | 100 % | 100 % |
| Records in sessions with the same template sequence | 99.93 % | 95.20 % |

The 4.8 % of harness records outside stable sessions are the 459 records of the one session that
varies.

### 3.4 Experiment B: slowed down (`--cpus=1`)

`run-1`, `run-2`, `slow-1`, `slow-2` compared (report `runs/determinism-report-slow.json`).
Outcomes, execution order, record counts (100 %) and the template sequence (98.61 % app, 99.92 %
harness) are the same as in the five normal runs: timing does not change the logs. Two things
change:

- Raw identity: app L0 1.19 % (the normal runs 5.16 %), because the identity hashes of all 62,186
  `XPathEqExpr@<hash>` lines differ from the normal runs (see 4.4). Within the two slow runs the
  hashes are identical (0 differences between `slow-1` and `slow-2`).
- At L4 (hashes already masked at L2) 97.42 % of the sessions are identical instead of 98.61 %:
  6 more sessions differ in the values or the order of messages (4.4).

The harness stream is unaffected (L4 99.92 %).

## 4. Sources of non-determinism

### 4.1 Elapsed time in messages (value)

`XFormParser` logs `Reading XML and parsing with kXML2 finished in 0.082 ms`, `Consolidating text …`,
`Creating FormDef from parsed XML …`, and `Localizer.getLocaleData` logs its own time. They are
use `StopWatch` (`System.nanoTime()`) in `XFormParser` (lines 510–552) and `Localizer` (line 307). Affected: 471 application sessions, 1,652 records; kind **value**;
removed by L4 (numbers). Because the text is concatenated, `statement_id` changes with the value;
`ext.location_id` does not.

### 4.2 Random UUIDs, keys and the current date (value / structural)

- `XFormsElement.title()` and `XFormsElement.data()` (`src/main/java/org/javarosa/test/`) put
  `UUID.randomUUID()` into the generated form. The form XML printed to stdout and
  `XFormParser`'s `Title: "<uuid>"` record differ between runs (`OptionalChoicesQuestionTest`:
  2 `Title` records and 2 `stdout` records). Kind **value**; removed by L2.
- `ExtractSignedTest` generates an Ed25519 key pair with `SecureRandom` and a random public key
  with `UUID.randomUUID()` (lines 132–155), puts them in the form and the form is printed to
  stdout. The Base64 content is not removed by any mask, so these 7 sessions are the only
  application sessions whose template differs: 1.39 % of the sessions, 7 `stdout` records.
  Kind **structural** at record level (the template is a different one each run), value in nature.
  Filter: drop `record_type = stdout` of `ExtractSignedTest`, or compare it by `ext.location_id`.
- `ExternalizableTest.doTests` (harness) serialises `new Date()` (lines 70, 156, 167) and logs the
  bytes (`[b4 a3 92 fd 83 39]`). 5 of its 459 records have a different template in each run; kind
  **value** in nature, **structural** for the template check. Filter: ignore records of
  `ExternalizableTest` that follow `Serialized as:`.
- Some compared values come from the current date ([SCHEMA.md §11](SCHEMA.md#11-known-gaps)): they
  change with the day the tests run, not between runs of the same day.

### 4.3 Temp-file names (value)

`TempFileUtils.createTempFile` (`File.createTempFile("file", suffix)`) and `Files.createTempFile`
in the tests give names such as `/tmp/file3986907717614833962fake/fake-instance.fake`.
`ReferenceManager` logs them. 4 records, all in `InstancePluginTest`; kind **value**;
removed by L3.

### 4.4 Identity hashes and hash-based iteration order (value, order)

`XPathEqExpr.id()` is `"@" + Integer.toHexString(System.identityHashCode(this))`, put into 62,186
messages. In the five normal runs they are **identical** (0 differences between any two runs
checked: `run-1` against `run-2` and `run-5`), because the JVM derives them from a per-thread
sequence that repeats when the program repeats. With `--cpus=1` they all change, and they are
again identical between `slow-1` and `slow-2`. They are therefore reproducible for the same
image and container settings but not across settings; L2 removes them.

Identity hashes also decide the order of hash-based collections. With `--cpus=1` six sessions
change the order in which the same events are logged (kind **order**; the template sequence stays
the same, only the values inside the messages differ at L4):

- `MultipleEventsTest` (3 sessions): `ActionController` logs `Event … triggering action … in
  context /data` and `/data/my-group[1]` in the opposite order. `FormDef` keeps the elements with
  actions in a `HashSet<IFormElement>` (`elementsWithActionTriggeredByToplevelEvent`) and
  `IFormElement` implementations do not override `hashCode`, so the iteration order follows the
  identity hash.
- `ChildVaccinationTest.smoke_test` and `WhoVATest` (2 sessions): the `a:` / `b:` values of
  the `XPathEqExpr` lines appear in another order (`b: single` / `b: multi`).
  Their cause was not traced to a single collection; the order follows the same hash-dependent
  evaluation.

This is a property of the container's CPU count, not of repeated runs: keep it fixed when
comparing logs.

### 4.5 Not sources of variation

- **No clock in messages** other than the elapsed times above. Lifecycle timestamps differ (always
  expected); order is by `seq`.
- **No threads outliving tests:** no record is `concurrent` and the thread names are identical in
  100 % of aligned records. `LocalizerTest` starts a second thread joined with a 50 ms timeout; its
  logs are identical in the normal and the slowed-down runs.
- **No network and no external data:** the build is offline and the tests need none.
- **No test re-runs:** every test runs once (no `rerunFailingTests`), so no duplicate sessions.
- **No rate-limited loggers** (no markers).
- **Order of tests and of records** is the same in every run (single JVM, tests run sequentially).

## 5. Recommendations for using these logs

- Align sessions on `session.key`; it exists in every run for every test.
- Use `ext.location_id` as the event key (identical in 100 % of sessions); `statement_id` only
  after masking, or not for sessions whose messages contain timings.
- Mask at **L4** (cumulative: timestamps, ids and hashes, paths, numbers) before comparing message
  texts; L2 alone leaves the timings.
- Treat `ExtractSignedTest` stdout (7 sessions) and the serialised-bytes lines of
  `ExternalizableTest` as random data; drop them or compare only by count.
- Keep the container CPU settings the same when comparing runs (§4.4).
- Do not rely on the object hash in `XPathEqExpr@…` as identity across settings.

## 6. Reproducing

All commands from the project folder (`log-extraction-projects/javarosa`). The image is built once (see
[USAGE.md §1](USAGE.md#1-build-the-image)).

```bash
docker image inspect --format '{{.Id}}' javarosa-test-logs
```

Warm-up and five runs (about 2 minutes):

```bash
WARMUP=true log-extraction/scripts/run-repeated.sh 5 log-extraction/runs
```

Experiment B (about 1.5 minutes):

```bash
PREFIX=slow log-extraction/scripts/run-repeated.sh 2 log-extraction/runs -- --cpus=1
```

Validation of every run (needs `pip install jsonschema referencing`; run from `log-extraction-projects`,
one run at a time, about 36 s each):

```bash
python3 log-record-standard/tools/validate.py javarosa/log-extraction/runs/run-1 --extension javarosa/log-extraction/schema/log-record.schema.json
```

Analysis (about 20 s each):

```bash
python3 log-extraction/analysis/determinism.py log-extraction/runs/run-{1,2,3,4,5} --json log-extraction/runs/determinism-report.json
```

```bash
python3 log-extraction/analysis/determinism.py log-extraction/runs/run-1 log-extraction/runs/run-2 log-extraction/runs/slow-1 log-extraction/runs/slow-2 --json log-extraction/runs/determinism-report-slow.json
```

The runs (`runs/warmup`, `run-1` … `run-5`, `slow-1`, `slow-2`, 164 MB each) and the two reports are
in `log-extraction/runs/`; they are git-ignored and excluded from the Docker build context.
`scripts/run-isolated.sh` and `analysis/isolation.py` (experiment C) were not used.
