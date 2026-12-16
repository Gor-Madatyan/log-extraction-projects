# microcks test-log extraction

Runs the tests of the Microcks modules `commons/util`, `commons/model`, `commons/util-el` and
`webapp` in a self-contained Docker image and writes every log line produced during test execution
in the [log-record standard](../../log-record-standard/README.md) 1.0.0 with the microcks extension
1.0.0 ([SCHEMA.md](SCHEMA.md)). Every record carries its test session, a stable cross-run
`session.key`, the raw `message_template`, the `caller` of the log statement and a `statement_id`,
so logs can be grouped per test, joined with the test outcome and compared across runs. No
Microcks source file or POM is modified; the extractor is injected at test time.

## Files

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements from the **application**: Microcks production code and the third-party libraries it runs with |
| `harness-logs.jsonl` | Log statements from **test classes**, the **test tooling** (JUnit, Spring Test, Mockito, Testcontainers, in-memory MongoDB...) and the JDK alone, plus test lifecycle events (start, phase, finish, outcome, duration, failure) |
| `run.json` | Run manifest: selection, environment, settings, processes, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports |

## Quick start

From the repository root. Build:

```bash
tools/build.sh microcks
```

Run a selection:

```bash
docker run --rm -v "$PWD/data/microcks/out:/output" \
  -e TEST_CLASSES=OpenAPIImporterTest,ServiceServiceTest microcks-test-logs
```

There is no representative selection file (`scripts/sample-classes.txt`).

Run the whole suite, unit and integration tests (744 tests in the determinism runs). `--privileged`
and the cache volume are needed only for the Testcontainers-based tests, which run against a Docker
daemon inside the container ([USAGE.md](USAGE.md#docker-modes)):

```bash
docker run --rm --privileged -v microcks-test-logs-docker:/var/lib/docker \
  -v "$PWD/data/microcks/out:/output" microcks-test-logs
```

The whole suite was run five times with the pre-standard harness; with the current harness, only
its unit scope was run ([results](#results-of-the-reference-runs)).

Validate an output directory:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/microcks/out --extension projects/microcks/schema/log-record.schema.json
```

The container exits with `0` (all tests passed), `1` (a test or container failed; logs complete),
`2` (bad selection or no test ran) or `3` (harness error; output incomplete, discard it).

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, selecting tests, environment variables, exit codes, validation, reading the logs, how the extractor works |
| [SCHEMA.md](SCHEMA.md) | What microcks adds to the standard: origin rules, process model, session mapping, `ext` fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are across repeated runs of the whole suite, and where the variation comes from |
| [schema/log-record.schema.json](schema/log-record.schema.json) | The extension schema (`$ref` to the standard's base schema) |
| [SURVEY.md](SURVEY.md), [FINDINGS.md](FINDINGS.md) | Size per module, and what the sources show (concurrency, build, tests, logging, pitfalls) |

## Layout

```
projects/microcks/
├── upstream.env                    # pinned upstream commit
├── README.md
├── SURVEY.md                       # size and log statements per module, modules read
├── FINDINGS.md                     # what the sources show, modules in scope
├── SCHEMA.md                       # the microcks extension of the standard
├── USAGE.md                        # build, run, variables, validation, reading the logs
├── DETERMINISM.md                  # repeat-run study
├── Dockerfile                      # image: JDK 25 + Maven + compiled Microcks + offline deps + dockerd
├── Dockerfile.dockerignore
├── .gitignore
├── run.env                         # how tools/run.sh runs the harness
├── docker/
│   ├── run-tests.sh                # container entrypoint: phases, run.json, exit code
│   └── logback-extract.xml         # Logback configuration of every test JVM
├── extractor/                      # logextract.jar: JUnit listener, Jupiter extension, Logback appender,
│                                   #   console capture, run.json writer
├── schema/log-record.schema.json   # extension schema ($ref to the standard's base schema)
└── analysis/
    ├── validate.py                 # runs the standard's validator with the extension schema
    └── determinism.py              # cross-run determinism report
```

Run output goes to `data/microcks/` (git-ignored).

## Results of the reference runs

| Run | Tests | Duration | `app-logs.jsonl` | `harness-logs.jsonl` | Validation |
|---|---|---|---|---|---|
| Whole suite, 5 runs, pre-standard harness (Docker-in-Docker, Docker Desktop, 6 vCPU / 4 GB, aarch64) | 744 (742 passed in 3 of 5 runs, 744 in 1, 741 in 1) | 3–4 min per run | 6,685 – 6,756 records, about 380 distinct event templates, 404 sessions | 2,639 – 2,661 records (1,874 lifecycle), 920 sessions | Schema `1.0`: 0 invalid records out of 46,766 |
| Unit scope (`-e TEST_SCOPE=unit`, no Docker, 2026-11-27), standard harness | 670 passed, 1 container failed (`OAuth2AuthorizeClientProviderTest` needs Docker), exit code 1; 4 test JVMs | Not recorded | 2,971 records, 270 distinct statements | 3,464 records | `analysis/validate.py`: `OK` |

- The five whole-suite runs were made with the pre-standard harness (schema `1.0`) on commit
  `dada0b44`; their output was deleted after the harness adopted the standard
  ([DETERMINISM.md](DETERMINISM.md)). Their counts follow the pre-standard routing, in which the
  48 JDK-only lines per run (the JVM agent warning) were in `app-logs.jsonl`; they are in
  `harness-logs.jsonl` now.
- The JVM warning printed when Mockito's agent attaches dynamically is 4 `platform` lines per test
  JVM that uses Mockito inline mocks.
- The output of the unit-scope run is in `data/microcks/output/unit`. Its `run.json` recorded the
  fork's harness commit as `git_commit` (`1220839942a94dec11205016ef655ccb558ae06e`), which
  disappeared with the fork. During the move to this repository (2026-12-02) it was set to the
  upstream commit the run tested, `dada0b444657328a0a78161c58bb425bf579af9f` (the pin in
  `upstream.env`).
- The reference runs contain no record classified by logger name
  (`origin.resolution = logger_name`).
- The first image build took a few minutes, mostly downloading dependencies.

### Verification checks

No result of the [verification checks](../../procedure/verification.md#checks) is recorded: the
harness was built before the checks were defined, and none was run as a check.

| Check | Result |
|---|---|
| V1 image builds from a clean state | Not run |
| V2 the representative selection runs | Not run: there is no representative selection |
| V3 standard validator | Not run as a check; the unit-scope run above validated `OK` |
| V4 second run of the selection compared | Not run; the whole suite was compared over five runs with the pre-standard harness ([DETERMINISM.md](DETERMINISM.md)) |
| V5 routing (`check_routing.py`) | Not run |
| V6 capture completeness | Not run |
| V7 session and phase placement (probe classes) | Not run |
| V8 outcomes unchanged by the harness | Not run |
| V9 interface | Not run |
| V10 variables | Not run |
| V11 offline and error paths | Not run |
| V12 nothing changed outside the harness | Not run |
| V13 extension registered | Not run |

### Determinism highlights

Details in [DETERMINISM.md](DETERMINISM.md); the whole suite was run, five times.

- Test execution order was identical in every run. Three tests changed outcome: two GitLab
  download tests (external network) and one randomised-delay timing test.
- Harness sessions: 99.4 % have the same event sequence in all 5 runs.
- Application sessions: 83.4 % overall. Unit-test sessions 99.1 %, integration-test sessions 21 %.
  In integration tests, 94 % of application logs come from HTTP and async threads, whose order,
  count and test attribution depend on timing. Keeping only test-thread records gives 98.8 %.
- Even in stable sessions, 28 % of application messages differ in raw text because of ids, ports,
  PIDs, durations, temp paths and wall-clock values. Masking those makes them equal, except for
  2 records whose map iteration order changes.

## Requirements and limitations

- **Docker.** The Testcontainers-based tests (every `*IT` class and
  `OAuth2AuthorizeClientProviderTest`) need a Docker daemon: one inside the container
  (`--privileged`), or the host's socket, in which some `TestControllerIT` tests fail
  ([USAGE.md](USAGE.md#docker-modes)). Without Docker, those tests fail.
- **Network.** The build downloads dependencies. The tests themselves also need network: some
  import files from `gitlab.com` or resolve `$ref`s on `raw.githubusercontent.com`, and the first
  Docker-in-Docker run pulls the Testcontainers images.
- **Process model.** Unit tests run in one JVM per module, each `*IT` class in its own JVM, one
  after another ([SCHEMA.md](SCHEMA.md#process-model)).
- **Volume.** See the record counts of the [reference runs](#results-of-the-reference-runs).
- **Concurrency.** The production code of `webapp` is concurrent (class `direct` in
  [FINDINGS.md](FINDINGS.md#2-concurrency)). In its integration tests most application records come
  from background threads and are attributed to whichever test is active.
- **Known gaps:** [SCHEMA.md](SCHEMA.md#known-gaps).
- **Not run:** the verification checks V1–V13, the whole suite with the current harness, and the
  fuzz test (`MicrocksApplicationFuzz`, upstream's `fuzz` profile).
