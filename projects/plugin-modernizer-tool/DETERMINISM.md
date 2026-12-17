# Plugin Modernizer Tool determinism study

- All 187 offline-eligible core tests passed on each of three runs, in the same execution order.
- The 823 harness records per run had identical rendered messages, templates and order.
- Of the 80 tests with application logs in every run, 60 had identical rendered messages and 78
  had identical template sequences. The two structural or order differences came from a leftover
  metadata cache file and OpenRewrite's iteration over parser groups.

## 1. Setup

| Item | Study configuration |
|---|---|
| Source | [`upstream.env`](upstream.env), `583361308d028165531eea44dfc1594ffb3a6bcf` |
| Image | `plugin-modernizer-tool-test-logs`, `sha256:a4c8235d23c350a4f1eb69a2c17684609188a2b2a4d8a23944fc782a88fc6cbc` |
| Runtime | Eclipse Adoptium JDK 21.0.7, Linux aarch64, Docker 29.10.2 with six logical CPUs |
| Scope | All 187 eligible tests in `plugin-modernizer-core`. The full upstream suite includes 36 [excluded core methods](docker/offline-exclusions.txt) and the CLI module. |
| Runs | Three back to back in one container on 17 December 2026, 17:04–17:06 Yerevan time. Each Surefire execution started a fresh JVM and the container filesystem persisted between runs. |
| Validation | All three complete, exit code 0 and standard validator `OK`. |
| Evidence | `data/plugin-modernizer-tool/runs/`, including the manifests, image ID and `determinism-report.json`. |

## 2. Method

[`analysis/determinism.py`](analysis/determinism.py) aligns test and class sessions by their
JUnit keys and process sessions by Surefire execution. It compares record counts, template
multisets and order, event keys and rendered messages. The message comparison uses the standard
[L0–L4 masks](../../log-record-standard/docs/comparing-runs.md). The report also groups by class
and compares records after dropping `concurrent` attribution.

## 3. Results

### 3.1 Outcomes and volume

| Run | Seconds | Passed | App records | Harness records | Total output |
|---|---:|---:|---:|---:|---:|
| `run-1` | 29.91 | 187 | 302 | 823 | 3.21 MB |
| `run-2` | 31.84 | 187 | 303 | 823 | 3.22 MB |
| `run-3` | 68.60 | 187 | 303 | 823 | 3.22 MB |

The third run overlapped the repeat of the verification sample and a cold Docker build. The
run series kept the default container CPU configuration.

The final fixture list explicitly declares dependencies that were already present in the study
image. The independent image initialized from an empty Maven cache also passed all 187 cases
with the final list (`data/plugin-modernizer-tool/output/cold-verified/`).

### 3.2 Per-test metrics

| Metric | Tests | Share of executed | Share of tests with logs |
|---|---:|---:|---:|
| Executed | 187 | 100% | |
| Produce application logs | 80 | 42.78% | 100% |
| Deterministic, raw | 60 | 32.09% | 75.00% |
| Deterministic, template | 78 | 41.71% | 97.50% |

All 80 logging tests produced application records in every run. The denominator is the offline
core selection, with one test method per session.

### 3.3 Session and record comparisons

| Check | Application, 80 sessions | Harness, 221 sessions |
|---|---:|---:|
| Same record count | 98.75% | 100% |
| Same template multiset | 98.75% | 100% |
| Same ordered templates | 97.50% | 100% |
| Same raw messages (L0) | 75.00% | 100% |
| Same messages after L1 | 75.00% | 100% |
| Same messages after L2 | 88.75% | 100% |
| Same messages after L3 | 92.50% | 100% |
| Same messages after L4 | 97.50% | 100% |
| Same `statement_id` sequence where present | 92.50% | 100% |
| Same `ext.location_id` sequence where present | 97.50% | 100% |

Of 284 application records aligned inside template-stable sessions, 246 (86.62%) have identical
raw messages. The other 38 align after masking identifiers (28 records), paths and ports (6),
or numbers (4). All 823 position-aligned harness messages match. Every application record was
captured by Logback on the test thread, so the thread filter gives the same application results.

## 4. Sources of variation

### Cache file carried across runs

`DeclarativeRecipesTest.fetchMinimalMetadata` runs after `FetchMetadataTest` and leaves
`target/plugin-metadata`, written by `MetadataFinalizerVisitor.visit`. In `run-2` and `run-3`, the
first metadata test, `testPluginWithJenkinsfileWithJdkInfoVersionAndPlatform`, enters
`FetchMetadataTest.cleanupTarget` with that file present. `CacheManager.remove` logs its deletion at
line 144 in `before_each`. This is the single extra application record in those runs. A fresh
container starts without the file, as in the two separate sample runs.

### Parser-group order

`IsUsingArchetypeCommonFileTest.testNotUsingCommonFile` supplies Java, YAML and Maven inputs.
OpenRewrite 8.42.0's `RewriteTest.rewriteRun` groups the sources by parser builder in a `HashMap`
and builds the source list in map iteration order. `IsUsingArchetypeCommonFile` visits that list,
and `ArchetypeCommonFileVisitor.visit` logs one classification per source. The first two runs visit
`pom.xml`, `Foo.java`, `file.yaml`. The third visits `Foo.java`, `file.yaml`, `pom.xml`. The multiset
of three records is the same.

### Rendered values

| Source | Cause and affected records |
|---|---|
| Temporary paths | JUnit's `@TempDir` changes paths in all seven `CacheManagerTest` methods. `CacheManager.init`, `get` and `remove`, and `JsonUtils.toJsonFile` render them in 18 records. L2 matches their numeric tokens and L3 also masks temporary paths. |
| Object identity | `EnsureIndexJelly.getScanner` logs `shouldCreate.toString()` at line 99. The inherited `Object.toString()` embeds an identity hash in 10 records across four tests. L2 masks it and `ext.location_id` preserves the call-site key. |
| Loopback ports | `PluginServiceTest` uses WireMock's `getHttpBaseUrl()` with an allocated port. `JsonUtils.fromUrl` and `CSVUtils.fromUrl` log request URLs before and after fetching, producing six variable records across three tests. L3 masks the port. |
| Mock URL hashes | Four `GHServiceTest` methods return a Mockito `URL` mock from `getHtmlUrl()`. `GHService.fork` renders its `toString()` at line 293, printing a decimal hash code. L4 masks the hash in four records. |

## 5. Cost estimate

Before the series, the representative selection and `CacheManagerTest` baseline gave an estimate
of 52–112 seconds and 2.95–3.77 MB per eligible-suite run, recorded in
`data/plugin-modernizer-tool/cost-estimate.json`. That supported running the entire offline
selection. The measured range was 30–69 seconds and about 3.2 MB per run.

## 6. Using these logs

Join records within a run by `session.id` and align tests across runs by `session.key`. Prefer
`ext.location_id` when grouping statements whose messages include values. Compare multisets if
the order of file classification is immaterial. Keep the cache-deletion record when studying
filesystem state across runs.

## 7. Reproduce the study

Run from the repository root. The scripts use the network mode and validator in [`run.env`](run.env).

```bash
tools/run-repeated.sh plugin-modernizer-tool --suite --validate
python3 projects/plugin-modernizer-tool/analysis/determinism.py data/plugin-modernizer-tool/runs/run-{1,2,3} \
  --json data/plugin-modernizer-tool/runs/determinism-report.json --examples 6
```
