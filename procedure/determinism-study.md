# Step 8: Determinism study

Part of the [harness procedure](../PROCEDURE.md).

Question: does running the same tests again produce the same logs, and where it does not, why?

## 8.1 Runs

Run output lives under `data/<project-id>/` (git-ignored, outside the Docker build context):
`output/sample/` is the reference run of Step 6, `runs/` holds the series and the reports
(`runs/run-N`, `runs/slow-N`, `runs/isolated/<SimpleClassName>`, `runs/*-report*.json`).

- One image, built once; record its digest (`docker image inspect --format '{{.Id}}'`) and commit.
- **5 runs back to back** in one container, default variables, into `runs/run-1` … `runs/run-5`.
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
python3 projects/<project-id>/analysis/determinism.py data/<project-id>/runs/run-{1,2,3,4,5} --json data/<project-id>/runs/determinism-report.json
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

## `DETERMINISM.md`

Start with a **short answer** (bullets: outcomes, harness stream, application stream with the key
percentages, what the variation depends on, the whole-suite estimate if a selection was used), then:

1. Setup (table: system under test and commit, image and digest, host, selection, runs and dates,
   duration, validation, analysis command)
2. Method (checks and mask levels; filtered views)
3. Results: tests and volume per run (table); session level (share of sessions equal at each check,
   per stream); record level; experiments B and C if run
4. Sources of non-determinism: one subsection per source with cause in the code, sessions and
   records affected, kind, and the mask or filter that removes it; then what is not a source
5. Estimate for the whole suite (when a selection was used): measured value, estimate, reason, per
   aspect
6. Recommendations for using these logs (how to align, which event key, what to filter, which masks)
7. Reproducing (every command of 8.1 and 8.2, run times, where the runs and reports are)
