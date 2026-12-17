# hakunapi test-log extraction

Runs the tests of **hakunapi** (an OGC API Features server, Maven, Java), modules
**`hakunapi-source-gpkg`** (the GeoPackage data source) and **`hakunapi-simple-webapp-jakarta`**
(the web application), the latter with its own tests and the integration tests of
**`hakunapi-simple-webapp-test-jakarta`**, in a self-contained Docker image. Every log line produced
during the run is captured as JSON lines, in the
[log-record standard 1.0.0](../../log-record-standard/README.md) with the
[hakunapi extension 1.0.0](SCHEMA.md). No hakunapi source file is modified: the extractor is
injected at test time (a JUnit Platform listener, a Log4j 2 appender, a `java.util.logging`
handler and a Java agent that marks the phases of JUnit 4 tests); the POM changes the image makes
are listed in [SCHEMA.md, decisions](SCHEMA.md#7-decisions). Why these modules and not others:
[SURVEY.md](SURVEY.md#decision) and [FINDINGS.md](FINDINGS.md#9-decision).

## Files

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **hakunapi code** (every hakunapi module the tests reach) and of the libraries it runs with (HikariCP, Jersey, GeoTools…) |
| `harness-logs.jsonl` | Log statements of **test classes** (including the integration tests' data source) and **test tooling**, console output of tests, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, one entry per test JVM, counts, completeness, exit code, the Maven invocations |
| `raw/` | Container console output (`console.log`) and Surefire's reports |

## Quick start

From the repository root. Build the image (about 3 minutes from scratch; network needed):

```bash
tools/build.sh hakunapi
```

Selected classes:

```bash
docker run --rm -v "$PWD/data/hakunapi/out:/output" -e TEST_CLASSES=GpkgSimpleSourceTest,SchemaMetadataTest hakunapi-test-logs
```

The representative selection ([scripts/sample-classes.txt](scripts/sample-classes.txt)) is every
test class of the modules in scope, so it equals the whole suite: 6 classes, 31 tests, 3 test JVMs,
about 8 seconds and 2.2 MB of JSONL per run. **The whole suite was run**, for the checks and for the
determinism study (three runs and two slowed-down runs):

```bash
tools/run.sh hakunapi --suite --validate
```

Validate an output directory:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/hakunapi/out --extension projects/hakunapi/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [SURVEY.md](SURVEY.md) | Size and log statements per module, and the modules chosen |
| [FINDINGS.md](FINDINGS.md) | What the sources show: concurrency, build, tests, logging, pitfalls; the modules in scope |
| [USAGE.md](USAGE.md) | Build, run, environment variables, exit codes, validation, reading the logs, how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The hakunapi extension: origin rules, process model, session mapping, `ext` fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Whether repeated runs of the whole suite give the same logs, and where not |
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema of the extension (registered as [log-record-standard/extensions/hakunapi.schema.json](../../log-record-standard/extensions/hakunapi.schema.json)) |

## Layout

```
projects/hakunapi/
├── upstream.env              pinned upstream repository and commit
├── README.md, SURVEY.md, FINDINGS.md, SCHEMA.md, USAGE.md, DETERMINISM.md
├── Dockerfile, Dockerfile.dockerignore
├── run.env                   how tools/run.sh and tools/run-repeated.sh run the harness
├── docker/                   entrypoint (run-tests.sh), one Log4j 2 configuration per module, JUL configuration
├── extractor/                Maven project of the extractor (JUnit listener, Log4j 2 appender, JUL handler, JUnit 4 phase agent)
├── schema/                   log-record.schema.json (extension schema)
├── scripts/                  sample-classes.txt (representative selection)
└── analysis/                 determinism.py, isolation.py
```

Run output is written outside the project folder, to `data/hakunapi/` (git-ignored): `output/` for
single runs and the checks, `runs/` for the determinism series and its reports.

## Results of the reference runs

### Reference runs

| Run | Tests | Duration | `app-logs.jsonl` | `harness-logs.jsonl` | Validation |
|---|---|---|---|---|---|
| Representative selection = whole suite (reference run, `data/hakunapi/output/sample`) | 31 successful, 6 classes, exit 0 | 8.0 s | 318 records (0.63 MB), 26 sessions | 784 records (1.59 MB), 40 sessions | `OK` with one `timestamp_order` warning, `complete: true` |
| Whole suite, determinism series (three runs, [DETERMINISM.md](DETERMINISM.md)) | 31 successful in every run, exit 0 | 7.8–8.8 s | 318 records in every run, 26 sessions | 784 records in every run, 40 sessions | `OK` without warnings, `complete: true` |

More about the reference run:

- **Tests:** all JUnit 4, on the Vintage engine. `hakunapi-source-gpkg`: `GpkgSimpleSourceTest` (2)
  and `ResultSetValueProviderDateTest` (3); `hakunapi-simple-webapp-jakarta`:
  `HakunaContextListenerTest` (4); `hakunapi-simple-webapp-test-jakarta`:
  `OgcApiFeaturesPart1CoreTest` (18), `SchemaMetadataTest` (3) and `UnknownSridStartupTest` (1).
- **Routing:** `app-logs.jsonl` holds 313 `app` records (`hakunapi-simple-webapp-jakarta` 192,
  `hakunapi-core` 118, `hakunapi-source-gpkg` 3) and 5 `app_library` records (HikariCP), all
  captured through Log4j 2. `harness-logs.jsonl` holds 618 `test` records (mostly the integration
  tests' data source parsing its schema), 145 lifecycle records, 21 `test_library` records (Jersey's
  in-memory test container, through JUL) and 2 `stdout` lines. The top application loggers are
  `HakunaContextListener` (192), `HakunaConfigParser` (94) and `TelemetryConfigParser` (21).
- **Sessions and phases:** 258 of the 318 application records are in `before_each`: `JerseyTest`
  starts the whole service for every test before `@Before`
  ([SCHEMA.md §4](SCHEMA.md#4-session-mapping)); 60 are in `test_body`. Every record of both
  streams is on the test thread; none is `concurrent`.
- **Event keys:** the 318 application records come from 20 code locations but 53 distinct
  `statement_id` values, because many statements concatenate values into the message
  ([SCHEMA.md §5](SCHEMA.md#5-ext-fields-of-records)).
- **`timestamp_order`:** the one warning of the reference run is two consecutive Log4j 2 events of
  the main thread, the second stamped 0.3 ms before the first: the container's wall clock stepped
  back ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). It did not recur in the later runs of the checks and the study.

### Verification checks

The checks of [verification](../../procedure/verification.md#checks)
([Step 6](../../PROCEDURE.md#step-6-verify-the-harness-on-a-small-selection)), on upstream commit
`8a24c0ee`, 2026-12-17; outputs in `data/hakunapi/output/`. Since the representative selection is
the whole suite, the checks ran on the whole suite.

| # | Result |
|---|---|
| V1 | Passed. `tools/build.sh hakunapi --no-cache` exits 0 in 2 min 44 s, including the warm-up run; the image is 1.26 GB. |
| V2 | Passed. The representative selection: exit 0, `complete: true`, 31/31 successful, 6 containers, 3 test JVMs, 318 application and 784 harness records, about 9 s per container run. |
| V3 | Passed. `validate.py` prints `OK` for every run; the reference run had one `timestamp_order` warning (see above), its repetition none. |
| V4 | Passed. `analysis/determinism.py` on two runs: same 31 tests, outcomes and order; all 26 application sessions with the same record counts and template sequences and the same `location_id` sequences; `statement_id` sequences identical in 92.31 % (the two sessions that log HikariCP's `ps.toString()`); messages identical in 88.46 % as written and 100 % at L4. Harness stream: 40 sessions, all with the same templates; values differ only in the timestamps of logged responses. |
| V5 | Passed. Routing as above; nothing `unknown` or `unresolved`; the top application loggers are all `fi.nls.hakunapi` or `com.zaxxer.hikari`. |
| V6 | Passed. 20 sampled application console lines were all found; all 922 Log4j 2 console lines and all 21 JUL console messages have their records; the `hakunapi-source-gpkg` JVM (capture-only configuration) produced records; the 2 `stdout` lines are recorded. |
| V7 | Passed. Throw-away probe classes in `hakunapi-simple-webapp-jakarta` (not left in the repository) with failing tests and hooks, ignored tests, assumptions, an enclosed class, a second thread and calls into application code: every record in the expected scope, phase and attribution, exit 1, `validate.py` `OK`. Side effect: `TEST_CLASSES=Probe*` also ran the enclosed class's inner class as a class of its own (Surefire's pattern match). |
| V8 | Passed. Surefire's reports list the same 31 tests as the harness. Plain `mvn surefire:test` without the extractor on the image's POMs passes the same 31 tests; on upstream's original POMs (JUnit 4 provider) `hakunapi-source-gpkg` and `hakunapi-simple-webapp-jakarta` pass their tests too, and `hakunapi-source-gpkg` prints `SLF4J(W): No SLF4J providers were found` ([SCHEMA.md, decision 3](SCHEMA.md#7-decisions)). |
| V9 | Passed. `Class#method`: exit 0, 1 test; an unknown class: exit 2 with `ext.unmatched_selection: ["NoSuchClassTest"]`; `TEST_SCOPE=bogus` and `TEST_SCOPE=it`: exit 2; `TEST_SCOPE=unit`: exit 0, 31 tests; `TEST_MODULES=hakunapi-source-postgis` (not in scope): exit 2. |
| V10 | Passed. `LOG_LEVEL=INFO` gives 228 instead of 318 application records; `CAPTURE_CONSOLE=false` no `stdout` records; `MAX_STACK_DEPTH=3` sets `frames_omitted` on 46 records; `RUN_ID` appears in every record and `RUN_LABEL` in `run.json`; a second run into the same directory replaces the harness's files. |
| V11 | Passed. `--network none`: exit 0, 31/31; `RUNTIME_OPTS=-Xmx8m`: exit 3, `complete: false`, every `maven_exit_code` 1. |
| V12 | Passed. `git status` listed nothing outside `projects/hakunapi/` and the extension copy; the upstream checkout is identical to the pinned tree. |
| V13 | Passed. The schema is registered as `log-record-standard/extensions/hakunapi.schema.json` and the validator finds it without `--extension`. |

### Determinism highlights

From [DETERMINISM.md](DETERMINISM.md), on the whole suite:

- Outcomes, the execution order and the set of templates of both streams are identical in all
  runs, and slowing the container down to one CPU changes nothing.
- Of 31 tests, 26 produce application logs; all 26 have the same template sequence in every run,
  23 the same messages as written. `ext.location_id` sequences are identical in 100 % of the
  sessions.
- The differences are values only: HikariCP's object identity hashes, one `TemporaryFolder` path
  and, in the harness stream, the `"timeStamp"` of the GeoJSON responses the tests log.

## Requirements and limitations

- Docker (BuildKit); the checks and the study ran with 4 GB of memory for Docker. The build needs
  network access (Maven dependencies, the OSGeo repository for GeoTools); the runs do not.
- One test JVM per module, run one after another; tests run sequentially; the image is 1.26 GB.
- **Only three modules** of hakunapi are captured; the others were left out after the survey
  ([SURVEY.md](SURVEY.md#decision), [FINDINGS.md](FINDINGS.md#9-decision)). In particular
  `hakunapi-source-postgis` is excluded because its tests reach none of its log statements.
- `hakunapi-source-gpkg` logs only because the harness adds a Log4j 2 backend; upstream discards its
  statements ([SCHEMA.md, decision 3](SCHEMA.md#7-decisions)).
- The service start-up of the integration tests is recorded in `before_each` of every test
  ([SCHEMA.md §4](SCHEMA.md#4-session-mapping)); other known gaps are in
  [SCHEMA.md §8](SCHEMA.md#8-known-gaps).
- Not run: experiment C of the determinism study (isolated classes), which applies to a selection.
