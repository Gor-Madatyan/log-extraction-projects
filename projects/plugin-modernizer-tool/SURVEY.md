# plugin-modernizer-tool: survey

Size, tests and log statements per module of the upstream sources, for choosing the modules to read
([procedure: survey](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)).

## Measurement

Upstream commit `583361308d028165531eea44dfc1594ffb3a6bcf`, the pin in [upstream.env](upstream.env),
checked out in `work/plugin-modernizer-tool/src`. Measured from the repository root with:

```bash
mkdir -p data/plugin-modernizer-tool && python3 tools/count-size.py --json data/plugin-modernizer-tool/count-size.json plugin-modernizer-tool
```

The JSON output is `data/plugin-modernizer-tool/count-size.json` (git-ignored).

## Size per module

Column definitions: header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `plugin-modernizer-cli` | 0.8 | 24 | 31.9 | 0.9 | 16 | 22 | 17 | 28 |
| `plugin-modernizer-core` | 5.6 | 264 | 46.8 | 7.5 | 1 | 70 | 38 | 223 |
| **TOTAL** | 6.4 | 288 | 45.0 | 8.4 | 17 | 92 | 55 | 251 |

## Notes

- `plugin-modernizer-core` holds most of the log statements (264 of 288) and most of the test
  methods (223 of 251), at a high density (46.8 per kLOC).
- Both modules have log statements and tests; no module lacks either, and none has tests without
  production code.
- `plugin-modernizer-cli` depends on `plugin-modernizer-core`, so its tests can also reach the core's
  log statements.
- Limits of the counts:
  - One logger is named `Log` instead of `LOG`, which the tool does not match:
    `plugin-modernizer-core/src/main/java/io/jenkins/tools/pluginmodernizer/core/visitors/UpdateScmUrlVisitor.java`
    (one call, missing from `main_log`).
  - `test_methods` counts annotations, not parameterised rows.

## Decision

- **Chosen for the source reading:** `plugin-modernizer-cli` and `plugin-modernizer-core`, the
  modules that have tests and a log density of at least 2.5.
- **Left out:** no module.

The final modules in scope are decided in [FINDINGS.md](FINDINGS.md#9-decision).
