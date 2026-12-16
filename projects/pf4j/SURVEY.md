# pf4j: survey

Size and log density per module of the pinned pf4j sources, and the modules chosen from them
([procedure, Step 2](../../PROCEDURE.md#step-2-survey-the-project)). What reading the sources
showed is in [FINDINGS.md](FINDINGS.md).

## 1. Measurement

Upstream commit `beb598090b6f58ce78988cb781ee71c289131df1`, the pin in [upstream.env](upstream.env).
Measured from the repository root with:

```bash
mkdir -p data/pf4j && python3 tools/count-size.py --json data/pf4j/count-size.json pf4j
```

## 2. Size per module

The columns are defined in the header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `demo/gradle/api` | 0.0 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `demo/gradle/app` | 0.1 | 8 | 76.2 | 0.0 | 0 | 4 | 0 | 0 |
| `demo/gradle/plugins/plugin1` | 0.0 | 3 | 100.0 | 0.0 | 0 | 2 | 0 | 0 |
| `demo/gradle/plugins/plugin2` | 0.0 | 2 | 71.4 | 0.0 | 0 | 2 | 0 | 0 |
| `demo/gradle/plugins/plugin3` | 0.0 | 3 | 130.4 | 0.0 | 0 | 2 | 0 | 0 |
| `demo/maven/api` | 0.0 | 0 | 0.0 | 0.0 | 0 | 3 | 0 | 0 |
| `demo/maven/app` | 0.2 | 18 | 105.3 | 0.0 | 0 | 7 | 0 | 0 |
| `demo/maven/plugins/plugin1` | 0.0 | 3 | 100.0 | 0.0 | 0 | 2 | 0 | 0 |
| `demo/maven/plugins/plugin2` | 0.0 | 2 | 80.0 | 0.0 | 0 | 2 | 0 | 0 |
| `maven-archetypes/quickstart/src/main/resources/archetype-resources/app` | 0.1 | 0 | 0.0 | 0.0 | 0 | 3 | 0 | 0 |
| `maven-archetypes/quickstart/src/main/resources/archetype-resources/plugins/hello` | 0.0 | 0 | 0.0 | 0.0 | 0 | 2 | 0 | 0 |
| `maven-archetypes/quickstart/src/main/resources/archetype-resources/plugins/welcome` | 0.0 | 0 | 0.0 | 0.0 | 0 | 2 | 0 | 0 |
| `pf4j` | 4.8 | 144 | 30.3 | 5.6 | 0 | 90 | 68 | 341 |
| **TOTAL** | 5.3 | 183 | 34.3 | 5.6 | 0 | 122 | 68 | 341 |

## 3. Notes

- `pf4j`, the library itself, holds most of the log statements and every test.
- Log statements but no tests: the demo applications and plugins under `demo/maven/` and
  `demo/gradle/`. Their statements could only produce records if tests of another module ran their
  code; `pf4j`'s tests do not (`pf4j/pom.xml` depends on none of them).
- No module has tests without production code.
- No log statements: `demo/*/api` and the `maven-archetypes` rows.
- Limits of the counts that matter here:
  - The `maven-archetypes/quickstart/src/main/resources/archetype-resources/*` rows are not build
    modules: they are template sources shipped as resources of the archetype, counted because their
    paths contain `src/main/java`.
  - `demo/gradle` is a separate Gradle build; the Maven reactor (`pom.xml`) has the modules `pf4j`,
    `demo/maven` and `maven-archetypes/quickstart`.
  - `test_log` counts logger calls only: lines that tests print with `System.out.println` are not
    counted.
  - `test_methods` counts annotations, not parameterised rows; `pf4j` has no parameterised tests
    ([FINDINGS.md](FINDINGS.md#4-tests)).

## 4. Decision

This survey was written after the harness had been built; it records the scope the harness was
built with rather than a choice made from the table.

- **Covered:** `pf4j` (main code and all tests), as the [README](README.md) states.
- **Left out:** every `demo/` module and the `maven-archetypes` template sources. The existing
  documents give no reason for leaving them out; the table shows the one that applies: none of them
  has tests, and no test of `pf4j` runs their code.

The final modules in scope are recorded in [FINDINGS.md](FINDINGS.md#9-decision).
