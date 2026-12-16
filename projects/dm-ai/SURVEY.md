# Survey: dm.ai

Size and log-statement density per module of dm.ai (DMTools), measured with
[tools/count-size.py](../../tools/count-size.py) ([survey, step 2a](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)).
What reading the sources showed, and the final modules in scope, are in [FINDINGS.md](FINDINGS.md).

## 1. Measurement

Upstream commit `30e0bc11072db6ab65dabb364b50f73346b33469` ([upstream.env](upstream.env)), checked out
in `work/dm-ai/src`. Measured from the repository root with:

```bash
mkdir -p data/dm-ai && python3 tools/count-size.py --json data/dm-ai/count-size.json dm-ai
```

The output is in `data/dm-ai/count-size.json` (git-ignored).

## 2. Size per module

The columns are defined in the header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| dmtools-annotation-processor | 0.7 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| dmtools-core | 93.4 | 2270 | 24.3 | 108.6 | 21 | 1022 | 662 | 7909 |
| dmtools-mcp-annotations | 0.2 | 0 | 0.0 | 0.0 | 0 | 5 | 0 | 0 |
| TOTAL | 94.3 | 2270 | 24.1 | 108.6 | 21 | 1028 | 662 | 7909 |

## 3. Notes

- Every counted log statement and every test is in `dmtools-core`.
- `dmtools-mcp-annotations` (annotation types, an `api` dependency of `dmtools-core`) and
  `dmtools-annotation-processor` (runs at compile time and generates `dmtools-core`'s
  `MCPToolExecutor`) have production code but no tests and no log statements. Their code is reached
  only through `dmtools-core`: the annotations are loaded when its tests run, the processor's output
  is compiled into `dmtools-core`.
- There is no test-only module. `dmtools-core` has a third source set, `src/integrationTest`, which
  the tool does not read (it counts `src/main` and `src/test` only), so its tests are not in the
  table.
- Limits of the counts: `test_methods` counts annotations, not the rows of `@ParameterizedTest`
  methods; `test_classes` counts every type declared under `src/test`, helper and nested types
  included, so it is not the number of test classes; output printed to the console (for example
  `e.printStackTrace()` in `RetryUtil`) is not a log statement and is not counted.

## 4. Decision

This survey was written after the harness was built, so it records the scope the harness already
covers rather than a choice made from the table.

- **Covered:** `dmtools-core`, its `test` source set: the suite upstream's unit-test CI runs
  (`./gradlew :dmtools-core:test -x integrationTest`). The capture of this module only was the
  human's choice when the harness was started; it is also the only module with tests.
- **Left out:** `dmtools-mcp-annotations` and `dmtools-annotation-processor`, which have no tests
  (their code still counts as application code where `dmtools-core`'s tests reach it:
  [SCHEMA.md, origin rules](SCHEMA.md#2-origin-rules)); and `dmtools-core`'s `integrationTest`
  source set, whose tests need live services and credentials
  ([SCHEMA.md, decision 1](SCHEMA.md#7-decisions)).

The final modules in scope are recorded in [FINDINGS.md](FINDINGS.md#9-decision).
