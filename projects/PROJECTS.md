# Projects: log density quartiles

Distribution of the log density of the meaningful, testable modules, per project and pooled across
projects.

## 1. Definition

- **Source:** `data/<project-id>/count-size.json`, written by
  [tools/count-size.py](../tools/count-size.py) in
  [survey step 2a](../procedure/survey-and-schema.md). The per-module tables are in each project's
  `SURVEY.md`.
- **Log density:** the `log_density` column, `main_log / main_kloc` (logger calls in `src/main` per
  1000 non-blank lines).
- **Modules in scope:** a module is counted only if all of these hold:
  - `test_classes` is at least 1, so the module's code is run by its own tests. The size of the suite
    is not a criterion, because the number of test classes says little about how much of a module's
    logging the tests reach;
  - `log_density` is at least 2.5 (the value as rounded in the JSON), so modules with few or no log statements do not drag the
    distribution down;
  - its code is deterministic: a module whose production code is concurrent or parallel (concurrency
    class `direct` in the [concurrency check](../procedure/survey-and-schema.md#concurrency-check)) is
    left out, because the order and count of its log records depend on timing, unless the project's
    `FINDINGS.md` records an explicit human decision to include it despite the class;
  - it is real project code: generated or demonstration modules (for example the `samples/` modules
    of a code generator) are left out, because their code is produced, not written, and says nothing
    about how the project logs.
- **Q0–Q4:** the five-number summary of the module densities: Q0 minimum, Q1 25th percentile, Q2
  median, Q3 75th percentile, Q4 maximum. Percentiles use linear interpolation between ranks
  (`statistics.quantiles(..., n=4, method="inclusive")` in Python); a sample of one module has all five
  values equal.

The numbers are derived from the JSON files and change when a project is added, re-pinned or
re-measured; recompute them from the files rather than editing them by hand.

## 2. Per project

Projects with no module in scope (for example because every module has a density below 2.5) are not
listed.

| project | modules | Q0 | Q1 | Q2 | Q3 | Q4 |
|---|---:|---:|---:|---:|---:|---:|
| dm-ai | 1 | 24.3 | 24.3 | 24.3 | 24.3 | 24.3 |
| hakunapi | 5 | 2.9 | 3.8 | 4.7 | 6.8 | 25.4 |
| metastore2 | 1 | 63.3 | 63.3 | 63.3 | 63.3 | 63.3 |
| microcks | 2 | 20.2 | 21.6 | 23.0 | 24.5 | 25.9 |
| openapi-generator | 5 | 6.7 | 8.4 | 11.3 | 15.4 | 16.1 |
| pf4j | 1 | 30.3 | 30.3 | 30.3 | 30.3 | 30.3 |
| plugin-modernizer-tool | 2 | 31.9 | 35.6 | 39.3 | 43.1 | 46.8 |
| sonar-delphi | 1 | 24.8 | 24.8 | 24.8 | 24.8 | 24.8 |
| super-fields | 1 | 2.5 | 2.5 | 2.5 | 2.5 | 2.5 |
| swagger-core | 3 | 2.5 | 3.4 | 4.2 | 4.5 | 4.8 |

Quartiles of a project with one to a few modules describe those modules, not a distribution.

## 3. Pooled across projects

Every module in scope is one sample, whatever its project.

| modules | Q0 | Q1 | Q2 | Q3 | Q4 |
|---:|---:|---:|---:|---:|---:|
| 22 | 2.5 | 4.7 | 13.4 | 25.2 | 63.3 |

A project with more modules in scope weighs more in the pooled quartiles.

## 4. Modules in scope

Each module in scope is classified by its density against the pooled median (Q2) of
[section 3](#3-pooled-across-projects):

- **DENSE:** `log_density` greater than the pooled median.
- **SPARSE:** `log_density` less than or equal to the pooled median.

The classes move with the median when the sample changes; recompute them together with the quartiles.

| project | module | log_density | main_log | test_classes | class |
|---|---|---:|---:|---:|---|
| dm-ai | `dmtools-core` | 24.3 | 2270 | 662 | DENSE |
| hakunapi | `src-community/hakunapi-bytes` | 3.8 | 5 | 8 | SPARSE |
| hakunapi | `src/hakunapi-source-gpkg` | 2.9 | 5 | 3 | SPARSE |
| hakunapi | `src/hakunapi-source-postgis` | 4.7 | 9 | 3 | SPARSE |
| hakunapi | `src/hakunapi-telemetry` | 6.8 | 1 | 1 | SPARSE |
| hakunapi | `webapp-jakarta/hakunapi-simple-webapp-jakarta` | 25.4 | 14 | 1 | DENSE |
| metastore2 | `.` | 63.3 | 649 | 85 | DENSE |
| microcks | `commons/util` | 20.2 | 30 | 14 | DENSE |
| microcks | `commons/util-el` | 25.9 | 24 | 12 | DENSE |
| openapi-generator | `modules/openapi-generator` | 6.7 | 924 | 396 | SPARSE |
| openapi-generator | `modules/openapi-generator-cli` | 8.4 | 17 | 6 | SPARSE |
| openapi-generator | `modules/openapi-generator-gradle-plugin` | 16.1 | 23 | 16 | DENSE |
| openapi-generator | `modules/openapi-generator-maven-plugin` | 11.3 | 12 | 5 | SPARSE |
| openapi-generator | `modules/openapi-generator-online` | 15.4 | 13 | 3 | DENSE |
| pf4j | `pf4j` | 30.3 | 144 | 68 | DENSE |
| plugin-modernizer-tool | `plugin-modernizer-cli` | 31.9 | 24 | 17 | DENSE |
| plugin-modernizer-tool | `plugin-modernizer-core` | 46.8 | 264 | 38 | DENSE |
| sonar-delphi | `sonar-delphi-plugin` | 24.8 | 11 | 5 | DENSE |
| super-fields | `superfields` | 2.5 | 12 | 25 | SPARSE |
| swagger-core | `modules/swagger-core` | 2.5 | 28 | 531 | SPARSE |
| swagger-core | `modules/swagger-integration` | 4.8 | 7 | 1 | SPARSE |
| swagger-core | `modules/swagger-jaxrs2` | 4.2 | 16 | 489 | SPARSE |
