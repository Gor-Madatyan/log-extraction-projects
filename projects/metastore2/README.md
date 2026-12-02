# MetaStore2 test-log extraction

Runs the tests of **MetaStore2** (KIT Data Manager's metadata repository and schema registry: a
Spring Boot 3.5 service with REST controllers, JSON / XML validation, OAI-PMH, command-line runners
and monitoring; one Gradle project, JUnit 4 tests run by the JUnit Vintage engine) in a
self-contained Docker image and captures every log line produced during the run as JSON lines, in
the **LogPath log-record standard 1.0.0** (`log-record-standard/` next to this repository) with the
**metastore2 extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **MetaStore2 code** and the libraries it runs with (KIT Data Manager `repo-core` / `service-base`, Spring…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (Spring Test and MockMvc `print()` output, JUnit, Gradle's test worker), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output and Gradle's JUnit XML reports |

No MetaStore2 source file is modified. The extractor is injected at test time (Gradle init
scripts, a JUnit Platform listener and a ByteBuddy Java agent that marks the `@Before` / test body /
`@After` phases of JUnit 4 tests); the image's build changes are listed in
[SCHEMA.md §10](SCHEMA.md#10-decisions).

## Quick start

From the project folder (`log-extraction-projects/metastore2-test-extraction/`):

```bash
docker build -f log-extraction/Dockerfile -t metastore2-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

Selected classes (recommended):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="JsonUtilsTest,MetadataControllerFilterTest" metastore2-test-logs
```

The representative selection (17 classes, 130 tests, about 80 seconds):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' log-extraction/scripts/sample-classes.txt | paste -sd, -)" metastore2-test-logs
```

Whole suite (82 classes, 942 tests, estimated 6–9 minutes and 250–450 MB per run; **not run with
the harness**, needs network access):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" metastore2-test-logs
```

Validate (needs `pip install jsonschema referencing`; run from `log-extraction-projects/`):

```bash
python3 log-record-standard/tools/validate.py metastore2-test-extraction/log-extraction/output/run
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Build, run, environment variables, exit codes, validation, how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | Record format, routing rules, sessions, the metastore2 extension, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Whether repeated runs give the same logs, and where not; experiments B and C |
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema of the extension (also in `log-record-standard/extensions/metastore2.schema.json`) |

## Layout

```
log-extraction/
├── Dockerfile, Dockerfile.dockerignore
├── USAGE.md, SCHEMA.md, DETERMINISM.md, README.md
├── docker/            entrypoint (run-tests.sh), Gradle init scripts, logback-extract.xml
├── extractor/         Maven project of the extractor (JUnit listener, Logback appender, phase agent, session tracker)
├── schema/            log-record.schema.json (extension schema)
├── scripts/           sample-classes.txt, run-repeated.sh, run-isolated.sh
├── analysis/          determinism.py, isolation.py
├── output/            runs of the checks (git-ignored)
└── runs/              determinism series and reports (git-ignored)
```

## Results of the reference runs

Representative selection, 5 runs back to back after a warm-up, same image
(`sha256:6e4f7ace…`), 2026-12-01 (details in [DETERMINISM.md](DETERMINISM.md)):

| | Value |
|---|---|
| Tests | 130: 129 successful, 1 skipped, 0 failed; same order in every run |
| Duration | 77.8–83.3 s per run (`--cpus=1`: 122 and 132 s) |
| `app-logs.jsonl` | 5,038 records in four runs, 5,037 in one; 78 sessions; 10.1 MB |
| `harness-logs.jsonl` | 24,493 records in every run; 148 sessions; 45.3 MB |
| Validation | `validate.py` `OK` and `complete: true` for all 7 runs (5 normal, 2 slowed) |

Determinism highlights:

- Outcomes, harness record count and session set are identical in all runs.
- Application stream: 98.72 % of sessions have the same template sequence (100 % at
  `test_thread` attribution); 65.38 % are byte-identical, 98.72 % after masking numbers (PID,
  dates, object hashes).
- Harness stream: 94.59 % of sessions have the same template sequence; the rest are MockMvc
  `print()` headers (hash-valued `ETag`, UUIDs) and Prometheus scrape lines.
- The only timing-dependent source is the every-second monitoring job in `ActuatorPrometheusTest`.
- Larger than any run-to-run difference: the root log level is switched off when the first Spring
  context starts, so a test logs up to 2.3 times more when its class runs alone (experiment C).

## Requirements and limitations

- Docker (BuildKit). The build needs network access (Gradle distribution, dependencies); **some
  tests need it too** (json-schema.org, httpbin.org, example.org, zenodo.org): without network 31
  of the 130 tests of the selection fail.
- One test JVM, tests run sequentially; the whole image is 1.73 GB.
- **The whole suite was not run** with the harness; only the 17-class selection and smaller
  checks. Its cost is an estimate (USAGE.md §2). Phase 6 ran on the selection.
- Records depend on the selection and its order (DETERMINISM.md 4.3); `LOGEXTRACT_ROOT_LEVEL`
  fixes the root level but was not part of the determinism study.
- The isolated runs of experiment C were not validated one by one.
- `timestamp_order` warning in every run: 1–2 backwards steps in the single process
  (SCHEMA.md §11).
