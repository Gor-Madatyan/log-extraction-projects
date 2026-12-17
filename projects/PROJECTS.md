# Projects: log density and per-test determinism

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
    about how the project logs;
  - where the project has a `FINDINGS.md`, its decision keeps the module in scope: a module the human
    left out there is not counted, even if it meets the criteria above, so that the sample is the set of
    modules the research uses and not every module that could qualify.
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
| hakunapi | 2 | 2.9 | 8.5 | 14.1 | 19.8 | 25.4 |
| metastore2 | 1 | 63.3 | 63.3 | 63.3 | 63.3 | 63.3 |
| microcks | 2 | 20.2 | 21.6 | 23.0 | 24.5 | 25.9 |
| openapi-generator | 1 | 6.7 | 6.7 | 6.7 | 6.7 | 6.7 |
| pf4j | 1 | 30.3 | 30.3 | 30.3 | 30.3 | 30.3 |
| plugin-modernizer-tool | 1 | 46.8 | 46.8 | 46.8 | 46.8 | 46.8 |
| sonar-delphi | 1 | 24.8 | 24.8 | 24.8 | 24.8 | 24.8 |
| super-fields | 1 | 2.5 | 2.5 | 2.5 | 2.5 | 2.5 |
| swagger-core | 2 | 2.5 | 2.9 | 3.4 | 3.8 | 4.2 |

Quartiles of a project with one to a few modules describe those modules, not a distribution.

## 3. Pooled across projects

Every module in scope is one sample, whatever its project.

| modules | Q0 | Q1 | Q2 | Q3 | Q4 |
|---:|---:|---:|---:|---:|---:|
| 13 | 2.5 | 4.2 | 24.3 | 25.9 | 63.3 |

A project with more modules in scope weighs more in the pooled quartiles.

## 4. Modules in scope

Each module in scope is classified by its density against the pooled median (Q2) of
[section 3](#3-pooled-across-projects):

- **DENSE:** `log_density` greater than the pooled median.
- **SPARSE:** `log_density` less than or equal to the pooled median.

The classes move with the median when the sample changes; recompute them together with the quartiles.

| project | module | log_density | main_log | test_classes | class |
|---|---|---:|---:|---:|---|
| dm-ai | `dmtools-core` | 24.3 | 2270 | 662 | SPARSE |
| hakunapi | `src/hakunapi-source-gpkg` | 2.9 | 5 | 3 | SPARSE |
| hakunapi | `webapp-jakarta/hakunapi-simple-webapp-jakarta` | 25.4 | 14 | 1 | DENSE |
| metastore2 | `.` | 63.3 | 649 | 85 | DENSE |
| microcks | `commons/util` | 20.2 | 30 | 14 | SPARSE |
| microcks | `commons/util-el` | 25.9 | 24 | 12 | DENSE |
| openapi-generator | `modules/openapi-generator` | 6.7 | 924 | 396 | SPARSE |
| pf4j | `pf4j` | 30.3 | 144 | 68 | DENSE |
| plugin-modernizer-tool | `plugin-modernizer-core` | 46.8 | 264 | 38 | DENSE |
| sonar-delphi | `sonar-delphi-plugin` | 24.8 | 11 | 5 | DENSE |
| super-fields | `superfields` | 2.5 | 12 | 25 | SPARSE |
| swagger-core | `modules/swagger-core` | 2.5 | 28 | 531 | SPARSE |
| swagger-core | `modules/swagger-jaxrs2` | 4.2 | 16 | 489 | SPARSE |

## 5. Per-test determinism metrics

The per-test metrics of the [determinism study, 8.3](../procedure/determinism-study.md#83-per-test-metrics),
one row per project that has a determinism report.

- **Source:** the `per_test` section of `data/<project-id>/runs/determinism-report.json`, written by
  the project's `analysis/determinism.py`. The same figures are in the project's `DETERMINISM.md`,
  section 3, per-test metrics.
- **Unit:** one test method, identified by its `session.key`. The definitions are those of 8.3.
- **Cells:** a number of tests, then its share of the tests executed. In the two deterministic
  columns the second share is of the tests that produce logs.
- **Scope:** the selection the figures were measured on, so that a row for a selection is not read
  as a whole-suite row.

| project | scope | tests executed | produce logs | deterministic, raw | deterministic, template |
|---|---|---:|---:|---:|---:|
| dm-ai | whole suite | 8,028 | 3,855 (48.02 %) | 2,824 (35.18 % / 73.26 %) | 3,831 (47.72 % / 99.38 %) |
| hakunapi | whole suite | 31 | 26 (83.87 %) | 23 (74.19 % / 88.46 %) | 26 (83.87 % / 100 %) |
| metastore2 | representative selection, 17 classes | 129 | 68 (52.71 %) | 49 (37.98 % / 72.06 %) | 67 (51.94 % / 98.53 %) |
| microcks | whole suite of `commons/util`, `commons/util-el` | 151 | 96 (63.58 %) | 95 (62.91 % / 98.96 %) | 96 (63.58 % / 100 %) |
| openapi-generator | representative selection, 26 classes | 494 | 378 (76.52 %) | 299 (60.53 % / 79.10 %) | 368 (74.49 % / 97.35 %) |
| pf4j | whole suite | 339 | 195 (57.52 %) | 78 (23.01 % / 40.00 %) | 195 (57.52 % / 100 %) |
| plugin-modernizer-tool | core offline suite, 36 methods excluded | 187 | 80 (42.78 %) | 60 (32.09 % / 75.00 %) | 78 (41.71 % / 97.50 %) |
| sonar-delphi | whole suite of `sonar-delphi-plugin` | 22 | 6 (27.27 %) | 4 (18.18 % / 66.67 %) | 6 (27.27 % / 100 %) |
| super-fields | whole suite | 144 | 103 (71.53 %) | 103 (71.53 % / 100 %) | 103 (71.53 % / 100 %) |
| swagger-core | whole suite of `modules/swagger-core`, `modules/swagger-jaxrs2`; 1 method and 1 integration-test class excluded | 778 | 393 (50.51 %) | 218 (28.02 % / 55.47 %) | 393 (50.51 % / 100 %) |

Projects without a determinism report are not listed. The figures change when a determinism study is
run again; recompute them from the report rather than editing them by hand.
