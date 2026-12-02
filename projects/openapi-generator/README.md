# openapi-generator test-log extraction

Runs the tests of **`modules/openapi-generator`** (openapi-generator's core library: `DefaultCodegen`,
`DefaultGenerator`, its 172 registered generators and their templates) in a self-contained Docker
image and captures every log line produced during the run as JSON lines, in the **LogPath
log-record standard 1.0.0** ([log-record-standard/](../../log-record-standard)) with the
**openapi-generator extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **openapi-generator code** (`openapi-generator`, `openapi-generator-core`) and the libraries it runs with (swagger-parser, Jackson, jmustache, Handlebars, Guava…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (TestNG, JUnit, Mockito, Logback, Surefire…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports |

Every record carries a `session` (the test, data-provider row, test class or JVM it was emitted
in), a stable cross-run `session.key`, the raw `message_template` and its arguments, the exact
`caller` of the log statement and two stable statement keys (`statement_id`, `ext.location_id`).
So logs can be grouped into per-test sessions, joined with each test's outcome, and compared across
runs, with the same code as every other LogPath project.

No file of the repository is modified. The extractor is injected at test time; the few build
adjustments it needs (no Develocity build cache, no re-runs of failing tests, harness JVM options)
are applied inside the image only ([SCHEMA.md §10](SCHEMA.md#10-decisions)).

## Quick start

From the repository root (`openapi-generator-test-extraction/`), with Docker running:

```bash
docker build -f log-extraction/Dockerfile -t openapi-generator-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

Selected test classes (comma- or space-separated; `Class#method` and Surefire patterns work too):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="DefaultGeneratorTest,OpenAPINormalizerTest" openapi-generator-test-logs
```

The 26-class representative selection (about 25 s, 494 tests):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="$(grep -v '^#' log-extraction/scripts/sample-classes.txt | paste -sd, -)" openapi-generator-test-logs
```

The whole suite (empty `TEST_CLASSES`) has about 300 classes and several thousand tests. It is
estimated to take 10–25 minutes and to write several GB at the default `LOG_LEVEL=DEBUG`; it was
not run while building the harness. Prefer a selection, or `-e LOG_LEVEL=INFO`
([USAGE.md §2](USAGE.md#2-run-tests)).

Check the output against the standard (from `log-extraction-projects/`, needs `pip install jsonschema referencing`):

```bash
python3 log-record-standard/tools/validate.py openapi-generator-test-extraction/out --extension openapi-generator-test-extraction/log-extraction/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, selecting tests, environment variables, exit codes, validation, reading and joining the logs (`jq`, pandas), how it works, differences from `mvn test`, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The record: fields, app / harness routing, sessions and how to correlate application logs with test executions, lifecycle events, TestNG timing corrections, `run.json`, extension fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are across runs, whether a test's logs depend on the classes that ran before it, and an estimate for the whole suite |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable JSON Schema 2020-12 of a record (`$ref`s the standard's base schema) |

## Layout

```
log-extraction/
├── README.md / USAGE.md / SCHEMA.md / DETERMINISM.md
├── Dockerfile                      # image: JDK 17 + Maven + compiled openapi-generator + offline deps
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # entrypoint: selection, Surefire run, run.json, exit code
│   └── logback-extract.xml         # the module's test Logback config + the JSONL appender
├── extractor/                      # logextract.jar: JUnit Platform listener, TestNG listener, Jupiter phase
│                                   #   extension, Logback appender, console capture, origin classifier, run.json
├── schema/log-record.schema.json   # extension schema (also in log-record-standard/extensions/)
├── scripts/
│   ├── sample-classes.txt          # 26-class representative selection used to check the harness
│   ├── run-repeated.sh             # N consecutive runs into runs/<prefix>-1..N
│   └── run-isolated.sh             # every class of a selection in its own container
├── analysis/
│   ├── determinism.py              # cross-run determinism report
│   └── isolation.py                # combined run vs. classes run alone
├── runs/                           # determinism runs and reports (git-ignored)
└── output/sample/                  # one reference run of the selection (git-ignored)
```

## Results of the reference runs

The 26-class representative selection (494 tests, 183 of them data-provider rows), image built
from commit `16ca4215` (openapi-generator 7.29.0-SNAPSHOT), JDK 17, Docker Desktop, 6 vCPU / 4 GB,
aarch64. 33 runs in all: 5 repeats, 2 on one CPU, and each class alone.

| | Per run |
|---|---|
| Tests | 494 passed in every run; exit code 0 |
| Duration | 22–32 s (38–40 s on one CPU) |
| `app-logs.jsonl` | 48,221 records (126 MB), 382 sessions, 177 distinct templates, 150 code locations, all on the test thread |
| `harness-logs.jsonl` | 2,117 records (2,103 lifecycle), 534 sessions |
| Validation | `validate.py`: `OK` for every run (schema and all invariants) |

Determinism highlights (details in [DETERMINISM.md](DETERMINISM.md)):

- Test outcomes were identical in every run. Test order inside a class never changed; the order of
  classes changed when the CPU count did.
- Same machine, 5 repeats: identical record counts and event frequencies in every session; 99 % of
  application sessions have the identical event order. The rest reorder because code iterates JDK
  `Map.of` / `Set.of` collections, whose order is randomised per JVM.
- `OnceLogger` (marker `ONCE`) makes the content depend on timing and on the classes run before:
  2.4 % of sessions differed on one CPU, 3.6 % of tests when their class ran alone. Without `ONCE`
  records, everything except the `Map.of` order matched.
- Messages match after masking temp paths and object hashes (the standard's L3).
- Whole suite, estimated without running it: about 97–99 % of test sessions identical in event
  order on the same machine, a few percent more differing by an `ONCE` warning across machines,
  and possibly some flaky tests (upstream's build re-runs failing tests; the harness does not).

Reproduce with `scripts/run-repeated.sh`, `scripts/run-isolated.sh` and the two scripts in
`analysis/` ([DETERMINISM.md §7](DETERMINISM.md#7-reproducing)).

## Requirements and limitations

- Docker with BuildKit; network access to build the image (about 6 minutes the first time). Runs
  need no network: the representative selection passes with `--network none`.
- One test JVM; tests run one after another (TestNG through `testng-engine`, then JUnit Jupiter),
  which the session attribution relies on.
- At `LOG_LEVEL=DEBUG` the generators log a lot (a dump of every model property from
  `DefaultCodegen`): the 26-class selection writes 126 MB, `SpringCodegenTest` alone 944 MB.
- TestNG `@Test(enabled = false)` methods are not reported at all; output of test-class
  constructors and discovery-time data providers is at process scope
  ([SCHEMA.md §11](SCHEMA.md#11-known-gaps)).
- Checked on the 26-class selection, not on the whole suite.
