# hakunapi: the extension of the log-record standard

What the hakunapi harness adds to the [log-record standard](../../log-record-standard/README.md).
The base record, the output files, the routing into `app-logs.jsonl` / `harness-logs.jsonl`, sessions,
phases, lifecycle events and `run.json` are defined there and not repeated here:
[record fields and routing](../../log-record-standard/docs/record.md),
[sessions and lifecycle events](../../log-record-standard/docs/sessions-and-lifecycle.md),
[output files and `run.json`](../../log-record-standard/docs/output-files.md). How to build, run and
read the output: [USAGE.md](USAGE.md).

## 1. Extension

- Name and version: `hakunapi/1.0.0` (`schema_extension`), on base `1.0.0`; `project` is
  `hakunapi`.
- Schema: [schema/log-record.schema.json](schema/log-record.schema.json), authoritative where it and
  this page disagree. For the validator it is registered as
  `log-record-standard/extensions/hakunapi.schema.json`.
- Capture code: [extractor/](extractor/), reported as `harness` `logextract` in `run.json` (version
  in [extractor/pom.xml](extractor/pom.xml)).
- What it adds:
  - three fields under `ext` on every record: `elapsed_ms`, `logging_backend` and `location_id`
    (section 5);
  - narrower base values: `process.module` is one of the Maven artifactIds whose tests run
    (section 3), and `test.engine` is always `junit-vintage` (only JUnit 4 tests, section 4);
  - `run.json` `ext`: the Maven invocations and the names of a selection that matched nothing
    (section 6).
- Why:
  - hakunapi and `hakunapi-core` build many messages by concatenation, and the GeoPackage source
    logs the whole SQL statement as rendered by the driver (`LOG.info(ps.toString())`). For those,
    `message_template` carries data, so the standard's `statement_id` changes with it;
    `location_id` is the stable event key ([P5](../../procedure/pitfalls.md),
    [FINDINGS.md §7](FINDINGS.md#7-pitfalls)).
  - The application logs through two backends: SLF4J and the Log4j APIs into Log4j 2, and
    `java.util.logging` for Jersey, HK2 and GeoTools. `logging_backend` says which hook produced a
    record ([P4](../../procedure/pitfalls.md)).
  - `elapsed_ms` places records on a timeline of their test JVM.
- Not added: hakunapi uses no SLF4J markers, MDC or fluent key/value API
  ([FINDINGS.md §5](FINDINGS.md#5-logging)), so the extension has no fields for them. A record
  still carries whatever a library puts into Log4j's context map, in the base field `context`.

## 2. Origin rules

The emitting code is located from its class's code source, as the
[standard's routing](../../log-record-standard/docs/record.md#routing-app-vs-harness) requires. Package
and logger names cannot be used: hakunapi's test classes share the `fi.nls.hakunapi` packages with
the code they test, and the test data source of the integration tests
(`fi.nls.hakunapi.source.HakunaTestSource`) lives in a production package.

| Code location | `origin.category` | `origin.module` / `origin.artifact` | Example |
|---|---|---|---|
| `<module>/target/classes` of the module whose tests run | `app` | the module's artifactId / `classes` | `fi.nls.hakunapi.simple.webapp.jakarta.HakunaContextListener` in its own module's tests |
| A jar of a hakunapi module in the local Maven repository (`fi/nls/hakunapi/<artifactId>/`), whatever its Maven scope, including the `-classes` jar of `hakunapi-simple-webapp-jakarta` | `app` | artifactId / jar name | `hakunapi-core` (`HakunaConfigParser`), `hakunapi-simple-servlet-jakarta`, `hakunapi-proj-gt` |
| A third-party jar on the runtime classpath of the application the module's tests run (section below) | `app_library` | null / jar name | HikariCP, GeoTools, Jersey, HK2, Log4j 2 in the webapp modules |
| `<module>/target/test-classes`, anything loaded from `src/test`, and the `-tests` jars of hakunapi modules | `test` | artifactId / `test-classes` | `OgcApiFeaturesPart1CoreTest`, `HakunaTestSource` |
| Any other jar | `test_library` | null / jar name | JUnit 4, the Vintage engine, Mockito, the Jersey test framework, Surefire |
| JDK code with no non-JDK caller on the stack | `platform` | null / null | |
| The extractor (`logextract.jar`), and every lifecycle record | `harness` | null / `logextract.jar` | |
| A class without code source (generated class): the logger name is loaded as a class and classified; otherwise `fi.nls.hakunapi.*` is `app`, a known test-tool prefix (`org.junit.`, `org.mockito.`, `org.apache.maven.surefire.`…) `test_library`, anything else `app_library` (`origin.resolution = logger_name`) | — | — | |

**Every hakunapi module is application code.** The modules in scope run code of many other
hakunapi modules (`hakunapi-core`, the GeoPackage reader, the servlet resources, the projection
module), and none of them is test tooling. They count as `app`, with their artifactId in
`origin.module`, even where the POM declares them in test scope: `hakunapi-proj-gt` is a test
dependency of `hakunapi-source-gpkg` only because `HakunaConfigParser` instantiates the GeoTools
projection factory by default and the module does not declare it for production use
([FINDINGS.md §2](FINDINGS.md#2-concurrency)). Filter on `origin.module` for the statements of one
module.

**Runtime and test-only libraries.** When the image is built, `mvn dependency:build-classpath
-DincludeScope=runtime` writes the runtime classpath of every module in scope; the
[Dockerfile](Dockerfile) keeps one file per module in `/opt/logextract/app-classpath-<module>.txt`.
A third-party jar listed in the file of the module whose tests run is `app_library`, any other jar
`test_library`. `hakunapi-simple-webapp-test-jakarta` tests `hakunapi-simple-webapp-jakarta`, so
its file joins the runtime classpaths of both modules: the webapp's own dependencies reach the test
module only through its test-scoped `-classes` jar.

Consequences worth knowing:

- **The test data source is test code.** The integration tests replace the database source with
  `HakunaTestSource` through `db.classes`. Its statements, and those of
  `HakunaTestSourceSchemaParser`, are `test` records in `harness-logs.jsonl`, although the
  application calls them.
- **Log4j 2 in `hakunapi-source-gpkg` is a test library.** That module has no SLF4J provider of its
  own; the harness adds Log4j 2 to its test dependencies as the capture backend (section 7,
  decision 3). Its frames are logging plumbing and never become `caller`; if Log4j logged on its
  own behalf there, it would be `test_library`.
- **JUL records are classified by the code that logged.** `java.util.logging` frames are plumbing,
  so a Jersey or GeoTools statement is `app_library` and lands in `app-logs.jsonl`, while a JDK
  logger called from hakunapi code gets that code's origin (`origin.resolution =
  platform_caller`).
- `caller` is the first stack frame outside logging, console and capture code (Log4j 2, the
  Log4j 1.2 API, SLF4J, JUL, JCL and the extractor). For console lines it is the first frame outside
  `java.io`, `PrintStream` plumbing and `Throwable.printStackTrace`.
- Console lines written by a logging framework (Log4j's console appenders, JUL's
  `ConsoleHandler`) are not recorded a second time: the logging event itself is the record.

## 3. Process model

- **One test JVM per Maven module**, one after another: the entrypoint starts one Maven invocation
  (`mvn surefire:test -pl <module>`) per module in `TEST_MODULES`, in reactor order. Upstream also
  has one Surefire fork per module (`forkCount=1`, `reuseForks=true`, not configured anywhere), and
  the system properties the tests set and never clear would leak between modules if they shared a
  JVM ([P9](../../procedure/pitfalls.md), [FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)).
- `process.module` is the artifactId of the module whose tests the JVM runs; the extension schema
  lists the allowed values. `hakunapi-simple-webapp-test-jakarta` holds the integration tests of
  `hakunapi-simple-webapp-jakarta`, so both JVMs test the webapp.
- Within a JVM, classes and methods run one after another on Surefire's main thread: hakunapi
  configures no parallel execution ([FINDINGS.md §2](FINDINGS.md#2-concurrency)).
- `process.started_at` is when the extractor initialised in the JVM: the first log event or the
  start of the test plan, whichever comes first.
- **Background threads** log into whatever node is active in their JVM, with
  `attribution = "concurrent"` ([standard](../../log-record-standard/docs/sessions-and-lifecycle.md)).
  The candidates are HikariCP's connection-adder and housekeeping threads in
  `hakunapi-source-gpkg`, which outlive the test that opened the pool, and any threads of GeoTools'
  EPSG database there. At the default levels they write nothing (section 8). Jersey's in-memory
  connector is not one of them: it serves each request on the test thread
  ([FINDINGS.md §2](FINDINGS.md#2-concurrency)). Filter on `attribution = "test_thread"` for strict
  causality.

## 4. Session mapping

Every test of the modules in scope is a JUnit 4 test, run by the JUnit Vintage engine on the JUnit
Platform (section 7, decision 1). `LogExtractListener`, a JUnit Platform `TestExecutionListener`
found through `ServiceLoader`, maps the test plan onto the standard's sessions:

```
process     one test JVM (one Maven module)      key  process:<module>
└── container   test class                       key  [engine:junit-vintage]/[runner:fi.nls.hakunapi.source.gpkg.GpkgSimpleSourceTest]
    └── test        one test method               key  …/[runner:…GpkgSimpleSourceTest]/[test:testReadingFeatures(fi.nls.hakunapi.source.gpkg.GpkgSimpleSourceTest)]
```

A JUnit 4 `Parameterized` or `Enclosed` class would nest as further containers; the modules in
scope have none ([FINDINGS.md §4](FINDINGS.md#4-tests)).

| `phase` | hakunapi code in it |
|---|---|
| `before_all` | class initialisation, `@BeforeClass` (`GpkgSimpleSourceTest.setup`: configuration and source, no connection), `@ClassRule` |
| `before_each` | test instance creation, `@Rule` set-up (`TemporaryFolder` in `UnknownSridStartupTest`), `@Before`. For the `JerseyTest` classes this is where the **whole service starts**: `JerseyTest`'s constructor calls `configure()`, which runs `HakunaContextListener.contextInitialized` and builds the JAX-RS application, and `JerseyTest.setUp` (`@Before`) starts the in-memory container |
| `test_body` | the `@Test` method, including the requests it sends to the in-memory service |
| `after_each` | `@After` (`JerseyTest.tearDown` stops the container), `@Rule` tear-down |
| `after_all` | between tests, `@AfterClass`, `@ClassRule` tear-down |
| process scope | JVM start-up, discovery (the Vintage engine builds each class's runner while the test plan is built), shutdown |

**Why the service start-up belongs to the test.** JUnit 4 builds a new test instance for every
test method, inside the test's own execution, so `configure()` and the start-up statements of
`HakunaContextListener` run once per test method and are recorded in that test's session, in
`before_each` ([P10](../../procedure/pitfalls.md), [FINDINGS.md §4](FINDINGS.md#4-tests)). They are
the application's logs for that test.

**Phase boundaries.** JUnit 4 has no callback around the test method, so the boundaries between
`before_each`, `test_body` and `after_each` come from the harness's Java agent (section 7, decision
2). It writes `phase_started` (`test_body`) when JUnit invokes the `@Test` method and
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
| `logging_backend` | `log4j2` \| `jul` \| null | For `record_type = log`: the hook that captured the record. `log4j2` = Log4j 2 core (SLF4J through `log4j-slf4j2-impl`, the Log4j 2 API, the Log4j 1.2 API); `jul` = `java.util.logging` (Jersey, HK2, GeoTools). `null` for every other record type. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`): the standard's `statement_id` without the template. `null` iff `caller` is `null`. |

**How `message_template` is filled.** For Log4j 2 it is the message's format string
(`Message.getFormat()`), with `message_arguments` its parameters. For JUL it is the raw message
(`{0}`-style placeholders, before resource bundles and `MessageFormat`), with its parameters;
`message` is the text JUL's own formatters print.

**Why `location_id`.** For statements that concatenate values into the message
(`LOG.info("Source: " + … + " instance " + source)`, `LOG.info("collection " + …)`,
`LOG.info(ps.toString())`), `message_template` is the rendered text, so one code location yields
many `statement_id` values. Use `location_id` as the event key; use `statement_id` only when the
template matters.

## 6. `run.json` `ext`

| Field | Purpose |
|---|---|
| `ext.phases[]` | One entry per Maven invocation, in run order: `label` (`selected`, `all` or `unit`), `module` (artifactId), `tests_filter` (the `-Dtest` value, `null` for Surefire's default includes) and `maven_exit_code`. Maven ignores test failures here, so a non-zero `maven_exit_code` is a build or fork error and makes the run incomplete (exit code 3). |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` without wildcards whose class ran in no module; non-empty means exit code 2. |

Project-specific values of the standard's `run.json` fields:

- `project_version`: the `<version>` of the root `pom.xml`, recorded when the image is built
  (`PROJECT_VERSION` overrides it); `git_commit` from the `GIT_COMMIT` build argument, since `.git`
  is not in the build context.
- `config`, besides the standard keys: `runtime_opts`, `maven_offline`, `modules` (`TEST_MODULES`),
  `root_log_level`, `phase_agent`, `test_engines` (`["junit-vintage"]`), `fork_count` (1) and
  `reuse_forks` (true).
- `selection.resolved`: the test classes that ran, fully qualified, in `suite` and `explicit` mode.
- `processes[]`: one entry per test JVM, ordered by `started_at`. The run is `complete` only if every
  JVM reached `plan_finished` with no gap in `seq`, every Maven invocation exited with 0 and at
  least one JVM started.

## 7. Decisions

What the harness does differently from upstream's test command (CI runs
`mvn --batch-mode --update-snapshots verify` on the whole reactor,
[FINDINGS.md §3](FINDINGS.md#3-build-and-runtime)), and why. They follow from the
[consequences in FINDINGS.md](FINDINGS.md#8-consequences). The sources of the modules are not
changed; the two POM edits of decisions 1 and 3 are made inside the image by the
[Dockerfile](Dockerfile), and each fails the build if the upstream lines it relies on change.

1. **JUnit Platform with the Vintage engine in every module.** `hakunapi-source-gpkg` and
   `hakunapi-simple-webapp-jakarta` declare only JUnit 4, so upstream Surefire runs them with its
   JUnit 4 provider, which has no JUnit Platform listener. The image adds `junit-vintage-engine`, in
   the version `hakunapi-simple-webapp-test-jakarta` already declares, to their test dependencies;
   Surefire then runs the same JUnit 4 tests on the JUnit Platform, as it already does for the
   integration-test module. The Vintage engine executes the same JUnit 4 runners. One visible side
   effect: the JUnit Platform prunes test-framework frames from the stack traces of test failures
   (section 8).
2. **Phase agent.** JUnit 4 offers no hook between `@Before`, the test method and `@After`. The
   extractor jar is loaded as a Java agent (`-javaagent:logextract.jar`); with ByteBuddy (shaded
   into the jar) it adds advice to `org.junit.runners.model.FrameworkMethod#invokeExplosively`,
   through which JUnit 4 calls every `@Before`, `@Test`, `@After`, `@BeforeClass` and `@AfterClass`
   method, and writes `phase_started` records at the `@Test` method's boundaries.
   `PHASE_AGENT=false` turns it off.
3. **A capture backend for `hakunapi-source-gpkg`.** Upstream, that module's test classpath has no
   SLF4J provider, so SLF4J falls back to its no-operation provider and none of its statements is
   written ([FINDINGS.md §5](FINDINGS.md#5-logging)). The image adds `log4j-slf4j2-impl` and
   `log4j-core`, in the versions the root `pom.xml` manages, to its test dependencies, and the
   module's Log4j 2 configuration has only the capture appender, so its console output stays as
   upstream's ([docker/log4j2-hakunapi-source-gpkg.xml](docker/log4j2-hakunapi-source-gpkg.xml)).
   This is the one place where the harness makes the application log more than upstream does: the
   module's statements exist in the code and run, but upstream discards them.
4. **Log4j 2 configuration.** Each test JVM gets its own file through `-Dlog4j2.configurationFile`
   ([docker/](docker/)): for the webapp modules a copy of the file Log4j 2 finds on that classpath
   upstream (`log4j2.xml` of the webapp, `log4j2-test.xml` of the integration tests), with the
   capture appender added. **`fi.nls.hakunapi` is set to `LOG_LEVEL`, default `DEBUG`** (the
   standard's default; upstream, the root level `INFO` applies, so the `debug` statements of
   `HakunaContextListener` are not written). `fi.nls.hakunapi.telemetry` keeps the level
   `log4j2-test.xml` sets explicitly. The root stays at `INFO`, upstream's level
   (`LOGEXTRACT_ROOT_LEVEL`).
5. **JUL hook.** Jersey, HK2 and GeoTools log through `java.util.logging`, which hakunapi configures
   nowhere. The harness passes [docker/jul-logging.properties](docker/jul-logging.properties) with
   `-Djava.util.logging.config.file`: the JDK's default configuration (console handler, root at
   `INFO`) plus `logextract.JulHandler` on the root logger. JUL is not bridged to Log4j, so the JUL
   levels stay upstream's and `LOG_LEVEL` does not apply to them.
6. **How tests are started.** Main and test classes of the modules in scope and of the modules they
   depend on are compiled and installed when the image is built (`mvn install -am -DskipTests`); a
   run executes `mvn -o surefire:test -pl <module>` per module, so nothing is compiled or
   downloaded. The extractor is added with `-Dmaven.test.additionalClasspath`, the JVM options with
   `-DargLine`. `-Dmaven.test.failure.ignore=true` lets every module run when tests fail (the exit
   code is computed from the records, [P7](../../procedure/pitfalls.md));
   `-DfailIfNoTests=false` and `-Dsurefire.failIfNoSpecifiedTests=false` let a selection match
   nothing in some modules (unmatched names are reported in `ext.unmatched_selection`).
7. **One test JVM per module, in reactor order** (section 3; [P9](../../procedure/pitfalls.md)).
   Upstream's suite is Surefire's default includes in every module; with an empty `TEST_CLASSES`
   the harness passes no `-Dtest`, so the selection is the same. The modules have no Failsafe /
   `*IT` tests, so `TEST_SCOPE=it` selects nothing.
8. **Runtime.** The newest JDK of upstream's CI matrix
   (`.github/workflows/build-and-test.yml`), named by `MAVEN_IMAGE` in the [Dockerfile](Dockerfile);
   the code is compiled for the release the root `pom.xml` sets, as upstream. `RUNTIME_OPTS`
   (default empty) adds options to the test JVMs.
9. **Environment.** The container sets none of the `HAKUNA*` variables that
   `HakunaContextListener` reads before system properties, so `HakunaContextListenerTest` runs as on
   a CI runner ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)).
10. **Clean state per container.** The image build ends with a warm-up run (one class per module,
    online) that puts Surefire's JUnit Platform provider into the local repository; its output and
    Surefire's reports are deleted afterwards. Runs in the same container see the files the earlier
    runs left behind (section 8).

## 8. Known gaps

- **Service start-up before the test body.** In the `JerseyTest` classes the start-up statements
  of every test fall in `before_each` of that test (section 4); a filter on `test_body` alone drops
  them.
- **Background threads.** Records of library threads (section 3) are attributed to whatever node is
  active when they log, with `attribution = "concurrent"`. HikariCP's threads in
  `hakunapi-source-gpkg` run until the JVM exits and log on their own schedule. With
  `com.zaxxer.hikari` at the root level `INFO` (the default, `LOGEXTRACT_ROOT_LEVEL`) they write
  nothing; at a lower root level their records vary in number and position between runs. Pool
  start-up statements on the test thread belong to whichever `GpkgSimpleSourceTest` method runs
  first.
- **State shared between tests.** `HakunaContextListenerTest` and the integration tests set system
  properties they never clear (`HAKUNA_APPLICATION_JSON`, `hakuna.config.path`), so the outcome and
  the logs of a test can depend on which tests ran before it in the same JVM
  ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)). A selection that
  changes the order or the set of classes can change them.
- **Files left between runs.** `sqlite-jdbc` extracts its native library and GeoTools unpacks its
  EPSG database into the temporary directory on first use. Later runs in the same container find
  them there, so a library's first-use logging can differ between the first and later runs.
- **Jersey traffic logging is not written.** The `JerseyTest` classes enable
  `TestProperties.LOG_TRAFFIC` and `DUMP_ENTITY`, but Jersey's `LoggingFeature` logs at `FINE` by
  default, below JUL's `INFO`, upstream as in the harness (section 7, decision 5). The requests are
  visible only through what hakunapi and the tests log.
- **Log4j 2 status messages** (`status="INFO"` in the webapp's configuration) are written to the
  console by Log4j's own code, so they count as logging-framework console output and are not
  recorded. They are in `raw/console.log`.
- **Concatenated messages.** For statements that build their text with `+` or log
  `ps.toString()`, `message_template` equals the rendered message and `message_arguments` is
  empty; see section 5 for the stable key.
- **Run-specific values in messages.** Absolute paths of test resources and `TemporaryFolder`
  directories, default `toString()` object identities (`" instance " + source`, the SQLite
  connection in HikariCP's "Added connection"), and timestamps appear in message texts. HikariCP's
  statement proxies print their identity hash in decimal (`HikariProxyPreparedStatement@<decimal>
  wrapping …`), unlike `Object.toString()`'s hexadecimal, and the GeoJSON responses the integration
  tests log carry the time of the response (`"timeStamp"`). Mask them
  ([standard masks](../../log-record-standard/docs/comparing-runs.md)) when comparing texts.
- **Failing `@BeforeClass`.** The Vintage engine reports the class as a FAILED container but does
  not report its tests at all: they count in `tests_found` but get no session and no outcome.
- **Pruned stack traces of test failures.** The JUnit Platform removes framework frames from
  failure stack traces (`junit.platform.stacktrace.pruning.enabled`, on by default); the
  `exception` of a `test_finished` record holds only the frames down to the test method. Logged
  exceptions are not affected.
- **`timestamp_order`.** An event a logging backend stamped before the recorder existed gets a
  later `seq` but an earlier timestamp ([P6](../../procedure/pitfalls.md)), and with concurrent
  threads `timestamp` can go backwards in `seq` order. It can also go backwards between two
  consecutive events of one thread: `timestamp` is the wall clock, and the wall clock of the
  container's virtual machine can step back by a fraction of a millisecond. The validator then
  warns about `timestamp_order` in a run with no concurrency at all. Order records by `seq`, never
  by `timestamp`.
- **Timeouts.** A test with `@Test(timeout=…)` or a `Timeout` rule would run its body on another
  thread (`concurrent` attribution, no phase boundaries).
- **Outside the test JVMs.** Maven, Surefire's reporting and native JVM output (crash reports, GC
  logs, HotSpot warnings written to the file descriptors) are not recorded; what reaches the
  container's console is in `raw/console.log`.
- **Tests the whole suite includes that cannot run reproducibly:** none known from the sources. The
  ignored `PostGISSimpleSourceTest#testAbsolutePath` is in an excluded module
  ([FINDINGS.md §9](FINDINGS.md#9-decision)).
