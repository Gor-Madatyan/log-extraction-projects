# bchemxtract log record schema

Every log line produced while BChemXtract's tests run is written as one JSON object (one line) to
one of two files. This page describes what a record contains, which file it goes to, and how
records are grouped into **sessions** and joined with the test executions that produced them.

The format is the **LogPath log-record standard 1.0.0**
([log-record-standard/README.md](../../log-record-standard/README.md)), used unchanged, plus the
**`bchemxtract/1.0.0` extension**, which only adds two fields under `ext`. Logs of BChemXtract can
therefore be loaded and compared with the same code as every other LogPath project.

| File | Content |
|---|---|
| [schema/log-record.schema.json](schema/log-record.schema.json) | JSON Schema 2020-12 of one record (base standard + extension). **Authoritative** where it and this page disagree. |
| [log-record.base.schema.json](../../log-record-standard/schema/log-record.base.schema.json) | The base schema it references. |
| [run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json) | JSON Schema of `run.json`. |
| [USAGE.md](USAGE.md) | How to build the image, run tests and read the output. |

Contents:
[1 Design goals](#1-design-goals) ·
[2 Files](#2-files) ·
[3 Example](#3-example) ·
[4 Fields](#4-fields) ·
[5 Which file a record goes to](#5-which-file-a-record-goes-to) ·
[6 Sessions](#6-sessions-grouping-and-correlation) ·
[7 Lifecycle events](#7-lifecycle-events) ·
[8 Extension fields](#8-extension-fields) ·
[9 run.json](#9-runjson) ·
[10 Decisions](#10-decisions) ·
[11 Known gaps](#11-known-gaps)

## 1. Design goals

1. **Two streams, one schema.** `app-logs.jsonl` holds what BChemXtract itself logs (and the
   libraries it runs with: the Chemistry Development Kit (CDK) and Centres); `harness-logs.jsonl`
   holds everything caused by testing. Both use the same record layout and share one sequence
   counter per test JVM, so they can be merged back into the exact emission order.
2. **Sessions.** Every record names the test-execution node that was running when it was emitted:
   one test method or invocation, one test class (or parameterised container), or the JVM itself.
   Grouping by `session.id` gives batches of related log entries.
3. **Correlation with test executions.** Application records carry the same `session.id`,
   `session.key` and `test` fields as the lifecycle events (start, phase, finish, status, duration,
   failure) of the test they belong to, so every application line can be labelled with its test and
   that test's outcome.
4. **Ground truth for log parsing.** Each log call keeps its raw `message_template`, its
   `message_arguments`, its exact source location (`caller`) and two hashed statement keys.
5. **Comparable across runs.** Random ids (`*_id`) join records within a run; stable keys
   (`*_key`, `statement_id`, `ext.location_id`) align the same test and statement across runs.
6. **Nothing omitted.** Every field is present on every record; `null`, `{}` or `[]` when it does
   not apply. Messages are never truncated or masked.

## 2. Files

```
OUTPUT_DIR/
├── app-logs.jsonl       stream = app      BChemXtract code and the libraries it runs with
├── harness-logs.jsonl   stream = harness  test code, test tooling, JDK-only output, lifecycle events
├── run.json             run manifest (section 9), written last
└── raw/                 console.log (everything the container printed), surefire-reports/
```

- UTF-8, one JSON object per line, `\n` line ends.
- Files are written in emission order. The **total order** of a run is
  `(process.started_at, seq)`; never order by `timestamp`.
- A run has exactly one **process** (test JVM): BChemXtract is one Maven module and Surefire runs
  its tests in one fork.

## 3. Example

An application record from the reference run (`output/sample/`, test
`IntegrationTest#rgroups_OnlyR_Test`), reformatted:

```json
{
  "schema_version": "1.0.0", "schema_extension": "bchemxtract/1.0.0",
  "record_id": "f3e03511-e647-4af6-bb19-38fc0d48150f:121923",
  "run_id": "16299e98-0d97-44eb-a455-82d9093030dc", "project": "bchemxtract",
  "process": {"id": "f3e03511-e647-4af6-bb19-38fc0d48150f", "pid": 92, "module": "bchemxtract",
              "started_at": "2026-12-02T11:43:05.303886Z"},
  "seq": 121923, "timestamp": "2026-12-02T11:43:18.612556Z",
  "stream": "app", "record_type": "log",
  "origin": {"category": "app", "module": "bchemxtract", "artifact": "classes", "resolution": "code_source"},
  "level": "INFO", "logger": "org.beilstein.chemxtract.xtractor.SubstanceXtractor",
  "message": "No SMILES found for: R",
  "message_template": "No SMILES found for: {}",
  "message_arguments": ["R"],
  "exception": null, "context": {},
  "statement_id": "972fb19aba429636",
  "caller": {"class": "org.beilstein.chemxtract.xtractor.SubstanceXtractor", "method": "addAbbreviations",
             "file": "SubstanceXtractor.java", "line": 674},
  "thread": {"name": "main", "id": 3},
  "session": {"id": "c3f75ff1-c541-412e-b27c-07ef5aa1437d",
              "key": "[engine:junit-jupiter]/[class:org.beilstein.chemxtract.integrationTests.IntegrationTest]/[method:rgroups_OnlyR_Test()]",
              "scope": "test", "parent_id": "49240bcd-e41d-452d-b3cb-9479f5f4c2bf",
              "class_session_id": "49240bcd-e41d-452d-b3cb-9479f5f4c2bf",
              "phase": "test_body", "attribution": "test_thread"},
  "test": {"engine": "junit-jupiter", "class": "org.beilstein.chemxtract.integrationTests.IntegrationTest",
           "class_key": "[engine:junit-jupiter]/[class:org.beilstein.chemxtract.integrationTests.IntegrationTest]",
           "method": "rgroups_OnlyR_Test", "display_name": "rgroups_OnlyR_Test()"},
  "lifecycle": null,
  "ext": {"elapsed_ms": 13308.669, "location_id": "5d2f30726c2b1908"}
}
```

Later in the same session, `harness-logs.jsonl` holds the outcome of the test. It carries the
**same `session.id`**, which is how application logs are joined with their test:

```json
{ "...": "...", "seq": 121975, "stream": "harness", "record_type": "lifecycle",
  "origin": {"category": "harness", "module": null, "artifact": "logextract.jar", "resolution": "harness"},
  "level": "INFO", "logger": "logpath.lifecycle",
  "message": "Test finished: org.beilstein.chemxtract.integrationTests.IntegrationTest#rgroups_OnlyR_Test [rgroups_OnlyR_Test()] -> SUCCESSFUL",
  "session": {"id": "c3f75ff1-c541-412e-b27c-07ef5aa1437d", "scope": "test", "phase": "after_each", "...": "..."},
  "lifecycle": {"event": "test_finished", "status": "SUCCESSFUL", "duration_ms": 899.205, "reason": null, "details": {}},
  "ext": {"elapsed_ms": 13381.856, "location_id": null} }
```

The whole session in emission order (`seq`, merged from both files; 11,326 application
records, most of them the binary CDX reader's per-tag `DEBUG` trace):

```
110646 harness  test_started    phase before_each
110647 harness  phase_started   phase test_body
110648 app      DEBUG  Create object tree
110649 app      DEBUG  read root tag=8000 position=16
110650 app      DEBUG  read object with tag 0x8000 and  id 0(0x0) at 22(0x16)
110651 app      DEBUG  read tag=0x3 at 30(0x1e)
…      (11,270 more application records: CDX reader trace, WARN "Property with tag 0x… not recognized",
        CDK stderr warnings, abbreviation layout)
121922 app      DEBUG  Laid out 6 expanded abbreviation atom(s).
121923 app      INFO   No SMILES found for: R
…      (48 more application records)
121972 app      WARN   InChI warning: Omitted undefined stereo
121973 app      INFO   No SMILES found for: R
121974 harness  phase_started   phase after_each
121975 harness  test_finished   SUCCESSFUL
```

## 4. Fields

All fields of the base standard, in record order, plus the extension's `ext` keys.

### Identity and order

| Field | Type | Meaning |
|---|---|---|
| `schema_version` | `"1.0.0"` | Base standard version. |
| `schema_extension` | `"bchemxtract/1.0.0"` | Extension version. |
| `record_id` | string | `<process.id>:<seq>`, unique across runs. |
| `run_id` | string | One container run (`RUN_ID`, else a random UUID). |
| `project` | `"bchemxtract"` | Lets logs of several projects be mixed. |
| `process` | `{id, pid, module, started_at}` | The test JVM. `module` is always `bchemxtract` (the Maven artifactId). |
| `seq` | integer ≥ 1 | Emission order within the JVM, 1, 2, 3… without gaps, **shared by both files**. |
| `timestamp` | RFC 3339 UTC, µs | Wall-clock time of the event. Informative only. |

### Classification

| Field | Values | Meaning |
|---|---|---|
| `stream` | `app` \| `harness` | The file the record is in (section 5). |
| `record_type` | `log` \| `stdout` \| `stderr` \| `lifecycle` | A logging-framework call, one console line, or a harness event. |
| `origin.category` | `app`, `app_library`, `test`, `test_library`, `platform`, `harness`, `unknown` | Whose code emitted the record (section 5). |
| `origin.module` | string \| null | `bchemxtract` for application and test classes. |
| `origin.artifact` | string \| null | Jar file name, or `classes` / `test-classes`. |
| `origin.resolution` | `code_source` \| `platform_caller` \| `logger_name` \| `harness` \| `unresolved` | How the category was decided. |

### Content

| Field | Meaning |
|---|---|
| `level` | `TRACE` `DEBUG` `INFO` `WARN` `ERROR`; `null` for console lines (a console line has no level). Lifecycle: `INFO`, `WARN` for aborted / skipped, `ERROR` for failed. |
| `logger` | Logger name; `logpath.lifecycle` for lifecycle records, `null` for console lines. |
| `message` | Rendered text, placeholders substituted, stack trace excluded. |
| `message_template` | The message **as written in the statement** (`No SMILES found for: {}`); `null` for console and lifecycle records. When the code builds the string itself, the template is that string (section 8). |
| `message_arguments` | String value of each argument, in order; `[]` when there is none; `null` iff the template is `null`. |
| `exception` | `{class, message, stack_trace, frames_omitted}` of the logged throwable, or of the failure on `test_finished` / `container_finished`. `stack_trace` is Java's `printStackTrace()` text, causes included. |
| `context` | Log4j thread context (SLF4J MDC); `{}` when empty. BChemXtract sets none. |

### Code location

| Field | Meaning |
|---|---|
| `caller` | `{class, method, file, line}` of the statement that logged or printed: the first stack frame outside logging, console and capture code. `null` for lifecycle records. |
| `statement_id` | First 16 hex chars of SHA-1(`<class>#<method>:<line>|<message_template>`). The event key the standard defines for sequence models. |
| `ext.location_id` | The same hash **without the template**, so it is also stable for statements that build their message by concatenation (section 8). |
| `thread` | `{name, id}` of the emitting thread. |

### Correlation

| Field | Meaning |
|---|---|
| `session` | `{id, key, scope, parent_id, class_session_id, phase, attribution}`, section 6. |
| `test` | `{engine, class, class_key, method, display_name}` of the session's test node; `class` is the outermost test class. `null` at process scope. |
| `lifecycle` | `{event, status, duration_ms, reason, details}` on lifecycle records (section 7), else `null`. |
| `ext` | Extension fields, section 8. |

## 5. Which file a record goes to

`app-logs.jsonl` is meant to hold what BChemXtract would log in production; everything caused by
testing goes to `harness-logs.jsonl`. The decision is made from **where the emitting code was loaded
from** (its class's code source), never from package or logger names: BChemXtract's tests share the
`org.beilstein.chemxtract` packages with the code they test.

The emitting code is the `caller` frame. If that frame is JDK code, the first frame below it that
was not loaded by the JDK's own class loaders is classified instead (`platform_caller`). Example
from the reference run: `MarkushTest` prints `extracted: <formula>` with JDK 25's `java.lang.IO.println`; the caller
frame is `java.lang.IO`, and the line is attributed to the test class that called it (`test`,
harness file).

| Code location | `origin.category` | File |
|---|---|---|
| `/workspace/target/classes`: the `bchemxtract` module (in the image: `/opt/logextract/app-modules.txt`) | `app` | **app** |
| Third-party jar on BChemXtract's compile or runtime classpath (56 entries in `/opt/logextract/app-classpath.txt`: the CDK modules, Centres, beam, JNA-InChI, xom, vecmath, FreeHEP, SLF4J, Log4j…) | `app_library` | **app** |
| `target/test-classes`, and anything loaded from `src/test` or `target/test-classes` at run time | `test` | harness |
| Third-party jar found only on the test classpath (JUnit, Mockito, ByteBuddy, AssertJ, Surefire…) | `test_library` | harness |
| JDK code with no non-JDK caller (JVM warnings printed from Java code) | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`org.beilstein.chemxtract.*` → app, known test tooling → test_library, other → app_library), else `unknown` | — | — |

Consequences worth knowing:

- A BChemXtract class called **by a test** still logs to `app-logs.jsonl`; that is the point: those
  are the application's logs for that test.
- CDK does not log through SLF4J: its `LoggingToolFactory` default, `StdErrLogger`, prints warnings
  such as `org.openscience.cdk.smiles.SmilesParser WARN: hydrogens should be specified in square
  brackets - '[H]'` on `System.err`. These lines are `stderr` records with origin `app_library`
  (`cdk-interfaces-2.14.1.jar`), in the app file. Centres prints its own warnings on `System.err`
  too (`centres-core-1.5.jar`). In the reference run they are the 496 console records of the
  application stream.
- Console output (`System.out.println`, `printStackTrace`) follows the same rule, from the
  `println` call site.
- Console lines written by Log4j's console appender are not recorded twice: the logging event
  itself is the record.

## 6. Sessions: grouping and correlation

A **session** is the innermost test-execution node that was running when the record was emitted.
Sessions nest:

```
process     the test JVM                            key  process:bchemxtract
└── container   top-level test class                key  [engine:junit-jupiter]/[class:org.beilstein.chemxtract.integrationTests.IntegrationTest]
    ├── container   parameterised template           key  …/[test-template:…]
    │   └── test        one invocation              key  …/[test-template:…]/[test-template-invocation:#1]
    └── test        one test method                 key  …/[method:rgroups_OnlyR_Test()]
```

**Process model.** Surefire runs every test in one JVM (`forkCount=1`, `reuseForks=true`,
upstream's defaults; BChemXtract is a single Maven module). `process.module` is `bchemxtract` and
the process session key is `process:bchemxtract`.

| Field | Use |
|---|---|
| `session.id` | Random id of **this execution** of the node. **Group by it to rebuild a session; join the two files on it.** At process scope it equals `process.id`. |
| `session.key` | Stable id of the node (JUnit unique id). **Align runs on it.** |
| `session.scope` | `process` (JVM start-up, discovery, shutdown), `container` (class-level), `test` (one test including its `@BeforeEach` / `@AfterEach`). |
| `session.parent_id` | Session of the enclosing node; a top-level class's parent is the process. |
| `session.class_session_id` | Session of the outermost test class. **Group by it for class-level batches**, which include `@BeforeAll` / `@AfterAll`. |
| `session.phase` | `before_all`, `before_each`, `test_body`, `after_each`, `after_all` (below); `null` at process scope. |
| `session.attribution` | `test_thread` when emitted on the thread running the test; `concurrent` when emitted by another thread while the node was running; `none` at process scope. |

**Session mapping.** BChemXtract's suite is JUnit 6 Jupiter only (no vintage engine): every test
class is a container, every `@Test` method a test, every `@ParameterizedTest` a container with one
test per invocation (11 parameterised methods in the suite, `@ValueSource`, `@CsvSource` and
`@MethodSource`). There are 3 `@Disabled` tests (`BondConverterTest`) and no `@Nested` classes or
assumptions; the harness handles those too (check V7 in [USAGE.md](USAGE.md#7-how-it-works)).
Set-up hooks fall into phases like this:

| `phase` | Emitted… | In BChemXtract |
|---|---|---|
| `before_all` | after a class started, before its first test finished: class initialisation, `@BeforeAll` | `FlatCoordinateStereoTest`'s `@BeforeAll` reads its CDX fixtures once: 10,956 application records in the reference run |
| `before_each` | after a test started, before its body: instance creation, `@BeforeEach` | mock and fixture set-up (16 classes); no application records in the reference run |
| `test_body` | inside the test method | 324,855 of the reference run's 335,811 application records |
| `after_each` | after the body: `@AfterEach` | temp-file clean-up (8 classes); no application records |
| `after_all` | after at least one test of the class finished: between tests, `@AfterAll` | no `@AfterAll` in the suite |

Tests of the JVM run **sequentially** (BChemXtract configures no parallel test execution), so
exactly one node is active at a time and every record, whatever its thread, is attached to it.
One class runs its test bodies on another thread: `CipLabelCageTest` uses
`@Timeout(threadMode = SEPARATE_THREAD)`, so JUnit runs each body on `junit-timeout-thread-N` while
the test's own thread waits. Its records are in the right test session and phase, but marked
`attribution = "concurrent"` (55,537 records in the reference run; section 11). Every other
application record of the reference run has `attribution = "test_thread"` on thread `main`.

**Joining logs with outcomes.** An application record does not carry its test's result (it is not
known yet when the line is logged). Take the `test_finished` records from `harness-logs.jsonl` and
join `lifecycle.status` onto `app-logs.jsonl` by `session.id` (test level), or the
`container_finished` records by `session.class_session_id` (class level).
[USAGE.md](USAGE.md#6-reading-the-logs) has ready-made `jq` and pandas snippets.

## 7. Lifecycle events

Written by the harness into `harness-logs.jsonl`, each in the session of the node it describes.

| `lifecycle.event` | Scope | `status` | Notes |
|---|---|---|---|
| `process_started` | process | null | `seq` 1 of the JVM; `details`: `runtime_version`, `runtime_vendor`, `os`, `log_level` |
| `plan_started` | process | null | `details.tests_found` |
| `container_started` | container | null | |
| `test_started` | test | null | |
| `phase_started` | test | null | on entering `test_body` and `after_each`; `details.phase` |
| `test_finished` | test | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception`; abort reason (failed assumption) in `reason` |
| `container_finished` | container | `SUCCESSFUL` \| `FAILED` \| `ABORTED` | `duration_ms`; failure in `exception` (e.g. a failing `@BeforeAll`) |
| `skipped` | skipped node | `SKIPPED` | `reason` (e.g. `@Disabled`); the node gets its own session holding only this record |
| `reporting_entry` | any | null | JUnit `TestReporter` entries in `details` |
| `plan_finished` | process | `FAILED` if a test or class failed, else `SUCCESSFUL` | once per JVM; `details`: `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed` |

One test produces, with its application records at the `seq` positions in between:

```
test_started    (phase before_each)
phase_started   (phase test_body)
phase_started   (phase after_each)
test_finished   SUCCESSFUL | FAILED | ABORTED
```

A test whose `@BeforeEach` fails has no `phase_started` records: it ends with `test_finished
FAILED` in phase `before_each`.

## 8. Extension fields

The `bchemxtract/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision). Handy for timelines. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`). `null` iff `caller` is `null`. |

Fields other LogPath extensions have and this one does not: `markers` (no BChemXtract code uses
SLF4J markers), `key_values` and `trace` (no SLF4J key-value pairs, no tracing), `logging_backend`
(one backend, Log4j 2).

**Why `location_id`.** Some statements build their message by string concatenation, so their
`message_template` (and the standard's `statement_id`) contains data. In the application stream of
the reference run, the 335,811 records come from **68 code locations but 5,052 distinct
`statement_id` values**: `CDXReader#handleMissingTag` logs
`"Property with tag 0x" + … + " not recognized at " + position` as a ready-made string, giving 4,578
templates for one line of code; `CDXMLReader#handleMissingAttribute` gives 356,
`CDXUtils#handleUnrecognizedValue` 39. Use `location_id` as the event key for sequence models; use
`statement_id` only when the template matters.

## 9. run.json

Written once, after the test JVM ended (schema:
[run-manifest.schema.json](../../log-record-standard/schema/run-manifest.schema.json)).

| Field | Content |
|---|---|
| `run_id`, `run_label`, `project`, `schema_version`, `schema_extension` | As in the records; `run_label` from `RUN_LABEL`. |
| `project_version`, `git_commit` | `1.5.0`; commit from the `GIT_COMMIT` build argument. |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `selection` | `mode` (`explicit` / `suite`), `scope`, `requested` (TEST_CLASSES), `resolved` (test classes that ran). |
| `environment` | JDK version and vendor, OS, architecture. |
| `config` | `log_level`, `capture_console`, `max_stack_depth`, `runtime_opts`, `maven_offline`, `root_log_level` (`LOGEXTRACT_ROOT_LEVEL`, default `ERROR`), `slf4j_backend` (`log4j-slf4j2-impl + log4j-core 2.26.1 (upstream's)`), `fork_count` (1), `reuse_forks` (true). |
| `started_at`, `finished_at`, `complete`, `exit_code` | Run boundaries; `complete` is false if the JVM did not reach `plan_finished`. **Discard incomplete runs.** |
| `processes[]` | `{id, pid, module, started_at, records}` of the JVM. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext.phases[]` | The Maven invocation (a run has one): `label` (`selected`, `all`, `unit` or `it`), `test` pattern (`null` for the whole suite) and `maven_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

## 10. Decisions

What the harness does differently from BChemXtract's own `mvn verify`, and why. Everything below
happens inside the image only; no file of the repository is changed.

1. **Log4j 2 kept, configured explicitly.** BChemXtract logs through SLF4J 2 into its own backend,
   Log4j 2.26.1 (`log4j-slf4j2-impl` + `log4j-core`, runtime scope), and has **no Log4j
   configuration file**: Log4j's default configuration logs at `ERROR` to `System.out`. The harness
   passes `-Dlog4j2.configurationFile=`[docker/log4j2-extract.xml](docker/log4j2-extract.xml),
   which keeps the backend (so `LoggingBindingTest` passes as upstream) and adds the `LogPathJsonl`
   appender. Its console appender uses upstream's line layout
   (`2026-12-02T11:40:53.428698381Z main ERROR Reaction has zero reactants or zero products.`), so
   console lines look as upstream.
2. **Level of BChemXtract's loggers.** Upstream logs everything at `ERROR` only (70 lines in the
   whole suite in upstream's own run). The harness sets `org.beilstein.chemxtract` to `LOG_LEVEL`,
   default `DEBUG` (the LogPath standard's default, as in the other harnesses); third-party loggers
   (root) stay at upstream's `ERROR` (`LOGEXTRACT_ROOT_LEVEL`). At `DEBUG` the binary CDX reader
   (`CDXUtils`, `CDXReader`) traces every tag and property it reads: 97% of all application
   records and almost all the volume (USAGE.md §2). `LOG_LEVEL=INFO` keeps about 2.3% of the
   records; `LOG_LEVEL=ERROR` gives upstream's lines.
3. **How tests are started.** Main and test classes are compiled (`mvn test-compile`) when the image
   is built; a run executes `mvn -o surefire:test` (upstream CI runs `mvn -B -ntp verify`). JaCoCo
   is skipped at build time and its `prepare-agent` goal does not run with `surefire:test`.
4. **argLine (lesson L3).** The pom's Surefire `<argLine>` is
   `@{jacocoArgLine} --add-opens … -Dnet.bytebuddy.experimental=true`. A plugin-configured argLine
   ignores `-DargLine`, and Surefire's late `@{jacocoArgLine}` replacement reads the project's own
   (empty) property, not a command-line `-DjacocoArgLine`. The image changes that one token to
   `${jacocoArgLine}` (a `grep`-guarded `sed` in the Dockerfile that fails the build if the line
   changed upstream); `run-tests.sh` passes the harness JVM options (`-Xmx1g`, the Log4j
   configuration, Jupiter extension auto-detection) as `-DjacocoArgLine`. Upstream's own options
   (`--add-opens`, ByteBuddy) stay in place. Without the property the token is empty, as upstream
   with JaCoCo skipped.
5. **Abbreviation list frozen at image build.** BChemXtract's `process-resources` phase downloads
   the current `abbreviations.smi` from `github.com/Beilstein-Institut/BChemLookup` and prepends it
   to the checked-in copy (upstream entries win on duplicates). This runs once, online, when the
   image is built (343 downloaded + 276 checked-in lines on 2026-12-02); containers never download
   it again. Abbreviation expansion, and so the application logs, can differ between images built
   on different days; the image digest identifies the list used.
6. **Whole suite = upstream's selection.** With empty `TEST_CLASSES` no `-Dtest` is passed, so
   Surefire runs its default includes exactly as `mvn verify` does (53 classes, 477 tests in
   upstream's own run). BChemXtract has no `*IT` classes and no Failsafe configuration:
   `TEST_SCOPE=unit` is the same as `all`, and `TEST_SCOPE=it` selects nothing (exit 2).
7. **One test JVM.** Upstream's Surefire setup (`forkCount=1`, `reuseForks=true`, no parallel
   execution); nothing is changed.
8. **Runtime.** JDK 25 (Temurin, `maven:3.9.11-eclipse-temurin-25`), the only JDK BChemXtract's CI
   uses and its `java.version`.
9. **JUL not bridged.** As upstream, `java.util.logging` is not routed to SLF4J. No code reached by
   the tests logs through JUL. CDK's `StdErrLogger` writes to `System.err` directly; its lines are
   captured as console records (section 5).
10. **Clean state per run.** The image build ends with a warm-up run (4 classes, 9 tests); its
    output and Surefire reports are deleted, so every container starts from the state of a fresh
    build.
11. **`testset/` not in the image.** The performance corpus and scripts under `testset/` are not
    read by any test and are left out of the Docker build context.

## 11. Known gaps

- **Very high volume at `DEBUG`.** The binary CDX reader logs every tag and property it reads.
  `MarkushBugTest` alone writes 791,627 application records (1.37 GB) at `DEBUG`; the whole suite is
  estimated at 1.5–1.8 million records and 2.6–3.3 GB per run (USAGE.md §2). The harness's
  per-record work (caller lookup on the stack, one JSON line per record) makes a run several times
  slower than upstream at that volume: a container run of the representative selection takes
  35–40 s against 6 s for upstream's own command in the same image. `LOG_LEVEL=INFO` avoids both.
- **Bodies on a timeout thread are `concurrent`.** `CipLabelCageTest` runs its test bodies on
  `junit-timeout-thread-N` (`@Timeout(threadMode = SEPARATE_THREAD)`). Their records are in the
  correct test session and phase `test_body`, but `attribution` is `concurrent`, not
  `test_thread`: a filter on `attribution = "test_thread"` drops that class's application logs.
- **Messages built by concatenation.** For statements that build the message string themselves,
  `message_template` equals the rendered message and `message_arguments` is `[]`; see section 8 for
  the stable key.
- **Hash-order dependent values.** `AbbreviationLayout` decides which atoms to re-lay out by
  iterating over a `HashSet` of CDK atoms (identity hash order), so the count in `Laid out {}
  expanded abbreviation atom(s).` can differ between runs (3 test sessions of
  `MarkushHandlerTest` in check V4). Masking numbers (mask L4) equalises it.
- **Native JVM output.** HotSpot prints `OpenJDK 64-Bit Server VM warning: Sharing is only supported
  for boot loader classes because bootstrap classpath has been appended` once per JVM when
  Mockito's inline mock maker attaches its agent (upstream prints it too). It is written by the JVM
  directly, not through `System.out`, so it is only in `raw/console.log`, not in the JSONL files.
  The same holds for the JDK's four-line `WARNING: A restricted method in java.lang.System has been
  called` (`System::load` by JNA, when the InChI library is loaded), which the JDK writes to the
  process's original error stream. Java-level JVM warnings (dynamic agent loading, 4 lines) and
  Mockito's self-attach notice go through `System.err` and are captured (`platform` /
  `test_library`, harness file).
- **Test loggers below `ERROR` are off.** Test classes log through SLF4J under the root logger,
  which stays at upstream's `ERROR`. No test class of the suite logs below `ERROR`
  (`LoggingBindingTest` only checks the binding); set `LOGEXTRACT_ROOT_LEVEL` to see such lines.
- **`timestamp_order` warning possible.** Log4j and the harness both stamp records with the wall
  clock at microsecond precision, so the millisecond mismatch of lesson L7 does not arise. The wall
  clock itself can still step back: in one of the 22 runs of Phase 3 (V11 offline run), two
  consecutive Log4j events of `CipLabelCageTest` on the same thread (`seq` 324,600 and 324,601) are
  68 µs out of order, and the validator prints one `timestamp_order` warning. Order by `seq`, never
  by `timestamp`.
- **Whole suite not run through the harness.** The harness was checked on a fixed selection of 17
  classes (237 of the 477 tests, [scripts/sample-classes.txt](scripts/sample-classes.txt)) and on
  single classes. The whole suite (53 classes, 477 tests) was only run with upstream's own command
  (no harness) in the same image, all tests passing in 20 s; its volume through the harness is
  estimated in USAGE.md §2. Reproducibility of the selection's logs: [DETERMINISM.md](DETERMINISM.md).
