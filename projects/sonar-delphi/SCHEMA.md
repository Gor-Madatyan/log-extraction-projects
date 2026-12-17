# sonar-delphi: the extension of the log-record standard

What the sonar-delphi harness adds to the [log-record standard](../../log-record-standard/README.md).
The base record, the output files, the routing into `app-logs.jsonl` / `harness-logs.jsonl`, sessions,
phases, lifecycle events and `run.json` are defined there and not repeated here:
[record fields and routing](../../log-record-standard/docs/record.md),
[sessions and lifecycle events](../../log-record-standard/docs/sessions-and-lifecycle.md),
[output files and `run.json`](../../log-record-standard/docs/output-files.md). How to build, run and
read the output: [USAGE.md](USAGE.md).

## 1. Extension

- Name and version: `sonar-delphi/1.0.0` (`schema_extension`), on base `1.0.0`; `project` is
  `sonar-delphi`.
- Schema: [schema/log-record.schema.json](schema/log-record.schema.json), authoritative where it and
  this page disagree. For the validator it is registered as
  `log-record-standard/extensions/sonar-delphi.schema.json`.
- Capture code: [extractor/](extractor/), reported as `harness` `logextract` in `run.json` (version
  in [extractor/pom.xml](extractor/pom.xml)).
- What it adds:
  - three fields under `ext` on every record: `elapsed_ms`, `logging_backend` and `location_id`
    (section 5);
  - narrower base values: `process.module` is `sonar-delphi-plugin`, the only module in scope
    (section 3), and `test.engine` is always `junit-jupiter` (only JUnit Jupiter tests, section 4);
  - `run.json` `ext`: the Maven invocation and the names of a selection that matched nothing
    (section 6).
- Why:
  - The plugin, `delphi-frontend` and `sonar-analyzer-commons` log through SLF4J 1.7, captured at
    Log4j 2. `logging_backend` says which hook produced a record
    ([P4](../../procedure/pitfalls.md)); it is the same field as in the other harnesses, so datasets
    can be mixed.
  - `location_id` is the event key that does not depend on the template
    ([P5](../../procedure/pitfalls.md)). sonar-delphi's own statements use `{}` placeholders, so
    their `statement_id` is stable even where the values change from run to run (the temporary
    directory of `DelphiSensorTest`, the random report paths of the NUnit and coverage tests;
    [FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)). `ProgressReport`
    of `sonar-analyzer-commons` builds its messages by concatenation
    (`1 source file to be indexed`), so the file count is part of its template; `location_id` is
    the key that stays the same, and the same field as in the other harnesses.
  - `elapsed_ms` places records on a timeline of the test JVM.
- Not added: sonar-delphi uses no SLF4J markers, MDC or key/value pairs
  ([FINDINGS.md §5](FINDINGS.md#5-logging)), so the extension has no fields for them. A record
  still carries whatever a library puts into Log4j's context map, in the base field `context`.

## 2. Origin rules

The emitting code is located from its class's code source, as the
[standard's routing](../../log-record-standard/docs/record.md#routing-app-vs-harness) requires. Package
and logger names cannot be used: the test classes share the `au.com.integradev.delphi` package with
the sensors they test.

| Code location | `origin.category` | `origin.module` / `origin.artifact` | Example |
|---|---|---|---|
| `sonar-delphi-plugin/target/classes` | `app` | `sonar-delphi-plugin` / `classes` | `DelphiSensor`, `DelphiCoverageSensor`, `DelphiNUnitSensor` |
| A jar of a sonar-delphi module in the local Maven repository (`au/com/integradev/delphi/<artifactId>/`), not a `-tests` jar and not `delphi-checks-testkit` | `app` | artifactId / jar name | `delphi-frontend` (`SymbolTableBuilder`, `DelphiNUnitParser`), `delphi-checks` |
| A third-party jar on the plugin's classpath (section below) | `app_library` | null / jar name | `sonar-analyzer-commons` (`ProgressReport`), `sonar-plugin-api`, `slf4j-api`, Guava, jdom2 |
| `sonar-delphi-plugin/target/test-classes`, anything loaded from `src/test`, the `-tests` jars of sonar-delphi modules and `delphi-checks-testkit` | `test` | artifactId / `test-classes` or jar name | `DelphiSensorTest` |
| Any other jar | `test_library` | null / jar name | JUnit Jupiter, Mockito, AssertJ, `sonar-plugin-api-impl`, Log4j 2, Surefire |
| JDK code with no non-JDK caller on the stack | `platform` | null / null | |
| The extractor (`logextract.jar`), and every lifecycle record | `harness` | null / `logextract.jar` | |
| A class without code source (generated class, Mockito mock): the logger name is loaded as a class and classified; otherwise `au.com.integradev.delphi.*` is `app`, a known test-tool prefix (`org.junit.`, `org.mockito.`, `org.apache.maven.surefire.`…) `test_library`, anything else `app_library` (`origin.resolution = logger_name`) | — | — | |

**Every sonar-delphi module is application code.** The tests of `sonar-delphi-plugin` run the
production code of `delphi-frontend` and `delphi-checks` from their installed jars. Their statements
are `app`, with the module's artifactId in `origin.module`, although those modules are out of scope
([FINDINGS.md §9](FINDINGS.md#9-decision)). Filter on `origin.module` for the statements of one
module. `delphi-checks-testkit` is the exception: it is the project's tooling for testing checks, so
it is `test`.

**Runtime and test-only libraries.** sonar-delphi is a SonarQube plugin: the scanner that loads it
supplies the plugin API and SLF4J, so both are `provided` dependencies, and the plugin's classpath is
the module's compile and provided dependencies. When the image is built,
`mvn dependency:build-classpath -DincludeScope=compile` (which covers the compile, provided and
system scopes) writes it to `/opt/logextract/app-classpath-sonar-delphi-plugin.txt`
([Dockerfile](Dockerfile)). A third-party jar listed there is `app_library`, any other jar
`test_library`. The Dockerfile fails the build if `sonar-plugin-api`, `sonar-analyzer-commons` or
`slf4j-api` is missing from that file, or if Log4j 2, `sonar-plugin-api-impl`, JUnit, Mockito or an
SLF4J binding is in it.

Consequences worth knowing:

- **The progress reports are application records.** `ProgressReport` is part of
  `sonar-analyzer-commons`, which the plugin packages, so its lines are `app_library` records in
  `app-logs.jsonl`, logged from their own threads (section 3).
- **`sonar-plugin-api-impl` is a test library.** It provides `SensorContextTester` and the other
  test doubles of the plugin API; SonarQube itself, not the plugin, supplies the implementation at
  run time.
- **Log4j 2 is a test library.** It replaces `slf4j-simple` as the capture backend in test scope
  (section 7, decision 1). Its frames are logging plumbing and never become `caller`.
- `caller` is the first stack frame outside logging, console and capture code (Log4j 2, SLF4J and
  the extractor). For console lines it is the first frame outside `java.io`, `PrintStream` plumbing
  and `Throwable.printStackTrace`.

## 3. Process model

- **One test JVM.** The entrypoint starts one Maven invocation (`mvn surefire:test` on
  `sonar-delphi-plugin/pom.xml`). Upstream also has one Surefire fork for the module (no
  `forkCount` or `reuseForks` configured; [P9](../../procedure/pitfalls.md)).
- `process.module` is `sonar-delphi-plugin`.
- Classes and methods run one after another on Surefire's main thread: sonar-delphi configures no
  parallel execution ([FINDINGS.md §2](FINDINGS.md#2-concurrency)). The class order is
  alphabetical (section 7, decision 2).
- `process.started_at` is when the extractor initialised in the JVM: the first log event or the
  start of the test plan, whichever comes first.
- **Progress-report threads.** `DelphiSensor.execute`, and the `SymbolTableBuilder.build` of
  `delphi-frontend` that it calls, each start a `ProgressReport` of `sonar-analyzer-commons`, which
  logs from its own daemon thread (`Report about progress of DelphiSensor analysis`,
  `Report about progress of Symbol Table construction`;
  [FINDINGS.md §2](FINDINGS.md#2-concurrency)). Their records go to the test that is active, with
  `attribution = "concurrent"` ([standard](../../log-record-standard/docs/sessions-and-lifecycle.md)).
  Filter on `attribution = "test_thread"` for strict causality.

## 4. Session mapping

Every test is a JUnit Jupiter test, run on the JUnit Platform. `LogExtractListener`, a JUnit
Platform `TestExecutionListener` found through `ServiceLoader`, maps the test plan onto the
standard's sessions:

```
process     the test JVM                            key  process:sonar-delphi-plugin
└── container   Jupiter test class                  key  [engine:junit-jupiter]/[class:au.com.integradev.delphi.DelphiSensorTest]
    ├── test        one test method                 key  …/[method:testWhenShouldExecuteOnProjectReturnsTrueThenExecutorIsCalled()]
    ├── container   @ParameterizedTest method       key  …/[test-template:…]                   (the module has none)
    │   └── test        one invocation              key  …/[test-template-invocation:#1]
    └── container   @Nested class                   key  …/[nested-class:…]                    (the module has none)
```

`test.class` is the outermost test class.

| `phase` | sonar-delphi code in it |
|---|---|
| `before_all` | class initialisation, `@BeforeAll` (the module has none), and the first test instance's construction (section 8) |
| `before_each` | `@BeforeEach`: the settings, sensor context and mocks of the sensor tests, and in `DelphiSensorTest` the temporary directory with `System.pas` and `SysInit.pas` |
| `test_body` | the test method: every sensor run, so every application record of the module |
| `after_each` | `@AfterEach`: `DelphiSensorTest` deletes its temporary directory |
| `after_all` | between tests (and the construction of the next test instance, section 8), `@AfterAll` (the module has none) |
| process scope | JVM start-up, discovery, shutdown |

**Phase boundaries** come from `PhaseExtension`, a Jupiter extension found through `ServiceLoader`
(section 7, decision 3). Its before / after test-execution callbacks run immediately around the test
method, after all `@BeforeEach` methods and before all `@AfterEach` methods, and write
`phase_started` (`test_body`) and `phase_started` (`after_each`).

**Outcomes.**

- A failed assumption gives `test_finished` `ABORTED`, with the assumption's message in
  `lifecycle.reason`.
- A `@Disabled` test gets a `skipped` record with the `@Disabled` text as `reason`.
- A failing `@BeforeAll` gives a `FAILED` container; Jupiter does not report the class's tests.
- `TestReporter` entries would become `reporting_entry` records; the module publishes none.

## 5. `ext` fields of records

Present on every record:

| Field | Type | Purpose |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision), for timelines. Slightly negative for an event a logging backend stamped before the recorder started (section 8). |
| `logging_backend` | `log4j2` \| null | For `record_type = log`: the hook that captured the record. `log4j2` = Log4j 2 core (SLF4J 1.7 through `log4j-slf4j-impl`). `null` for every other record type. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`): the standard's `statement_id` without the template. `null` iff `caller` is `null`. |

**How `message_template` is filled.** It is the message's format string (`Message.getFormat()`),
with `message_arguments` its parameters. A statement that concatenates its values
(`ProgressReport`) carries those values in its template.

**Event key.** Use `location_id` as the event key; it equals one code location whatever the
message. `statement_id` distinguishes templates as well, and so changes with the values a
concatenating statement puts into its template.

## 6. `run.json` `ext`

| Field | Purpose |
|---|---|
| `ext.phases[]` | The Maven invocation: `label` (`selected`, `all` or `unit`), `module` (`sonar-delphi-plugin`), `tests_filter` (the `-Dtest` value, `null` for Surefire's default includes) and `maven_exit_code`. Maven ignores test failures here, so a non-zero `maven_exit_code` is a build or fork error and makes the run incomplete (exit code 3). |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` without wildcards whose class did not run; non-empty means exit code 2. |

Project-specific values of the standard's `run.json` fields:

- `project_version`: the `<version>` of the root `pom.xml`, recorded when the image is built
  (`PROJECT_VERSION` overrides it); `git_commit` from the `GIT_COMMIT` build argument, since `.git`
  is not in the build context.
- `config`, besides the standard keys: `runtime_opts`, `maven_offline`, `modules`
  (`["sonar-delphi-plugin"]`), `root_log_level`, `test_engines` (`["junit-jupiter"]`), `fork_count`
  (1) and `reuse_forks` (true).
- `selection.resolved`: the test classes that ran, fully qualified, in `suite` and `explicit` mode.
- `processes[]`: the test JVM. The run is `complete` only if it reached `plan_finished` with no gap
  in `seq` and Maven exited with 0. When the selection matches no test class, Surefire starts no
  test JVM: `processes` is empty, the run is `complete` and the exit code is 2.

## 7. Decisions

What the harness does differently from upstream's test command (CI runs
`mvn clean install -Pci --batch-mode --no-transfer-progress` on the whole reactor,
[FINDINGS.md §3](FINDINGS.md#3-build-and-runtime)), and why. They follow from the
[consequences in FINDINGS.md](FINDINGS.md#8-consequences). The sources are not changed; the edits of
decisions 1 and 2 are made to the POMs inside the image by the [Dockerfile](Dockerfile), and each
fails the build if the upstream lines it relies on change.

1. **Log4j 2 as the capture backend.** Upstream binds SLF4J to `slf4j-simple` in test scope, which
   writes `INFO` and above of every logger to `System.err`. The image replaces it in
   `sonar-delphi-plugin/pom.xml` with `log4j-slf4j-impl` (the binding for SLF4J 1.7, the project's
   `slf4j.version`) and `log4j-core`, also in test scope, so the captured backend is the only SLF4J
   binding ([P3](../../procedure/pitfalls.md)); the build fails if another binding reaches the test
   classpath. The test JVM gets
   [docker/log4j2-sonar-delphi-plugin.xml](docker/log4j2-sonar-delphi-plugin.xml) through
   `-Dlog4j2.configurationFile`. It has only the capture appender, so the `slf4j-simple` lines no
   longer appear on the console; the same events are records. **`au.com.integradev.delphi` is set
   to `LOG_LEVEL`, default `DEBUG`** (the standard's default; upstream, `slf4j-simple`'s `INFO`
   applies, so the `debug` statements of `SymbolTableBuilder` and `DelphiNUnitParser` are not
   written). The root, which covers `sonar-analyzer-commons`, the plugin API and the test
   libraries, stays at `INFO`, upstream's level (`LOGEXTRACT_ROOT_LEVEL`).
2. **Class order fixed, test output on the console.** The root `pom.xml` sets Surefire's `runOrder`
   to `random`, which changes the order of the classes in the fork on every run
   ([P2](../../procedure/pitfalls.md), [P9](../../procedure/pitfalls.md)); a `-DrunOrder` on the
   command line would not override the POM. The image sets it to `alphabetical`. It also removes
   `redirectTestOutputToFile`, so whatever the tests print stays on the console the entrypoint
   records (`raw/console.log`); the capture of `System.out` / `System.err` inside the JVM does not
   depend on it.
3. **Phase extension.** The test JVM gets `-Djunit.jupiter.extensions.autodetection.enabled=true`,
   so Jupiter loads `logextract.PhaseExtension` from the extractor jar (section 4). The extension
   only writes records; it does not change how tests run.
4. **Only the module in scope and what it needs are built.** The image builds
   `mvn install -pl sonar-delphi-plugin -am -DskipTests`: the project's own Maven plug-ins,
   `delphi-frontend`, `delphi-checks` and the module, with their test classes compiled. Skipped:
   Spotless, which reformats the sources at `process-sources`; JaCoCo, whose agent is upstream's
   `argLine`; and the `ci` profile, which runs the `its` module. The tests of the other modules do
   not run ([SURVEY.md](SURVEY.md#decision)).
5. **How tests are started.** A run executes `mvn -o surefire:test` on the module, so nothing is
   compiled or downloaded. The extractor is added with `-Dmaven.test.additionalClasspath`, the JVM
   options with `-DargLine`. `-Dmaven.test.failure.ignore=true` keeps Maven's exit code for build
   errors (the exit code is computed from the records, [P7](../../procedure/pitfalls.md)). With an
   empty `TEST_CLASSES` the harness passes no `-Dtest`, so the selection is upstream's: Surefire's
   default includes. The module has no Failsafe / `*IT` tests, so `TEST_SCOPE=it` selects nothing.
6. **Runtime.** JDK 17, the only JDK of upstream's CI, and a fixed Maven version, both named by
   `MAVEN_IMAGE` in the [Dockerfile](Dockerfile). `RUNTIME_OPTS` (default empty) adds options to the
   test JVM.
7. **Clean state per container.** The image build ends with a warm-up run (two classes, online)
   that puts Surefire's JUnit Platform provider into the local repository; its output and
   Surefire's reports are deleted afterwards, and the build fails if anything is left in `/tmp`
   (apart from the JVM's performance-data directory). Runs in the same container see the files the
   earlier runs left behind.

## 8. Known gaps

- **Progress-report lines can interleave by timing.** The first line of each `ProgressReport`
  (`N source file(s) to be …`) is logged by its own thread after `start()`, while the test thread
  goes on, so its position among the test thread's records depends on scheduling. The test-thread
  records it can race with are those logged between `start()` and `stop()`: in
  `SymbolTableBuilder.build` the `debug` lines of `indexUnit` for each source file
  (`Indexing file: …`, `> …`); in `DelphiSensor.executeOnFiles` none in the module's tests, whose
  executor is a mock. The last line (`N/N source file(s) has/have been …`) is logged before `stop()`
  returns, so it keeps its place. An analysis that ran longer than the report's period (10 s) would
  add a progress line ([FINDINGS.md §2](FINDINGS.md#2-concurrency)).
- **Paths that change between runs.** `DelphiSensorTest`'s temporary directory and the random
  report paths of `DelphiNUnitSensorTest` and `DelphiCoverageSensorTest` appear in `message`,
  `message_arguments` and exception messages; templates and event keys are not affected
  ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)).
- **Test-instance construction outside the test.** Jupiter creates the test instance (constructor
  and field initialisers) before it reports the test started, so that output is recorded in the
  class container (`before_all` for the first test, `after_all` for the later ones), not in the
  test's `before_each` as the standard places it. The sensor tests build their sensors and settings
  in field initialisers and `@BeforeEach`; the constructors called there do not log
  ([FINDINGS.md §5](FINDINGS.md#5-logging)).
- **Failing `@BeforeEach`.** Jupiter then skips the test method, so `PhaseExtension`'s callbacks do
  not run: the `@AfterEach` output stays in `before_each`.
- **Failing `@BeforeAll`.** Jupiter reports the class as a FAILED container but does not report its
  tests: they get no session and no outcome.
- **`timestamp_order`.** An event a logging backend stamped before the recorder existed gets a
  later `seq` but an earlier timestamp ([P6](../../procedure/pitfalls.md)). `timestamp` is the wall
  clock, which in a container's virtual machine can step back by a fraction of a millisecond. The
  validator then warns about `timestamp_order`. Order records by `seq`, never by `timestamp`.
- **Outside the test JVM.** Maven, Surefire's reporting and native JVM output are not recorded;
  what reaches the container's console is in `raw/console.log`. One such line is the HotSpot
  warning `Sharing is only supported for boot loader classes because bootstrap classpath has been
  appended`, which the JVM writes itself when Mockito's inline mock maker attaches its agent
  ([P8](../../procedure/pitfalls.md)).
- **Tests the whole suite includes that cannot run reproducibly:** none known from the sources
  ([FINDINGS.md §8](FINDINGS.md#8-consequences)).
