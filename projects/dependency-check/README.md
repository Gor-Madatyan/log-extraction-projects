# dependency-check test-log extraction

Runs OWASP dependency-check's JUnit tests in a self-contained Docker image and captures every log
line produced during the run as JSON lines, in the **LogPath log-record standard 1.0.0**
([log-record-standard/](../../log-record-standard)) with the **dependency-check extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **dependency-check application code** (the `utils`, `core`, `cli`, `ant` and `maven` modules) and the libraries it runs with (Lucene, H2, Jackson, HttpClient, open-vulnerability-clients…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (JUnit, Mockito, Surefire, Maven plugin testing harness…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, test JVMs, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports |

Every record carries a `session` (the test, test class or JVM it was emitted in), a stable
cross-run `session.key`, the raw `message_template` and its arguments, the exact `caller` of the
log statement and two stable statement keys (`statement_id`, `ext.location_id`). So logs can be
grouped into per-test sessions, joined with each test's outcome, and compared across runs, with the
same code as every other LogPath project.

No dependency-check source file or POM is modified. The extractor is injected at test time.

## Quick start

From the repository root (`DependencyCheck-test-extraction/`):

```bash
docker build -f log-extraction/Dockerfile -t dependency-check-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

Selected test classes (comma- or space-separated; `Class#method` and Surefire patterns work too):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="EngineTest,JarAnalyzerTest,AppTest" dependency-check-test-logs
```

Every unit test of the five modules (~140 classes, 3,853 test methods, 30–90 s):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_SCOPE=unit dependency-check-test-logs
```

Whole suite, unit and integration tests (empty `TEST_CLASSES`; many integration tests need network
access and an NVD API key, see [USAGE.md](USAGE.md#2-run-tests)):

```bash
docker run --rm -v "$PWD/out:/output" dependency-check-test-logs
```

The container exits with `0` (all tests passed), `1` (a test failed; logs complete), `2` (bad
selection, e.g. an unknown class name, or no test ran) or `3` (harness error; output incomplete).

Check an output directory against the standard (`pip install jsonschema`), from `log-extraction-projects/`:

```bash
python3 log-record-standard/tools/validate.py DependencyCheck-test-extraction/out --extension DependencyCheck-test-extraction/log-extraction/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, selecting tests, environment variables, exit codes, validation, reading and joining the logs (`jq`, pandas), how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The record: fields, app / harness routing, sessions and how to correlate application logs with test executions, lifecycle events, `run.json`, extension fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are over 5 identical runs of the unit suite, and where variation comes from |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable JSON Schema 2020-12 of a record (`$ref`s the standard's base schema) |

## Layout

```
log-extraction/
├── README.md / USAGE.md / SCHEMA.md / DETERMINISM.md
├── Dockerfile                      # image: JDK 25 + Maven + Go + compiled dependency-check + offline deps
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # entrypoint: selection, Surefire runs, run.json, exit code
│   └── logback-extract.xml         # dependency-check's test Logback config + the JSONL appender
├── extractor/                      # logextract.jar: JUnit listener, Jupiter phase extension, Logback appender,
│                                   #   console capture, origin classifier, run.json writer
├── schema/log-record.schema.json   # dependency-check extension schema (also in log-record-standard/extensions/)
├── scripts/
│   ├── run-repeated.sh             # N consecutive runs into runs/run-1..N
│   └── sample-classes.txt          # 31-class representative selection used to check the harness
├── analysis/determinism.py         # cross-run determinism report
└── runs/                           # the 5 reference runs + determinism-report.json (git-ignored)
```

## Results of the reference runs

Five consecutive runs of **every unit test** of the five modules (`TEST_SCOPE=unit`; 3,853 tests in
5 JVMs), image built from commit `d6c51356` (dependency-check 13.0.1-SNAPSHOT), JDK 25, Docker
Desktop, 6 vCPU / 4 GB, aarch64. Each run took 28–89 s.

| | Per run |
|---|---|
| Tests | 3,845 passed, 0 failed, 3 aborted (`AssemblyAnalyzerTest`: no `dotnet`), 5 skipped (`@Disabled`), in all 5 runs; exit code 0 |
| `app-logs.jsonl` | 7,865 records (7,753 on the test thread), 381 distinct templates, 223 code locations, 584–588 sessions |
| `harness-logs.jsonl` | 15,781 records (15,768 lifecycle), 4,036 sessions |
| Validation | `validate.py`: `OK` for every run (schema and all invariants) |

Determinism highlights (details in [DETERMINISM.md](DETERMINISM.md)):

- Test outcomes and execution order were identical in every run.
- Harness logs: 100 % identical across runs, raw text included.
- Application logs: 93.1 % of sessions have the same event sequence in all runs; **100 %** when
  only test-thread records are kept, or when the JVM's `Finalizer` thread is dropped. The only
  structural source of variation is `CveDB.finalize()`, which garbage collection runs at
  unpredictable moments (41 `Entering finalize` lines per run, 15 or 41 in an earlier series, plus
  the close sequence of 2 database connections the tests never closed), landing in whichever test
  is active.
- Message text needs masking before comparison: write-lock ids, `dctemp<UUID>` temp directories,
  `/tmp` file suffixes, a mock server's port, two timestamps, durations. After masking, every
  test-thread session is identical.
- `ext.location_id` sequences are stable in every session without the finalizer; `statement_id` changes in one test
  because a concatenated message contains a temp-directory name.

Reproduce with `scripts/run-repeated.sh` and `analysis/determinism.py` ([DETERMINISM.md §6](DETERMINISM.md#6-reproducing)).

## Requirements and limitations

- Docker with BuildKit; network access to build the image. Runs need network only for the tests
  that call remote services (Maven Central, NVD, OSS Index…); offline, those skip or fail.
- One test JVM per module, JVMs one after another, tests sequential within a JVM, which the
  session attribution relies on.
- The image has `go` (with a pre-filled module cache, `GOPROXY=off`) but no `dotnet` or other
  external analyzer tools: `AssemblyAnalyzerTest` aborts (3 tests). Integration tests that update
  NVD data need `NVD_API_KEY`.
- The `ant` and `maven` test JVMs are given Logback, otherwise their application logs are lost
  ([SCHEMA.md §10](SCHEMA.md#10-decisions)).
- Known capture gaps (concatenated messages, GC-finalizer lines, native JVM output) are listed in
  [SCHEMA.md §11](SCHEMA.md#11-known-gaps).
