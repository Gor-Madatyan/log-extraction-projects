# sonar-delphi: survey

Size, tests and log statements per module of the upstream sources, for choosing the modules to read
([procedure: survey](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)).

## Measurement

Upstream commit `223a6c32e27e99c7b86078a66aaab51b587d6c3e`, the pin in [upstream.env](upstream.env),
checked out in `work/sonar-delphi/src`. Measured from the repository root with:

```bash
mkdir -p data/sonar-delphi && python3 tools/count-size.py --json data/sonar-delphi/count-size.json sonar-delphi
```

The JSON output is `data/sonar-delphi/count-size.json` (git-ignored).

## Size per module

Column definitions: header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `delphi-checks` | 8.8 | 2 | 0.2 | 16.9 | 0 | 173 | 140 | 977 |
| `delphi-checks-testkit` | 1.1 | 1 | 0.9 | 0.4 | 0 | 15 | 6 | 21 |
| `delphi-frontend` | 27.8 | 62 | 2.2 | 10.3 | 1 | 664 | 138 | 626 |
| `delphi-tokens-generator-maven-plugin` | 0.2 | 0 | 0.0 | 0.3 | 0 | 3 | 1 | 5 |
| `docs/delphi-custom-rules-example` | 0.1 | 0 | 0.0 | 0.2 | 0 | 7 | 6 | 11 |
| `its` | 0.0 | 0 | 0.0 | 0.1 | 0 | 0 | 2 | 3 |
| `license-maven-plugin` | 0.1 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `sonar-delphi-plugin` | 0.4 | 11 | 24.8 | 0.3 | 0 | 9 | 5 | 22 |
| **TOTAL** | 38.5 | 76 | 2.0 | 28.5 | 1 | 872 | 298 | 1665 |

## Notes

- `delphi-frontend` holds most of the log statements (62 of 76) and most of the production code;
  `sonar-delphi-plugin` has the next most (11) at the highest density.
- `delphi-checks` has the most tests (977 of 1665 methods) but only 2 log statements of its own.
  It depends on `delphi-frontend` (`delphi-checks/pom.xml`), so its tests run the frontend's code and can produce that module's logs.
- Tests but no production code: `its`, which tests the plugin through `sonar-orchestrator`
  (`its/pom.xml`), an integration-test module.
- No log statements: `delphi-tokens-generator-maven-plugin`, `docs/delphi-custom-rules-example`,
  `its` and `license-maven-plugin`. The two Maven plugin modules (`maven-plugin` packaging) are used
  by the project's own build.
- Limits of the counts:
  - `test_methods` counts annotations, not parameterised rows; `delphi-frontend` and `delphi-checks`
    have `@ParameterizedTest` methods.
  - `docs/delphi-custom-rules-example` is a Maven module (listed in `docs/pom.xml`) that serves as
    a documentation example of a custom rule.

## Decision

- **Chosen for the source reading:** `sonar-delphi-plugin`, the only module that has tests and a log
  density of at least 2.5.
- **Left out, though it holds most of the log statements:** `delphi-frontend`, whose log density is
  below 2.5. Its code still runs, as a dependency, in the tests of `sonar-delphi-plugin`.
- **Left out as a module:** `its`, which has no production code and no log statements of its own.
- **Left out:** every other module, because it has no tests or a log density below 2.5 (table above).

The final modules in scope are decided in [FINDINGS.md](FINDINGS.md#9-decision).
