# super-fields: survey

Size, tests and log statements per module of the upstream sources, for choosing the modules to read
([procedure: survey](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)).

## Measurement

Upstream commit `56f5b80660b18da58d2c6548c458a56e7216945d`, the pin in [upstream.env](upstream.env),
checked out in `work/super-fields/src`. Measured from the repository root with:

```bash
mkdir -p data/super-fields && python3 tools/count-size.py --json data/super-fields/count-size.json super-fields
```

The JSON output is `data/super-fields/count-size.json` (git-ignored).

## Size per module

Column definitions: header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `demo-v14` | 1.4 | 5 | 3.5 | 0.0 | 0 | 56 | 0 | 0 |
| `superfields` | 4.8 | 12 | 2.5 | 1.8 | 0 | 120 | 25 | 77 |
| **TOTAL** | 6.2 | 17 | 2.7 | 1.8 | 0 | 176 | 25 | 77 |

## Notes

- `superfields`, the component library, holds most of the log statements (12 of 17) and every test.
- Log statements but no tests: `demo-v14`, a demo web application (`war` packaging) that depends on
  `superfields`. Its statements can produce records only if tests of another module run its code;
  `superfields` does not depend on it.
- No module has tests without production code, and no module lacks log statements.
- Limits of the counts:
  - The log density is low (2.7 per kLOC overall) and the project has few log statements in total.
  - `test_log` is 0: tests do not call a logger directly.
  - `test_methods` counts annotations, not parameterised rows.

## Decision

- **Chosen for the source reading:** `superfields`, the only module that has tests and a log density
  of at least 2.5.
- **Left out:** `demo-v14`, a demonstration application of the components, which has no tests. Its
  code is not real project code for this research, and no test of `superfields` runs it.

The final modules in scope are decided in [FINDINGS.md](FINDINGS.md#9-decision).
