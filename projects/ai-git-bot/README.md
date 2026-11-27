# ai-git-bot test-log extraction

Runs ai-git-bot's JUnit tests in a self-contained Docker image and captures every log line
produced during the run as JSON lines, in the **LogPath log-record standard 1.0.0**
(`log-record-standard/` next to this repository) with the **ai-git-bot extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **ai-git-bot application code** and the libraries it runs with (Spring, Hibernate, H2, Flyway, Tomcat…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (JUnit, Spring Test, Mockito, Surefire…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, process, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports |

Every record carries a `session` (the test, test class or JVM it was emitted in), a stable
cross-run `session.key`, the raw `message_template` and its arguments, the exact `caller` of the
log statement and a stable `statement_id`. So logs can be grouped into per-test sessions, joined
with each test's outcome, and compared across runs, with the same code as every other LogPath
project.

No ai-git-bot source file or POM is modified. The extractor is injected at test time.

## Quick start

From the repository root:

```bash
docker build -f log-extraction/Dockerfile -t ai-git-bot-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

Selected test classes (comma- or space-separated; `Class#method` and Surefire patterns work too):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="WebhookIntegrationTest,SshEndpointTest" ai-git-bot-test-logs
```

Whole suite (empty `TEST_CLASSES`; ~350 classes, ~3,100 test methods):

```bash
docker run --rm -v "$PWD/out:/output" ai-git-bot-test-logs
```

The container exits with `0` (all tests passed), `1` (a test failed; logs complete), `2` (bad
selection, e.g. an unknown class name, or no test ran) or `3` (harness error; output incomplete).
On Linux, add `--user "$(id -u):$(id -g)"` if `out/` is not writable by uid 1000.

Check an output directory against the standard (`pip install jsonschema`):

```bash
python3 ../log-record-standard/tools/validate.py out --extension log-extraction/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, selecting tests, environment variables, exit codes, validation, reading and joining the logs (`jq`, pandas), how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The record: fields, app / harness routing, sessions and how to correlate application logs with test executions, lifecycle events, `run.json`, extension fields, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are over 5 identical runs, and where variation comes from |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable JSON Schema 2020-12 of a record (`$ref`s the standard's base schema) |

## Layout

```
log-extraction/
├── README.md / USAGE.md / SCHEMA.md / DETERMINISM.md
├── Dockerfile                      # image: JDK 21 + Maven + compiled ai-git-bot + offline deps + git/ssh/python3/ctags
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # entrypoint: selection, Surefire run, run.json, exit code
│   └── logback-extract.xml         # Spring Boot's default Logback config + the JSONL appender
├── extractor/                      # logextract.jar: JUnit listener, Jupiter phase extension, Logback appender,
│                                   #   console capture, origin classifier, run.json writer
├── schema/log-record.schema.json   # ai-git-bot extension schema (also in log-record-standard/extensions/)
├── scripts/
│   ├── run-repeated.sh             # N consecutive runs into runs/run-1..N
│   └── determinism-classes.txt     # the 68-class selection of the determinism study
├── analysis/determinism.py         # cross-run determinism report
├── output/                         # ad-hoc runs (git-ignored)
└── runs/                           # the 5 reference runs + determinism-report.json (git-ignored)
```

## Results of the reference runs

Five consecutive runs of the same 68-class selection (all Spring-context test classes plus
concurrency-heavy and plain unit tests; 794 tests), image built from commit `a2f91a35`
(ai-git-bot 1.32.0), Docker Desktop, 6 vCPU / 4 GB, aarch64. Each run took 66–72 s.

| | Per run |
|---|---|
| Tests | 791 passed, 2 aborted (need the execute-code sandbox pool, as in CI), 0 failed — in all 5 runs |
| `app-logs.jsonl` | 2,723 – 2,733 records (2,644 on the test thread in every run), ~380 distinct statements, 482 sessions |
| `harness-logs.jsonl` | 3,572 records (3,380 lifecycle), 907 sessions |
| Validation | `validate.py`: `OK` for every run (schema and all invariants) |

Determinism highlights (details in [DETERMINISM.md](DETERMINISM.md)):

- Test outcomes and execution order were identical in every run.
- Harness logs: 100 % identical across runs, raw text included.
- Application logs: 98.1 % of sessions have the same event sequence in all runs; 99.8 % when only
  test-thread records are kept; every unit-test session is identical. The variation comes from
  async webhook / event-hook work finishing in a different test session, one deliberate
  concurrency test, and a scheduler firing during JVM shutdown.
- Message text needs masking before comparison (durations, UUIDs, temp-dir suffixes, ports, one
  timestamp, Mockito mock names). One genuine application-level variation: the order of a logged
  `HashMap` key set (`RepositoryProviderRegistry`).

Reproduce with `scripts/run-repeated.sh` and `analysis/determinism.py` ([DETERMINISM.md §6](DETERMINISM.md#6-reproducing)).

## Requirements and limitations

- Docker with BuildKit; network access only to build the image. Runs are offline.
- One test JVM per run; tests run sequentially, which the session attribution relies on.
- Tests that need external systems (a live Gitea, a real PostgreSQL, the execute-code sandbox
  pool) are skipped or aborted unless the corresponding environment variables are passed, exactly
  as in the project's CI. Their skip is recorded.
- Known capture gaps (native JVM output, child-process output, background-thread attribution) are
  listed in [SCHEMA.md §11](SCHEMA.md#11-known-gaps).
