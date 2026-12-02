# Microcks test-log extraction

Runs the Microcks test suite in a self-contained Docker image and captures every log line produced
during test execution, in the **LogPath log-record standard 1.0.0** (`log-record-standard/` next to
this repository) with the microcks extension 1.0.0 ([EXTENSION.md](EXTENSION.md)):

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements from the **application**: Microcks production code and the third-party libraries it runs with |
| `harness-logs.jsonl` | Log statements from **test classes**, the **test tooling** (JUnit, Spring Test, Mockito, Testcontainers, in-memory MongoDB...) and the JDK alone, plus test lifecycle events (start, phase, finish, outcome, duration, failure) |
| `run.json` | Run manifest: selection, environment, settings, processes, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports |

Every record carries a `session` (the test execution it belongs to), a stable cross-run
`session.key`, the raw `message_template`, the exact `caller` location of the log statement and a
stable `statement_id`. Logs can therefore be grouped into per-test sessions, joined with the test
outcome, and compared across runs, and they load with the same code as every other LogPath
project.

No Microcks source file or POM is modified. The extractor is injected at test time.

## Quick start

```bash
# 1. Build (from the repository root)
tools/build.sh microcks

# 2. Run the entire suite (unit + integration tests) into ./out
docker run --rm --privileged -v microcks-test-logs-docker:/var/lib/docker \
  -v "$PWD/data/microcks/out:/output" microcks-test-logs

# 3. Or only some test classes
docker run --rm -v "$PWD/data/microcks/out:/output" \
  -e TEST_CLASSES=OpenAPIImporterTest,ServiceServiceTest microcks-test-logs
```

`--privileged` and the cache volume are needed only for Testcontainers-based tests (`*IT`
classes), which run against a Docker daemon inside the container. See [USAGE.md](USAGE.md) for all
options.

The container exits with `0` (all tests passed), `1` (a test or container failed; logs complete),
`2` (bad selection or no test ran) or `3` (harness error; output incomplete, discard it).

Check an output directory against the standard (`pip install jsonschema`):

```bash
python3 projects/microcks/analysis/validate.py data/microcks/out
```

## Documentation

| Document | Content |
|---|---|
| [SCHEMA.md](SCHEMA.md) | The records as microcks writes them: fields, session model, how records are routed to each file, queries |
| [EXTENSION.md](EXTENSION.md) | What microcks adds to the standard: origin rules, process model, `ext` fields, known gaps ([extension schema](schema/log-record.schema.json)) |
| [USAGE.md](USAGE.md) | Building, running, selecting tests, environment variables, output layout, exit codes, how the extractor works |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are across 5 runs of the full suite, and where the variation comes from |

## Layout

```
projects/microcks/
├── README.md
├── EXTENSION.md                    # microcks extension of the LogPath standard
├── SCHEMA.md / USAGE.md / DETERMINISM.md
├── Dockerfile                      # image: JDK 25 + Maven + compiled Microcks + offline deps + dockerd
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # container entrypoint: phases, run.json, exit code
│   └── logback-extract.xml         # Logback config used by every test JVM
├── extractor/                      # logextract.jar: JUnit listener, Jupiter extension, Logback appender,
│                                   #   console capture, run.json writer
├── schema/log-record.schema.json   # extension schema ($ref to the standard's base schema)
├── scripts/run-repeated.sh         # N consecutive runs into runs/run-1..N
├── analysis/
│   ├── validate.py                 # runs the standard's validator with the extension schema
│   └── determinism.py              # cross-run determinism report
└── runs/                           # outputs of the 5 reference runs (git-ignored)
```

## Results of the reference runs

Five consecutive runs of the entire suite (Docker-in-Docker, commit `dada0b44`, Docker Desktop,
6 vCPU / 4 GB, aarch64), each taking 3–4 minutes. They were made with the pre-standard harness
(schema `1.0`); converted with `log-record-standard/tools/migrate_legacy.py`, they pass every check
of the standard except the `phase_started` events that harness did not write yet. The counts below
are those of the pre-standard routing, in which the 48 JDK-only lines per run (the JVM agent
warning) were in `app-logs.jsonl`; they are in `harness-logs.jsonl` now.

| | Per run |
|---|---|
| Tests | 744 (742 passed in 3 of 5 runs, 744 in 1, 741 in 1) |
| `app-logs.jsonl` | 6,685 – 6,756 records, about 380 distinct event templates, 404 sessions |
| `harness-logs.jsonl` | 2,639 – 2,661 records (1,874 lifecycle), 920 sessions |
| Schema validation (schema `1.0`) | 0 invalid records out of 46,766 |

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
`scripts/run-repeated.sh` and `analysis/determinism.py` (which now reads the standard format;
convert the old runs first with `migrate_legacy.py`).

A unit-scope run with the standard harness (`-e TEST_SCOPE=unit`, no Docker, 2026-11-27): 4 test
JVMs, 670 tests passed, 1 container failed (`OAuth2AuthorizeClientProviderTest` needs Docker, exit
code 1), 2,971 application and 3,464 harness records, 270 distinct application statements;
`validate.py` prints `OK`.
Its output is in `data/microcks/output/unit`. Its `run.json` recorded the fork's harness commit as
`git_commit` (`1220839942a94dec11205016ef655ccb558ae06e`), which disappeared with the fork. During
the move to this repository (2026-12-02) it was set to the upstream commit the run tested,
`dada0b444657328a0a78161c58bb425bf579af9f` (the pin in `upstream.env`).
