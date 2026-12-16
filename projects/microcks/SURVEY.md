# microcks: survey

Size, tests and log statements per module of the upstream sources, and the modules chosen for the
source reading ([procedure: survey](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)).

## Measurement

Upstream commit `dada0b444657328a0a78161c58bb425bf579af9f`, the pin in [upstream.env](upstream.env),
checked out in `work/microcks/src`. Measured from the repository root with:

```bash
mkdir -p data/microcks && python3 tools/count-size.py --json data/microcks/count-size.json microcks
```

The JSON output is `data/microcks/count-size.json` (git-ignored).

## Size per module

Column definitions: header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `commons/model` | 2.1 | 0 | 0.0 | 0.0 | 0 | 53 | 1 | 1 |
| `commons/util` | 1.5 | 30 | 20.2 | 2.4 | 0 | 19 | 14 | 93 |
| `commons/util-el` | 0.9 | 24 | 25.9 | 0.7 | 0 | 37 | 12 | 48 |
| `distro/uber` | 0.2 | 8 | 33.3 | 0.0 | 0 | 5 | 0 | 0 |
| `distro/uber-async-minion` | 0.2 | 11 | 67.1 | 0.0 | 0 | 4 | 0 | 0 |
| `minions/async` | 5.0 | 75 | 14.9 | 4.0 | 0 | 66 | 39 | 116 |
| `webapp` | 22.8 | 618 | 27.1 | 17.7 | 21 | 332 | 127 | 535 |
| TOTAL | 32.8 | 766 | 23.4 | 24.8 | 21 | 516 | 193 | 793 |

## Notes

- `webapp` holds most of the log statements (618 of 766) and most of the test methods (535 of 793).
- `distro/uber` and `distro/uber-async-minion` have log statements but no tests.
- `commons/model` has no log statements. Its classes are used by `webapp` and by the tests of
  `commons/util` and `commons/util-el`.
- No module has tests without production code of its own.
- Limits of the counts:
  - Part of `webapp` logs through a project-specific wrapper,
    `webapp/src/main/java/io/github/microcks/util/SafeLogger.java`. Its instances are named `log`,
    so the tool counts these calls too.
  - `test_methods` counts annotations, not parameterised rows: `commons/util` and `webapp` have
    `@ParameterizedTest` methods, and Jazzer's `@FuzzTest` is not counted.
  - `test_classes` of `webapp` includes the `*IT` and `*Fuzz` classes, which upstream runs only in
    the `it` and `fuzz` profiles of `webapp/pom.xml`.

## Decision

This survey was written after the harness was built, so the decision records the modules the
harness covers.

- **Chosen for the source reading:** `commons/util`, `commons/model`, `commons/util-el` and
  `webapp`, the modules whose tests the harness runs (default of `TEST_MODULES` in
  [docker/run-tests.sh](docker/run-tests.sh); [SCHEMA.md](SCHEMA.md#process-model)).
- **Left out:** `minions/async`, `distro/uber` and `distro/uber-async-minion`. The existing documents
  give no reason for leaving them out. The image holds only their POMs, because Maven reads every
  module POM of the reactor ([Dockerfile](Dockerfile)).

The final modules in scope are decided in [FINDINGS.md](FINDINGS.md#9-decision).
