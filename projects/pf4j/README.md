# pf4j: test-execution log extraction

Runs the JUnit Jupiter tests of pf4j's `pf4j` module (the plugin framework itself: its unit tests and
its one Failsafe integration test) in a Docker container, and writes every log record produced
during the run as JSON lines in the [log-record standard](../../log-record-standard/README.md)
1.0.0 format with the extension `pf4j/1.0.0` ([SCHEMA.md](SCHEMA.md)).

## Output files

| File | Content |
|---|---|
| `app-logs.jsonl` | pf4j's own log statements (SLF4J calls made by classes of `pf4j/src/main`) and anything its runtime libraries log |
| `harness-logs.jsonl` | Everything else: lifecycle events (process, plan, container and test start and finish, phases, skips), lines printed by tests, output of JUnit and other test libraries |
| `run.json` | Run manifest, written last: selection, settings, environment, counts, exit code, `complete` |
| `raw/` | Not written by this harness |

## Quick start

From the repository root. Build the image:

```bash
tools/build.sh pf4j
```

Run selected classes:

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" -e TEST_CLASSES="DefaultPluginManagerTest,LoadPluginsTest" pf4j-test-logs
```

Representative selection: this harness has none (no `scripts/sample-classes.txt`).

Whole suite: 341 tests in 47 test classes in a run; it was run, five times for the determinism
study ([results](#results-of-the-reference-runs)):

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" pf4j-test-logs
```

Validate the output:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/pf4j/out --extension projects/pf4j/schema/log-record.schema.json
```

Selection forms, variables, exit codes and the harness's own validator are in [USAGE.md](USAGE.md).

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Build, run, variables, exit codes, validation, reading the logs, how it works |
| [SCHEMA.md](SCHEMA.md) | The `pf4j` extension: origin rules, process model, session mapping, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Five whole-suite runs compared record by record |
| [SURVEY.md](SURVEY.md) | Size and log density per module, and the modules covered |
| [FINDINGS.md](FINDINGS.md) | What the sources show: concurrency, build, tests, logging, pitfalls |
| [schema/log-record.schema.json](schema/log-record.schema.json) | The extension schema; it `$ref`s the base schema |

## Layout

```
projects/pf4j/
├── upstream.env                  UPSTREAM_URL, UPSTREAM_COMMIT (the pinned pf4j commit)
├── README.md                     this overview
├── SURVEY.md                     size and log density per module, the modules covered
├── FINDINGS.md                   what the sources show, the modules in scope
├── SCHEMA.md                     the pf4j extension of the standard
├── USAGE.md                      build, run, variables, exit codes, validation, reading the logs
├── DETERMINISM.md                repeat-run study
├── Dockerfile                    image pf4j-test-logs; context = this folder, upstream = named context
├── Dockerfile.dockerignore
├── .gitignore
├── run.env                       how tools/run.sh runs the harness: whole suite, validate_logs.py
├── run-tests.sh                  container entrypoint
├── validate_logs.py              standard validator plus the pf4j checks (RUN_VALIDATE)
├── compare_runs.py               comparison of repeated runs (determinism study)
├── schema/
│   └── log-record.schema.json    extension schema, $ref to the base
└── capture/                      capture code: Maven project log-capture, package logextract.capture
    ├── pom.xml
    └── src/main/
        ├── java/logextract/capture/        settings, process, origin, record sink, console capture, test context
        │   ├── junit/                      TestRunner (entry point), CaptureListener, PhaseTrackingExtension
        │   └── slf4j/                      SLF4J provider and logger
        └── resources/META-INF/services/    registration of the SLF4J provider and the Jupiter extension
```

This layout differs from the standard one
([harness interface](../../log-record-standard/docs/harness-interface.md#layout-in-the-project-folder)):
the capture code is in `capture/`, the entrypoint is in the project folder instead of `docker/`,
`validate_logs.py` and `compare_runs.py` are in the project folder instead of `analysis/`, and there
is no `scripts/` folder.

## Results of the reference runs

| Run | Tests | Duration | `app-logs.jsonl` | `harness-logs.jsonl` | Validation |
|---|---|---|---|---|---|
| Whole suite, standard format | 341 found: 339 passed, 2 skipped, 0 failed, 0 aborted; exit code 0 | not recorded | 3,115 records | 1,457 records | not recorded |
| Whole suite, 5 runs, pre-standard format ([DETERMINISM.md](DETERMINISM.md)) | the same in every run: 341 found, 339 passed, 2 skipped, 0 failed | about 4.2–4.5 s per run | 3,115 records; 195 test sessions with application records | 1,456 records | not applicable to the pre-standard format |

- The counts of the standard-format run are its console summary. The documents do not record which
  output directory that summary belongs to. The kept standard-format whole-suite run is in
  `data/pf4j/output/std-full`; its `run.json` had recorded the harness commit of the former fork
  (`dc5808a225390e5e13d6140ce36dd12c32485753`), which no longer exists, as `git_commit`, and was set
  to the upstream commit the run tested, `beb598090b6f58ce78988cb781ee71c289131df1`, when the harness
  moved to this repository.
- The standard-format reference run has 47 top-level test classes and 341 plain test methods.
  Every application record is `app` (the runtime libraries log nothing), and every application
  record is `test_thread` (no background thread logs). The 2 skipped tests are the
  `@EnabledOnOs(WINDOWS)` tests ([SCHEMA.md](SCHEMA.md#8-known-gaps)).
- The commands in [USAGE.md](USAGE.md) write to `data/pf4j/out`, not to `data/pf4j/output/sample/`
  where the procedure keeps the reference run.

**Verification checks.** None of the checks of
[Step 6](../../procedure/verification.md#checks) has a recorded result: the harness was built and run
before the procedure defined them. They are listed as not run:

| Check | Result |
|---|---|
| V1 image builds from a clean state | not run |
| V2 the representative selection runs | not run; there is no representative selection |
| V3 standard validator on every run | not run |
| V4 second run of the selection compared with the first | not run; needs the selection. The five whole-suite runs of [DETERMINISM.md](DETERMINISM.md) compare the whole suite |
| V5 routing (`check_routing.py`) | not run |
| V6 capture completeness | not run |
| V7 session and phase placement with probe classes | not run |
| V8 outcomes unchanged by the harness | not run |
| V9 interface (`Class#method`, unknown class, `TEST_SCOPE`) | not run |
| V10 variables | not run |
| V11 offline run and crashing JVM | not run |
| V12 nothing changed outside the harness | not run |
| V13 extension registered | not run; the schema is registered as [log-record-standard/extensions/pf4j.schema.json](../../log-record-standard/extensions/pf4j.schema.json) |

**Determinism highlights** ([DETERMINISM.md](DETERMINISM.md)):

- Outcomes, harness stream and the structure of the application stream were the same in all five
  runs; the `statement_id` sequence of every test session was identical.
- The message text differs in 1,377 of 3,115 application records (44%), in 149 (4.8%) after masking
  temporary directories and UUIDs.
- The only real non-determinism is the order in which pf4j finds plugins in 7 tests, caused by ties
  between file modification times.

**Whole suite:** run, five times, for the determinism study.

## Requirements and limitations

- **Docker** with BuildKit. The build needs network access; the runs do not.
- **Process model:** one JVM per run, tests sequential; upstream runs its unit tests and its
  integration test in two JVMs ([SCHEMA.md](SCHEMA.md#3-process-model)).
- **Volume:** a whole-suite run writes a few thousand records (results above).
- **Known gaps** ([SCHEMA.md](SCHEMA.md#8-known-gaps)): `statement_id` can depend on data for
  statements whose template is built from values; output the JVM writes natively is not captured;
  `LoggingPluginStateListenerTest` mocks `LoggerFactory`, so its statement produces no record; the
  test context is global, which is correct only for sequential tests.
- **Not run:** the verification checks V1–V13; experiments B and C of the determinism study (not
  needed for a whole-suite study); the two Windows-only tests, which are always skipped in the Linux
  container. No cost-gate estimate was recorded. The determinism study reported was made with the
  pre-standard harness.
