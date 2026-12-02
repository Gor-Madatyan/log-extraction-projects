# signservice test-log extraction

Runs the JUnit tests of Sweden Connect SignService (seven modules, see [MODULES.md](../MODULES.md)) in
a self-contained Docker image and captures every log line produced during the run as JSON lines, in
the **LogPath log-record standard 1.0.0** ([log-record-standard/](../../log-record-standard)) with
the **signservice extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **SignService application code** (`core`, `authn/saml`, `protocol/dss-ext11`, `signhandler`, `keycert/base`, `keycert/simple`, `engine`, with `authn-base` / `audit-base`) and the libraries it runs with (OpenSAML, credentials-support, ca-engine, PDFBox, Santuario…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling**, JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, test JVMs, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports |

Every record carries a `session` (the test, test class or JVM it was emitted in), a stable
cross-run `session.key`, the raw `message_template` and its arguments, the exact `caller` and two
stable statement keys (`statement_id`, `ext.location_id`). So logs can be grouped per test, joined
with each test's outcome and compared across runs with the same code as every other LogPath project.

No SignService source file or POM is modified; the extractor is injected at test time. The upstream
logging backend, slf4j-simple, has no appender API, so the image replaces it with Logback for the
test runs ([SCHEMA.md §10](SCHEMA.md#10-decisions)).

## Quick start

From the repository root (`signservice-test-extraction/`):

```bash
docker build -f log-extraction/Dockerfile -t signservice-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

Selected test classes (`Class#method` and Surefire patterns work too):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="ChoiceTest,DssProtocolHandlerTest" signservice-test-logs
```

The 19-class representative selection (231 tests, about 20 s), used to check the harness:

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="$(grep -v '^\s*#' log-extraction/scripts/sample-classes.txt | grep -v '^\s*$' | paste -sd, -)" signservice-test-logs
```

The whole suite (96 classes, 468 tests, about 25 s, 7.7 MB of JSON lines; **it was run**). `--network none`
keeps one test that downloads live SAML metadata independent of that server:

```bash
docker run --rm --network none -v "$PWD/out:/output" signservice-test-logs
```

Exit codes: `0` all passed, `1` a test failed (logs complete), `2` bad selection or no tests, `3`
harness error (output incomplete). Check an output directory, from `log-extraction-projects/` (`pip install
jsonschema referencing`):

```bash
python3 log-record-standard/tools/validate.py signservice-test-extraction/out --extension signservice-test-extraction/log-extraction/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, variables, exit codes, validation, reading and joining the logs, how it works, checks, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The record: fields, app / harness routing, sessions, lifecycle events, `run.json`, extension fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are over 5 identical whole-suite runs, and where variation comes from |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable JSON Schema of a record (also in `log-record-standard/extensions/signservice.schema.json`) |

## Layout

```
log-extraction/
├── README.md / USAGE.md / SCHEMA.md / DETERMINISM.md
├── Dockerfile                      # image: JDK 17 + Maven + compiled SignService + offline dependencies + Logback
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # entrypoint: selection, Surefire run, run.json, exit code
│   └── logback-extract.xml         # Logback configuration with the JSONL appender
├── extractor/                      # logextract.jar: JUnit listener, Jupiter phase extension, Logback appender,
│                                   #   console capture, origin classifier, run.json writer
├── schema/log-record.schema.json   # signservice extension schema
├── scripts/
│   ├── run-repeated.sh             # N consecutive runs into runs/run-1..N
│   ├── run-isolated.sh             # every class alone (not used for the whole-suite study)
│   └── sample-classes.txt          # 19-class representative selection
├── analysis/                       # determinism.py, isolation.py
├── output/                         # reference run of the selection (git-ignored)
└── runs/                           # warm-up, run-1..5, slow-1..2, reports, check runs (git-ignored)
```

## Results of the reference runs

Five consecutive runs of the **whole suite** (96 classes, 468 tests, 7 test JVMs, offline), image
`sha256:b59735a36981…` built from commit `8b5d67a3` (SignService 1.2.0), JDK 17.0.17, Docker Desktop
6 vCPU / 4 GB, aarch64, 2026-12-02. Each run took 24–26 s.

| | Per run |
|---|---|
| Tests | 468 passed, 0 failed, 0 aborted, 0 skipped, in all runs; exit code 0 |
| `app-logs.jsonl` | 1,485 records, 217 sessions, 3.0 MB |
| `harness-logs.jsonl` | 2,525 records (2,085 lifecycle), 571 sessions, 4.7 MB |
| Validation | `validate.py`: `OK` for every run, `complete: true` |

Determinism highlights (details in [DETERMINISM.md](DETERMINISM.md)):

- Test outcomes and execution order identical in every run; record counts identical in every session.
- Application logs: the template sequence is identical in 100 % of sessions; messages identical in
  78.8 % as logged, 92.6 % with timestamps masked and 100 % with UUIDs masked too.
- The only variation: timestamps (SAML metadata reload time, certificate `issued-at` / `expires-at`),
  random UUIDs (`SignServiceContext` ids), and random signature values or signing times printed by
  19 test sessions (harness stream). No background threads, no ordering effects.
- A `--cpus=1` series changes nothing structural; only Mockito mock `hashCode` values differ.

## Requirements and limitations

- Docker with BuildKit; network access to build the image. Runs need no network
  (`SamlAuthenticationHandlerFactoryTest#testSeveralMetadataProviders` downloads live metadata when
  online and passes offline, with a different set of records: SCHEMA.md §11).
- One test JVM per module, one after another, tests sequential within a JVM, which the session
  attribution relies on. The suite has no background-thread logging.
- Log level `DEBUG` by default (upstream's slf4j-simple configuration is `TRACE`); the harness's
  Logback replaces slf4j-simple.
- Known gaps (native JVM warnings, JAXP `[Fatal Error]` lines, concatenated messages) are in
  [SCHEMA.md §11](SCHEMA.md#11-known-gaps).
- The determinism study used the whole suite, so the isolated-class experiment was not run.
