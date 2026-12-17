# Step 8: Determinism study

Part of the [harness procedure](../PROCEDURE.md).

Question: does running the same tests again produce the same logs, and where it does not, why?

## 8.1 Runs

Run output lives under `data/<project-id>/` (git-ignored, outside the Docker build context):
`output/sample/` is the reference run of Step 6, `runs/` holds the series and the reports
(`runs/run-N`, `runs/slow-N`, `runs/isolated/<SimpleClassName>`, `runs/*-report*.json`).

- One image, built once; record its digest (`docker image inspect --format '{{.Id}}'`) and commit.
- **3 runs back to back** in one container, default variables, into `runs/run-1` … `runs/run-3`.
  Each run is a fresh test JVM; add `--container-per-run` for a fresh container each. The options
  are in the header of [tools/run-repeated.sh](../tools/run-repeated.sh); selection, image and
  Docker arguments come from `run.env`. Commands are run from the repository root.

  Whole suite (add `TEST_SCOPE=unit` or similar if Step 7 excluded something):

  ```bash
  tools/run-repeated.sh <project-id> --suite
  ```

  Representative selection:

  ```bash
  tools/run-repeated.sh <project-id> --classes-file projects/<project-id>/scripts/sample-classes.txt
  ```

- Run the validator on every run: it must print `OK`, and `run.json` must say `complete: true`.
  Record each run's exit code and counts (the script prints them). If a series is interrupted,
  resume it with `--start N` and say so in the document.

When Step 8 uses the selection, also run experiments B and C:

| Experiment | Shows |
|---|---|
| B. Slowed down: 2 runs with `--cpus=1` | Whether timing changes the logs (timeouts, rate-limited loggers, thread interleaving) |
| C. Isolated: every class of the selection alone in its own container, compared with the same tests in run 1 | Whether a test's logs depend on the classes that ran before it in the same JVM (static caches, one-time warnings). This is what changes when a test runs inside the whole suite |

```bash
tools/run-repeated.sh <project-id> -n 2 --prefix slow --classes-file projects/<project-id>/scripts/sample-classes.txt -- --cpus=1
```

```bash
for c in $(grep -v '^\s*#' projects/<project-id>/scripts/sample-classes.txt); do
  tools/run.sh <project-id> --out data/<project-id>/runs/isolated/${c##*.} TEST_CLASSES=$c RUN_LABEL=isolated-${c##*.}
done
```

Experiment B is also worth running on the whole suite when Step 2 found timing-dependent logging.

## 8.2 Analysis

The analysis scripts are `analysis/determinism.py` and, when Step 8 runs on a selection,
`analysis/isolation.py`. Adapt them from the closest existing harness.

```bash
python3 projects/<project-id>/analysis/determinism.py data/<project-id>/runs/run-{1,2,3} --json data/<project-id>/runs/determinism-report.json
```

With experiments B and C:

```bash
python3 projects/<project-id>/analysis/determinism.py data/<project-id>/runs/run-1 data/<project-id>/runs/run-2 data/<project-id>/runs/slow-1 data/<project-id>/runs/slow-2 --json data/<project-id>/runs/determinism-report-slow.json
```

```bash
python3 projects/<project-id>/analysis/isolation.py data/<project-id>/runs/run-1 data/<project-id>/runs/isolated --json data/<project-id>/runs/isolation-report.json
```

`determinism.py` aligns sessions across runs on `session.key` and compares, per session and stream,
in increasing strictness: record count; multiset of templates; template sequence; event-key sequence
(`statement_id`, `ext.location_id`); rendered messages at the mask levels of
[standard: comparing runs](../log-record-standard/docs/comparing-runs.md). Repeat it for filtered
views where they matter: `attribution = test_thread` only, and without timing-dependent records
(for example `ext.markers` containing `ONCE`).

Then explain every difference down to its cause in the code (class and method), and classify it:

| Kind | Meaning | Typical causes (examples) |
|---|---|---|
| Outcome | A test passes in some runs and fails in others | Flaky tests; upstream re-running failures |
| Structural | Records appear or disappear | GC finalizers logging in whichever test is active; rate-limited loggers; background rebalancing or retry rounds |
| Attribution | Same records, other session | Background threads outliving their test |
| Order | Same records, other order | Hash-based collection iteration (`Map.of`, `Set.of`); reflection order (`Class.getMethods()`); thread pools |
| Value | Same records, other values | Temp paths, ports, UUIDs, object hashes, timestamps, at the mask level that equalises them |

Also state what is **not** a source of variation (no threads, no clock in messages, no network…).

## 8.3 Per-test metrics

Derived from the runs of 8.1 with the analysis of 8.2, not from the sources. They are counted per
**test**: one test method, identified across runs by its `session.key` (if the schema's session
mapping groups tests, the unit is the finest one the logs can be attributed to; say which). All are
computed on the 3 runs of the series (`run-1` … `run-3`); say if fewer completed.

| Metric | Definition |
|---|---|
| Tests executed | Tests that ran to a result in run 1 (from `run.json` or the validator's counts). It is the denominator of the other three; it can differ from the static `test_methods` of `SURVEY.md` (skipped, excluded, parameterized or dynamic tests) |
| Tests that produce logs | Tests with at least one record in `app-logs.jsonl` attributed to their session, in every one of the 3 runs |
| Deterministic, raw | Tests that produce logs and whose records are equal in all 3 runs as rendered messages with no [mask](../log-record-standard/docs/comparing-runs.md) applied, in the order they were written |
| Deterministic, template | The same, comparing templates (`statement_id` / template sequence) instead of rendered messages |

Rules:

- Count and report every figure as a number of tests and as a share of the tests executed, and of
  the tests that produce logs for the two deterministic ones.
- Report each for the whole run and, if the selection or `TEST_SCOPE` of Step 7 is not the whole
  suite, state that the figures are for that selection only.
- A test that produces logs in some runs but not in all counts as non-deterministic and is listed
  with its cause (8.2).
- Take the unmasked and the template comparison from the report of `determinism.py`; do not
  recompute them by another method. Extend the script (and its JSON report) if it does not give the
  per-test result.
- Record the same figures, with the same scope, in the project's `DETERMINISM.md` (section 3) and as
  the project's row of the cross-project table in
  [projects/PROJECTS.md](../projects/PROJECTS.md#5-per-test-determinism-metrics).

## `DETERMINISM.md`

Start with a **short answer** (bullets: outcomes, harness stream, application stream with the key
percentages, what the variation depends on, the whole-suite estimate if a selection was used), then:

1. Setup (table: system under test and commit, image and digest, host, selection, runs and dates,
   duration, validation, analysis command)
2. Method (checks and mask levels; filtered views)
3. Results: tests and volume per run (table); the per-test metrics of 8.3 (table); session level (share of sessions equal at each check,
   per stream); record level; experiments B and C if run
4. Sources of non-determinism: one subsection per source with cause in the code, sessions and
   records affected, kind, and the mask or filter that removes it; then what is not a source
5. Estimate for the whole suite (when a selection was used): measured value, estimate, reason, per
   aspect
6. Recommendations for using these logs (how to align, which event key, what to filter, which masks)
7. Reproducing (every command of 8.1 and 8.2, run times, where the runs and reports are)
