# bchemxtract test-log extraction: usage

A self-contained Docker image that holds BChemXtract, its compiled tests and every dependency. When
the container starts it runs the test classes named in `TEST_CLASSES` (or the whole suite when the
variable is empty) and writes every log line produced during the run as JSON lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **BChemXtract application code** (the `bchemxtract` module: CDX / CDXML readers, converters, extractors, Markush handling) and the libraries it runs with (CDK's `System.err` warnings, Centres) |
| `harness-logs.jsonl` | Logs of **test classes**, **test tooling** (JUnit, Mockito, Surefire…) and the JDK alone, plus **test lifecycle events** (start, phase, finish, status, duration, failure) |
| `run.json` | Run manifest: selection, versions, settings, test JVM, counts, completeness, exit code |
| `raw/` | `console.log` (everything the container printed) and `surefire-reports/` |

The record format, the routing rules and the session model are described in
[SCHEMA.md](SCHEMA.md): the LogPath log-record standard 1.0.0
([log-record-standard/](../../log-record-standard)) with the `bchemxtract/1.0.0` extension.

Contents:
[1 Build](#1-build-the-image) ·
[2 Run](#2-run-tests) ·
[3 Variables](#3-environment-variables) ·
[4 Exit codes](#4-exit-codes) ·
[5 Validate](#5-validate-the-output) ·
[6 Reading the logs](#6-reading-the-logs) ·
[7 How it works](#7-how-it-works) ·
[8 Differences from upstream](#8-differences-from-upstreams-test-command) ·
[9 Troubleshooting](#9-troubleshooting)

## 1. Build the image

From the **repository root** (`BChemXtract-test-extraction/`):

```bash
docker build -f log-extraction/Dockerfile -t bchemxtract-test-logs --build-arg GIT_COMMIT=$(git rev-parse HEAD) .
```

`GIT_COMMIT` is optional and only ends up in `run.json`. The build needs network access: Maven
Central, and `raw.githubusercontent.com` for the abbreviation list that BChemXtract's own build
downloads (SCHEMA.md §10.5). A build from scratch (`--no-cache`) took 53 s on a 6-CPU Docker
Desktop VM with the base image already pulled, most of it downloading dependencies and compiling;
changes under `log-extraction/` rebuild from the cached layers (the compiled project is in an earlier
layer). The image is about 0.84 GB.

What the image contains (`maven:3.9.11-eclipse-temurin-25`, JDK 25 as BChemXtract's CI):

- the BChemXtract sources in `/workspace` with main and test classes compiled, every dependency in
  the local Maven repository (`/root/.m2`), so tests run with `mvn -o`; the pom's Surefire
  `argLine` changed from `@{jacocoArgLine}` to `${jacocoArgLine}` (SCHEMA.md §10.4)
- `/opt/logextract/`: `logextract.jar`, `log4j2-extract.xml`, `run-tests.sh` (the entrypoint),
  `log-record.schema.json`, `app-modules.txt` / `app-classpath.txt` (origin rules)

## 2. Run tests

Output goes to the directory mounted on `/output`; existing output files there are replaced.

Selected classes (comma- or space-separated simple or fully-qualified names):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="CDXReaderTest,ReactionIntegrationTest" bchemxtract-test-logs
```

One method, or a Surefire pattern:

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="CDXReaderTest#testReadCDX" bchemxtract-test-logs
```

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="*VisitorTest" bchemxtract-test-logs
```

The representative selection used to check the harness (17 classes, 237 tests, 32–65 seconds
and 0.6 GB per run at `DEBUG`, [scripts/sample-classes.txt](scripts/sample-classes.txt)):

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES="$(grep -v '^\s*#' log-extraction/scripts/sample-classes.txt | grep -v '^\s*$' | paste -sd, -)" bchemxtract-test-logs
```

Whole suite (empty `TEST_CLASSES`): every class `mvn verify` runs, 53 test classes with 477 tests
(including parameterised invocations; 3 are `@Disabled`). It has **not been run through the
harness**; upstream's own command runs it in 20 s in the same image, all tests passing.

```bash
docker run --rm -v "$PWD/out:/output" bchemxtract-test-logs
```

Estimated cost of one whole-suite run through the harness, from the reference run and from single
classes measured alone (Phase 5 of [PROCEDURE.md](../../PROCEDURE.md)):

| `LOG_LEVEL` | Application records | Output (JSON lines + `raw/`) | Duration |
|---|---|---|---|
| `DEBUG` (default) | 1.5–1.8 million | 3.0–3.7 GB (2.6–3.3 GB `app-logs.jsonl`) | 2.5–3.5 min |
| `INFO` | 35,000–45,000 | 70–100 MB | 0.5–1 min |

Almost all of the volume is the binary CDX reader's `DEBUG` trace, roughly 0.3–0.7 records per byte
of `.cdx` fixture read: `MarkushBugTest` alone writes 791,627 records (1.37 GB) in 59 s,
`PositionVariationInchiTest` 123,631 (225 MB), `ExtractionTest` 91,372 (161 MB); an ordinary unit
class such as `AtomConverterTest` writes 2 records in 4 s (container included). No test needs
network, a browser, an API key or a native tool beyond the JNA-InChI library in the image.

## 3. Environment variables

Standard variables (same names and meanings in every LogPath harness):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run: simple or fully-qualified class names, `Class#method`, Surefire patterns; comma- or space-separated. Empty = whole suite within `TEST_SCOPE`. A name that matches no class gives exit code 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all` or `unit`, both Surefire's default includes as in `mvn verify` (BChemXtract has only Surefire tests); `it` (`IT*`, `*IT`, `*ITCase`) selects nothing and ends with exit code 2. |
| `OUTPUT_DIR` | `/output` | Where the files are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json` (e.g. `run-3`). |
| `LOG_LEVEL` | `DEBUG` | Level of the `org.beilstein.chemxtract` loggers. Upstream logs at `ERROR` (no Log4j configuration; SCHEMA.md §10.2). |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | `-Xmx1g` | JVM options of the test JVM. |

bchemxtract-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | `ERROR` | Level of the root logger: third-party libraries and test classes. `ERROR` is upstream's (Log4j's default). |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All selected tests passed (aborted / skipped tests do not count as failures). | `true` |
| `1` | At least one test or test class failed. The logs are complete. | `true` |
| `2` | Bad variable, or no test ran (e.g. a `TEST_CLASSES` name matched nothing: see `run.json` `ext.unmatched_selection`). | `true` |
| `3` | Harness error (Maven / JVM failure, unreadable output, output dir not writable): output is incomplete. | `false` |

## 5. Validate the output

The LogPath standard ships a validator for the schema and every invariant (sequence numbers,
session tree, lifecycle bracketing, `statement_id`, `run.json` counts). From the `log-extraction-projects`
directory:

```bash
pip install jsonschema referencing
```

```bash
python3 log-record-standard/tools/validate.py BChemXtract-test-extraction/out --extension BChemXtract-test-extraction/log-extraction/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks. The extension is also registered as
`log-record-standard/extensions/bchemxtract.schema.json`, so `--extension` can be left out. The
only warning that can appear is `timestamp_order`, when the container's wall clock steps back
between two records (seen once, by 68 µs, in 22 runs; SCHEMA.md §11): order by `seq`. A run in which no test process started (exit 2 for a bad variable or an empty
selection) fails the `files` check (`no records`), and a crashed JVM (exit 3) fails the bracketing
checks, as expected. Validating a `DEBUG` run takes time: about 2.5 minutes for the
representative selection's 336,816 records.

## 6. Reading the logs

`seq` is shared by both files of the JVM, so the exact emission order is
`(process.started_at, seq)` after merging. Some `jq` recipes (run inside the output directory):

```bash
# Outcome of every test: session id, JUnit key, status, duration
jq -c 'select(.lifecycle.event=="test_finished") | {id:.session.id, key:.session.key, status:.lifecycle.status, ms:.lifecycle.duration_ms}' harness-logs.jsonl
```

```bash
# Application log lines per test session (count, session id)
jq -r 'select(.session.scope=="test") | .session.id' app-logs.jsonl | sort | uniq -c
```

```bash
# Event-key sequence of each test session, for sequence-based anomaly detection
jq -r 'select(.session.scope=="test") | [.session.key, .seq, .ext.location_id, .level, .message] | @tsv' app-logs.jsonl
```

```bash
# Application logs of the tests that failed
jq -r 'select(.lifecycle.event=="test_finished" and .lifecycle.status=="FAILED") | .session.id' harness-logs.jsonl > failed.txt
jq -c --rawfile ids failed.txt 'select(.session.id as $s | $ids | contains($s))' app-logs.jsonl
```

```bash
# Both files merged in emission order (loads everything into memory: use on small runs)
jq -s -c 'sort_by(.process.started_at, .seq) | .[]' app-logs.jsonl harness-logs.jsonl > merged.jsonl
```

In Python (pandas), labelling every application line with its test's outcome and building one
sequence per test:

```python
import pandas as pd
app = pd.read_json("app-logs.jsonl", lines=True)
har = pd.read_json("harness-logs.jsonl", lines=True)
sid = lambda df: df["session"].str["id"]
done = har[har["lifecycle"].str["event"] == "test_finished"]
outcome = pd.DataFrame({"session_id": sid(done), "status": done["lifecycle"].str["status"]})
app["session_id"] = sid(app)
app["started"] = app["process"].str["started_at"]
labelled = app.merge(outcome, on="session_id", how="left")   # status is NaN for class / process-scope lines
sessions = (labelled.sort_values(["started", "seq"])
            .groupby("session_id")["ext"].apply(lambda e: [x["location_id"] for x in e]))
```

At `DEBUG` a run of the selection is 544 MB of application records; read it in chunks
(`pd.read_json(..., lines=True, chunksize=50_000)`) or at `LOG_LEVEL=INFO`.

Grouping choices:

| Group by | Gives |
|---|---|
| `session.id` | One batch per test execution (with its `@BeforeEach` / `@AfterEach`), one per test class (class set-up, between tests), one for the JVM (start-up and shutdown) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `process.id` | The whole run (one JVM) |
| `session.key` | The same test across runs |
| `session.id` + `session.attribution == "test_thread"` | Only what the test's own thread emitted. Careful: drops `CipLabelCageTest`, whose bodies run on a timeout thread (SCHEMA.md §11) |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for concatenated messages contains data (68 locations vs 5,052
statement ids in the reference run, SCHEMA.md §8).

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ mvn -o surefire:test [-Dtest=<selection>]
               │      -Dmaven.test.additionalClasspath=logextract.jar
               │      -DjacocoArgLine="-Xmx1g -Dlog4j2.configurationFile=log4j2-extract.xml
               │                       -Djunit.jupiter.extensions.autodetection.enabled=true"
               │
               │   one test JVM (SLF4J 2 → log4j-slf4j2-impl → Log4j 2.26); inside it:
               │     LogExtractListener   (JUnit Platform listener)  → lifecycle records, current session
               │     PhaseExtension       (Jupiter extension)        → phase_started records
               │     Log4j2JsonlAppender  (Log4j 2 plugin)           → log records
               │     ConsoleCapture       (tees System.out / err)    → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source
               │                   → app-logs.jsonl or harness-logs.jsonl (appended, flushed per line)
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `surefire:test`, so nothing is compiled or downloaded.
- The image build ends with a warm-up run (online; `LoggingBindingTest`, `CDXReaderTest`,
  `SubstanceXtractorTest`, `ExtractionTest`) so that Surefire's JUnit Platform provider is in the
  image; its output is deleted.
- Source layout: [extractor/](extractor) (Java, 10 classes, adapted from the signservice harness
  with the Log4j 2 appender of the atlasmap harness), [docker/](docker) (`run-tests.sh`,
  `log4j2-extract.xml`), [schema/](schema), [scripts/](scripts) (`sample-classes.txt`,
  `run-repeated.sh`, `run-isolated.sh`), [analysis/](analysis) (`determinism.py`, `isolation.py`),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

**Checked on…** the representative selection (17 classes, 237 tests) with image
`sha256:7b467324483197f9…` (BChemXtract commit `eab10875`, 2026-12-02), JDK 25.0.1 (Temurin) on
Docker Desktop (6 CPUs, aarch64). Every run below used that image; they are kept in
`output/sample/`, `output/sample-2/`, `output/probe/`, `output/probe-root/`, `output/checks/<check>/`, `output/upstream-suite/`
and `output/cost/<class>/`:

| # | Check | Result |
|---|---|---|
| V1 | Image builds from a clean state (`--no-cache`); warm-up (4 classes, 9 tests) passes | Pass: 53 s. The final image differs only in the console pattern of `log4j2-extract.xml` and was rebuilt from the cached layers |
| V2 | Reference run into `output/sample/` | Pass: exit 0, 234 tests passed, 3 skipped (`@Disabled`), 335,811 application and 1,005 harness records (544 MB + 2 MB, `raw/` 76 MB), `complete: true`, 40 s |
| V3 | Validator on every run with tests | `OK` on all 19 runs with tests; one `timestamp_order` warning in the V11 offline run (wall clock stepped back 68 µs between two events on one thread, SCHEMA.md §11), none elsewhere. The 3 runs without a complete test process (V9 bad scope, V9 `it`, V11 crash) fail as expected (`no records`; crash: no `plan_finished`) and are not kept |
| V4 | Second run (`output/sample-2/`), `analysis/determinism.py` (report `output/v4-determinism.json`) | Pass: same 237 outcomes in the same order; same record counts, template multisets and sequences, `statement_id` and `location_id` sequences in all 156 application and 259 harness sessions. Messages identical in 153 of 156 application sessions (98.08%) and in all after masking numbers (L4): `AbbreviationLayout` logs `Laid out {} expanded abbreviation atom(s).` with a hash-order dependent count in 3 `MarkushHandlerTest` sessions (SCHEMA.md §11) |
| V5 | Routing (`stream` × `origin`) | Pass: app = `app` 335,315 + `app_library` 496 (CDK `StdErrLogger` 490, Centres 6, all `stderr`); harness = 984 lifecycle + 16 `test` (`MarkushTest`'s `IO.println`, `platform_caller`) + 4 `platform` (JVM agent warning) + 1 `test_library` (Mockito); no test class in `app-logs.jsonl`; no `unknown` / `unresolved` |
| V6 | Capture completeness | Pass: all 335,315 Log4j lines of `raw/console.log` and all CDK / Centres `stderr` lines found in the JSONL files. Not captured: HotSpot's native `Sharing is only supported…` and the JDK's JNA `restricted method` warning (SCHEMA.md §11), plus Maven's own JVM warnings (not test output). One backend (SLF4J → Log4j 2); CDK's own logger writes to `System.err` and is captured as console records; no JUL output |
| V7 | Throw-away probe classes (every hook, failing test, failing `@BeforeEach`, failing `@BeforeAll`, `@Disabled`, assumption, `@ParameterizedTest`, `@Nested`, a second thread calling `CDXReader`), compiled only inside a container; once at the default root level and once with `LOGEXTRACT_ROOT_LEVEL=DEBUG` (the probes log through the root logger) | Pass: every record in the expected scope / phase / attribution (application records of `@BeforeAll` at container scope, second-thread records `concurrent` in `test_body`), lifecycle sequences as standard §7, exit 1 (2 failed tests, 1 failed class, 1 aborted, 1 skipped), validator `OK` |
| V8 | Outcomes vs Surefire's reports and upstream | Pass: 237 tests / 3 skipped / 0 failures in `raw/surefire-reports`, the same as upstream's own `mvn -o surefire:test` of the selection in the same image (6 s). Upstream's command on the whole suite: 53 classes, 477 tests, 3 skipped, all others passed, 20 s (`output/upstream-suite/`) |
| V9 | Interface | Pass: `CDXReaderTest#testReadCDX` exit 0 (1 test, 30,444 application records); `CDPoint2DTest,NoSuchTest` exit 2 with `unmatched_selection: ["NoSuchTest"]`; `TEST_SCOPE=bogus` exit 2; `TEST_SCOPE=it` exit 2 (no `*IT` classes) |
| V10 | Variables | Pass: `CDXMLReaderTest` gives 7,374 application records at `DEBUG` and `TRACE`, 362 at `INFO`; `CAPTURE_CONSOLE=false` gives no stdout / stderr records (`SmilesAbbreviationsTest,CipLabelCageTest`: 55,531 vs 55,537 records); `MAX_STACK_DEPTH=3` gives `frames_omitted` 79 (failing probe); `RUN_ID` / `RUN_LABEL` on every record / in `run.json`; a second run into the same directory replaced every file |
| V11 | Offline; crash | Offline (`--network none`): exit 0, identical counts to V2. `RUNTIME_OPTS=-Xmx8m` (`IntegrationTest`): exit 3, `complete: false` |
| V12 | Repository untouched | Pass: `git status --porcelain` lists only `log-extraction/` |
| V13 | Extension registered | Pass: validator without `--extension` finds `log-record-standard/extensions/bchemxtract.schema.json`, `OK` |

The whole suite was **not** run through the harness (cost estimate in §2).

## 8. Differences from upstream's test command

Upstream CI runs `mvn -B -ntp verify` with JDK 25. SCHEMA.md §10 explains each difference.

| Upstream (`mvn verify`) | Harness |
|---|---|
| Compile, test, package, JaCoCo, Spotless in one build | Compiled at image build; a run executes `mvn -o surefire:test` only; no JaCoCo agent |
| Log4j 2 with no configuration file: root at `ERROR`, console only | Same backend; `log4j2-extract.xml` with upstream's console layout, plus the JSONL appender |
| `org.beilstein.chemxtract` at `ERROR` | `LOG_LEVEL`, default `DEBUG`; root stays `ERROR` |
| `abbreviations.smi` downloaded on every build | Downloaded once, at image build |
| `<argLine>@{jacocoArgLine} …` | `<argLine>${jacocoArgLine} …` in the image, carrying the harness JVM options |
| One JVM, sequential | Same |
| Surefire default includes | Same with empty `TEST_CLASSES`; `-Dtest=<TEST_CLASSES>` otherwise |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class that ran. Check the spelling; simple names match a class's simple name. |
| Exit 3, `maven_exit_code` ≠ 0 in `run.json` `ext.phases` | The test JVM crashed or Maven failed; see `raw/console.log` and `raw/surefire-reports/*.dumpstream`. Raise memory with `RUNTIME_OPTS=-Xmx2g` (and the Docker memory limit). |
| Exit 3 right after a harness change | Maven runs offline (`MAVEN_OFFLINE=true`); a new plugin or dependency must be downloaded at image build time (warm-up run). |
| Output of several GB, slow runs | `LOG_LEVEL=DEBUG` records the binary CDX reader's per-tag trace. Use `LOG_LEVEL=INFO`, or leave `MarkushBugTest` out of the selection. |
| No application records for `CipLabelCageTest` after filtering on `test_thread` | Its bodies run on `junit-timeout-thread-N`; their records are `concurrent` (SCHEMA.md §11). |
| Application logs differ between images built on different days | The abbreviation list is downloaded at image build (SCHEMA.md §10.5); compare runs of the same image digest. |
| `OpenJDK 64-Bit Server VM warning: Sharing is only supported…` in `raw/console.log` but not in the JSONL files | Native JVM output, as upstream (SCHEMA.md §11). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
