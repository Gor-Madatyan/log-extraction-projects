# dm.ai test-log extraction

Runs the tests of **dm.ai** (DMTools), module **`dmtools-core`** (Gradle, Java 17, JUnit Jupiter and
JUnit 4 through the Vintage engine, Log4j 2), in a self-contained Docker image and captures every
log line produced during the run as JSON lines, in the **LogPath log-record standard 1.0.0**
(`log-record-standard/` next to this repository) with the **dm-ai extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **dm.ai code** and the libraries it runs with (Log4j 2 and SLF4J output, GraalVM / Truffle and Apache POI messages), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (JUnit, Gradle's test worker), console output of tests, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output and Gradle's JUnit XML reports |

No dm.ai source file is modified. The extractor is injected at test time (a Gradle init script, a
JUnit Platform listener, a Jupiter extension and a ByteBuddy Java agent that marks the test body /
`@After` phases of JUnit 4 tests); the image's changes are listed in
[SCHEMA.md §10](SCHEMA.md#10-decisions). Only `dmtools-core` is captured (the other Gradle projects
have no tests, and its `integrationTest` source set needs live services).

## Quick start

From the project folder (`log-extraction-projects/dm.ai/`). The harness is committed on top of the upstream
commit, so pass the upstream commit to the build:

```bash
docker build -f log-extraction/Dockerfile -t dm-ai-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD~1) .
```

Selected classes (recommended):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="ChangelogTest,AIPromptConfigTest" dm-ai-test-logs
```

The representative selection (21 classes, 714 tests, about 28 seconds):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' log-extraction/scripts/sample-classes.txt | paste -sd, -)" dm-ai-test-logs
```

Whole suite (593 classes, 8,034 tests, 129–159 s and about 143 MB of JSONL per run; **run six times**
for the determinism study, with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`; exit code 1 because 12 tests fail):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e LOGEXTRACT_PRESERVE_LOG_LEVELS=true dm-ai-test-logs
```

Validate (needs `pip install jsonschema referencing`; run from `log-extraction-projects/`):

```bash
python3 log-record-standard/tools/validate.py dm.ai/log-extraction/output/run
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Build, run, environment variables, exit codes, validation, how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | Record format, routing rules, sessions, the dm-ai extension, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Whether repeated runs of the whole suite give the same logs, and where not |
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema of the extension (also in `log-record-standard/extensions/dm-ai.schema.json`) |

## Layout

```
log-extraction/
├── Dockerfile, Dockerfile.dockerignore
├── USAGE.md, SCHEMA.md, DETERMINISM.md, README.md
├── docker/            entrypoint (run-tests.sh), Gradle init scripts, log4j2-extract.xml
├── extractor/         Maven project of the extractor (JUnit listener, Log4j 2 appender, Jupiter extension, JUnit 4 phase agent, session tracker)
├── schema/            log-record.schema.json (extension schema)
├── scripts/           sample-classes.txt, run-repeated.sh, run-isolated.sh
├── analysis/          determinism.py, isolation.py
├── output/            runs of the checks (git-ignored)
└── runs/              determinism series and report (git-ignored, about 1 GB)
```

## Results of the reference runs

Whole suite, warm-up plus 5 runs back to back, same image
(`sha256:543c43ab…`), 2026-12-01 (details in [DETERMINISM.md](DETERMINISM.md)):

| | Value |
|---|---|
| Tests | 8,034: 8,015 successful, 12 failed, 1 aborted, 6 skipped; same order and same outcomes in every run |
| Duration | 129–159 s per run |
| `app-logs.jsonl` | 41,771 records in every run; 3,855 sessions; 81.5–84.2 MB |
| `harness-logs.jsonl` | 34,622 records in four runs, 34,626 in one; 8,638 sessions; 60.6 MB |
| Validation | `validate.py` `OK` and `complete: true` for all 6 runs (exit code 1: failing tests) |

Representative selection (reference run in `output/sample`): 714 tests (708 successful, 6 skipped),
3,594 application and 3,941 harness records, exit 0, `OK`.

Determinism highlights:

- Outcomes, the 12 failing tests, the execution order and the set of application templates (2,304,
  each with the same frequency) are identical in all runs.
- Application stream: 100 % of the sessions have the same record count and template multiset,
  99.35 % the same template sequence (99.95 % for the test thread only); 73.2 % identical texts,
  95.1 % after masking numbers. The differences are temp directory names, measured durations,
  random Mockito class names and the interleaving of worker threads.
- Harness stream: 99.98 % of the sessions have the same template sequence; the exception is
  `LLMOptimizedJsonTest`'s "N% faster / slower" printouts.

## Requirements and limitations

- Docker (BuildKit), 4 GB of memory for Docker (the test JVM uses up to 1.5 GB plus GraalVM). The
  build needs network access (Gradle distribution, dependencies); the runs do not.
- One test JVM, tests run sequentially; the image is 1.5 GB.
- **12 tests fail in the container:** nine `CliCommandExecutorTest` tests need a git checkout (the image
  has no `.git`), three `McpCliHandlerTest` tests fail only with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`
  (SCHEMA.md §11, §10 decision 4). Exit code 1 is therefore the normal result of the whole suite.
- **Log levels:** at the default, the first `McpCliHandler` a test creates switches Log4j 2 off for the
  rest of the JVM (as upstream), so about 70 % of the suite logs nothing through Log4j 2. The whole-suite
  study used `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`; the default was not run on the whole suite.
- Records logged by code running in a test's own class loader are not captured
  (`VacationsCoverageTest`: 4 records, SCHEMA.md §10 decision 11).
- The integration tests (52 classes, live services) are not run; `TEST_SCOPE=it` exits 2.
- `timestamp_order` warning in every whole-suite run (107–170 backwards steps, worker threads;
  order by `seq`, SCHEMA.md §11).
- Experiments B (slowed down) and C (isolated classes) were not run: they apply to a selection, and
  the whole suite was run.
