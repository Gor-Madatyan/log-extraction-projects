# Step 6: Verify the harness

Part of the [harness procedure](../PROCEDURE.md).

Verify on the **representative selection**, never on the whole suite at this point (the whole suite
is estimated in [Step 7](cost-gate.md)). Check V2 needs the selection.

## Building the selection (`scripts/sample-classes.txt`)

One fully-qualified class per line; `#` starts a comment; one comment line per group saying what
kind of test the group covers. Pick classes so that every kind of test the project has appears at
least once:

- every module with tests and every test engine;
- plain unit tests (a baseline with no set-up);
- class- and method-level set-up / tear-down; parameterised tests or data providers; nested
  classes; disabled tests; tests aborted by assumptions;
- tests that start threads, executors, child processes, embedded or stub servers, application
  contexts (Spring), containers (Testcontainers), where they exist;
- the classes that log the most (the main source of application records);
- tests that use timing-dependent logging, if Step 2 found any.

Aim for about 2 minutes per container run or less. State the selection's size (classes, tests) in
`README.md` and `DETERMINISM.md`.

## Checks

Run each check, record the result, and put the results in `README.md` (results section). If a check shows that `SCHEMA.md` or
`USAGE.md` is wrong, correct it.
A check that cannot be run is reported as not run, with the reason.

| # | Check | Pass when |
|---|---|---|
| V1 | Image builds from a clean state | Build exits 0 |
| V2 | The selection runs (reference run into `data/<project-id>/output/sample/`) | Exit 0, or 1 with every failure explained (V8); `run.json` `complete: true`; both files non-empty |
| V3 | Standard validator on every run produced in this phase, from the repository root (the tools folder is a uv project, which installs `jsonschema` itself): `uv run --project log-record-standard/tools log-record-standard/tools/validate.py <out> --extension projects/<project-id>/schema/log-record.schema.json` | Prints `OK`. The only accepted warning is `timestamp_order`, and its cause is explained in the *Known gaps* of `SCHEMA.md` |
| V4 | Second run of the selection, compared with the first (`analysis/determinism.py` on the two runs) | Same test count and outcomes; record counts equal or the difference explained; event-key sequences identical in nearly every test session |
| V5 | Routing: `uv run --project log-record-standard/tools log-record-standard/tools/check_routing.py <out> --production-prefix <prefix> ...` ([details](#v5-routing)) | Exit 0; every warning explained: no `unknown` / `unresolved` records, and the top loggers of `app-logs.jsonl` are production code or runtime libraries |
| V6 | Capture completeness: sample about 20 lines of `raw/console.log` printed by application code and find each one in the JSONL files; check that every logging backend and bridge reached by the selection produced records | Every sampled line found; no backend silently bypassed |
| V7 | Session and phase placement, with throw-away probe test classes that are **not** left in the repository: a class with every set-up / tear-down hook logging once, a failing test, a failing `@BeforeEach`, a failing `@BeforeAll`, a disabled test, an assumption failure, a parameterised test, a nested class, a test whose code logs from a second thread | Each record in the expected `session.scope` / `phase` / `attribution`; lifecycle sequence as in [standard: sessions and lifecycle](../log-record-standard/docs/sessions-and-lifecycle.md); exit 1 for the failing probes; validator `OK` |
| V8 | Outcomes unchanged by the harness | Test counts match Surefire's own reports in `raw/surefire-reports/`; every failed or aborted test is shown to fail the same way without the extractor (plain upstream command in the same image) or is explained (missing tool, needs network) |
| V9 | Interface: `TEST_CLASSES=OneClass#oneMethod` → exit 0; an unknown class → exit 2 with `ext.unmatched_selection`; invalid `TEST_SCOPE` → exit 2; `TEST_SCOPE=it` (and `unit`) → the expected classes, or exit 2 if none exist | As stated |
| V10 | Variables: `LOG_LEVEL=INFO` gives fewer records; `CAPTURE_CONSOLE=false` gives no `stdout` / `stderr` records; `MAX_STACK_DEPTH=3` gives `frames_omitted > 0`; `RUN_ID` / `RUN_LABEL` appear in records / `run.json`; a second run into the same directory replaces the files | As stated |
| V11 | Offline and error paths: the selection with `docker run --network none`; a crashing test JVM (e.g. `RUNTIME_OPTS=-Xmx8m`) | Offline run exits 0 (or the tests that need network are listed); crash gives exit 3 and `complete: false` |
| V12 | Nothing changed outside the harness: `git status --porcelain` lists nothing outside `projects/<project-id>/` and `log-record-standard/extensions/<project-id>.schema.json`; no build step writes to `work/<project-id>/src` | Empty |
| V13 | Extension registered: schema copied to `log-record-standard/extensions/<project-id>.schema.json`; the validator without `--extension` finds it | Validator `OK` |

Fix and re-run until every check passes. Then copy the final extension schema to
`log-record-standard/extensions/` again if it changed.

## V5: routing

**Why.** The dataset is only usable if `app-logs.jsonl` holds what the application under test
logged, and `harness-logs.jsonl` holds what the test framework, build tool and the extractor
logged. Each record is routed by the logger / caller that produced it. If the routing is wrong,
test code or framework chatter ends up in the application stream (or application records are lost
to the harness stream) and every downstream consumer, such as anomaly-detection training, is
polluted without any error being reported. The validator (V3) only checks that each record is in the
file its own `origin.category` names, not that the category is right, so only this check catches it.

**What it proves.**

- The `stream` × `origin.category` × `origin.resolution` distribution shows how every record was
  classified and how confident the classification is. `unknown` / `unresolved` records are ones the
  harness could not attribute; a few may be legitimate (for example console output without a
  logger), but a large share means the origin rules do not fit the project.
- No test class as caller in `app-logs.jsonl` proves that logging done by test code (set-up,
  assertions, helper output) is not mistaken for application behaviour.
- The top loggers of `app-logs.jsonl` being production code or runtime libraries proves that the
  bulk of the stream is the application's own output. A test framework, build tool or harness
  logger near the top means the routing rules leak.

**If it fails.** Fix the origin rules or package lists of the harness (see `SCHEMA.md`), not the
script; then re-run the selection, and repeat V3 and the checks that depend on the output.

## What the script checks

[`check_routing.py`](../log-record-standard/tools/check_routing.py) prints the distribution and the
top loggers, and then:

- **Fails** on a record in `app-logs.jsonl` whose caller class name looks like a test class, or
  whose `origin.category` is not `app` / `app_library`. The name match is only a heuristic, so
  also skim the distribution for test-only helpers it cannot recognise.
- **Warns** on `unknown` / `unresolved` records, and on top loggers outside the
  `--production-prefix` values. Give it the package prefixes of the project's production code and
  runtime libraries; without them the top loggers are only listed, and a human judges them.

A warning is not a failure of the script, but V5 passes only when each one is explained or fixed.
