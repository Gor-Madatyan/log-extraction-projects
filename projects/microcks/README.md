# Microcks test-log extraction

Runs the Microcks test suite in a self-contained Docker image and captures every log line produced
during test execution, as structured JSONL split into two streams:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements from the **application**: Microcks production code and the third-party libraries it runs with |
| `harness-logs.jsonl` | Log statements from **test classes** and the **test harness** (JUnit, Spring Test, Mockito, Testcontainers, in-memory MongoDB...), plus test lifecycle events (start, finish, outcome, duration, failure) |

Every record carries a `session` (the test execution it belongs to), a stable cross-run
`session.key`, the raw `message_template`, and the exact `source` location of the log statement.
Logs can therefore be grouped into per-test sessions, joined with the test outcome, and compared
across runs.

No Microcks source file or POM is modified. The extractor is injected at test time.

## Quick start

```bash
# 1. Build (from the repository root)
docker build -f log-extraction/Dockerfile -t microcks-test-logs .

# 2. Run the entire suite (unit + integration tests) into ./out
docker run --rm --privileged -v microcks-test-logs-docker:/var/lib/docker \
  -v "$PWD/out:/output" microcks-test-logs

# 3. Or only some test classes
docker run --rm -v "$PWD/out:/output" \
  -e TEST_CLASSES=OpenAPIImporterTest,ServiceServiceTest microcks-test-logs
```

`--privileged` and the cache volume are needed only for Testcontainers-based tests (`*IT`
classes), which run against a Docker daemon inside the container. See [USAGE.md](USAGE.md) for all
options.

## Documentation

| Document | Content |
|---|---|
| [SCHEMA.md](SCHEMA.md) | Log record schema: fields, session model, how records are routed to each file ([JSON Schema](schema/log-record.schema.json)) |
| [USAGE.md](USAGE.md) | Building, running, selecting tests, environment variables, output layout, how the extractor works |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are across 5 runs of the full suite, and where the variation comes from |

## Layout

```
log-extraction/
├── Dockerfile                      # image: JDK 25 + Maven + compiled Microcks + offline deps + dockerd
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # container entrypoint
│   └── logback-extract.xml         # Logback config used by every test JVM
├── extractor/                      # logextract.jar: JUnit listener, Jupiter extension, Logback appender
├── schema/log-record.schema.json   # JSON Schema of a record
├── scripts/run-repeated.sh         # N consecutive runs into runs/run-1..N
├── analysis/
│   ├── validate.py                 # schema validation + routing check
│   └── determinism.py              # cross-run determinism report
└── runs/                           # outputs of the 5 reference runs (git-ignored)
```

## Results of the reference runs

Five consecutive runs of the entire suite (Docker-in-Docker, commit `dada0b44`, Docker Desktop,
6 vCPU / 4 GB, aarch64), each taking 3–4 minutes:

| | Per run |
|---|---|
| Tests | 744 (742 passed in 3 of 5 runs, 744 in 1, 741 in 1) |
| `app-logs.jsonl` | 6,685 – 6,756 records, about 380 distinct event templates, 404 sessions |
| `harness-logs.jsonl` | 2,639 – 2,661 records (1,874 lifecycle), 920 sessions |
| Schema validation | 0 invalid records out of 46,766 |

Determinism highlights (details in [DETERMINISM.md](DETERMINISM.md)):

- Test execution order was identical in every run. Three tests changed outcome: two GitLab
  download tests (external network) and one randomised-delay timing test.
- Harness sessions: 99.4 % have the same event sequence in all 5 runs.
- Application sessions: 83.4 % overall. Unit-test sessions 99.1 %, integration-test sessions 21 %.
  In integration tests, 94 % of application logs come from HTTP and async threads, whose order,
  count and test attribution depend on timing. Keeping only test-thread records gives 98.8 %.
- Even in stable sessions, 28 % of application messages differ in raw text because of ids, ports,
  PIDs, durations, temp paths and wall-clock values. Masking those makes them equal, except for
  2 records whose map iteration order changes.

The output of the 5 runs is in `runs/run-1` .. `runs/run-5` and the full comparison report is in
`runs/determinism-report.json`. Both are git-ignored and regenerated with
`scripts/run-repeated.sh` and `analysis/determinism.py`.
