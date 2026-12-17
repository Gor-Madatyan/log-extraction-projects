# super-fields: the extension of the log-record standard

What the super-fields harness adds to the [log-record standard](../../log-record-standard/README.md).
The base record, the output files, the routing into `app-logs.jsonl` / `harness-logs.jsonl`, sessions,
phases, lifecycle events and `run.json` are defined there and not repeated here:
[record fields and routing](../../log-record-standard/docs/record.md),
[sessions and lifecycle events](../../log-record-standard/docs/sessions-and-lifecycle.md),
[output files and `run.json`](../../log-record-standard/docs/output-files.md). How to build, run and
read the output: [USAGE.md](USAGE.md).

## 1. Extension

- Name and version: `super-fields/1.0.0` (`schema_extension`), on base `1.0.0`; `project` is
  `super-fields`.
- Schema: [schema/log-record.schema.json](schema/log-record.schema.json), authoritative where it and
  this page disagree. For the validator it is registered as
  `log-record-standard/extensions/super-fields.schema.json`.
- Capture code: [extractor/](extractor/), reported as `harness` `logextract` in `run.json` (version
  in [extractor/pom.xml](extractor/pom.xml)).
- What it adds:
  - three fields under `ext` on every record: `elapsed_ms`, `logging_backend` and `location_id`
    (section 5);
  - narrower base values: `process.module` is `superfields`, the only module in scope (section 3),
    and `test.engine` is always `junit-vintage` (only JUnit 4 tests, section 4);
  - `run.json` `ext`: the Maven invocation and the names of a selection that matched nothing
    (section 6).
- Why:
  - The library and Vaadin log through SLF4J, captured at Log4j 2; Commons Logging, which Vaadin
    brings, falls back to `java.util.logging`, which has its own hook. `logging_backend` says which
    hook produced a record ([P4](../../procedure/pitfalls.md)).
  - super-fields' own statements all use `{}` placeholders
    ([FINDINGS.md §5](FINDINGS.md#5-logging)), so their `statement_id` is stable; `location_id` is
    kept as the event key that does not depend on the template, for library statements that build
    their message by concatenation (Vaadin's deployment notice is one,
    `DefaultDeploymentConfiguration.logMessages` joins its lines), and so that the key is the same
    field as in the other harnesses ([P5](../../procedure/pitfalls.md)).
  - `elapsed_ms` places records on a timeline of the test JVM.
- Not added: super-fields uses no SLF4J markers, MDC or key/value pairs
  ([FINDINGS.md §5](FINDINGS.md#5-logging)), so the extension has no fields for them. A record
  still carries whatever a library puts into Log4j's context map, in the base field `context`.

## 2. Origin rules

The emitting code is located from its class's code source, as the
[standard's routing](../../log-record-standard/docs/record.md#routing-app-vs-harness) requires. Package
and logger names cannot be used: the test classes share the `org.vaadin.miki` packages with the
components they test, and `unload/SampleView` is a test route in a component package.

| Code location | `origin.category` | `origin.module` / `origin.artifact` | Example |
|---|---|---|---|
| `superfields/target/classes` | `app` | `superfields` / `classes` | `AbstractSuperNumberField`, `DatePattern`, `SuperDatePickerI18n` |
| A jar of super-fields in the local Maven repository (`org/vaadin/miki/<artifactId>/`) | `app` | artifactId / jar name | none on the test classpath of `superfields` |
| A third-party jar on the application classpath (section below) | `app_library` | null / jar name | `flow-server` (Vaadin Flow), Atmosphere, `slf4j-api`, `commons-logging` |
| `superfields/target/test-classes`, anything loaded from `src/test` | `test` | `superfields` / `test-classes` | `SuperIntegerFieldTest`, `SampleView` |
| Any other jar | `test_library` | null / jar name | JUnit 4, the Vintage engine, Karibu-Testing and its mock servlet environment, Log4j 2, Surefire |
| JDK code with no non-JDK caller on the stack | `platform` | null / null | |
| The extractor (`logextract.jar`), and every lifecycle record | `harness` | null / `logextract.jar` | |
| A class without code source (generated class): the logger name is loaded as a class and classified; otherwise `org.vaadin.miki.*` is `app`, a known test-tool prefix (`org.junit.`, `org.apache.maven.surefire.`…) `test_library`, anything else `app_library` (`origin.resolution = logger_name`) | — | — | |

**Runtime and test-only libraries.** super-fields is a component library: the application that
uses it supplies Vaadin, so `vaadin-core` is a `provided` dependency, and the application's
classpath is the module's compile and provided dependencies. When the image is built,
`mvn dependency:build-classpath -DincludeScope=compile` (which covers the compile, provided and
system scopes) writes it to `/opt/logextract/app-classpath-superfields.txt`
([Dockerfile](Dockerfile)). A third-party jar listed there is `app_library`, any other jar
`test_library`. The Dockerfile fails the build if Vaadin Flow or `slf4j-api` is missing from that
file, or if Log4j 2, Karibu-Testing or JUnit is in it.

Consequences worth knowing:

- **Vaadin is application code, Karibu-Testing is not.** Vaadin Flow runs inside the mock exactly as
  it would in a servlet container, so its statements are `app_library` records in
  `app-logs.jsonl`. Karibu-Testing, which builds the mock (`MockVaadin.setup()`), is a test library:
  its console line `Auto-discovered views: …` is a `test_library` record in `harness-logs.jsonl`.
- **Log4j 2 is a test library.** It replaces `slf4j-simple` as the capture backend in test scope
  (section 7, decision 1). Its frames are logging plumbing and never become `caller`.
- **JUL records are classified by the code that logged.** `java.util.logging` and Commons Logging
  frames are plumbing, so a library statement made through them gets the library's origin.
- `caller` is the first stack frame outside logging, console and capture code (Log4j 2, SLF4J, JUL,
  Commons Logging and the extractor). For console lines it is the first frame outside `java.io`,
  `PrintStream` plumbing and `Throwable.printStackTrace`.
- Console lines written by a logging framework (JUL's `ConsoleHandler`) are not recorded a second
  time: the logging event itself is the record.

## 3. Process model

- **One test JVM.** The entrypoint starts one Maven invocation (`mvn surefire:test` on
  `superfields/pom.xml`). Upstream also has one Surefire fork (`forkCount=1`, `reuseForks=true`, not
  configured anywhere), and its tests share the JVM's static state (section 8;
  [P9](../../procedure/pitfalls.md)).
- `process.module` is `superfields`.
- Classes and methods run one after another on Surefire's main thread: super-fields configures no
  parallel execution, and Karibu-Testing runs Vaadin on the calling thread
  ([FINDINGS.md §2](FINDINGS.md#2-concurrency)). The class order is alphabetical (section 7,
  decision 3).
- `process.started_at` is when the extractor initialised in the JVM: the first log event or the
  start of the test plan, whichever comes first.
- **Background threads** would log into whatever node is active, with `attribution = "concurrent"`
  ([standard](../../log-record-standard/docs/sessions-and-lifecycle.md)). Neither the module nor
  the mock starts any ([FINDINGS.md §2](FINDINGS.md#2-concurrency)). Filter on
  `attribution = "test_thread"` for strict causality.

## 4. Session mapping

Every test is a JUnit 4 test, run by the JUnit Vintage engine on the JUnit Platform (section 7,
decision 2). `LogExtractListener`, a JUnit Platform `TestExecutionListener` found through
`ServiceLoader`, maps the test plan onto the standard's sessions:

```
process     the test JVM                         key  process:superfields
└── container   test class                       key  [engine:junit-vintage]/[runner:org.vaadin.miki.shared.dates.DatePatternTest]
    └── test        one test method               key  …/[runner:…DatePatternTest]/[test:noSeparatorMeansZeroPrefixedDayAndMonth(org.vaadin.miki.shared.dates.DatePatternTest)]
```

Tests declared in an abstract base class (`BaseTestsForIntegerNumbers`,
`BaseTestsForFloatingPointNumbers`, `AbstractTestForTextSelection`) run once in each concrete
subclass and get a session under that subclass's container. A JUnit 4 `Parameterized` or `Enclosed`
class would nest as further containers; the module has none ([FINDINGS.md §4](FINDINGS.md#4-tests)).

| `phase` | super-fields code in it |
|---|---|
| `before_all` | class initialisation; the module has no `@BeforeClass` or `@ClassRule` |
| `before_each` | test instance creation and `@Before`: in every Karibu class `MockVaadin.setup()` and the construction of the component under test. The number fields log their pattern and initial value here, and `DatePatternDelegateTest` builds a date picker with the default locale and loads `DatePatterns` |
| `test_body` | the `@Test` method |
| `after_each` | `@After` (`MockVaadin.tearDown()`) |
| `after_all` | between tests; the module has no `@AfterClass` |
| process scope | JVM start-up, discovery (the Vintage engine builds each class's runner while the test plan is built), shutdown |

**Phase boundaries.** JUnit 4 has no callback around the test method, so the boundaries between
`before_each`, `test_body` and `after_each` come from the harness's Java agent (section 7, decision
4). It writes `phase_started` (`test_body`) when JUnit invokes the `@Test` method and
`phase_started` (`after_each`) when that call returns or throws. When `@Before` fails, the body
never runs and `after_each` starts with the first `@After` method. With `PHASE_AGENT=false` every
test is recorded entirely in `test_body`.

**Outcomes.**

- A failed JUnit assumption gives `test_finished` `ABORTED`, with the assumption's message in
  `lifecycle.reason`.
- An `@Ignore`d test gets a `skipped` record with the `@Ignore` text as `reason`.
- A failing `@BeforeClass` gives a `FAILED` container; the Vintage engine does not report the
  class's tests (section 8).
- JUnit 4 tests produce no `reporting_entry` records.

## 5. `ext` fields of records

Present on every record:

| Field | Type | Purpose |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision), for timelines. Slightly negative for an event a logging backend stamped before the recorder started (section 8). |
| `logging_backend` | `log4j2` \| `jul` \| null | For `record_type = log`: the hook that captured the record. `log4j2` = Log4j 2 core (SLF4J 1.7 through `log4j-slf4j-impl`); `jul` = `java.util.logging` (Commons Logging 1.2 falls back to it, and code that calls JUL directly). `null` for every other record type. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`): the standard's `statement_id` without the template. `null` iff `caller` is `null`. |

**How `message_template` is filled.** For Log4j 2 it is the message's format string
(`Message.getFormat()`), with `message_arguments` its parameters. For JUL it is the raw message
(`{0}`-style placeholders, before resource bundles and `MessageFormat`), with its parameters;
`message` is the text JUL's own formatters print.

**Event key.** Use `location_id` as the event key; it equals one code location whatever the
message. `statement_id` distinguishes templates as well, which matters only for a statement whose
template is built at run time.

## 6. `run.json` `ext`

| Field | Purpose |
|---|---|
| `ext.phases[]` | The Maven invocation: `label` (`selected`, `all` or `unit`), `module` (`superfields`), `tests_filter` (the `-Dtest` value, `null` for Surefire's default includes) and `maven_exit_code`. Maven ignores test failures here, so a non-zero `maven_exit_code` is a build or fork error and makes the run incomplete (exit code 3). |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` without wildcards whose class did not run; non-empty means exit code 2. |

Project-specific values of the standard's `run.json` fields:

- `project_version`: the `<version>` of `superfields/pom.xml`, recorded when the image is built
  (`PROJECT_VERSION` overrides it); `git_commit` from the `GIT_COMMIT` build argument, since `.git`
  is not in the build context.
- `config`, besides the standard keys: `runtime_opts`, `maven_offline`, `modules`
  (`["superfields"]`), `root_log_level`, `phase_agent`, `test_engines` (`["junit-vintage"]`),
  `fork_count` (1) and `reuse_forks` (true).
- `selection.resolved`: the test classes that ran, fully qualified, in `suite` and `explicit` mode.
- `processes[]`: the test JVM. The run is `complete` only if it reached `plan_finished` with no gap
  in `seq` and Maven exited with 0.

## 7. Decisions

What the harness does differently from upstream's test command (CI runs `mvn -B package` on the
whole reactor, [FINDINGS.md §3](FINDINGS.md#3-build-and-runtime)), and why. They follow from the
[consequences in FINDINGS.md](FINDINGS.md#8-consequences). The sources are not changed; the edits of
decisions 1–3 are made to `superfields/pom.xml` inside the image by the [Dockerfile](Dockerfile),
and each fails the build if the upstream lines it relies on change.

1. **Log4j 2 as the capture backend.** Upstream binds SLF4J to `slf4j-simple` in test scope, which
   writes `INFO` and above of every logger to `System.err`. The image replaces it with
   `log4j-slf4j-impl` (the binding for SLF4J 1.7, the version the Vaadin BOM manages) and
   `log4j-core`, also in test scope, so the captured backend is the only SLF4J binding
   ([P3](../../procedure/pitfalls.md)). The test JVM gets
   [docker/log4j2-superfields.xml](docker/log4j2-superfields.xml) through
   `-Dlog4j2.configurationFile`. It has only the capture appender, so the `slf4j-simple` lines no
   longer appear on the console; the same events are records. **`org.vaadin.miki` is set to
   `LOG_LEVEL`, default `DEBUG`** (the standard's default; upstream, `slf4j-simple`'s `INFO`
   applies, so the `debug` statements of the number fields are not written). The root, which
   covers Vaadin, Atmosphere and Karibu-Testing, stays at `INFO`, upstream's level
   (`LOGEXTRACT_ROOT_LEVEL`).
2. **JUnit Platform with the Vintage engine.** `superfields` declares only JUnit 4, so upstream
   Surefire runs it with its JUnit 4 provider, which has no JUnit Platform listener. The image adds
   `junit-vintage-engine` to the test dependencies; Surefire then runs the same JUnit 4 tests on the
   JUnit Platform. The Vintage engine executes the same JUnit 4 runners. One visible side effect:
   the JUnit Platform prunes test-framework frames from the stack traces of test failures
   (section 8).
3. **Surefire pinned, class order fixed.** `superfields` does not configure Surefire, so its
   version comes from the Maven version's default bindings and `runOrder` is `filesystem`, an order
   that depends on the file system ([P2](../../procedure/pitfalls.md)). The image declares Surefire
   with a fixed version and `runOrder` `alphabetical` in the POM, so every run executes the classes
   in the same order. Because the tests share static state (section 8), the order is part of what
   the logs show.
4. **Phase agent.** JUnit 4 offers no hook between `@Before`, the test method and `@After`. The
   extractor jar is loaded as a Java agent (`-javaagent:logextract.jar`); with ByteBuddy (shaded
   into the jar) it adds advice to `org.junit.runners.model.FrameworkMethod#invokeExplosively`,
   through which JUnit 4 calls every `@Before`, `@Test`, `@After`, `@BeforeClass` and `@AfterClass`
   method, and writes `phase_started` records at the `@Test` method's boundaries.
   `PHASE_AGENT=false` turns it off.
5. **JUL hook.** Commons Logging 1.2 (a dependency of Vaadin) finds no Log4j 1 and falls back to
   `java.util.logging`, which super-fields configures nowhere. The harness passes
   [docker/jul-logging.properties](docker/jul-logging.properties) with
   `-Djava.util.logging.config.file`: the JDK's default configuration (console handler, root at
   `INFO`) plus `logextract.JulHandler` on the root logger. JUL is not bridged to Log4j, so the JUL
   levels stay upstream's and `LOG_LEVEL` does not apply to them.
6. **Default locale `en_US`.** `DatePatternDelegateTest` builds a `SuperDatePicker` with
   `Locale.getDefault()`, and `SuperDatePickerI18n` then logs which keys the resource bundle of that
   locale overrides, or a warning if none matches
   ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)). The test JVM gets
   `-Duser.language=en -Duser.country=US`, so this record does not depend on the container's
   locale settings. The other tests set `pl_PL` explicitly.
7. **Only the module in scope is built.** The image copies only `superfields/` from the upstream
   checkout and builds it from its own POM, which has no parent. The root `pom.xml` would also build
   `demo-v14`, which needs Vaadin's front-end build and has no tests
   ([SURVEY.md](SURVEY.md#decision)).
8. **How tests are started.** Main and test classes are compiled when the image is built
   (`mvn test-compile`); a run executes `mvn -o surefire:test`, so nothing is compiled or
   downloaded. The extractor is added with `-Dmaven.test.additionalClasspath`, the JVM options with
   `-DargLine`. `-Dmaven.test.failure.ignore=true` keeps Maven's exit code for build errors (the
   exit code is computed from the records, [P7](../../procedure/pitfalls.md)). With an empty
   `TEST_CLASSES` the harness passes no `-Dtest`, so the selection is upstream's: Surefire's default
   includes. The module has no Failsafe / `*IT` tests, so `TEST_SCOPE=it` selects nothing.
9. **Runtime.** JDK 11, the only JDK of upstream's CI, and a fixed Maven version, both named by
   `MAVEN_IMAGE` in the [Dockerfile](Dockerfile). `RUNTIME_OPTS` (default empty) adds options to the
   test JVM.
10. **Clean state per container.** The image build ends with a warm-up run (two classes, online)
    that puts Surefire's JUnit Platform provider into the local repository; its output, Surefire's
    reports and the temporary files the Vaadin mock leaves in `/tmp` are deleted afterwards, and the
    build fails if anything else is left in `/tmp` (apart from the JVM's performance-data directory). Runs in the same container see the files the
    earlier runs left behind (section 8).

## 8. Known gaps

- **Component construction before the test body.** Every Karibu class sets up the mock and builds
  the component in `@Before`, so the records of construction (the number fields' pattern and
  initial value) fall in `before_each`; a filter on `test_body` alone drops them.
- **Once-per-JVM records.** Some records belong to whichever test first reaches the code, not to a
  test that causes them ([P10](../../procedure/pitfalls.md)):
  - Vaadin's notice `Vaadin is running in DEBUG MODE` is logged by the first deployment
    configuration of the JVM (`DefaultDeploymentConfiguration` guards it with a static flag), so it
    falls in `before_each` of the first test that calls `MockVaadin.setup()`;
  - the static initialiser of `DatePatterns` logs `DatePattern`'s separator warning twice, in
    `before_each` of the first test that loads the class (`DatePatternDelegateTest`;
    [FINDINGS.md §5](FINDINGS.md#5-logging)).

  A selection that changes the set or the order of classes moves these records to another test.
- **State shared between tests.** Karibu keeps the mock in thread-locals; the two collection test
  classes set it up and never tear it down, so it stays until the next `MockVaadin.setup()`
  replaces it ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)).
- **Files left between runs.** Karibu-Testing writes a new temporary file
  (`/tmp/flow-build-info<random>json`) on every `MockVaadin.setup()`, from which Vaadin reads its
  build information, and never deletes it. The files accumulate in a container across runs; each
  set-up writes and uses its own file.
- **Default locale.** The record of `SuperDatePickerI18n` in `DatePatternDelegateTest` reflects the
  locale the harness sets (section 7, decision 6), not the locale of upstream's CI runner.
- **Vaadin and Karibu at `INFO`.** The root level stays upstream's `INFO`
  (`LOGEXTRACT_ROOT_LEVEL`), so the debug output of Vaadin Flow and Karibu-Testing is not written.
  A lower root level records it, at a much higher volume ([P13](../../procedure/pitfalls.md)).
- **Failing `@BeforeClass`.** The Vintage engine reports the class as a FAILED container but does
  not report its tests at all: they count in `tests_found` but get no session and no outcome.
- **Pruned stack traces of test failures.** The JUnit Platform removes framework frames from
  failure stack traces (`junit.platform.stacktrace.pruning.enabled`, on by default); the
  `exception` of a `test_finished` record holds only the frames down to the test method. Logged
  exceptions are not affected.
- **`timestamp_order`.** An event a logging backend stamped before the recorder existed gets a
  later `seq` but an earlier timestamp ([P6](../../procedure/pitfalls.md)). `timestamp` is the wall
  clock, which in a container's virtual machine can step back by a fraction of a millisecond. The
  validator then warns about `timestamp_order`. Order records by `seq`, never by `timestamp`.
- **Timeouts.** A test with `@Test(timeout=…)` or a `Timeout` rule would run its body on another
  thread (`concurrent` attribution, no phase boundaries); the module has none.
- **Outside the test JVM.** Maven, Surefire's reporting and native JVM output (crash reports, GC
  logs, HotSpot warnings written to the file descriptors) are not recorded; what reaches the
  container's console is in `raw/console.log`.
- **Tests the whole suite includes that cannot run reproducibly:** none known from the sources
  ([FINDINGS.md §8](FINDINGS.md#8-consequences)).
