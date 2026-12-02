# BChemXtract test-log extraction

Runs the JUnit tests of BChemXtract (one Maven module, `bchemxtract`: ChemDraw CDX / CDXML readers,
converters, structure, Markush and reaction extractors) in a self-contained Docker image and
captures every log line produced during the run as JSON lines, in the **LogPath log-record
standard 1.0.0** ([log-record-standard/](../../log-record-standard)) with the **bchemxtract
extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **BChemXtract application code** and the libraries it runs with (CDK's `System.err` warnings, Centres), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (JUnit, Mockito, Surefire…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, test JVM, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports |

Every record carries a `session` (the test, test class or JVM it was emitted in), a stable
cross-run `session.key`, the raw `message_template` and its arguments, the exact `caller` and two
stable statement keys (`statement_id`, `ext.location_id`). So logs can be grouped per test, joined
with each test's outcome and compared across runs with the same code as every other LogPath project.

No BChemXtract source file or POM is modified; the extractor is injected at test time. The
upstream backend (Log4j 2 behind SLF4J) is kept: the harness adds an appender to it.

## Quick start

From the repository root (`BChemXtract-test-extraction/`):

```bash
docker build -f log-extraction/Dockerfile -t bchemxtract-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

Selected test classes (`Class#method` and Surefire patterns work too):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="CDXReaderTest,ReactionIntegrationTest" bchemxtract-test-logs
```

The 17-class representative selection (237 tests, 32–65 s, about 600 MB per run at `DEBUG`), used
to check the harness and for the determinism study:

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="$(grep -v '^\s*#' log-extraction/scripts/sample-classes.txt | grep -v '^\s*$' | paste -sd, -)" bchemxtract-test-logs
```

The whole suite (53 classes, 477 tests; **it was not run through the harness**: estimated 3.0–3.7 GB
and 2.5–3.5 min per run at `DEBUG`, 70–100 MB at `LOG_LEVEL=INFO`; upstream's own command runs it
in 20 s):

```bash
docker run --rm -v "$PWD/out:/output" bchemxtract-test-logs
```

Exit codes: `0` all passed, `1` a test failed (logs complete), `2` bad selection or no tests, `3`
harness error (output incomplete). Check an output directory, from `log-extraction-projects/` (`pip install
jsonschema referencing`):

```bash
python3 log-record-standard/tools/validate.py BChemXtract-test-extraction/out --extension BChemXtract-test-extraction/log-extraction/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, variables, exit codes, validation, reading and joining the logs, how it works, checks, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The record: fields, app / harness routing, sessions, lifecycle events, `run.json`, extension fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are over 5 identical runs of the selection, slowed-down and isolated runs, and where variation comes from |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable JSON Schema of a record (also in `log-record-standard/extensions/bchemxtract.schema.json`) |

## Layout

```
log-extraction/
├── README.md / USAGE.md / SCHEMA.md / DETERMINISM.md
├── Dockerfile                      # image: JDK 25 + Maven + compiled BChemXtract + offline dependencies
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # entrypoint: selection, Surefire run, run.json, exit code
│   └── log4j2-extract.xml          # Log4j 2 configuration with the JSONL appender
├── extractor/                      # logextract.jar: JUnit listener, Jupiter phase extension, Log4j 2 appender,
│                                   #   console capture, origin classifier, run.json writer
├── schema/log-record.schema.json   # bchemxtract extension schema
├── scripts/
│   ├── run-repeated.sh             # N consecutive runs into runs/run-1..N
│   ├── run-isolated.sh             # every class of the selection alone
│   └── sample-classes.txt          # 17-class representative selection
├── analysis/                       # determinism.py, isolation.py
├── output/                         # reference runs and check runs of Phase 3 (git-ignored)
└── runs/                           # warm-up, run-1..5, slow-1..2, isolated/, reports (git-ignored)
```

## Results of the reference runs

Five consecutive runs of the **17-class selection** (237 tests, one test JVM, offline), image
`sha256:7b4673244831…` built from commit `eab10875` (BChemXtract 1.5.0), JDK 25.0.1, Docker Desktop
6 vCPU / 4 GB, aarch64, 2026-12-02. Each run took 45–65 s.

| | Per run |
|---|---|
| Tests | 234 passed, 3 skipped (`@Disabled`), 0 failed, in all runs; exit code 0 |
| `app-logs.jsonl` | 335,811 records, 156 sessions, 569 MB |
| `harness-logs.jsonl` | 1,005 records, 259 sessions, 1.7 MB |
| Validation | `validate.py`: `OK` for every run, `complete: true` (1–2 `timestamp_order` warnings in two runs, SCHEMA.md §11) |

Determinism highlights (details in [DETERMINISM.md](DETERMINISM.md)):

- Test outcomes and execution order identical in every run; record counts, event multisets, event
  order and `statement_id` / `ext.location_id` sequences identical in all 156 application and 259
  harness sessions.
- Application logs: messages identical in 97.4 % of sessions as logged and in 100 % with numbers
  masked. The only variation is the count printed by `AbbreviationLayout` (`Laid out N expanded
  abbreviation atom(s).`), which depends on `HashSet` iteration order: 16 records in 4
  `MarkushHandlerTest` sessions. The harness stream is identical at every level.
- A `--cpus=1` series and 17 isolated-class runs change nothing else: no rate-limited logging, no
  dependence on the classes that ran before. 16.5 % of the application records come from JUnit's
  timeout threads (`concurrent`) and are stable too.

## Requirements and limitations

- Docker with BuildKit; network access to build the image (it also downloads `abbreviations.smi`
  from GitHub, frozen per image). Runs need no network.
- One test JVM, tests sequential within it, which the session attribution relies on. `@Timeout`
  bodies on `junit-timeout-thread` are attributed `concurrent`.
- Log level `DEBUG` by default: 97 % of the records are the binary CDX reader's trace, about 0.6 GB
  for the selection and an estimated 3 GB for the whole suite. `MarkushBugTest` alone writes 1.37 GB
  and is left out of the selection. `LOG_LEVEL=INFO` cuts the volume by about 97 %.
- Known gaps (native JVM warnings, wall-clock step-backs, concatenated messages) are in
  [SCHEMA.md §11](SCHEMA.md#11-known-gaps).
- **Not run:** the whole suite through the harness. The determinism study used the 17-class
  selection; the whole-suite behaviour is estimated in DETERMINISM.md §5.
