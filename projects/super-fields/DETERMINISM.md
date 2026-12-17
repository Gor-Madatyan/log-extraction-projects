# Determinism study: super-fields

Question: does running the same tests again produce the same logs, and where it does not, why?
Method and section order: [determinism study](../../procedure/determinism-study.md)
([Step 8](../../PROCEDURE.md#step-8-run-repeatedly-and-analyse) of the procedure).

**Short answer**

- **Outcomes: deterministic.** Three whole-suite runs give the same 144 tests, all passed, in the
  same execution order.
- **Harness stream (`harness-logs.jsonl`): deterministic.** 618 records and 163 sessions in every
  run, 100 % of the sessions identical as written.
- **Application stream (`app-logs.jsonl`): deterministic in the series.** 591 records and 103
  sessions in every run; 100 % of the sessions have the same template sequence and identical
  messages as written, with no mask. Of the 144 tests, 103 produce application logs, and all 103
  are deterministic raw and by template.
- **What the variation depends on:** one latent source. Two tests of `SuperDoubleFieldTest` iterate
  over a `HashMap` keyed by arrays, whose order follows the JVM's identity hashes. Identity hashes
  are the same in every JVM of the same configuration, so the three runs agree, but a container
  limited to one CPU (experiment B) gets other hashes, another order and other messages in those two
  tests (section 4.1). Nothing depends on threads (every record is on the test thread), on the
  network, on clock readings or on files left by earlier runs.
- **For anomaly detection:** `statement_id` and `ext.location_id` are both stable event keys (100 %
  of the sessions identical, also in the slowed-down runs); align sessions on `session.key`; compare
  messages only between runs on the same JVM configuration, or compare template sequences
  (section 6).
- **Whole suite:** run in full, so there is no estimate to extrapolate (section 5). Experiment B
  (slowed down) was run on the whole suite; experiment C (isolated classes) applies to a selection
  and was run only for `SuperDoubleFieldTest`, to check section 4.1.

## 1. Setup

| Item | Value |
|---|---|
| System under test | super-fields, module `superfields`, version 0.6.66-SNAPSHOT, upstream commit `56f5b80660b18da58d2c6548c458a56e7216945d` |
| Image | `super-fields-test-logs`, id `sha256:01bd38d9071ea8dc0990b8695b57ef3b053c9d1f5dc06552c229f45b7d82f62a`, created 2026-12-17 09:34:31 UTC, JDK 11.0.29 (Eclipse Adoptium) |
| Host | Apple Silicon Mac, Docker Desktop with 6 CPUs and 4.1 GB; container `Linux 7.0.14-linuxkit aarch64` |
| Selection | The whole suite: empty `TEST_CLASSES`, `TEST_SCOPE=all`: 18 test classes, 144 tests, one test JVM |
| Settings | defaults (`LOG_LEVEL=DEBUG`, `LOGEXTRACT_ROOT_LEVEL=INFO`, console captured, phase agent on) |
| Runs | three runs back to back in one container (`runs/run-1` … `runs/run-3`), 2026-12-17 11:54–11:55 UTC; experiment B: two runs with `--cpus=1` in one container (`runs/slow-1`, `runs/slow-2`), 11:55–11:56 UTC; `SuperDoubleFieldTest` alone (`runs/isolated/SuperDoubleFieldTest`), 11:58 UTC |
| Duration per run | 5.2, 4.5 and 4.5 s (`run.json` start to finish); 17 s for the series of three. Slowed down: 12.3 and 11.6 s |
| Validation | `validate.py` prints `OK` without warnings for all six runs; every `run.json` has `complete: true` and `exit_code: 0` |
| Analysis | `python3 projects/super-fields/analysis/determinism.py data/super-fields/runs/run-{1,2,3} --json data/super-fields/runs/determinism-report.json`, from the repository root (section 7) |

`runs/` is `data/super-fields/runs/` in the repository (git-ignored).

## 2. Method

`determinism.py` aligns sessions across runs on `session.key` (the JUnit unique id) and compares, per
session and per stream, in increasing strictness: record count; multiset of event templates;
template sequence (logger + `message_template`; console lines by record type and masked text);
event-key sequence (`statement_id`, `ext.location_id`); rendered messages at the mask levels of the
[standard's masks](../../log-record-standard/docs/comparing-runs.md): L0 raw, L1 timestamps, L2 ids
(UUID, object id, hex, hexadecimal `@hash`), L3 temp paths and ports, L4 every remaining number. The
patterns are the `MASKS` list of [analysis/determinism.py](analysis/determinism.py). A session is
"equal" when it is equal in all runs compared.

Per-test metrics ([determinism study, 8.3](../../procedure/determinism-study.md#83-per-test-metrics))
come from the report's `per_test` section: the unit is one test method (its `session.key`); a test
"produces logs" when at least one `app-logs.jsonl` record is attributed to its session in every run;
it is deterministic raw when its application messages, unmasked, form the same sequence in every
run, and deterministic by template when its template sequence does.

Filtered views: **test thread only** (records with `session.attribution != "concurrent"`) and
**by test class** (all records of a class in one sequence). super-fields has no rate-limited logger
and no SLF4J marker ([FINDINGS.md §5](FINDINGS.md#5-logging),
[§6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)), so there is no "without ONCE"
view.

## 3. Results

### 3.1 Tests and volume per run

| Run | Exit | Tests (passed / failed / aborted / skipped) | `app-logs.jsonl` records / MB | `harness-logs.jsonl` records / MB | Duration |
|---|---|---|---|---|---|
| run-1 | 0 | 144 (144 / 0 / 0 / 0) | 591 / 1.13 | 618 / 1.08 | 5.2 s |
| run-2 | 0 | 144 (144 / 0 / 0 / 0) | 591 / 1.13 | 618 / 1.08 | 4.5 s |
| run-3 | 0 | 144 (144 / 0 / 0 / 0) | 591 / 1.13 | 618 / 1.08 | 4.5 s |

The application stream holds 590 `app` records and 1 `app_library` record (Vaadin's
`DefaultDeploymentConfiguration`), all `log` records captured through Log4j 2, from 10 templates:
580 `DEBUG`, 4 `INFO`, 7 `WARN`. 200 are in `before_each` (the components are built in `@Before`,
[SCHEMA.md §8](SCHEMA.md#8-known-gaps)) and 391 in `test_body`. The four number field test classes
write 580 of them. The harness stream holds 615 lifecycle records and 3 `stdout` lines of
Karibu-Testing. Every record of both streams is on the test thread `main`; none is `concurrent`.
Each run directory, with `raw/`, is 2.6 MB.

### 3.2 Per-test metrics

On the whole suite, three runs:

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---|---|---|
| Tests executed | 144 | 100 % | |
| Tests that produce logs | 103 | 71.53 % | 100 % |
| Deterministic, raw | 103 | 71.53 % | 100 % |
| Deterministic, template | 103 | 71.53 % | 100 % |

No test produces logs in some runs only. The 41 tests without application logs include every test
of the 10 classes that have no application record at all (for example `ReflectToolsTest`,
`SuperTabsTest`, the text and grid tests). These figures hold for runs on the same JVM
configuration; across CPU limits two tests are not deterministic raw (section 3.5, 4.1).

### 3.3 Session level

| Check | Application: 103 sessions | Harness: 163 sessions |
|---|---|---|
| Present in all runs | 100 % | 100 % |
| Same record count | 100 % | 100 % |
| Same multiset of templates | 100 % | 100 % |
| Same template sequence | 100 % | 100 % |
| Identical messages, L0 (as written) to L4 | 100 % | 100 % |
| Same `ext.location_id` sequence | 100 % | 100 % of the 3 sessions that have one |
| Same `statement_id` sequence | 100 % | 100 % of the 3 sessions that have one |

The filtered views change nothing: with the test thread only the figures are the ones above (there
are no `concurrent` records), and by test class all 8 application and 19 harness sessions are
identical as written.

### 3.4 Record level

In both streams every record aligns one to one across the runs (591 application, 618 harness
records), and 100 % have identical messages and the same thread name.

### 3.5 Experiments B and C

**B. Slowed down** (`--cpus=1`, `runs/slow-1`, `runs/slow-2`), compared with `run-1` and `run-2`
(`data/super-fields/runs/determinism-report-slow.json`): each run takes about 12 s instead of 5. The
outcomes, the execution order, the record counts (591 / 618), the template sequences and both
event-key sequences are the same in all four runs, and the harness stream stays identical as
written. In the application stream two sessions differ: 101 of the 103 sessions (98.06 %) are
identical at every mask level, and 569 of the 591 records (96.28 %); the other 22 records differ
beyond L4. They are 11 records in each of the two tests of section 4.1. The per-test metrics over
the four runs are therefore 103 tests with logs, 101 deterministic raw (98.06 % of the tests with
logs), 103 deterministic by template. The two slowed-down runs agree with each other.

**C. Isolated classes:** not run as an experiment, since the whole suite was run. To check
section 4.1, `SuperDoubleFieldTest` was run alone at the default CPU count
(`runs/isolated/SuperDoubleFieldTest`, 26 tests passed, validator `OK`): its two affected tests log
the same messages in the same order as in `run-1`.

## 4. Sources of non-determinism

### 4.1 Test data in a `HashMap` keyed by arrays (order, latent)

`BaseTestsForFloatingPointNumbers` (`superfields/src/test/java/org/vaadin/miki/superfields/numbers/`)
keeps the inputs of `testValidLimitedFloatingPointInputs` and `testInvalidLimitedFloatingPointInputs`
in two `HashMap<Integer[], Set<String>>` (lines 19–20 at the pinned commit) and iterates them with
`forEach` (lines 132 and 144). For each key the test sets the field's maximum integer digits and
minimum and maximum fraction digits, and the field logs `pattern updated to {}` and
`value {} to be presented as {} with {} decimal digits`
(`superfields/src/main/java/org/vaadin/miki/superfields/numbers/AbstractSuperNumberField.java`).
An array's `hashCode` is its identity hash, so the iteration order follows
`System.identityHashCode`. The base constructor adds one key to each map; `SuperDoubleFieldTest`
adds a second (lines 19–20 of that class), so only its two tests have an order to vary;
`SuperBigDecimalFieldTest` has one key per map and the same logs in every run.

HotSpot draws identity hashes from a per-thread pseudo-random generator, so they repeat when the
JVM and its configuration repeat. In the image, `new Object().hashCode()` in a fresh JVM gives the
same four values in every container with 6 or 2 CPUs (G1 collector) and other, again repeatable,
values with `--cpus=1`, where the JVM picks the Serial collector. The three runs of the series
therefore iterate in the same order, and the slowed-down runs in another. Because the field keeps
its digit limits from one key to the next, the order changes not only the sequence but also the
values: the patterns and the presented value (`0` or `0,000`) differ. Templates and event keys stay
the same.

Affected: 2 tests with 14 application records each; when the order changes, 11 records of each
test differ beyond L4, all in `test_body` (the 2 records of `before_each` stay the same). Kind: order (hash-based iteration), seen as values. No mask
removes it; the template sequence and the event-key sequences do not see it.

### 4.2 Not sources of variation

- **Outcomes and order of tests**: identical in all runs (one test JVM, Surefire's alphabetical
  run order, [SCHEMA.md §7](SCHEMA.md#7-decisions), no parallel execution, JUnit 4's fixed method
  order).
- **Threads**: every record is on the test thread ([FINDINGS.md §2](FINDINGS.md#2-concurrency)).
- **Timing**: experiment B changes only the order of section 4.1, which comes from the JVM
  configuration, not from timing; there are no rate-limited loggers, retries or timeouts.
- **Which events are logged**: the same 10 application templates with the same frequencies in
  every run, and the same harness templates.
- **Values in messages**: no clock readings, temporary paths, random values or object hashes
  ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)); the set of resource
  bundle keys that `SuperDatePickerI18n` logs is a `HashSet` of strings, whose order is fixed for a
  given JDK.
- **Once-per-JVM records** (Vaadin's `DEBUG MODE` notice, the `DatePatterns` warnings,
  [SCHEMA.md §8](SCHEMA.md#8-known-gaps)): they belong to the first test that reaches the code,
  which is the same test in every run of the whole suite.
- **The network**: none is used (check V11 ran the suite with `--network none`).
- **Files left in the container by earlier runs** (Karibu-Testing's `/tmp/flow-build-info*json`,
  [SCHEMA.md §8](SCHEMA.md#8-known-gaps)): the first run of the series logs the same records as the
  later ones.

## 5. Estimate for the whole suite

Not needed: the whole suite was run (section 1). One run takes about 5 s and writes 2.2 MB of JSONL
(2.6 MB with `raw/`).

Running it followed from the [cost gate](../../procedure/cost-gate.md)
([Step 7](../../PROCEDURE.md#step-7-decide-what-to-run-repeatedly)): the representative selection of
Step 6 ([scripts/sample-classes.txt](scripts/sample-classes.txt)) already holds every test class of
the module, so the verification runs measured the whole suite itself, far within the 5 minutes /
1 GB rule, and the suite needs no network.

## 6. Recommendations for using these logs

- **Align** application and test records on `session.key`; join outcomes on `session.id` /
  `session.class_session_id` ([USAGE.md, reading the logs](USAGE.md#6-reading-the-logs)).
- **Event key:** `statement_id` or `ext.location_id`; both are identical in 100 % of the sessions,
  also across CPU limits, since every super-fields statement uses `{}` placeholders.
- **Phases:** about a third of the application records are in `before_each`, where the components
  are built; do not filter on `test_body` alone.
- **Compare messages only between runs on the same JVM configuration** (JDK, CPU count, collector,
  heap options), or exclude the two `SuperDoubleFieldTest` tests of section 4.1. Between such runs
  the messages are identical without any mask.
- **Keep the selection** when comparing runs: once-per-JVM records move to another test when the
  set or order of classes changes ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)).
- **Order by `seq`**, not by `timestamp` ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)).

## 7. Reproducing

From the repository root. Build the image (a few minutes from scratch, a few seconds when every
layer is cached). A rebuild from the cache keeps the layers and the creation time of section 1 but
gets a new image id, so compare `docker image inspect --format '{{.Created}}'`, not the id:

```bash
tools/build.sh super-fields
```

The series (about 20 s; selection, image and validator come from [run.env](run.env)):

```bash
tools/run-repeated.sh super-fields --suite
```

Experiment B (about 30 s):

```bash
tools/run-repeated.sh super-fields -n 2 --prefix slow --suite -- --cpus=1
```

`SuperDoubleFieldTest` alone (a few seconds):

```bash
tools/run.sh super-fields --out data/super-fields/runs/isolated/SuperDoubleFieldTest TEST_CLASSES=org.vaadin.miki.superfields.numbers.SuperDoubleFieldTest RUN_LABEL=isolated-SuperDoubleFieldTest --validate
```

Validate every run of the series and of experiment B (a few seconds each):

```bash
for r in run-1 run-2 run-3 slow-1 slow-2; do uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/super-fields/runs/$r --extension projects/super-fields/schema/log-record.schema.json; done
```

Analyse:

```bash
python3 projects/super-fields/analysis/determinism.py data/super-fields/runs/run-{1,2,3} --json data/super-fields/runs/determinism-report.json
```

```bash
python3 projects/super-fields/analysis/determinism.py data/super-fields/runs/run-1 data/super-fields/runs/run-2 data/super-fields/runs/slow-1 data/super-fields/runs/slow-2 --json data/super-fields/runs/determinism-report-slow.json
```

The runs are in `data/super-fields/runs/`, the reports in
`data/super-fields/runs/determinism-report.json` and `determinism-report-slow.json` (all
git-ignored). The per-test metrics of section 3.2 are under `per_test` in each report.
