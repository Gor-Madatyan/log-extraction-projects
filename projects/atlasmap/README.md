# AtlasMap test-log extraction

Runs AtlasMap's JUnit tests in a self-contained Docker image and captures every log line produced
during the run as JSON lines, in the **LogPath log-record standard 1.0.0**
(`log-record-standard/` next to this repository) with the **atlasmap extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **AtlasMap application code** (`io.atlasmap` production modules) and the libraries it runs with (Jackson, Camel, Daffodil, Spring Boot, Kafka clients…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (JUnit, Camel test support, embedded Kafka / ZooKeeper, Surefire…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, test JVMs, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports per module |

Every record carries a `session` (the test, test class or JVM it was emitted in), a stable
cross-run `session.key`, the raw `message_template` and its arguments, the exact `caller` of the
log statement, a stable `ext.location_id` and the standard's `statement_id`. So logs can be grouped
into per-test sessions, joined with each test's outcome, and compared across runs, with the same
code as every other LogPath project.

No AtlasMap source file is modified. The extractor is injected at test time; the image's build
changes (one test JVM per module, JUnit 4 tests of `camel` on the JUnit Platform, a working SLF4J
binding) are listed in [SCHEMA.md §10](SCHEMA.md#10-decisions).

## Quick start

From the repository root (`atlasmap-test-extraction/`):

```bash
docker build -f log-extraction/Dockerfile -t atlasmap-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

Selected test classes (comma- or space-separated; `Class#method` and Surefire patterns work too):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="DefaultAtlasContextTest,JsonJsonComplexTest,RestTest" atlasmap-test-logs
```

Whole suite (empty `TEST_CLASSES`; 207 test classes, 1,646 tests in 27 modules, about 100 s):

```bash
docker run --rm --network none -v "$PWD/out:/output" atlasmap-test-logs
```

The container exits with `0` (all tests passed), `1` (a test failed; logs complete), `2` (bad
selection, e.g. an unknown class name, or no test ran) or `3` (harness error; output incomplete).

Check an output directory against the standard (`pip install jsonschema`, from `log-extraction-projects/`):

```bash
python3 log-record-standard/tools/validate.py atlasmap-test-extraction/out --extension atlasmap-test-extraction/log-extraction/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, selecting tests and modules, environment variables, exit codes, validation, reading and joining the logs (`jq`, pandas), how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The record: fields, app / harness routing, sessions and how to correlate application logs with test executions, lifecycle events, `run.json`, extension fields, build decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are over 5 identical runs of the whole suite, and where variation comes from |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable JSON Schema 2020-12 of a record (`$ref`s the standard's base schema) |

## Layout

```
log-extraction/
├── README.md / USAGE.md / SCHEMA.md / DETERMINISM.md
├── Dockerfile                      # image: JDK 17 + Maven + compiled AtlasMap + offline deps (UI not built)
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # entrypoint: selection, two Surefire phases (Log4j 2 / Logback modules), run.json, exit code
│   ├── patch-build.sh              # image-only build changes (forkCount 1, JUnit Vintage for camel)
│   ├── log4j2-extract.xml          # logging config of the Log4j 2 modules + the JSONL appender
│   └── logback-extract.xml         # logging config of the Spring Boot modules + the JSONL appender
├── extractor/                      # logextract.jar: JUnit listener, Jupiter phase extension, Log4j 2 and Logback
│                                   #   appenders, console capture, origin classifier, run.json writer
├── schema/log-record.schema.json   # atlasmap extension schema
├── scripts/
│   ├── sample-classes.txt          # the 26-class representative selection (191 tests, about 1 minute)
│   └── run-repeated.sh             # N consecutive runs into runs/determinism/run-1..N (whole suite by default)
├── analysis/determinism.py         # cross-run determinism report
├── output/                         # ad-hoc runs (git-ignored)
└── runs/                           # sample runs, the 5 determinism runs + determinism-report.json (git-ignored)
```

## Results of the reference runs

Five consecutive runs of the whole suite, image built from commit `6c07fff6` (AtlasMap
2.6.0-SNAPSHOT), Docker Desktop, 6 vCPU / 4 GB, aarch64, 94–110 s per run.

| | Per run |
|---|---|
| Tests | 1,639 passed, 5 skipped (`@Disabled`), 2 aborted (Selenium `E2ETest`s need Chrome), 0 failed — in all 5 runs |
| Test JVMs | 27 (one per module: 25 Log4j 2 modules, then `standalone` and `mock-embedded` on Logback) |
| `app-logs.jsonl` | 64,465 – 64,474 records (63,656 on the test thread in every run), 744 sessions, 333 code locations |
| `harness-logs.jsonl` | 10,684 – 10,688 records (7,032 lifecycle), 1,880 sessions |
| Validation | `validate.py`: `OK` for every run (schema and all invariants) |

Determinism highlights (details in [DETERMINISM.md](DETERMINISM.md)):

- Test outcomes and execution order were identical in every run.
- Event sequences: 99.06 % of application sessions and 99.79 % of harness sessions are identical
  in all runs; per-session `ext.location_id` sequences are identical in 99.6 % of application
  sessions. The variation comes from the embedded Kafka Connect test (rebalance timing), field-action
  lists built from `Class.getMethods()` (JVM-dependent order), a `HashSet` of REST resources in
  `mock-embedded`, class-loading order in one test, and Camel shutdown hooks at the end of the `camel`
  JVM.
- Message text: only 48 % of application sessions are identical without masking, because AtlasMap's
  debug messages concatenate Java identity hash codes (`…Mapping@9a2ec9b`) and some tests use the
  current date / time as data. After the standard masks (plus two Kafka id rules) 99.06 % are
  identical. Harness text is 98.5 % identical unmasked.
- Use `ext.location_id` rather than `statement_id` as the sequence key: AtlasMap's concatenated
  messages make `statement_id` carry hash codes (10,259 distinct ids for 333 locations).

Reproduce with `scripts/run-repeated.sh` and `analysis/determinism.py` ([DETERMINISM.md §6](DETERMINISM.md#6-reproducing)).

## Requirements and limitations

- Docker with BuildKit; network access only to build the image (about 10 minutes the first time).
  Runs are offline (`--network none` works).
- One test JVM per module, JVMs one after another, tests sequential inside each, which the session
  attribution relies on. AtlasMap's own build uses two parallel JVMs per module (SCHEMA.md §10.3).
- The TypeScript UI is not built; the Selenium `E2ETest`s abort themselves without Chrome, as in any
  environment without it. Modules with test classes but no JUnit engine (`lib/expression`,
  `lib/modules/csv/core`, `lib/modules/java/core-test`, `examples/*`) run no tests, as in AtlasMap's
  own build.
- Known capture gaps (concatenated message templates, Kafka's prefixed templates, the maven-plugin
  tests' nested Maven process, native JVM output, background-thread attribution) are listed in
  [SCHEMA.md §11](SCHEMA.md#11-known-gaps).
