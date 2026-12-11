# Log-extraction harness procedure

How to build, check and document a test-log extraction harness for a new project. Every project
in this repository gets the same harness: a Docker image that runs the project's tests and writes the
logs produced during the run as JSON lines, following the
[log-record standard](log-record-standard/README.md) (base 1.0.0).

This page replaces the two prompts used so far. It says what has to be built, in which order, how
to check each part, and what the documents must contain. It was written from the six existing
harnesses (pf4j, microcks, ai-git-bot, atlasmap, dependency-check, openapi-generator). Where they
differ, it follows the newest ones (openapi-generator, dependency-check).

Contents:
[How to use this page](#how-to-use-this-page) ·
[Conventions](#conventions) ·
[Phase 0 Survey](#phase-0-survey-the-project) ·
[Phase 1 Schema](#phase-1-define-the-schema-first) ·
[Phase 2 Implementation](#phase-2-implement-the-harness) ·
[Phase 3 Verification](#phase-3-verify-the-harness) ·
[Phase 4 SCHEMA.md and USAGE.md](#phase-4-write-schemamd-and-usagemd) ·
[Phase 5 Cost gate](#phase-5-cost-gate-full-suite-or-selection) ·
[Phase 6 Determinism](#phase-6-determinism-study) ·
[Phase 7 README.md](#phase-7-write-readmemd) ·
[Definition of done](#definition-of-done) ·
[Lessons from earlier projects](#lessons-from-earlier-projects)

## How to use this page

Every project lives in `projects/<project-id>/` of this repository. The project's own sources are
never committed or changed: they are a pinned upstream commit, checked out into `work/<project-id>/src`
(git-ignored) and passed to the Docker build as a second build context. To start a project:

1. Pick the commit to pin, normally the head of the upstream default branch on the day you start,
   and write `projects/<project-id>/upstream.env`:

   ```bash
   UPSTREAM_URL=https://github.com/<owner>/<repo>.git
   UPSTREAM_COMMIT=<full 40-character commit hash>
   ```

2. Check it out: `tools/fetch-upstream.sh <project-id>`. Phase 0 reads the sources in
   `work/<project-id>/src`.
3. Start Claude Code in the repository root (`log-extraction-projects/`).

The work happens in two sessions, with your decision in between.

**Prompt 1: harness, verification, schema and usage docs (phases 0–5).**

```
Build the test-log extraction harness for <project-id> (projects/<project-id>/) by following
PROCEDURE.md, phases 0 to 5. Stop at the cost gate and report the estimate for the whole suite.
```

**Prompt 2: determinism study and README (phases 6–7).** Pick one, based on the cost estimate:

```
Continue with PROCEDURE.md phases 6 and 7 for <project-id> on the whole suite.
```

```
Continue with PROCEDURE.md phases 6 and 7 for <project-id> on the representative selection.
```

Requirements every harness meets, carried over from the original prompt:

| Requirement | Where it is handled |
|---|---|
| A Docker image with the application and all its dependencies | Phase 2.1 |
| The container runs the test classes in an environment variable (`TEST_CLASSES`), or the whole suite when it is empty | Phase 2.2 |
| Logs split into `app-logs.jsonl` (application log statements) and `harness-logs.jsonl` (test classes and harness) | Phase 1.2, 2.3 |
| JSON schema defined **before** implementing, with metadata to group logs into sessions and to correlate application logs with test executions | Phase 1 |
| The schema and the usage documented in two separate Markdown files | Phase 4 (`SCHEMA.md`, `USAGE.md`) |
| The whole suite is not run if it is large or slow | Phases 3 and 5 |
| 5 repeated runs, a determinism study in `DETERMINISM.md`, a `README.md` | Phases 6 and 7 |

## Conventions

These keep the projects comparable. Earlier harnesses drift from some of them (see the end of
this page); new ones follow them exactly.

| Item | Convention |
|---|---|
| Harness folder | `projects/<project-id>/`. Nothing outside it is modified, except the copy of the extension schema in `log-record-standard/extensions/` (Phase 3, check V12) |
| Upstream | `projects/<project-id>/upstream.env` (`UPSTREAM_URL`, `UPSTREAM_COMMIT`); checked out by `tools/fetch-upstream.sh` into `work/<project-id>/src`, never edited. Build adjustments happen inside the image only |
| Project id | lower-case letters, digits and `-`: `dependency-check`, `openapi-generator`. The same in `project`, the extension name and the image name |
| Image name | `<project-id>-test-logs` |
| Extension | `schema_extension = "<project-id>/1.0.0"`; schema in `projects/<project-id>/schema/log-record.schema.json`, copied to `log-record-standard/extensions/<project-id>.schema.json` |
| Capture code | `extractor/` (Java package `logextract`, harness name `logextract`) |
| Container files | `docker/` (`run-tests.sh` entrypoint, logging configuration) |
| Representative selection | `scripts/sample-classes.txt`: one fully-qualified class per line, `#` comments, one comment line per group saying what kind of test the group covers |
| Repeated runs | `tools/run-repeated.sh <project-id> [-n RUNS] [--prefix NAME] [--start N] [--out-dir DIR] [run.sh arguments]`, shared by all projects; it runs the whole series in one container (`tools/run.sh --batch`; `--container-per-run` for a fresh container per run) and takes the selection, image and Docker arguments from `run.env`. There is no per-project run script |
| Run specification | `run.env`, read by `tools/run.sh` (format in its header): `RUN_CLASSES_FILE` = the selection Phase 6 runs on (empty for the whole suite), `RUN_ENV`, `RUN_DOCKER_ARGS`, `RUN_VALIDATE`. Written in Phase 5, after the cost gate |
| Analysis | `analysis/determinism.py`; `isolation.py` when Phase 6 runs on a selection |
| Run output | `data/<project-id>/output/sample/` (reference run), `data/<project-id>/runs/run-1` … `runs/run-5`, `runs/slow-1..2`, `runs/isolated/<SimpleClassName>`, `runs/determinism-report*.json`. `data/` is git-ignored and outside the Docker build context |
| Documents | `SCHEMA.md`, `USAGE.md`, `DETERMINISM.md`, `README.md`. `SCHEMA.md` contains the four parts the standard requires of an extension ([standard: writing an extension](log-record-standard/docs/harness-interface.md#writing-an-extension), Phase 4); no separate `EXTENSION.md` |

Paths in this table without a leading folder are relative to `projects/<project-id>/`. Start from
the newest existing harness with the same stack and adapt it; do not write the capture code from
scratch:

| Stack of the new project | Start from |
|---|---|
| Maven, JUnit 5, Logback, one or few modules | `projects/dependency-check`, `projects/openapi-generator` |
| TestNG (alone or with JUnit) | `projects/openapi-generator` (`TestNgPhaseListener`) |
| Log4j 2, or several logging backends | `projects/atlasmap` (`Log4j2JsonlAppender` + `LogbackJsonlAppender`) |
| Spring Boot application contexts, background threads | `projects/ai-git-bot` |
| Integration tests in separate forks, Testcontainers / Docker-in-Docker | `projects/microcks` |
| Determinism and isolation analysis | `projects/openapi-generator/analysis/` (newest `determinism.py`, plus `isolation.py`) |

## Phase 0: Survey the project

Read the upstream sources in `work/<project-id>/src` before writing anything. Record what you find: it becomes `SCHEMA.md` §10 *Decisions* and
§11 *Known gaps*.

| Question | Where to look |
|---|---|
| Build tool, modules, which modules have tests | `pom.xml` / `build.gradle`, module list |
| Runtime version | The CI configuration (`.github/workflows`, `Jenkinsfile`): use the newest version the project's main CI tests on |
| Test frameworks and engines | JUnit 4 / 5, TestNG, Spock; vintage or testng engines on the JUnit Platform |
| Logging API and backend(s) | SLF4J, Log4j 2, JUL, commons-logging, `System.Logger`; which binding is on the test classpath; duplicate bindings |
| Test logging configuration | `src/test/resources/logback-test.xml`, `log4j2-test.xml`… |
| Surefire / Failsafe settings | `forkCount`, `reuseForks`, `parallel`, `rerunFailingTestsCount`, `argLine` (JaCoCo `@{argLine}`), includes / excludes, groups |
| Build extensions that change test execution | `.mvn/extensions.xml` (Develocity build cache), Gradle build cache |
| Size of the suite | Number of test classes and `@Test` methods per module; parameterised tests and data providers |
| External needs of tests | Network, Docker / Testcontainers, databases, browsers, native tools (`dotnet`, `go`), API keys, live data |
| Concurrency | Thread pools, async code, embedded servers, schedulers, `finalize()`; anything logging off the test thread |
| Timing-dependent logging | Rate-limited or de-duplicated loggers (`OnceLogger`), timeouts, retries |

Output of the phase: the project id, the modules in scope, the runtime version, the list of build
adjustments the image will need, and the test kinds that exist (needed for the selection in
Phase 3).

## Phase 1: Define the schema first

The base record, file names, routing, sessions and lifecycle events are fixed by the standard.
Before writing capture code, decide and write down what is project-specific:

1. **Extension schema.** Copy
   [log-record-standard/schema/extension.template.schema.json](log-record-standard/schema/extension.template.schema.json)
   to `projects/<project-id>/schema/log-record.schema.json`, replace `PROJECT`, and define `ext` ([standard: writing an extension](log-record-standard/docs/harness-interface.md#writing-an-extension):
   `additionalProperties: false`, every key required, `null` / `{}` / `[]` when not
   applicable). Reuse the names other projects already use when the meaning is the same:

   | `ext` field | Meaning | Used by |
   |---|---|---|
   | `elapsed_ms` | Milliseconds since process start | most projects |
   | `markers` | SLF4J markers, e.g. `ONCE` | microcks, ai-git-bot, atlasmap, dependency-check, openapi-generator |
   | `key_values` | SLF4J 2 key-value pairs | microcks, ai-git-bot |
   | `trace` | `{trace_id, span_id}` from tracing context | microcks, ai-git-bot |
   | `location_id` | Hash of the code location only (no template): a stable event key when messages are built by concatenation | atlasmap, dependency-check, openapi-generator |
   | `logging_backend` | Which backend produced a log record, when there are several | atlasmap |

   Add a field only for data the project really has. Narrow base enums where useful (allowed
   `process.module` values).
2. **Origin rules.** Which code is `app` (the production modules), and how runtime libraries
   (`app_library` → `app-logs.jsonl`) are told apart from test-only libraries (`test_library` →
   `harness-logs.jsonl`). Derive this from the build tool's classpaths at image build time
   (`mvn dependency:build-classpath -DincludeScope=compile|runtime|test`), never from package or
   logger names.
3. **Process model.** How many test processes a run has (one JVM, one per module, one per `*IT`
   class) and what `process.module` holds. Keep the project's own fork strategy (lesson L10).
4. **Session mapping.** How the project's test framework maps onto the standard's sessions:
   containers (classes, nested classes, parameterised templates, data-provider methods), tests
   (methods, invocations, rows), and where each set-up / tear-down hook falls (`before_all`,
   `before_each`, `test_body`, `after_each`, `after_all`).

Write these four decisions as the first draft of `SCHEMA.md` §5, §6, §8 before Phase 2.

## Phase 2: Implement the harness

### 2.1 Docker image (`Dockerfile`)

Built with `tools/build.sh <project-id>` (from any folder). It fetches the pinned commit when
needed and runs `docker build` with the harness folder `projects/<project-id>/` as the build context,
the upstream checkout as a second named context `upstream`, and `GIT_COMMIT` set to the pinned
commit. In the Dockerfile, harness files are copied from the main context (`COPY extractor/ …`) and
upstream files with `COPY --from=upstream …`.

- **Multi-stage:** (1) build the extractor jar; (2) copy the upstream sources with
  `COPY --from=upstream . .` (add `--exclude=` for large trees the tests do not read), so
  harness changes do not rebuild the slow layers, and
  compile main and test classes with all dependencies in the local repository; (3) add the
  extractor, `run-tests.sh`, logging configuration and extension schema.
- **Classpath split** recorded at build time into `/opt/logextract/` (`app-modules.txt`,
  `app-classpath.txt`, `test-classpath.txt`) for the origin classifier.
- **Build adjustments** (no re-runs, no build cache, harness `argLine`…) are made inside the image
  only, each with a `grep -q` guard so the build **fails** if the upstream line it edits has
  changed. Comment each one with its reason.
- **Warm-up run** at the end of the build, online: a few small classes covering every engine, run
  through `run-tests.sh`; the build fails unless it exits 0 and writes non-empty
  `app-logs.jsonl` and `run.json`. It downloads what Surefire resolves at run time, so containers
  run offline. Remove its output and any files the tests left behind.
- `ARG GIT_COMMIT` → `ENV GIT_COMMIT` (into `run.json`), `VOLUME ["/output"]`,
  `ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]`.
- `Dockerfile.dockerignore`: only the harness's own build outputs (`extractor/target`) and anything a
  script may write inside the folder. The upstream checkout is already clean (no `.git`, no build
  outputs).

### 2.2 Entrypoint (`docker/run-tests.sh`)

- Accepts every standard variable with its standard meaning and default ([standard: environment variables](log-record-standard/docs/harness-interface.md#environment-variables)):
  `TEST_CLASSES`, `TEST_SCOPE`, `OUTPUT_DIR`, `RUN_ID`, `RUN_LABEL`, `LOG_LEVEL`, `CAPTURE_CONSOLE`,
  `MAX_STACK_DEPTH`, `RUNTIME_OPTS`. Project-specific variables never reuse a standard name.
- Validates the variables (bad value → exit 2).
- `TEST_CLASSES` accepts simple and fully-qualified names, `Class#method`, comma- or
  space-separated (Surefire patterns where the build tool supports them). **Empty → the whole
  suite within `TEST_SCOPE`, with exactly the upstream selection** (no `-Dtest` at all for Maven).
- A requested name that matches nothing → exit 2, listed in `run.json` `ext.unmatched_selection`.
- Runs the tests offline without recompiling (`mvn -o surefire:test`), with the extractor added to
  the test classpath and the harness logging configuration.
- Tees the console to `raw/console.log`, copies Surefire reports to `raw/surefire-reports/`.
- Writes `run.json` **last** and returns the standard exit code: 0 all passed, 1 a test or
  container failed, 2 bad selection / no tests, 3 harness error (`complete: false`). Never pass the
  build tool's exit code through.
- Replaces existing output files; hands them to the owner of the mounted directory.

### 2.3 Extractor (`extractor/`)

Same components as the existing harnesses:

| Component | Job |
|---|---|
| `LogExtractListener` (JUnit Platform `TestExecutionListener`) | Lifecycle records, current session, `plan_finished` counts |
| `PhaseExtension` (Jupiter extension, auto-detected) / `TestNgPhaseListener` | `phase_started` records for `test_body` and `after_each` |
| Appender per logging backend (`JsonlAppender`, `Log4j2JsonlAppender`…) | Log records with template, arguments, MDC, exception |
| `ConsoleCapture` | `stdout` / `stderr` lines as records (`level` and `logger` null) |
| `OriginClassifier` | `origin` from the caller's code source, walking past platform frames |
| `Recorder` / `SessionTracker` | One `seq` counter per process for both files, session attribution, one line written and flushed per record |
| `StackTraces` | Native stack-trace rendering, `MAX_STACK_DEPTH`, `frames_omitted` |
| `RunManifest` | Reads both files and writes `run.json` |

## Phase 3: Verify the harness

Verify on the **representative selection**, never on the whole suite at this point (it is
estimated in Phase 5). Check V2 needs the selection.

**Building the selection (`scripts/sample-classes.txt`).** Pick classes so that every kind of test
the project has appears at least once, with a comment line naming the kind:

- every module with tests and every test engine;
- plain unit tests (a baseline with no set-up);
- class- and method-level set-up / tear-down; parameterised tests or data providers; nested
  classes; disabled tests; tests aborted by assumptions;
- tests that start threads, executors, child processes, embedded or stub servers, application
  contexts (Spring), containers (Testcontainers), where they exist;
- the classes that log the most (the main source of application records);
- tests that use timing-dependent logging, if Phase 0 found any.

Aim for about 2 minutes per container run or less. State the selection's size (classes, tests) in
every document.

Run each check, record the result, and put the results in `USAGE.md` §7 (*Checked on…* paragraph).
A check that cannot be run is reported as not run, with the reason.

| # | Check | Pass when |
|---|---|---|
| V1 | Image builds from a clean state; warm-up passes | Build exits 0 |
| V2 | The selection runs (reference run into `data/<project-id>/output/sample/`) | Exit 0, or 1 with every failure explained (V8); `run.json` `complete: true`; both files non-empty |
| V3 | Standard validator on every run produced in this phase, from `log-extraction-projects/` (needs `pip install jsonschema referencing`): `python3 log-record-standard/tools/validate.py <out> --extension projects/<project-id>/schema/log-record.schema.json` | Prints `OK`. The only accepted warning is `timestamp_order`, and its cause is explained in `SCHEMA.md` §11 |
| V4 | Second run of the selection, compared with the first (`analysis/determinism.py` on the two runs) | Same test count and outcomes; record counts equal or the difference explained; event-key sequences identical in nearly every test session |
| V5 | Routing: distribution of `stream` × `origin.category` × `origin.resolution` (below) | No test-class caller in `app-logs.jsonl`; the top loggers of `app-logs.jsonl` are production code or runtime libraries; `unknown` / `unresolved` absent or explained |
| V6 | Capture completeness: sample about 20 lines of `raw/console.log` printed by application code and find each one in the JSONL files; check that every logging backend and bridge reached by the selection produced records | Every sampled line found; no backend silently bypassed |
| V7 | Session and phase placement, with throw-away probe test classes that are **not** left in the repository: a class with every set-up / tear-down hook logging once, a failing test, a failing `@BeforeEach`, a failing `@BeforeAll`, a disabled test, an assumption failure, a parameterised test, a nested class, a test whose code logs from a second thread | Each record in the expected `session.scope` / `phase` / `attribution`; lifecycle sequence as in standard §7; exit 1 for the failing probes; validator `OK` |
| V8 | Outcomes unchanged by the harness | Test counts match Surefire's own reports in `raw/surefire-reports/`; every failed or aborted test is shown to fail the same way without the extractor (plain upstream command in the same image) or is explained (missing tool, needs network) |
| V9 | Interface: `TEST_CLASSES=OneClass#oneMethod` → exit 0; an unknown class → exit 2 with `ext.unmatched_selection`; invalid `TEST_SCOPE` → exit 2; `TEST_SCOPE=it` (and `unit`) → the expected classes, or exit 2 if none exist | As stated |
| V10 | Variables: `LOG_LEVEL=INFO` gives fewer records; `CAPTURE_CONSOLE=false` gives no `stdout` / `stderr` records; `MAX_STACK_DEPTH=3` gives `frames_omitted > 0`; `RUN_ID` / `RUN_LABEL` appear in records / `run.json`; a second run into the same directory replaces the files | As stated |
| V11 | Offline and error paths: the selection with `docker run --network none`; a crashing test JVM (e.g. `RUNTIME_OPTS=-Xmx8m`) | Offline run exits 0 (or the tests that need network are listed); crash gives exit 3 and `complete: false` |
| V12 | Nothing changed outside the harness: `git status --porcelain` lists nothing outside `projects/<project-id>/` and `log-record-standard/extensions/<project-id>.schema.json`; no build step writes to `work/<project-id>/src` | Empty |
| V13 | Extension registered: schema copied to `log-record-standard/extensions/<project-id>.schema.json`; the validator without `--extension` finds it | Validator `OK` |

V5 in practice (inside the output directory):

```bash
jq -r '[.stream, .origin.category, .origin.resolution] | @tsv' app-logs.jsonl harness-logs.jsonl | sort | uniq -c | sort -rn
```

```bash
jq -r '.logger // "<console>"' app-logs.jsonl | sort | uniq -c | sort -rn | head -20
```

```bash
jq -r 'select(.caller.class != null) | .caller.class' app-logs.jsonl | sort -u | grep -E '(Test|Tests|TestCase|IT)(\$.*)?$'
```

The last command must print nothing.

Fix and re-run until every check passes. Then copy the final extension schema to
`log-record-standard/extensions/` again if it changed.

## Phase 4: Write SCHEMA.md and USAGE.md

Two separate documents, in the section order of the existing projects so readers find the same
thing in the same place. Every number in them comes from a real run (the reference run in
`data/<project-id>/output/sample/` or the V-checks), and every command in them was executed.

**`SCHEMA.md`: the record.**

1. Design goals
2. Files (`app-logs.jsonl`, `harness-logs.jsonl`, `run.json`, `raw/`)
3. Example: a real application record and a real lifecycle record from the reference run
4. Fields: Identity and order · Classification · Content · Code location · Correlation (standard
   fields, with what they hold in this project)
5. Which file a record goes to: **origin rules** of Phase 1.2 (production modules, how runtime and
   test-only libraries are told apart, with examples of each)
6. Sessions: grouping and correlation: the **process model**, the session mapping of Phase 1.4,
   how to join application logs with test outcomes (`session.id`, `session.class_session_id`)
7. Lifecycle events
8. Extension fields: every `ext` field and its purpose
9. `run.json`, including its `ext`
10. Decisions: every way the run differs from upstream's own test command, and why
11. **Known gaps**: what the harness cannot capture or attribute exactly; whether the whole suite
    was run

**`USAGE.md`: building, running, reading.**

1. Build the image (command, time, size, what the image contains, network needs)
2. Run tests (selection, `Class#method`, the representative selection, the whole suite with its
   size and whether it was run)
3. Environment variables (standard table, then project-specific table)
4. Exit codes
5. Validate the output (`pip install jsonschema referencing`, validator command, expected warnings)
6. Reading the logs: the five `jq` recipes (outcome of every test; application lines per test
   session; event-key sequence of each test session; application logs of failed tests; both files
   merged in emission order), the pandas example joining outcomes, the *group by* table
7. How it works (diagram of entrypoint, test JVM(s) and extractor components; the *Checked on…*
   paragraph with the Phase 3 results)
8. Differences from upstream's test command (table)
9. Troubleshooting (symptom → cause / fix)

## Phase 5: Cost gate (full suite or selection)

Estimate one whole-suite run **without running it**, then stop and report.

1. Count the whole suite: test classes, `@Test` methods, parameterised rows / data-provider rows
   where they can be counted, per module.
2. From the reference run, take time per test and records / MB per test. The selection is biased
   towards heavy classes, so also time one ordinary class alone, and give a range rather than one
   number.
3. Extrapolate: duration and output size of one whole-suite run at `LOG_LEVEL=DEBUG` (and at
   `INFO` if much smaller), and of the Phase 6 series (5 runs).
4. List tests the whole suite would include that cannot run reproducibly (live network data, API
   keys, missing browsers or tools) and the `TEST_SCOPE` or exclusion that leaves them out.

**Default rule:** the whole suite is affordable when one run is estimated at **5 minutes or less
and 1 GB of output or less** (Phase 6 then takes about 30 minutes and 6 GB), and it needs no live
external data. Otherwise Phase 6 uses the representative selection. Report the estimate and a
recommendation; you decide.

For reference, the projects so far:

| Project | Phase 6 ran on | Per run |
|---|---|---|
| dependency-check | whole unit suite (`TEST_SCOPE=unit`; ITs need live NVD data) | 28–89 s |
| atlasmap | whole suite (1,646 tests, 27 JVMs) | 94–110 s |
| microcks | whole suite (744 tests, 14 JVMs) | 3–4 min |
| ai-git-bot | 68-class selection (suite: ~350 classes, ~3,100 test methods) | 66–72 s |
| openapi-generator | 26-class selection (suite: ~300 classes, estimated 10–25 min and several GB) | 22–32 s |

## Phase 6: Determinism study

Question: does running the same tests again produce the same logs, and where it does not, why?

### 6.1 Runs

- One image, built once; record its digest (`docker image inspect --format '{{.Id}}'`) and commit.
- **5 runs back to back** in one container (each run is a fresh test JVM; add `--container-per-run`
  for a fresh container each), default variables,
  into `runs/run-1` … `runs/run-5`. Commands are run from the repository root.

  Whole suite (add `TEST_SCOPE=unit` or similar if Phase 5 excluded something):

  ```bash
  tools/run-repeated.sh <project-id> --suite
  ```

  Representative selection:

  ```bash
  tools/run-repeated.sh <project-id> --classes-file projects/<project-id>/scripts/sample-classes.txt
  ```

- Run the validator on every run: it must print `OK`, and `run.json` must say `complete: true`.
  Record each run's exit code and counts (the script prints them). If a series is interrupted,
  resume it with `--start N` and say so in the document.

When Phase 6 uses the selection, also run experiments B and C:

| Experiment | Shows |
|---|---|
| B. Slowed down: 2 runs with `--cpus=1` | Whether timing changes the logs (timeouts, rate-limited loggers, thread interleaving) |
| C. Isolated: every class of the selection alone in its own container, compared with the same tests in run 1 | Whether a test's logs depend on the classes that ran before it in the same JVM (static caches, one-time warnings). This is what changes when a test runs inside the whole suite |

```bash
tools/run-repeated.sh <project-id> -n 2 --prefix slow --classes-file projects/<project-id>/scripts/sample-classes.txt -- --cpus=1
```

```bash
for c in $(grep -v '^\s*#' projects/<project-id>/scripts/sample-classes.txt); do
  tools/run.sh <project-id> --out data/<project-id>/runs/isolated/${c##*.} TEST_CLASSES=$c RUN_LABEL=isolated-${c##*.}
done
```

Experiment B is also worth running on the whole suite when Phase 0 found timing-dependent logging.

### 6.2 Analysis

```bash
python3 projects/<project-id>/analysis/determinism.py data/<project-id>/runs/run-{1,2,3,4,5} --json data/<project-id>/runs/determinism-report.json
```

With experiments B and C:

```bash
python3 projects/<project-id>/analysis/determinism.py data/<project-id>/runs/run-1 data/<project-id>/runs/run-2 data/<project-id>/runs/slow-1 data/<project-id>/runs/slow-2 --json data/<project-id>/runs/determinism-report-slow.json
```

```bash
python3 projects/<project-id>/analysis/isolation.py data/<project-id>/runs/run-1 data/<project-id>/runs/isolated --json data/<project-id>/runs/isolation-report.json
```

`determinism.py` aligns sessions across runs on `session.key` and compares, per session and stream, in
increasing strictness: record count; multiset of templates; template sequence; event-key sequence
(`statement_id`, `ext.location_id`); rendered messages at mask levels L0–L4 ([standard: comparing runs](log-record-standard/docs/comparing-runs.md)).
Repeat it for filtered views where they matter: `attribution = test_thread` only, without
timing-dependent records (e.g. `ext.markers` containing `ONCE`).

Then explain every difference down to its cause in the code (class and method), and classify it:

| Kind | Meaning | Example from earlier projects |
|---|---|---|
| Outcome | A test passes in some runs and fails in others | (none so far; flaky tests possible where upstream re-runs failures) |
| Structural | Records appear or disappear | GC finalizer logging in whichever test is active (dependency-check); `OnceLogger` (openapi-generator); Kafka rebalance rounds (atlasmap) |
| Attribution | Same records, other session | Background threads outliving their test (ai-git-bot, microcks) |
| Order | Same records, other order | JDK `Map.of` / `Set.of` iteration (openapi-generator); `Class.getMethods()` order (atlasmap); thread pools (dependency-check) |
| Value | Same records, other values | Temp paths, ports, UUIDs, object hashes, timestamps, at the mask level that equalises them |

Also state what is **not** a source of variation (no threads, no clock in messages, no network…).

### 6.3 `DETERMINISM.md`

Start with a **short answer** (bullets: outcomes, harness stream, application stream with the key
percentages, what the variation depends on, the whole-suite estimate if a selection was used),
then:

1. Setup (table: system under test and commit, image and digest, host, selection, runs and dates,
   duration, validation, analysis command)
2. Method (checks and mask levels; filtered views)
3. Results: tests and volume per run (table); session level (share of sessions equal at each
   check, per stream); record level; experiments B and C if run
4. Sources of non-determinism: one subsection per source with cause in the code, sessions and
   records affected, kind, and the mask or filter that removes it; then what is not a source
5. Estimate for the whole suite (when a selection was used): measured value, estimate, reason, per
   aspect
6. Recommendations for using these logs (how to align, which event key, what to filter, which
   masks)
7. Reproducing (every command of 6.1 and 6.2, run times, where the runs and reports are)

## Phase 7: Write README.md

Last, because it summarises everything else. Sections, as in the existing projects:

1. Title and one paragraph: what is tested (modules) and in which format (standard version,
   extension version)
2. Files table (`app-logs.jsonl`, `harness-logs.jsonl`, `run.json`, `raw/`)
3. Quick start: build; run a selection; run the representative selection; the whole suite with its
   size and whether it was run; validate
4. Documentation table (`USAGE.md`, `SCHEMA.md`, `DETERMINISM.md`, the schema file)
5. Layout tree of `projects/<project-id>/`
6. Results of the reference runs: table (tests, duration, records and sessions per file,
   validation) and the determinism highlights
7. Requirements and limitations (Docker, network for the build only, process model, volume,
   known gaps, what was not run)

## Definition of done

| Item | Check |
|---|---|
| Image builds; warm-up passes | V1 |
| Every V-check passed, or reported as not run with the reason | V1–V13 |
| Extension schema in `projects/<project-id>/schema/` and in `log-record-standard/extensions/` | V13 |
| Every run kept in `data/<project-id>/` validates `OK` and is `complete` | V3, 6.1 |
| `SCHEMA.md`, `USAGE.md`, `DETERMINISM.md`, `README.md` written with the sections above | Phases 4, 6, 7 |
| Every number in the documents traceable to a `run.json` or report in `data/<project-id>/` | Re-read against the reports |
| Every command in the documents executed as written, from the directory the document names | Copy-paste each one |
| Every relative link in the documents resolves | Link check |
| Whether the whole suite was run is stated in `README.md`, `USAGE.md`, `SCHEMA.md` §11 and `DETERMINISM.md` | Read |
| No file changed outside `projects/<project-id>/` (and the extension copy) | V12 |
| Run output only under `data/<project-id>/` (git-ignored, outside the Docker context) | `git status` |

## Lessons from earlier projects

Problems already met once. Check for each in Phase 0 and handle it the same way.

| # | Problem | Handling |
|---|---|---|
| L1 | `rerunFailingTestsCount` re-runs failures as a second test plan in the same JVM: duplicate sessions, two `plan_finished` | Remove it in the image; every test runs once (openapi-generator) |
| L2 | Develocity / Gradle build cache can replay test results without running the tests | Remove the extension in the image (openapi-generator) |
| L3 | `@{argLine}` filled by JaCoCo cannot be overridden with `-DargLine` | Turn it into `${argLine}` in the image (openapi-generator) |
| L4 | Two SLF4J bindings on the test classpath; the winner depends on classpath order | Exclude the unwanted one (`-Dmaven.test.dependency.excludes`) so the captured backend wins by construction |
| L5 | Several logging backends in one build (Log4j 2 in some modules, Logback in others) | One appender per backend, `ext.logging_backend` (atlasmap) |
| L6 | Messages built by concatenation put data into `message_template`, so `statement_id` changes across runs | Add `ext.location_id` (code location only) as the stable event key |
| L7 | Millisecond timestamps of the logging backend vs microsecond lifecycle timestamps | Expected `timestamp_order` warning; explain it in `SCHEMA.md` §11; order by `seq` |
| L8 | The build tool returns 0 even when tests fail | `run-tests.sh` computes the standard exit code from the records (microcks gap) |
| L9 | Mockito's dynamic agent prints a JVM warning (pure JDK output) | `platform` → `harness-logs.jsonl`, not `app` |
| L10 | The fork strategy changes which logs and outcomes you get (shared static Testcontainer between IT classes in one JVM) | Keep the project's own fork strategy; compare only runs with the same setting (microcks) |
| L11 | Background threads (thread pools, servers, Kafka, finalizers) log into whatever test is active | `attribution = concurrent`; report `test_thread`-only views in `DETERMINISM.md` |
| L12 | TestNG instantiates test classes and evaluates data providers during discovery | That output is at process scope; document it as a known gap |
| L13 | Tests that need live network data or API keys (NVD), browsers (Chrome) or tools (`dotnet`) | Leave out by `TEST_SCOPE` or let them abort; list them in `SCHEMA.md` §11 and the cost gate |
| L14 | Testcontainers inside the harness container | Docker-in-Docker (`--privileged`) or the host socket, both documented (microcks) |
| L15 | Very high volume at `LOG_LEVEL=DEBUG` (one openapi-generator class: 944 MB) | Measure per class in Phase 5; document `LOG_LEVEL=INFO` as the smaller option |
| L16 | Rate-limited loggers (`OnceLogger`) make records depend on timing and on the classes run before | Mark them (`ext.markers`), run experiments B and C, give a filtered view |

### Earlier harnesses and these conventions

They predate this page and are not required to change; new harnesses should not copy these
deviations.

| Harness | Deviation |
|---|---|
| pf4j | Pre-standard layout (`capture/`, `EXTENSION.md`, `docker.md`, `schema/log-record.md`) |
| microcks | `EXTENSION.md` alongside `SCHEMA.md`; `runs-shared-jvm/` for the fork comparison |
| ai-git-bot | Selection in `scripts/determinism-classes.txt` instead of `sample-classes.txt` |
| atlasmap | Determinism runs in `runs/determinism/run-N` instead of `runs/run-N` |
