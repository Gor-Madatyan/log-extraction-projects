# super-fields test-log extraction

Runs the tests of **super-fields** (a library of Vaadin 14 components, Maven, Java), module
**`superfields`**, in a self-contained Docker image. Every log line produced during the run is
captured as JSON lines, in the [log-record standard 1.0.0](../../log-record-standard/README.md) with
the [super-fields extension 1.0.0](SCHEMA.md). No super-fields source file is modified: the
extractor is injected at test time (a JUnit Platform listener, a Log4j 2 appender, a
`java.util.logging` handler and a Java agent that marks the phases of JUnit 4 tests); the POM
changes the image makes are listed in [SCHEMA.md, decisions](SCHEMA.md#7-decisions). Why this
module and not others: [SURVEY.md](SURVEY.md#decision) and [FINDINGS.md](FINDINGS.md#9-decision).

## Files

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **super-fields code** and of the libraries it runs with (Vaadin Flow) |
| `harness-logs.jsonl` | Log statements and console output of **test classes** and **test tooling** (Karibu-Testing), and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code, the Maven invocation |
| `raw/` | Container console output (`console.log`) and Surefire's reports |

## Quick start

From the repository root. Build the image (a few minutes from scratch; network needed):

```bash
tools/build.sh super-fields
```

Selected classes:

```bash
docker run --rm -v "$PWD/data/super-fields/out:/output" -e TEST_CLASSES=DatePatternTest,SuperIntegerFieldTest super-fields-test-logs
```

The representative selection ([scripts/sample-classes.txt](scripts/sample-classes.txt)) is every
test class of the module, so it equals the whole suite: 18 classes, 144 tests, one test JVM, about
5 seconds and 2.2 MB of JSONL per run. **The whole suite was run**, for the checks and for the
determinism study (three runs and two slowed-down runs):

```bash
tools/run.sh super-fields --suite --validate
```

Validate an output directory:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/super-fields/out --extension projects/super-fields/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [SURVEY.md](SURVEY.md) | Size and log statements per module, and the module chosen |
| [FINDINGS.md](FINDINGS.md) | What the sources show: concurrency, build, tests, logging, pitfalls; the module in scope |
| [USAGE.md](USAGE.md) | Build, run, environment variables, exit codes, validation, reading the logs, how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The super-fields extension: origin rules, process model, session mapping, `ext` fields, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Whether repeated runs of the whole suite give the same logs, and where not |
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema of the extension (registered as [log-record-standard/extensions/super-fields.schema.json](../../log-record-standard/extensions/super-fields.schema.json)) |

## Layout

```
projects/super-fields/
├── upstream.env              pinned upstream repository and commit
├── README.md, SURVEY.md, FINDINGS.md, SCHEMA.md, USAGE.md, DETERMINISM.md
├── Dockerfile, Dockerfile.dockerignore
├── run.env                   how tools/run.sh and tools/run-repeated.sh run the harness
├── docker/                   entrypoint (run-tests.sh), Log4j 2 configuration, JUL configuration
├── extractor/                Maven project of the extractor (JUnit listener, Log4j 2 appender, JUL handler, JUnit 4 phase agent)
├── schema/                   log-record.schema.json (extension schema)
├── scripts/                  sample-classes.txt (representative selection)
└── analysis/                 determinism.py, isolation.py
```

Run output is written outside the project folder, to `data/super-fields/` (git-ignored): `output/`
for single runs and the checks, `runs/` for the determinism series and its reports.

## Results of the reference runs

### Reference runs

| Run | Tests | Duration | `app-logs.jsonl` | `harness-logs.jsonl` | Validation |
|---|---|---|---|---|---|
| Representative selection = whole suite (reference run, `data/super-fields/output/sample`) | 144 successful, 18 classes, exit 0 | 4.6 s | 591 records (1.13 MB), 103 sessions | 618 records (1.08 MB), 163 sessions | `OK` without warnings, `complete: true` |
| Whole suite, determinism series (three runs, [DETERMINISM.md](DETERMINISM.md)) | 144 successful in every run, exit 0 | 4.5–5.2 s | 591 records in every run, 103 sessions | 618 records in every run, 163 sessions | `OK` without warnings, `complete: true` |

More about the reference run:

- **Tests:** all JUnit 4, on the Vintage engine: one plain unit test class (`DatePatternTest`) and
  17 classes that run against Karibu-Testing's mocked Vaadin environment
  ([FINDINGS.md §4](FINDINGS.md#4-tests)).
- **Routing:** `app-logs.jsonl` holds 590 `app` records and 1 `app_library` record (Vaadin's
  `DefaultDeploymentConfiguration`), all captured through Log4j 2. 580 of them come from
  `AbstractSuperNumberField`, at `DEBUG`, in the four number field test classes; the rest are the
  `DatePattern` warnings, the `SuperDatePickerI18n` notices and Vaadin's `DEBUG MODE` notice.
  `harness-logs.jsonl` holds 615 lifecycle records and 3 `stdout` lines of Karibu-Testing
  (`test_library`); the test classes log nothing.
- **Sessions and phases:** 200 of the 591 application records are in `before_each`, where the
  components are built; 391 are in `test_body`. Every record of both streams is on the test thread;
  none is `concurrent`.
- **Event keys:** the 591 application records come from 10 code locations and 10 `statement_id`
  values: every super-fields statement uses `{}` placeholders.

### Verification checks

The checks of [verification](../../procedure/verification.md#checks)
([Step 6](../../PROCEDURE.md#step-6-verify-the-harness-on-a-small-selection)), on upstream commit
`56f5b806`, 2026-12-17; outputs in `data/super-fields/output/`. Since the representative selection is
the whole suite, the checks ran on the whole suite.

| # | Result |
|---|---|
| V1 | Passed. `tools/build.sh super-fields --no-cache` exits 0, including the warm-up run; the image is 0.86 GB. |
| V2 | Passed. The representative selection: exit 0, `complete: true`, 144/144 successful, 18 containers, 591 application and 618 harness records, about 5 s per container run. |
| V3 | Passed. `validate.py` prints `OK` for every run, without a `timestamp_order` warning. |
| V4 | Passed. `analysis/determinism.py` on two runs: same 144 tests, outcomes and order; all 103 application and 163 harness sessions identical in record count, templates, event keys and messages as written; all 103 tests with logs deterministic raw and by template. |
| V5 | Passed. Routing as above with `--production-prefix org.vaadin.miki --production-prefix com.vaadin`; nothing `unknown` or `unresolved`. |
| V6 | Passed. A plain upstream run (`slf4j-simple`) printed 11 log lines at `INFO` and above, the 11 records at those levels of the reference run (7 `DatePattern` warnings, 3 `SuperDatePickerI18n` notices, Vaadin's notice); its 3 Karibu-Testing console lines are recorded. A probe showed that direct JUL and Commons Logging calls reach the JUL hook. |
| V7 | Passed. Throw-away probe classes (not left in the repository) with logs in every hook and the test body, a failing test, a failing `@Before` and `@BeforeClass`, an ignored test, an assumption, `Parameterized` rows, an `Enclosed` class and a second thread: every record in the expected scope, phase and attribution, exit 1, `validate.py` `OK`. |
| V8 | Passed. Surefire's reports list the same 144 tests, without failures. Plain `mvn -B test` on upstream's original POM in the image runs 144 tests without failures, in the file system's class order. |
| V9 | Passed. `Class#method`: exit 0, 1 test; an unknown class: exit 2 with `ext.unmatched_selection: ["NoSuchTest"]`; `TEST_SCOPE=bogus` and `TEST_SCOPE=it`: exit 2; `TEST_SCOPE=unit`: exit 0, 144 tests. |
| V10 | Passed. `LOG_LEVEL=INFO` gives 6 instead of 103 application records on two classes; `CAPTURE_CONSOLE=false` no `stdout` records; `MAX_STACK_DEPTH=3` sets `frames_omitted` on 46 records; `RUN_ID` appears in every record and `RUN_LABEL` in `run.json`; a second run into the same directory replaces the harness's files. |
| V11 | Passed. `--network none`: exit 0, whole suite; `RUNTIME_OPTS=-Xmx8m`: exit 3, `complete: false`. |
| V12 | Passed. `git status` listed nothing outside `projects/super-fields/` and the extension copy; nothing was written to the upstream checkout. |
| V13 | Passed. The schema is registered as `log-record-standard/extensions/super-fields.schema.json` and the validator finds it without `--extension`. |

Found and fixed during the checks: Karibu-Testing writes a temporary file into `/tmp` on every
`MockVaadin.setup()`, and the warm-up run of the build left them in the image. The build now
deletes them and fails if `/tmp` holds anything else
([SCHEMA.md, decision 10](SCHEMA.md#7-decisions)).

### Determinism highlights

From [DETERMINISM.md](DETERMINISM.md), on the whole suite:

- Outcomes, the execution order, templates, event keys and messages as written are identical in all
  three runs, in both streams. Of 144 tests, 103 produce application logs, and all 103 are
  deterministic raw and by template.
- One latent source: two `SuperDoubleFieldTest` tests iterate a `HashMap` keyed by arrays, whose
  order follows the JVM's identity hashes. They repeat on the same JVM configuration, but with one
  CPU (another collector) those two tests log other patterns and values. Templates and event keys
  do not change.

## Requirements and limitations

- Docker (BuildKit); the checks and the study ran with 4 GB of memory for Docker. The build needs
  network access (Maven Central and the Vaadin repositories); the runs do not.
- One test JVM; tests run sequentially; the image is 0.86 GB.
- **Only `superfields`** is captured; `demo-v14` has no tests ([SURVEY.md](SURVEY.md#decision)).
- The number fields' `debug` statements are written only because the harness sets `org.vaadin.miki`
  to `DEBUG`; upstream's `slf4j-simple` writes `INFO` and above
  ([SCHEMA.md, decision 1](SCHEMA.md#7-decisions)).
- Messages of two `SuperDoubleFieldTest` tests depend on the JVM configuration
  ([DETERMINISM.md §4.1](DETERMINISM.md#41-test-data-in-a-hashmap-keyed-by-arrays-order-latent));
  once-per-JVM records depend on the selection; other known gaps are in
  [SCHEMA.md §8](SCHEMA.md#8-known-gaps).
- Not run: experiment C of the determinism study (isolated classes) as a whole, which applies to a
  selection; only `SuperDoubleFieldTest` was run alone.
