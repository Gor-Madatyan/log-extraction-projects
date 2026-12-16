# hakunapi: survey

Size, tests and log statements per module of the upstream sources, for choosing the modules to read
([procedure: survey](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)).

## Measurement

Upstream commit `8a24c0ee9e2649c4e4f81bd4aee40be2e0d1f3d0`, the pin in [upstream.env](upstream.env),
checked out in `work/hakunapi/src`. Measured from the repository root with:

```bash
mkdir -p data/hakunapi && python3 tools/count-size.py --json data/hakunapi/count-size.json hakunapi
```

The JSON output is `data/hakunapi/count-size.json` (git-ignored).

## Size per module

Column definitions: header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `src-community/hakunapi-bytes` | 1.3 | 5 | 3.8 | 0.6 | 0 | 20 | 8 | 20 |
| `src-community/hakunapi-esbulk` | 0.4 | 0 | 0.0 | 0.1 | 0 | 8 | 1 | 1 |
| `src-community/hakunapi-gml` | 0.7 | 0 | 0.0 | 0.0 | 0 | 13 | 0 | 0 |
| `src-community/hakunapi-proj-jhe` | 0.4 | 0 | 0.0 | 0.0 | 0 | 6 | 0 | 0 |
| `src-community/hakunapi-smile` | 0.5 | 0 | 0.0 | 0.0 | 0 | 7 | 0 | 0 |
| `src/hakunapi-config-test` | 0.1 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `src/hakunapi-core` | 11.6 | 15 | 1.3 | 1.2 | 0 | 230 | 21 | 55 |
| `src/hakunapi-cql2` | 1.2 | 0 | 0.0 | 0.5 | 0 | 38 | 3 | 33 |
| `src/hakunapi-cql2-functions` | 0.1 | 0 | 0.0 | 0.1 | 0 | 3 | 1 | 3 |
| `src/hakunapi-crs-properties` | 0.0 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `src/hakunapi-csv` | 0.7 | 0 | 0.0 | 0.1 | 0 | 7 | 2 | 2 |
| `src/hakunapi-geojson` | 1.5 | 0 | 0.0 | 0.4 | 0 | 24 | 3 | 19 |
| `src/hakunapi-gpkg` | 1.4 | 0 | 0.0 | 0.0 | 0 | 24 | 0 | 0 |
| `src/hakunapi-html` | 0.8 | 0 | 0.0 | 0.0 | 0 | 14 | 0 | 0 |
| `src/hakunapi-jsonfg` | 0.4 | 0 | 0.0 | 0.3 | 0 | 5 | 4 | 4 |
| `src/hakunapi-proj-gt` | 0.1 | 0 | 0.0 | 0.1 | 0 | 2 | 2 | 8 |
| `src/hakunapi-source-gpkg` | 1.7 | 5 | 2.9 | 0.3 | 0 | 23 | 3 | 5 |
| `src/hakunapi-source-postgis` | 1.9 | 9 | 4.7 | 0.1 | 0 | 35 | 3 | 6 |
| `src/hakunapi-telemetry` | 0.1 | 1 | 6.8 | 0.1 | 0 | 4 | 1 | 1 |
| `webapp-jakarta/hakunapi-simple-servlet-jakarta` | 2.0 | 5 | 2.5 | 0.0 | 0 | 32 | 0 | 0 |
| `webapp-jakarta/hakunapi-simple-webapp-jakarta` | 0.6 | 14 | 25.4 | 0.1 | 0 | 4 | 1 | 4 |
| `webapp-jakarta/hakunapi-simple-webapp-test-jakarta` | 0.0 | 0 | 0.0 | 1.1 | 29 | 0 | 11 | 22 |
| **TOTAL** | 27.4 | 54 | 2.0 | 5.1 | 29 | 501 | 64 | 183 |

## Notes

- The log statements are few and spread thin: `hakunapi-core` has the most (15, at a density of 1.3
  per kLOC), then `hakunapi-simple-webapp-jakarta` (14, the densest module), `hakunapi-source-postgis`
  (9), and `hakunapi-bytes`, `hakunapi-source-gpkg` and `hakunapi-simple-servlet-jakarta` (5 each).
- Log statements but no tests: `hakunapi-simple-servlet-jakarta`. It is a dependency of
  `hakunapi-simple-webapp-test-jakarta` (its `pom.xml`), so tests of that module can reach its code.
- Tests but no production code: `hakunapi-simple-webapp-test-jakarta`, an integration-test module
  that exercises `hakunapi-simple-servlet-jakarta` and `hakunapi-simple-webapp-jakarta`. It holds all
  29 `test_log` statements.
- No log statements: 15 of the 22 modules, among them `hakunapi-geojson`, `hakunapi-cql2`,
  `hakunapi-csv`, `hakunapi-jsonfg` and `hakunapi-proj-gt`, which have tests.
- Limits of the counts:
  - The modules sit under three aggregator POMs (`src`, `src-community`, `webapp-jakarta`) listed in
    the root `pom.xml`.
  - `test_methods` counts annotations, not parameterised rows.

## Decision

- **Chosen for the source reading:** `src/hakunapi-source-postgis` and
  `webapp-jakarta/hakunapi-simple-webapp-jakarta`; then `src/hakunapi-source-gpkg`, to replace
  `hakunapi-source-postgis` once reading the sources showed that its tests reach none of its log
  statements ([FINDINGS.md](FINDINGS.md#9-decision)).
- **Left out, though they have tests and a log density of at least 2.5:**
  `src-community/hakunapi-bytes` and `src/hakunapi-telemetry`. The research already has enough
  modules of low log density; these can be taken in later if a need arises.
- **Left out as a module:** `webapp-jakarta/hakunapi-simple-webapp-test-jakarta`, which has no
  production code and no log statements of its own. Whether its tests count as tests of
  `hakunapi-simple-webapp-jakarta` is decided in [FINDINGS.md](FINDINGS.md#9-decision).
- **Left out:** every other module, because it has no tests or a log density below 2.5 (table above).

The final modules in scope are decided in [FINDINGS.md](FINDINGS.md#9-decision).
