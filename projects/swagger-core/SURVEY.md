# swagger-core: survey

Size, tests and log statements per module of the upstream sources, for choosing the modules to read
([procedure: survey](../../procedure/survey-and-schema.md#2a-measure-and-choose-modules)).

## Measurement

Upstream commit `fe918cc9a1294c52116c1158acf2f6540657c812`, the pin in [upstream.env](upstream.env),
checked out in `work/swagger-core/src`. Measured from the repository root with:

```bash
mkdir -p data/swagger-core && python3 tools/count-size.py --json data/swagger-core/count-size.json swagger-core
```

The JSON output is `data/swagger-core/count-size.json` (git-ignored).

## Size per module

Column definitions: header of [tools/count-size.py](../../tools/count-size.py).

| module | main_kloc | main_log | log_density | test_kloc | test_log | main_classes | test_classes | test_methods |
|---|---:|---:|---:|---:|---:|---:|---:|---:|
| `modules/swagger-annotations` | 1.2 | 0 | 0.0 | 0.0 | 0 | 61 | 0 | 0 |
| `modules/swagger-core` | 11.0 | 28 | 2.5 | 18.0 | 14 | 98 | 531 | 525 |
| `modules/swagger-eclipse-transformer-maven-plugin` | 0.2 | 0 | 0.0 | 0.0 | 0 | 2 | 0 | 0 |
| `modules/swagger-gradle-plugin` | 0.5 | 0 | 0.0 | 2.5 | 0 | 3 | 86 | 1 |
| `modules/swagger-integration` | 1.5 | 7 | 4.8 | 0.0 | 0 | 27 | 1 | 1 |
| `modules/swagger-java17-support` | 0.0 | 0 | 0.0 | 0.7 | 4 | 0 | 26 | 9 |
| `modules/swagger-jaxrs2` | 3.8 | 16 | 4.2 | 17.8 | 4 | 32 | 489 | 164 |
| `modules/swagger-jaxrs2-servlet-initializer` | 0.0 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `modules/swagger-jaxrs2-servlet-initializer-v2` | 0.0 | 0 | 0.0 | 0.0 | 0 | 1 | 0 | 0 |
| `modules/swagger-maven-plugin` | 0.4 | 0 | 0.0 | 2.6 | 0 | 3 | 90 | 0 |
| `modules/swagger-models` | 7.2 | 0 | 0.0 | 0.4 | 1 | 68 | 5 | 25 |
| `modules/swagger-project-jakarta/modules/swagger-maven-plugin-jakarta` | 0.3 | 1 | 3.6 | 0.0 | 0 | 1 | 0 | 0 |
| **TOTAL** | 26.2 | 52 | 2.0 | 42.1 | 23 | 297 | 1228 | 725 |

## Notes

- `swagger-core` holds most of the log statements (28 of 52) and most of the test methods (525 of
  725); `swagger-jaxrs2` has the next most of both (16 statements, 164 methods).
- `test_classes` is much larger than `test_methods` for `swagger-core`, `swagger-jaxrs2`,
  `swagger-gradle-plugin` and `swagger-maven-plugin`: most of their test classes are fixtures
  (models and resources the tests scan), not test classes. In `swagger-core`, 107 files contain test
  annotations.
- Log statements but no tests: `swagger-maven-plugin-jakarta`. Its own code is a transformer
  (`JakartaTransformer.java`) that derives the Jakarta variant of `swagger-maven-plugin` during the
  build. The other Jakarta modules under `modules/swagger-project-jakarta/` have only a `pom.xml` in
  the sources.
- Tests but no production code: `swagger-java17-support`, which depends on `swagger-jaxrs2`,
  `swagger-core`, `swagger-models` and `swagger-annotations`. The root `pom.xml` includes it only in
  the profile `java-17-modules`, active on JDK 17 and later.
- No log statements: `swagger-annotations`, `swagger-eclipse-transformer-maven-plugin`,
  `swagger-gradle-plugin`, `swagger-jaxrs2-servlet-initializer`,
  `swagger-jaxrs2-servlet-initializer-v2`, `swagger-maven-plugin` and `swagger-models` (which has
  7.2 kLOC and 25 test methods).
- Limits of the counts:
  - `swagger-gradle-plugin` is not in the Maven reactor: it has its own Gradle build
    (`build.gradle`).
  - `test_methods` counts annotations, not parameterised rows or TestNG data providers; the tests
    use TestNG, and `swagger-core` has `@DataProvider` methods whose rows the count does not
    expand.

## Decision

- **Chosen for the source reading:** `modules/swagger-core`, `modules/swagger-integration` and
  `modules/swagger-jaxrs2`, the modules that have tests and a log density of at least 2.5.
- **Left out as a module:** `modules/swagger-java17-support`, which has no production code and no
  log statements of its own. It is built only on JDK 17 and later (profile `java-17-modules`).
- **Left out:** every other module, because it has no tests or a log density below 2.5 (table above).

The final modules in scope are decided in [FINDINGS.md](FINDINGS.md#9-decision).
