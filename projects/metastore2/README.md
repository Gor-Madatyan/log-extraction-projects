# MetaStore2 test-log extraction

Runs the tests of **MetaStore2** (KIT Data Manager's metadata repository and schema registry: a
Spring Boot 3.5 service with REST controllers, JSON / XML validation, OAI-PMH, command-line runners
and monitoring; one Gradle project, `metastore2`, whose JUnit 4 tests are run by the JUnit Vintage
engine) in a self-contained Docker image and captures every log line produced during the run as
JSON lines, in the **log-record standard 1.0.0** ([log-record-standard/](../../log-record-standard/README.md))
with the **metastore2 extension 1.0.0**. No MetaStore2 source file is modified: the extractor is
injected at test time (Gradle init scripts, a JUnit Platform listener and a ByteBuddy Java agent
that marks the `@Before` / test body / `@After` phases of JUnit 4 tests); the image's build changes
are listed in [SCHEMA.md §7](SCHEMA.md#7-decisions).

## Files

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **MetaStore2 code** and the libraries it runs with (KIT Data Manager `repo-core` / `service-base`, Spring…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (Spring Test and MockMvc `print()` output, JUnit, Gradle's test worker), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output and Gradle's JUnit XML reports |

## Quick start

From the repository root (`log-extraction-projects/`):

```bash
tools/build.sh metastore2
```

Selected classes (recommended):

```bash
docker run --rm -v "$PWD/data/metastore2/output/run:/output" -e TEST_CLASSES="JsonUtilsTest,MetadataControllerFilterTest" metastore2-test-logs
```

The representative selection (17 classes, 130 tests, about 80 seconds):

```bash
docker run --rm -v "$PWD/data/metastore2/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' projects/metastore2/scripts/sample-classes.txt | paste -sd, -)" metastore2-test-logs
```

Whole suite (82 classes, 942 tests, estimated 6–9 minutes and 250–450 MB per run; **not run with
the harness**, needs network access):

```bash
docker run --rm -v "$PWD/data/metastore2/output/run:/output" metastore2-test-logs
```

Validate:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/metastore2/output/run --extension projects/metastore2/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Build, run, environment variables, exit codes, validation, reading the logs, how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The metastore2 extension: origin rules, process model, session mapping, `ext` fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Whether repeated runs give the same logs, and where not; experiments B and C; estimate for the whole suite |
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema of the extension (registered as [log-record-standard/extensions/metastore2.schema.json](../../log-record-standard/extensions/metastore2.schema.json)) |
| [SURVEY.md](SURVEY.md), [FINDINGS.md](FINDINGS.md) | Size of the project, and what its sources show (concurrency, build, tests, logging, pitfalls) |

## Layout

```
projects/metastore2/
├── upstream.env       pinned upstream repository and commit
├── run.env            how tools/run.sh and tools/run-repeated.sh run the harness
├── README.md, SURVEY.md, FINDINGS.md, SCHEMA.md, USAGE.md, DETERMINISM.md
├── Dockerfile, Dockerfile.dockerignore, .gitignore
├── docker/            entrypoint (run-tests.sh), Gradle init scripts, logback-extract.xml
├── extractor/         Maven project of the extractor (JUnit listener, Logback appender, phase agent, session tracker)
├── schema/            log-record.schema.json (extension schema)
├── scripts/           sample-classes.txt (representative selection)
└── analysis/          determinism.py, isolation.py (comparison of runs)
```

Run output is written outside this folder, under `data/metastore2/` (git-ignored).

## Results of the reference runs

**The whole suite was not run** with the harness; the checks and the determinism study ran on the
representative selection ([scripts/sample-classes.txt](scripts/sample-classes.txt): 17 classes, 130
tests, 9 of the classes with a Spring application context). The estimate for the whole suite is in
[DETERMINISM.md §5](DETERMINISM.md#5-estimate-for-the-whole-suite).

Representative selection, 5 runs back to back after a warm-up, same image
(`sha256:6e4f7ace…`), 2026-12-01 (details in [DETERMINISM.md](DETERMINISM.md)):

| | Value |
|---|---|
| Tests | 130: 129 successful, 1 skipped, 0 failed; same order in every run |
| Duration | 77.8–83.3 s per run (`--cpus=1`: 122 and 132 s) |
| `app-logs.jsonl` | 5,038 records in four runs, 5,037 in one; 78 sessions; 10.1 MB |
| `harness-logs.jsonl` | 24,493 records in every run; 148 sessions; 45.3 MB |
| Validation | `validate.py` `OK` and `complete: true` for all 7 runs (5 normal, 2 slowed) |

### Verification checks

Checks of [Step 6](../../procedure/verification.md#checks), on image `sha256:6e4f7ace8091…`, commit
`7c8dec288`, on 2026-12-01; run outputs in `data/metastore2/output/sample` (the reference run) and
`data/metastore2/output/checks`.

| Check | Result |
|---|---|
| V1 | The final Dockerfile builds with `--no-cache` in 202 s (332 s the very first time, when the base images were downloaded too; 6 CPUs, 4 GB for Docker) and the warm-up passes; later harness changes rebuild in about 40 s. The image is 1.73 GB on disk. |
| V2, V3 | The representative selection ran twice, exit 0 both times, 130 tests (129 passed, 1 `@Ignore` skipped), 5,037 and 5,038 application and 24,493 harness records, `run.json` `complete: true`, `validate.py` reporting `OK` with one `timestamp_order` warning each; every other completed run of the checks also validates `OK`. The validator takes about 13 seconds on the selection. |
| V4 | `analysis/determinism.py` on the two runs: same 130 tests, outcomes and execution order; all 78 application sessions present in both; record counts and template sequences identical in 77 of 78 sessions; the one difference is a single `MetaStoreMonitoringService` record of the monitoring scheduler in `ActuatorPrometheusTest` (timing, `concurrent`); message texts equal after masking numbers (object hashes) in all but that session. |
| V5 | `app-logs.jsonl` holds 2,321 `app` and 2,716 `app_library` records (`repo-core`, `service-base`, Spring Boot), all `code_source`; no test class appears as a caller in it; nothing `unknown` / `unresolved`; `harness-logs.jsonl` holds 23,252 `test_library` records (MockMvc `print()` and Spring Test logging), 687 `test` and 554 lifecycle records. Top application loggers: `repo-core`'s `DataResourceUtils` (1,532), `DataResourceService` (571), and MetaStore2's `MetadataSchemaRecordUtil` (563), `MetastoreOAIPMHRepository` (444) and `AbstractOAIPMHRepository` (290); `repo-core` and `service-base` together 2,583 records. Found on the way: JUnit 4 and Hamcrest reach the production classpath through `json-simple` and are excluded by rule ([SCHEMA.md §2](SCHEMA.md#2-origin-rules)). |
| V6 | The 5,101 Logback lines in `raw/console.log` equal the 5,101 log records of both files; 20 sampled messages were all found. |
| V7 | Throw-away JUnit 4 probe classes (not left in the repository) with every hook logging, a failing test, a failing `@Before`, a failing `@BeforeClass`, an `@Ignore`d test, an assumption failure, a `Parameterized` test, an `Enclosed` nested class, a second thread, and a Spring Boot test with MockMvc: every record in the expected scope / phase / attribution (Spring context start-up in the class's `before_all`, the second thread `concurrent`, the assumption `ABORTED`, the failing `@BeforeClass` a FAILED container), exit 1, `validate.py` `OK`. |
| V8 | The plain upstream `./gradlew test --tests …` (JUnit 4 runner, JaCoCo, no extractor) in the same image gives the same 130 test cases with the same outcomes as the harness. |
| V9 | `AclEntryTest#testHashCode` exit 0 (1 test); `AclEntryTest,NoSuchClassTest` exit 2 with `ext.unmatched_selection: ["NoSuchClassTest"]`; `TEST_SCOPE=bogus` and `TEST_SCOPE=it` exit 2; `TEST_SCOPE=unit` was not run (it is the whole suite, as `all`). |
| V10 | On `JsonUtilsTest,MetadataControllerFilterTest` (54 tests): `LOG_LEVEL=INFO` 462 instead of 1,483 application records; `CAPTURE_CONSOLE=false` no `stdout` / `stderr` records (2,207 fewer); `MAX_STACK_DEPTH=3` gives `frames_omitted` of 66–74 on logged exceptions; `RUN_ID` appears in every record and `RUN_LABEL` in `run.json`; a second run into the same directory replaced all files. |
| V11 | The selection with `--network none` exits 1 with 31 failed tests, all of them network fetches (`JsonUtilsTest` 15, `MetadataControllerFilterTest` 11, `DownloadUtilTest` 2, `ElasticIndexerRunnerTest` 2, `OaiPmhControllerTest` 1); `RUNTIME_OPTS=-Xmx8m` exits 3 with `complete: false`. Found on the way and fixed: upstream's `build.gradle` configures `maxHeapSize` and JaCoCo after the init script, so both are now applied after project evaluation. |
| V12 | `git status` lists nothing outside `projects/metastore2/`. |
| V13 | The schema is registered as `log-record-standard/extensions/metastore2.schema.json` and the validator finds it without `--extension`. |

The reference run (`data/metastore2/output/sample`) in more detail:

- Volume: `app-logs.jsonl` 5,037 records (10 MB), `harness-logs.jsonl` 24,493 records (44 MB); the
  harness file is the larger one because of 23,126 console lines of MockMvc `print()`. At
  `LOG_LEVEL=TRACE`, upstream's level, the selection gives 32,347 application records (64 MB).
- Sessions and phases: the application records fall in 78 sessions: 2,960 records in `test_body`,
  1,491 in `before_each` (`@Before` methods that create test data through the controllers), 578 in
  `before_all` (application-context start-up of the 9 Spring classes), 3 in `after_each` and 5 at
  process scope. 127 records are at process scope in all (Spring's test-context resolution during
  discovery), 5 of them in `app-logs.jsonl` (Spring's `ClassPathScanningCandidateComponentProvider`).
- 12 application records (the monitoring scheduler) have `attribution = "concurrent"`.
- Lifecycle: 130 tests (129 `SUCCESSFUL`, 1 `skipped` by `@Ignore` in
  `SchemaRegistryControllerTestAccessWithAuthenticationEnabled`), 17 containers.
- The Spring Boot banner gives 63 `stdout` records in `app-logs.jsonl`.
- Event keys: the 4,974 application log records come from 142 code locations (`ext.location_id`)
  but 271 distinct `statement_id` values.
- `timestamp_order`: the first log event (`seq` 2) is stamped 18 ms before `process_started`.

Determinism highlights ([DETERMINISM.md](DETERMINISM.md)):

- Outcomes, harness record count and session set are identical in all runs.
- Application stream: 98.72 % of sessions have the same template sequence (100 % at
  `test_thread` attribution); 65.38 % are byte-identical, 98.72 % after masking numbers (PID,
  dates, object hashes).
- Harness stream: 94.59 % of sessions have the same template sequence; the rest are MockMvc
  `print()` headers (hash-valued `ETag`, UUIDs) and Prometheus scrape lines.
- The only timing-dependent source observed is the every-second monitoring job in
  `ActuatorPrometheusTest`.
- Larger than any run-to-run difference: the root log level is switched off when the first Spring
  context starts, so a test logs up to 2.3 times more when its class runs alone (experiment C).

## Requirements and limitations

- Docker (BuildKit). The build needs network access (Gradle distribution, dependencies); **some
  tests need it too** (json-schema.org, httpbin.org, www.example.org): without network 31 of the 130
  tests of the selection fail (V11).
- One test JVM, tests run sequentially; the whole image is 1.73 GB.
- Volume: the controller tests' MockMvc `print()` output dominates `harness-logs.jsonl`;
  `CAPTURE_CONSOLE=false` drops it.
- **The whole suite was not run** with the harness; only the representative selection and smaller
  checks. Its cost is an estimate ([DETERMINISM.md §5](DETERMINISM.md#5-estimate-for-the-whole-suite)).
  [Step 8](../../procedure/determinism-study.md) ran on the selection.
- Records depend on the selection and its order (DETERMINISM.md 4.3); `LOGEXTRACT_ROOT_LEVEL`
  fixes the root level but was not part of the determinism study.
- The isolated runs of experiment C were not validated one by one.
- `timestamp_order` warning in every run: 1–2 backwards steps in the single process
  ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)).
- Other known gaps (background-thread attribution, network tests, discovery logging at process
  scope): [SCHEMA.md §8](SCHEMA.md#8-known-gaps).
