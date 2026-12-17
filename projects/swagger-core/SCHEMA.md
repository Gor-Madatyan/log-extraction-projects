# swagger-core: the extension of the log-record standard

What the swagger-core harness adds to the [log-record standard](../../log-record-standard/README.md).
The base record, the output files, the routing into `app-logs.jsonl` / `harness-logs.jsonl`, sessions,
phases, lifecycle events and `run.json` are defined there and not repeated here:
[record fields and routing](../../log-record-standard/docs/record.md),
[sessions and lifecycle events](../../log-record-standard/docs/sessions-and-lifecycle.md),
[output files and `run.json`](../../log-record-standard/docs/output-files.md). How to build, run and
read the output: [USAGE.md](USAGE.md).

## 1. Extension

- Name and version: `swagger-core/1.0.0` (`schema_extension`), on base `1.0.0`; `project` is
  `swagger-core`.
- Schema: [schema/log-record.schema.json](schema/log-record.schema.json), authoritative where it and
  this page disagree. For the validator it is registered as
  `log-record-standard/extensions/swagger-core.schema.json`.
- Capture code: [extractor/](extractor/), reported as `harness` `logextract` in `run.json` (version
  in [extractor/pom.xml](extractor/pom.xml)).
- What it adds:
  - three fields under `ext` on every record: `elapsed_ms`, `logging_backend` and `location_id`
    (section 5);
  - narrower base values: `process.module` is one of the Maven artifactIds whose tests run
    (section 3), and `test.engine` is always `testng` (section 4);
  - `run.json` `ext`: the Maven invocations, the names of a selection that matched nothing, and the
    tests the harness never runs (section 6).
- Why:
  - swagger-core builds many messages from data: `String.format("resolve %s", …)` and
    `"defineModel %s %s"` in `ModelConverterContextImpl`, the whole pretty-printed JSON or YAML
    document that `PrettyPrintHelper.emit` logs, and `"…: " + e.getMessage()` in the catch blocks of
    `swagger-integration` and `swagger-jaxrs2`. For those, `message_template` carries data, so the
    standard's `statement_id` changes with it; `location_id` is the stable event key
    ([P5](../../procedure/pitfalls.md), [FINDINGS.md §7](FINDINGS.md#7-pitfalls)).
  - The tests log through two backends: SLF4J into Logback (swagger-core's own statements, and Weld
    through JBoss Logging), and `java.util.logging` (Jersey and the other libraries that use it).
    `logging_backend` says which hook produced a record ([P4](../../procedure/pitfalls.md)).
  - `elapsed_ms` places records on a timeline of their test JVM.
- Not added: swagger-core uses no SLF4J markers, MDC or fluent key/value API
  ([FINDINGS.md §5](FINDINGS.md#5-logging)), so the extension has no fields for them. A record
  still carries whatever a library puts into Logback's MDC, in the base field `context`.

## 2. Origin rules

The emitting code is located from its class's code source, as the
[standard's routing](../../log-record-standard/docs/record.md#routing-app-vs-harness) requires. Package
and logger names cannot be used: the test classes and their fixtures share the `io.swagger.v3`
packages with the code they test, and the harness's Logback configuration sets one level for all of
`io.swagger`.

| Code location | `origin.category` | `origin.module` / `origin.artifact` | Example |
|---|---|---|---|
| `<module>/target/classes` of the module whose tests run | `app` | the module's artifactId / `classes` | `io.swagger.v3.core.converter.ModelConverterContextImpl` in the tests of `swagger-core` |
| A jar of a reactor module in the local Maven repository (`io/swagger/core/v3/<artifactId>/`), not a `-tests` jar | `app` | artifactId / jar name | `swagger-core`, `swagger-integration` and `swagger-models` in the tests of `swagger-jaxrs2` |
| A third-party jar on the runtime classpath of the module whose tests run (section below) | `app_library` | null / jar name | Jackson, ClassGraph, SnakeYAML, commons-lang3 |
| `<module>/target/test-classes`, anything loaded from `src/test`, and the `-tests` jars of reactor modules | `test` | artifactId / `test-classes` or jar name | `ModelConverterTest`, the fixture models under `src/test/java`, `SwaggerTestBase` |
| Any other jar | `test_library` | null / jar name | TestNG, Mockito, Logback, Jersey, Weld, Arquillian, Surefire |
| JDK code with no non-JDK caller on the stack | `platform` | null / null | |
| The extractor (`logextract.jar`), and every lifecycle record | `harness` | null / `logextract.jar` | |
| A class without code source (generated class): the logger name is loaded as a class and classified; if that fails, `unknown` (`origin.resolution = unresolved`), or `harness` for a `logextract` logger | — | — | |

**Every reactor module is application code.** The tests of `swagger-jaxrs2` run the production
code of `swagger-core`, `swagger-integration` and `swagger-models` from their installed jars. Their
statements are `app`, with the module's artifactId in `origin.module`, although no test of
`swagger-integration` runs (the module is out of scope, [FINDINGS.md §9](FINDINGS.md#9-decision)).
Filter on `origin.module` for the statements of one module. The reactor modules are listed in the
[Dockerfile](Dockerfile) (`app-modules.txt`).

**Runtime and test-only libraries.** When the image is built, `mvnw dependency:build-classpath
-DincludeScope=runtime` writes the runtime classpath of each module in scope; the
[Dockerfile](Dockerfile) keeps one file per module in `/opt/logextract/app-classpath-<module>.txt`.
A third-party jar listed in the file of the module whose tests run is `app_library`, any other jar
`test_library`.

Consequences worth knowing:

- **Logback is a test library.** Both modules declare it `provided`, so it is not a runtime
  dependency of the published jars. Its frames are logging plumbing and never become `caller`; if
  Logback logged on its own behalf, it would be `test_library`.
- **Jersey, Weld and the JAX-RS API are test libraries in `swagger-jaxrs2`.** The module declares
  them in `test` or `provided` scope. Their log records go to `harness-logs.jsonl`.
- **JUL records are classified by the code that logged.** `java.util.logging` frames are plumbing,
  so a Jersey statement is `test_library`, while a JDK logger called from swagger-core code gets that
  code's origin (`origin.resolution = platform_caller`).
- `caller` is the first stack frame outside logging, console and capture code (Logback, SLF4J, JUL,
  JBoss Logging, JCL, Log4j and the extractor). For console lines it is the first frame outside
  `java.io`, `PrintStream` plumbing, Surefire and `Throwable.printStackTrace`.
- Console lines written by a logging framework (Logback's console appender, JUL's `ConsoleHandler`)
  are not recorded a second time: the logging event itself is the record.

## 3. Process model

- **One test JVM per Maven module**, one after another: the entrypoint starts one Maven invocation
  (`mvnw surefire:test -pl modules/<module>`) per module, `swagger-core` first, then
  `swagger-jaxrs2`. In explicit mode a module none of whose test classes is selected gets no
  invocation and no JVM. Upstream, `swagger-core` also has one Surefire fork, and the static state
  its tests leave behind ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging))
  stays within that module's JVM ([P9](../../procedure/pitfalls.md)). `swagger-jaxrs2` runs in a fork
  of its own instead of in the Maven process (section 7, decision 1).
- `process.module` is the artifactId of the module whose tests the JVM runs; the extension schema
  lists the allowed values.
- Within a JVM, Surefire's TestNG provider runs all classes of the module as one TestNG suite with
  one `<test>`, sequentially on the main thread: swagger-core configures no parallel execution
  ([FINDINGS.md §2](FINDINGS.md#2-concurrency)).
- `process.started_at` is when the extractor initialised in the JVM: the first log event or the
  first TestNG callback, whichever comes first.
- **Background threads** would log into whatever node is active in their JVM, with
  `attribution = "concurrent"` ([standard](../../log-record-standard/docs/sessions-and-lifecycle.md)).
  The one test that starts threads, `SpecFilterTest#cloneEverythingConcurrent`, is not run
  (section 7, decision 2). Weld, booted by Arquillian in `CDIAutodiscoveryTest`, deploys and logs on
  the test thread. Filter on `attribution = "test_thread"` for strict causality.

## 4. Session mapping

Every test of the modules in scope is a TestNG test, run by Surefire's TestNG provider.
`TestNgListener`, registered with TestNG through `ServiceLoader`
([META-INF/services](extractor/src/main/resources/META-INF/services/org.testng.ITestNGListener)),
maps the run onto the standard's sessions:

```
process     one test JVM (one Maven module)        key  process:<module>
└── container   test class                         key  [engine:testng]/[class:io.swagger.v3.core.util.AnnotationsUtilsTest]
    ├── test        one test method                key  …/[class:…]/[method:testName()]
    └── container   a method with a @DataProvider  key  …/[class:…]/[method:testName(java.lang.String, int)]
        └── test        one row of the data        key  …/[method:testName(java.lang.String, int)]/[invoc:0]
```

The method key holds the fully qualified parameter types, separated by `", "`. The rows of a data
provider are numbered from 0 in the order TestNG runs them; the key holds no parameter values.

| `phase` | swagger-core code in it |
|---|---|
| `before_all` | the class's `@BeforeClass` methods, including those it inherits (Arquillian's, which boot Weld in `CDIAutodiscoveryTest`); for a data-provider container, the data provider method |
| `before_each` | `@BeforeMethod` |
| `test_body` | the `@Test` method |
| `after_each` | `@AfterMethod` |
| `after_all` | between tests, the class's `@AfterClass` methods |
| process scope | JVM start-up; TestNG's instantiation of all test classes before the first one runs; `@BeforeSuite`, `@BeforeTest`, `@AfterTest`, `@AfterSuite`; shutdown |

**When a test starts and ends.** TestNG announces the configuration methods and tests it is about
to skip as well as those it runs, so the harness starts a test only when its first `@BeforeMethod`
or its `@Test` method is actually invoked. TestNG reports a test's result before its
`@AfterMethod` methods run, and calls `onAfterClass` before the class's `@AfterClass` methods. The
harness therefore writes `test_finished` and `container_finished` at the next boundary of the run
(the next test, data provider, class or suite-level configuration method, or the end of the run),
so the output of `@AfterMethod` and `@AfterClass` stays inside the test and the class, and
`duration_ms` includes them.

**`@BeforeTest` / `@AfterTest` are process scope.** Surefire runs all classes of a module as one
TestNG `<test>`, so these hooks run once before the first class and once after the last, not around
the class that declares them ([FINDINGS.md §4](FINDINGS.md#4-tests)). They are recorded in the
process session.

**Outcomes.**

| TestNG reports | Outcome |
|---|---|
| success | `test_finished` `SUCCESSFUL`, or `FAILED` with the configuration failure if one of the test's `@AfterMethod` methods failed |
| failure, including a timeout | `test_finished` `FAILED` |
| skip, after a `@BeforeMethod` or the `@Test` method ran | `FAILED` with the configuration failure if one of its `@BeforeMethod` / `@AfterMethod` methods failed; else `ABORTED`, with the `SkipException` message in `lifecycle.reason` |
| skip, without any of the test's code having run (a failed `@BeforeClass`, `@BeforeSuite`…) | a `skipped` record in the test's own session, with the reason TestNG gives |
| a disabled method (`@Ignore` on the method, its class or its package, or `@Test(enabled = false)`), which TestNG removes before the run and reports to no listener | a `skipped` record in the test's own session, written right after its class's `container_started`; `lifecycle.reason` is the `@Ignore` text, `@Ignore` if that is empty, or `@Test(enabled = false)`. A disabled method with a data provider gets one record under its method key, with no rows. The harness takes these methods from TestNG's excluded methods when the module's `<test>` starts, limited to those the selection names; methods excluded by groups are not disabled and get no record |
| a class whose methods are all disabled | TestNG never starts the class: one `skipped` record in the class container's own session, written when the module's `<test>` ends; its methods get no records of their own |
| a failed `@BeforeClass` / `@AfterClass` | the class container is `FAILED` |
| a failed data provider | the data-provider container is `FAILED` |

TestNG tests produce no `reporting_entry` records.

## 5. `ext` fields of records

Present on every record:

| Field | Type | Purpose |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision), for timelines. Slightly negative for an event a logging backend stamped before the recorder started (section 8). |
| `logging_backend` | `logback` \| `jul` \| null | For `record_type = log`: the hook that captured the record. `logback` = Logback (SLF4J, and JBoss Logging, which delegates to SLF4J when no other backend is present); `jul` = `java.util.logging` (Jersey and other libraries). `null` for every other record type. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`): the standard's `statement_id` without the template. `null` iff `caller` is `null`. |

**How `message_template` is filled.** For Logback it is the SLF4J format string (`{}`
placeholders), with `message_arguments` its parameters. For JUL it is the raw message
(`{0}`-style placeholders, before resource bundles and `MessageFormat`), with its parameters;
`message` is the text JUL's own formatters print.

**Why `location_id`.** For statements that build their message before logging it
(`LOGGER.debug(String.format("resolve %s", …))`, `logger.debug(message)` in
`PrettyPrintHelper.emit`, `"failed on " + …`), `message_template` is the rendered text, so one code
location yields many `statement_id` values. Use `location_id` as the event key; use `statement_id`
only when the template matters.

## 6. `run.json` `ext`

| Field | Purpose |
|---|---|
| `ext.phases[]` | One entry per Maven invocation, in run order: `label` (`selected`, `all` or `unit`), `module` (artifactId), `tests_filter` (the `-Dtest` value, `null` in suite mode) and `maven_exit_code`. Maven ignores test failures here, so a non-zero `maven_exit_code` is a build or fork error and makes the run incomplete (exit code 3). |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that match no test class of the modules in scope, or only excluded tests; non-empty means exit code 2. |
| `ext.excluded_tests` | The tests the harness never runs, as Surefire patterns, from [docker/excluded-tests.txt](docker/excluded-tests.txt) (section 7, decision 2). |

Project-specific values of the standard's `run.json` fields:

- `project_version`: the `<version>` of the root `pom.xml`, recorded when the image is built
  (`PROJECT_VERSION` overrides it); `git_commit` from the `GIT_COMMIT` build argument, since `.git`
  is not in the build context.
- `config`, besides the standard keys: `runtime_opts`, `maven_offline`, `modules` (the modules in
  scope, in run order), `test_engines` (`["testng"]`), `fork_count` (1) and `reuse_forks` (true).
- `selection.resolved`: the test classes that ran, fully qualified.
- `processes[]`: one entry per test JVM, ordered by `started_at`. The run is `complete` only if every
  Maven invocation started a JVM that reached `plan_finished` with no gap in `seq`, every Maven
  invocation exited with 0 and at least one JVM started.

## 7. Decisions

What the harness does differently from upstream's test command (CI runs
`./mvnw --no-transfer-progress -B install --file pom.xml` on the whole reactor,
[FINDINGS.md §3](FINDINGS.md#3-build-and-runtime)), and why. They follow from the
[consequences in FINDINGS.md](FINDINGS.md#8-consequences). The sources of the modules are not
changed; the one POM edit, of decision 1, is made inside the image by the [Dockerfile](Dockerfile),
and fails the build if the upstream lines it relies on change.

1. **`swagger-jaxrs2` runs in a forked JVM.** Its `pom.xml` sets Surefire's `forkCount` to 0, so
   upstream its tests run inside the Maven process, where they cannot get their own process,
   logging configuration and classpath ([P2](../../procedure/pitfalls.md),
   [P9](../../procedure/pitfalls.md)). The image removes that line, so Surefire's default applies
   (one fork, reused), as in `swagger-core`. The same `pom.xml` sets an `argLine` with a JDWP debug
   agent, which Surefire never applied upstream because there was no fork; the image rewrites it to
   `--add-opens java.base/java.lang=ALL-UNNAMED ${argLine}`: the agent is dropped (it would print
   its listening line and open a port, [P8](../../procedure/pitfalls.md)), the `--add-opens` kept,
   and the harness's JVM options added.
2. **Two tests are never run** ([docker/excluded-tests.txt](docker/excluded-tests.txt),
   [FINDINGS.md §9](FINDINGS.md#9-decision)):
   - `SpecFilterTest#cloneEverythingConcurrent` starts threads that run production code after the
     test method has returned and assert outside TestNG;
   - `OpenApiResourceIT` tests a Jetty server that the Maven build starts in its own process
     ([P11](../../procedure/pitfalls.md)). The harness runs no Failsafe and no Jetty.

   In suite mode the file is passed to Surefire as `-Dsurefire.excludesFile`. An explicit
   selection never resolves to an excluded test, and a selected class with an excluded method runs
   without it (`!Class#method` in `-Dtest`). Requesting an excluded test by name is a bad selection
   (exit code 2).
3. **Logback configuration.** Each test JVM gets
   [docker/logback-extract.xml](docker/logback-extract.xml) through `-Dlogback.configurationFile`,
   instead of the module's own `src/test/resources/logback-test.xml`. Like those files it has a
   console appender that prints only errors, and the root logger keeps the module's own level
   (`ERROR` in `swagger-core`, `INFO` in `swagger-jaxrs2`). It adds the capture appender, and sets
   **`io.swagger` to `LOG_LEVEL`, default `DEBUG`** (the standard's default; upstream, `io.swagger`
   is at `error` in `swagger-core` and at the root's `INFO` in `swagger-jaxrs2`, so the `debug`
   statements of [FINDINGS.md §5](FINDINGS.md#5-logging) are not written). Logback's own status
   messages are discarded (`NopStatusListener`). Logback is the only SLF4J provider on both test
   classpaths ([P3](../../procedure/pitfalls.md)); JBoss Logging, which Weld uses, finds it and
   delegates to it.
4. **JUL hook.** Jersey and other libraries log through `java.util.logging`, which swagger-core
   configures nowhere. The harness passes
   [docker/jul-logging.properties](docker/jul-logging.properties) with
   `-Djava.util.logging.config.file`: the JDK's default configuration (console handler, root at
   `INFO`) plus `logextract.JulHandler`. JUL is not bridged to Logback, so the JUL levels stay
   upstream's and `LOG_LEVEL` does not apply to them.
5. **How tests are started.** Main and test classes of the two modules and of the reactor modules
   they depend on are compiled and installed when the image is built (`mvnw install -pl
   modules/swagger-core,modules/swagger-jaxrs2 -am -DskipTests`, without Jetty, the enforcer, javadoc
   and source jars, which the tests do not need); a run executes `mvnw -o surefire:test -pl
   modules/<module>` per module, so nothing is compiled or downloaded. Maven is the project's
   wrapper, so `swagger-core` gets the Surefire version that Maven binds by default, as upstream. The
   extractor is added with `-Dmaven.test.additionalClasspath`, the JVM options with `-DargLine`
   (decision 1). `-Dmaven.test.failure.ignore=true` lets both modules run when tests fail (the exit
   code is computed from the records, [P7](../../procedure/pitfalls.md)); `-DfailIfNoTests=false`
   and `-Dsurefire.failIfNoSpecifiedTests=false` keep Surefire from failing on a filter that
   matches nothing in a module.
6. **Explicit selections are resolved before Surefire runs.** Each name in `TEST_CLASSES` is matched
   against a catalog of each module's test classes, written when the image is built (the top-level
   classes in `target/test-classes` that use TestNG's `@Test`), and passed to Surefire as fully
   qualified names, so a simple name selects the same class in every module and an unknown name is
   reported instead of silently running nothing. In suite mode no `-Dtest` is passed: the selection
   is Surefire's default includes of each module, as upstream.
7. **Modules.** Only the tests of `swagger-core` and `swagger-jaxrs2` run
   ([FINDINGS.md §9](FINDINGS.md#9-decision)); `swagger-integration`'s one test reaches none of its
   log statements and its test classpath has no logging backend. The other reactor modules are out of
   scope ([SURVEY.md](SURVEY.md#decision)).
8. **Runtime.** JDK 17, the newest JDK of upstream's CI matrix (`.github/workflows/maven.yml`), named
   by `MAVEN_IMAGE` in the [Dockerfile](Dockerfile); the code is compiled for the release the root
   `pom.xml` sets, as upstream. The test JVMs get `-Dfile.encoding=UTF-8`, so the documents the
   tests read and log do not depend on the container's locale. `RUNTIME_OPTS` (default empty) adds
   options to the test JVMs.
9. **Environment.** The container sets none of the variables `apply-schema-resolution`,
   `binary-string-conversion`, `explicit-object-schema` and `use-arbitrary-schema`, which the
   production code reads, so the tests resolve as on a CI runner
   ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)).
10. **Clean state per container.** The image build ends with a warm-up run (one class per module,
    online) that puts Surefire's TestNG provider into the local repository; its output and Surefire's
    reports are deleted afterwards. Runs in the same container see the files the earlier runs left
    behind.

## 8. Known gaps

- **Suite-level hooks outside their class.** `@BeforeTest` and `@AfterTest` run once per module JVM,
  in process scope (section 4). The static flags of `ModelResolver` that some of them reset stay set
  from the class that set them until the end of the JVM, so the resolution, and the logs, of a test
  can depend on the classes that ran before it. TestNG's order is fixed for a given set of classes
  and methods; a selection that changes the set can change the logs
  ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)).
- **Test-class construction in process scope.** TestNG creates the instances of all test classes
  before running the first one, so anything their constructors and field initialisers log is
  recorded in the process session, not in the class.
- **Late `test_finished` and `container_finished`.** They are written at the next boundary
  (section 4), after `@AfterMethod` / `@AfterClass`; their `timestamp` and `duration_ms` include
  those methods.
- **Data-provider rows are numbered, not named.** `[invoc:N]` is the row's position; the key holds
  no parameter values, so a data provider that changes the order or the number of its rows changes
  the keys.
- **`swagger-integration` is seen only through `swagger-jaxrs2`.** Its statements are on error paths
  and appear only when a `swagger-jaxrs2` test drives one ([FINDINGS.md §5](FINDINGS.md#5-logging)).
- **Data in messages.** For statements that format or concatenate their message, and for
  `PrettyPrintHelper.emit`, which logs whole pretty-printed documents, `message_template` equals the
  rendered message and `message_arguments` is empty; see section 5 for the stable key. Messages also
  carry the `toString()` of types and models and exception messages; mask run-specific values
  ([standard masks](../../log-record-standard/docs/comparing-runs.md)) when comparing texts.
- **`timestamp_order`.** An event a logging backend stamped before the recorder existed gets a
  later `seq` but an earlier timestamp ([P6](../../procedure/pitfalls.md)). `timestamp` is the wall
  clock, which in the container's virtual machine can step back by a fraction of a millisecond, so
  the validator can warn about `timestamp_order` in a run without concurrency. Order records by
  `seq`, never by `timestamp`.
- **Timeouts.** A test with `@Test(timeOut = …)` would run its body on another thread
  (`concurrent` attribution).
- **Outside the test JVMs.** Maven, Surefire's reporting and native JVM output (crash reports, GC
  logs, HotSpot warnings written to the file descriptors) are not recorded; what reaches the
  container's console is in `raw/console.log`.
- **Tests the whole suite includes that cannot run reproducibly:** `SpecFilterTest#cloneEverythingConcurrent`
  and `OpenApiResourceIT`, which the harness never runs (section 7, decision 2).
