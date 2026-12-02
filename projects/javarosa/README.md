# JavaRosa test-log extraction

Runs the tests of **JavaRosa** (the ODK XForms engine: form parsing, XPath evaluation, the
form-entry model, serialisation; one Gradle project, JUnit 4 tests run by the JUnit Vintage
engine) in a self-contained Docker image and captures every log line produced during the run as
JSON lines, in the **LogPath log-record standard 1.0.0** (`log-record-standard/` next to this
repository) with the **javarosa extension 1.0.0**:

| File | Content |
|---|---|
| `app-logs.jsonl` | Log statements of **JavaRosa code** (including the `org.javarosa.test.Scenario` helpers that ship in the library) and the libraries it runs with (kxml2, Jackson, Joda-Time…), plus their console output |
| `harness-logs.jsonl` | Log statements of **test classes** and **test tooling** (JUnit, Hamcrest, Logback, Gradle's test worker), JDK-only output, and **test lifecycle events**: start, phase, finish, status, duration, failure |
| `run.json` | Run manifest: selection, versions, settings, the test JVM, counts, completeness, exit code |
| `raw/` | Container console output and Gradle's JUnit XML reports |

Every record carries a `session` (the test, test class or JVM it was emitted in), a stable
cross-run `session.key`, the raw `message_template` and its arguments, the exact `caller` of the log
statement, a stable `ext.location_id` and the standard's `statement_id`, so logs can be grouped into
per-test sessions, joined with each test's outcome and compared across runs with the same code as
every other LogPath project.

No JavaRosa source file is modified. The extractor is injected at test time (a Gradle init script,
a JUnit Platform listener and a ByteBuddy Java agent that marks the `@Before` / test body / `@After`
phases of JUnit 4 tests); the image's build changes are listed in
[SCHEMA.md §10](SCHEMA.md#10-decisions).

## Quick start

From the project folder (`log-extraction-projects/javarosa/`):

```bash
docker build -f log-extraction/Dockerfile -t javarosa-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

Selected test classes (names or Gradle patterns, comma- or space-separated; `Class#method` works):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="*DataTests" javarosa-test-logs
```

The representative selection ([scripts/sample-classes.txt](scripts/sample-classes.txt): 15 classes,
261 tests, about 24 s):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" -e TEST_CLASSES="$(grep -v '^#' log-extraction/scripts/sample-classes.txt | paste -sd, -)" javarosa-test-logs
```

Whole suite (empty `TEST_CLASSES`; 937 tests in 273 containers, about 18 s, 117 MB + 16 MB at the
default `LOG_LEVEL=DEBUG`). **The whole suite was run** (8 times, see below):

```bash
docker run --rm -v "$PWD/log-extraction/output/run:/output" javarosa-test-logs
```

The container exits with `0` (all tests passed), `1` (a test failed; logs complete), `2` (bad
selection or no test ran) or `3` (harness error; output incomplete).

Check an output directory against the standard (`pip install jsonschema referencing`; from
`log-extraction-projects/`):

```bash
python3 log-record-standard/tools/validate.py javarosa/log-extraction/output/run --extension javarosa/log-extraction/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, selecting tests, environment variables, exit codes, validation, reading and joining the logs, how it works, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The record: fields, app / harness routing, sessions and how to correlate application logs with test executions, lifecycle events, `run.json`, extension fields, build decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | How reproducible the logs are over 5 identical runs of the whole suite (and 2 slowed-down runs), and where variation comes from |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Machine-readable JSON Schema 2020-12 of a record (`$ref`s the standard's base schema) |

## Layout

```
log-extraction/
├── README.md / USAGE.md / SCHEMA.md / DETERMINISM.md
├── Dockerfile                      # image: JDK 17 + Gradle + compiled JavaRosa + offline dependencies + extractor
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh                # entrypoint: selection, Gradle run, run.json, exit code
│   ├── logextract.init.gradle      # Gradle init script: JUnit Vintage engine, listener, agent, JVM options
│   ├── classpaths.init.gradle      # records which jars are application libraries
│   └── logback-extract.xml         # logging configuration and the JSONL appender
├── extractor/                      # logextract.jar (package logpath.logextract): listener, Junit4PhaseAgent,
│                                   #   appender, console capture, origin classifier, run.json writer
├── schema/log-record.schema.json   # javarosa extension schema (also in log-record-standard/extensions/)
├── scripts/
│   ├── sample-classes.txt          # the 15-class representative selection
│   ├── run-repeated.sh             # N consecutive runs into runs/run-1..N (whole suite by default)
│   └── run-isolated.sh             # every class of a selection alone (not used: whole suite was run)
├── analysis/
│   ├── determinism.py              # cross-run determinism report
│   └── isolation.py                # isolated vs in-suite comparison (not used)
├── output/                         # ad-hoc runs and the Phase 3 / 5 checks (git-ignored)
└── runs/                           # warmup, run-1..5, slow-1..2, determinism-report*.json (git-ignored)
```

## Results of the reference runs

Five consecutive runs of the whole suite after one discarded warm-up, image
`sha256:533ffe4bba1e…`, JavaRosa commit `56a1a55fd` (`56a1a55-SNAPSHOT`), Docker Desktop on macOS,
`linux/aarch64`, Java 17.0.21, 17.3–18.5 s per run (details: [DETERMINISM.md §1](DETERMINISM.md#1-setup)).

| | Per run |
|---|---|
| Tests | 937: 927 passed, 10 skipped (`@Ignore`), 0 failed; 273 containers; same in all 5 runs |
| `app-logs.jsonl` | 69,330 records (68,994 `log`, 336 `stdout`; 62,186 from `XPathEqExpr`), 504 sessions, 38 code locations, 117 MB |
| `harness-logs.jsonl` | 9,559 records (4,265 lifecycle), 1,211 sessions, 16 MB |
| Validation | `validate.py`: `OK` for every run, with one expected `timestamp_order` warning (SCHEMA.md §11) |

Determinism highlights (details in [DETERMINISM.md](DETERMINISM.md)):

- Test outcomes, execution order, record counts and session sets were identical in every run.
- Event sequences: 98.61 % of application sessions and 99.92 % of harness sessions have the same
  template sequence in all runs; per-session `ext.location_id` sequences are identical in 100 % of
  both. The harness stream varies only in `ExternalizableTest` (serialised `new Date()`); the
  application stream's only structural difference is `ExtractSignedTest` (7 sessions, a randomly
  generated key printed in a form).
- Message text: only 5.16 % of application sessions are identical unmasked, because
  `XFormParser` / `Localizer` log elapsed milliseconds; after the standard masks (L4) 98.61 % are
  identical. Harness text is 99.92 % identical unmasked.
- `XPathEqExpr` messages contain identity hashes: identical in repeated runs, different with
  `--cpus=1`, where they also change the order of a few hash-based collections (6 sessions).
- Use `ext.location_id` rather than `statement_id` as the sequence key (38 locations against
  3,740 distinct `statement_id` values).

Reproduce with `scripts/run-repeated.sh` and `analysis/determinism.py`
([DETERMINISM.md §6](DETERMINISM.md#6-reproducing)).

## Requirements and limitations

- Docker with BuildKit; network access only to build the image (342 s from a clean state). Runs
  need no network.
- One test JVM, tests sequential, which the session model relies on; Gradle's own build output is
  in `raw/console.log`, not in the JSONL files.
- Volume: `LOG_LEVEL=DEBUG` gives 117 MB per whole-suite run, 90 % of it from `XPathEqExpr`;
  `LOG_LEVEL=INFO` is about 14 times smaller on the selection (USAGE.md §9).
- Known gaps ([SCHEMA.md §11](SCHEMA.md#11-known-gaps)): messages built by concatenation have no
  separate arguments; discovery-time output of `@Parameters` methods is at process scope; a failing
  `@BeforeClass` loses its tests' records; native JVM output is not captured.
- The whole suite was run, not only a selection. Experiment C (isolated classes) was not run, because
  it is for selections; the isolated comparison scripts exist but were not used. Runs inside
  `--network none` were checked on the selection only.
