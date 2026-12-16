# openapi-generator test-log extraction

Runs the tests of **`modules/openapi-generator`** (openapi-generator's core library:
`DefaultCodegen`, `DefaultGenerator`, the registered generators and their templates) in a
self-contained Docker image and captures every log line produced during the run as JSON lines, in
the **log-record standard 1.0.0** ([log-record-standard/](../../log-record-standard/README.md)) with
the **openapi-generator extension 1.0.0** ([SCHEMA.md](SCHEMA.md)). No file of the upstream
repository is modified: the extractor is injected at test time, and the few build adjustments it
needs (no Develocity build cache, no re-runs of failing tests, harness JVM options) are applied
inside the image only ([SCHEMA.md §7](SCHEMA.md#7-decisions)).

## Files

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **openapi-generator code** (`openapi-generator`, `openapi-generator-core`) and the libraries it runs with (swagger-parser, Jackson, jmustache, Handlebars, Guava…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (TestNG, JUnit, Mockito, Logback, Surefire…), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output and Surefire reports |

Every record carries a `session` (the test, data-provider row, test class or JVM it was emitted
in), a stable cross-run `session.key`, the raw `message_template` and its arguments, the exact
`caller` of the log statement and two stable statement keys (`statement_id`, `ext.location_id`),
so logs can be grouped into per-test sessions, joined with each test's outcome, and compared across
runs with the same code as every other project.

## Quick start

From the repository root (`log-extraction-projects/`), with Docker running:

```bash
tools/build.sh openapi-generator
```

Selected test classes (comma- or space-separated; `Class#method` and Surefire patterns work too):

```bash
docker run --rm -v "$PWD/data/openapi-generator/out:/output" -e TEST_CLASSES="DefaultGeneratorTest,OpenAPINormalizerTest" openapi-generator-test-logs
```

The representative selection (26 classes, 494 tests; results below):

```bash
docker run --rm -v "$PWD/data/openapi-generator/out:/output" -e TEST_CLASSES="$(grep -v '^#' projects/openapi-generator/scripts/sample-classes.txt | paste -sd, -)" openapi-generator-test-logs
```

The whole suite (empty `TEST_CLASSES`; its size is in [SURVEY.md](SURVEY.md)) was **not run**. Its
estimated cost is in [DETERMINISM.md §5](DETERMINISM.md#5-estimate-for-the-whole-suite); prefer a
selection, or `-e LOG_LEVEL=INFO` ([USAGE.md §2](USAGE.md#2-run-tests)).

Check the output against the standard (from the repository root):

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/openapi-generator/out --extension projects/openapi-generator/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [SURVEY.md](SURVEY.md) | Size, tests and log statements per module of the pinned commit, and the modules chosen |
| [FINDINGS.md](FINDINGS.md) | What the sources show: concurrency, build and runtime, tests, logging, external needs, pitfalls, final scope |
| [USAGE.md](USAGE.md) | Building, running, selecting tests, environment variables, exit codes, validation, reading and joining the logs (`jq`, pandas), how it works, differences from `mvn test`, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The extension: origin rules, process model, session mapping (TestNG timing corrections), `ext` fields, `run.json` `ext`, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are across runs, whether a test's logs depend on the classes that ran before it, and an estimate for the whole suite |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable JSON Schema 2020-12 of a record (`$ref`s the standard's base schema) |

## Layout

```
projects/openapi-generator/
├── README.md / SURVEY.md / FINDINGS.md / SCHEMA.md / USAGE.md / DETERMINISM.md
├── upstream.env                    # pinned upstream repository and commit
├── run.env                         # how tools/run.sh and tools/run-repeated.sh run the harness
├── Dockerfile                      # image: JDK 17 + Maven + compiled openapi-generator + offline deps
├── Dockerfile.dockerignore
├── .gitignore
├── docker/
│   ├── run-tests.sh                # entrypoint: selection, Surefire run, run.json, exit code
│   └── logback-extract.xml         # the module's test Logback config + the JSONL appender
├── extractor/                      # logextract.jar: JUnit Platform listener, TestNG listener, Jupiter phase
│                                   #   extension, Logback appender, console capture, origin classifier, run.json
├── schema/
│   └── log-record.schema.json      # extension schema (also in log-record-standard/extensions/)
├── scripts/
│   └── sample-classes.txt          # representative selection used to verify the harness
└── analysis/
    ├── determinism.py              # cross-run determinism report
    └── isolation.py                # combined run vs. classes run alone
```

Run output goes to `data/openapi-generator/` in the repository root (git-ignored).

## Results of the reference runs

The 26-class representative selection (494 tests, 183 of them data-provider rows), image built
from commit `16ca4215` (openapi-generator 7.29.0-SNAPSHOT), JDK 17, Docker Desktop, 6 vCPU / 4 GB,
aarch64. 33 runs in all: 5 repeats, 2 on one CPU, and each class alone. The whole suite was not run.

| | Per run |
|---|---|
| Tests | 494 passed in every run; exit code 0 |
| Duration | 22–32 s (38–40 s on one CPU) |
| `app-logs.jsonl` | 48,221 records (126 MB), 382 sessions, 177 distinct templates, 150 code locations, all on the test thread |
| `harness-logs.jsonl` | 2,117 records (2,103 lifecycle), 534 sessions |
| Validation | `validate.py`: `OK` for every run (schema and all invariants) |
| Image build | about 6 minutes the first time |

Further observations from these runs:

- `plan_started` reported 311 tests found, `plan_finished` 494: `testng-engine` adds the
  data-provider rows while the plan runs ([SCHEMA.md §4](SCHEMA.md#4-session-mapping)).
- 18 application records are at process scope, all before `plan_started` and all from
  `InlineModelResolver` (discovery-time output, [SCHEMA.md §8](SCHEMA.md#8-known-gaps)).
- The application's 48,221 records come from 150 code locations but 191 distinct `statement_id`
  values: concatenated messages carry data ([SCHEMA.md §5](SCHEMA.md#5-ext-fields-of-records)).

**Verification checks** ([step 6](../../procedure/verification.md#checks)). The harness predates the
numbered checks: the checks it went through were recorded as a list, which is sorted into the table
below. A check marked *not recorded* counts as not run.

| # | Check | Result |
|---|---|---|
| V1 | Image builds from a clean state | Not recorded as a check |
| V2 | The selection runs | Passed: exit 0 in two runs, 494 of 494 tests passed, 48,221 application and 2,117 harness records each time; `run.json` `complete` not recorded separately |
| V3 | Standard validator | Passed: `validate.py` printed `OK` for both runs (invoked with `python3`, not through uv) |
| V4 | Second run compared | Passed: identical `ext.location_id` sequence in all 494 test sessions; identical `statement_id` sequence in 487 (the other 7 log messages that concatenate random temp-directory paths); message texts identical in all 494 after the L1–L3 masks |
| V5 | Routing (`check_routing.py`) | Not recorded |
| V6 | Capture completeness | Not recorded |
| V7 | Session and phase placement with probe classes | Partly: throw-away TestNG probe classes for `@BeforeClass` / `@BeforeMethod` / `@AfterMethod` / `@AfterClass` / data providers, a failing test, a failing `@BeforeMethod` and a failing `@BeforeClass` gave the expected placement, exit 1 and valid output. Not recorded: a disabled test, an assumption failure, a nested class, Jupiter probes, a test logging from a second thread |
| V8 | Outcomes unchanged by the harness | Not recorded |
| V9 | Interface | Passed: a single `Class#method` exit 0; an unknown class name, `TEST_SCOPE=it` and an invalid `TEST_SCOPE` exit 2. Not recorded: `ext.unmatched_selection`, `TEST_SCOPE=unit` |
| V10 | Variables | Not recorded |
| V11 | Offline and error paths | Partly: the selection with `--network none` exit 0. Not recorded: a crashing test JVM (exit 3) |
| V12 | Nothing changed outside the harness | Not recorded |
| V13 | Extension registered | Not recorded |

**Determinism highlights** (details in [DETERMINISM.md](DETERMINISM.md)):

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

How to reproduce the runs: [DETERMINISM.md §7](DETERMINISM.md#7-reproducing).

## Requirements and limitations

- Docker with BuildKit; network access to build the image. Runs need no network for Maven; the
  representative selection passed with `--network none`. In the whole suite, the Helidon generator
  tests download a version list when the network is available
  ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)).
- One test JVM; tests run one after another (TestNG through `testng-engine`, then JUnit Jupiter),
  which the session attribution relies on ([SCHEMA.md §3](SCHEMA.md#3-process-model)).
- At `LOG_LEVEL=DEBUG` the generators log a lot (a dump of every model property from
  `DefaultCodegen`): the representative selection writes 126 MB, `SpringCodegenTest` alone 944 MB.
- TestNG `@Test(enabled = false)` methods are not reported at all; output of test-class
  constructors and discovery-time data providers is at process scope; tests that need `go`,
  `node` / `tsc` or `php` do not run their checks in the image
  ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)).
- Verified and studied on the representative selection only; the whole suite was not run, and the
  verification checks marked *not recorded* above were not run.
