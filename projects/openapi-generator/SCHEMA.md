# openapi-generator: the log-record extension

What the openapi-generator harness adds to the
[log-record standard 1.0.0](../../log-record-standard/README.md). The base record and its fields
([record](../../log-record-standard/docs/record.md)), the output files and `run.json`
([output files](../../log-record-standard/docs/output-files.md)), the routing of records to
`app-logs.jsonl` and `harness-logs.jsonl`
([routing](../../log-record-standard/docs/record.md#routing-app-vs-harness)), sessions and lifecycle
events ([sessions and lifecycle](../../log-record-standard/docs/sessions-and-lifecycle.md)) are
defined by the standard and not repeated here. How to run the harness and read its output is in
[USAGE.md](USAGE.md).

Contents:
[1 Extension](#1-extension) ·
[2 Origin rules](#2-origin-rules-which-file-a-record-goes-to) ·
[3 Process model](#3-process-model) ·
[4 Session mapping](#4-session-mapping) ·
[5 `ext` fields of records](#5-ext-fields-of-records) ·
[6 `run.json` `ext`](#6-runjson-ext) ·
[7 Decisions](#7-decisions) ·
[8 Known gaps](#8-known-gaps)

## 1. Extension

- **Name and version:** `openapi-generator/1.0.0`, on base 1.0.0. Schema:
  [schema/log-record.schema.json](schema/log-record.schema.json), authoritative where it and this
  page disagree; registered as
  [log-record-standard/extensions/openapi-generator.schema.json](../../log-record-standard/extensions/openapi-generator.schema.json).
- **What it adds:** the `ext` keys `elapsed_ms`, `markers` and `location_id` (section 5); it
  narrows `process.module` to `openapi-generator` and `test.engine` to `testng` / `junit-jupiter`.
- **Why:** many statements build their message by concatenation, so `message_template` and with it
  `statement_id` carry data; `location_id` is the event key without the template
  ([P5](../../procedure/pitfalls.md)). `OnceLogger` drops repeated messages depending on time and
  history; `markers` tells which records it decided on ([P14](../../procedure/pitfalls.md)).
  `elapsed_ms` gives a per-JVM timeline. The sources behind the first two are in
  [FINDINGS.md](FINDINGS.md#7-pitfalls).

Project-specific content of base fields:

| Field | In this project |
|---|---|
| `timestamp` | Milliseconds for log records (Logback 1.2 stamps events in milliseconds), microseconds for console and lifecycle records (section 8). |
| `origin.module` | `openapi-generator` or `openapi-generator-core`, the production module of the emitting code (section 2). |
| `test.engine` | `testng` (TestNG through `testng-engine`) or `junit-jupiter`. |
| `caller` | For statements logged through `OnceLogger`: the code that called `OnceLogger`, not `OnceLogger` itself. |
| `message_template`, `message_arguments` | For a statement that concatenates its message, the rendered text and `[]`. |
| `context` | Always `{}`: openapi-generator sets no MDC. |

## 2. Origin rules: which file a record goes to

The production modules are `openapi-generator` and `openapi-generator-core` (the module under test
and the module it depends on). Runtime and test-only libraries are told apart from Maven's
classpaths when the image is built ([Dockerfile](Dockerfile)): `mvn dependency:build-classpath` with
`-DincludeScope=compile` and `runtime` for both production modules gives the application classpath
(`/opt/logextract/app-classpath.txt`); `-DincludeScope=test` for `openapi-generator` gives the
test classpath. The production modules are listed in `/opt/logextract/app-modules.txt`.

| Code location of the emitting class | `origin.category` | Examples |
|---|---|---|
| `target/classes` or jar of a production module | `app` | `AbstractKotlinCodegen` logging `Model {} implements interface(s): {}`; the generators' closing banner printed from `postProcess()` (`stdout` records) |
| Third-party jar on the compile or runtime classpath of a production module | `app_library` | swagger-parser, Jackson, jmustache, Handlebars, Guava, commons-*, javaparser, slf4j-simple |
| `target/test-classes` of the module, and anything loaded from `src/test` or `target/test-classes` at run time | `test` | Test classes printing lists of generated files |
| Third-party jar only on the test classpath | `test_library` | TestNG, testng-engine, JUnit, Mockito, AssertJ, ArchUnit, java-diff-utils, **Logback**, Surefire |
| JDK code with no non-JDK caller | `platform` | JVM warnings |
| The extractor itself; every lifecycle record | `harness` | `logextract.lifecycle` |

When the emitting code cannot be located (generated classes), the logger name decides
(`logger_name`): `org.openapitools.*` → `app`, known test tooling → `test_library`, anything else →
`app_library`; otherwise `unknown`.

Consequences specific to this project:

- A generator called by a test still logs to `app-logs.jsonl`: those are the application's logs for
  that test. swagger-parser or Jackson lines triggered by openapi-generator code are `app_library`.
- Logback is only on the test classpath (the CLI binds SLF4J to slf4j-simple in production), so
  Logback's own internal messages would be `test_library`. Records of `app` code are `app` whatever
  backend writes them.
- Console lines written by the Logback console appender are not recorded twice: the logging event
  itself is the record.

## 3. Process model

A run has exactly one process: the Surefire test JVM of `modules/openapi-generator`, the module's
own fork strategy (one JVM, reused; [P9](../../procedure/pitfalls.md)). `process.module` is always
`openapi-generator`, so the process session key is `process:openapi-generator`.

Inside the JVM, Surefire's JUnit Platform provider runs the TestNG engine (`testng-engine`), then the
Jupiter engine. Neither runs tests in parallel: the root `pom.xml`'s `parallel=classes` /
`threadCountClasses` belong to Surefire's TestNG and JUnit 4 providers, which are not used
([FINDINGS.md §2](FINDINGS.md#2-concurrency)). So one node is active at a time, as the standard's
attribution rule assumes.

## 4. Session mapping

Session keys are the JUnit Platform unique ids reported by `testng-engine` and the Jupiter engine:

```
process     the test JVM                           key  process:openapi-generator
└── container   test class                         key  [engine:testng]/[class:org.openapitools.codegen.DefaultGeneratorTest]
    ├── test        one test method                key  …/[method:testIgnoreFileProcessing()]
    └── container   data-provider method           key  …/[method:testReservedWordsAsModels(java.lang.String)]
        └── test        one data-provider row      key  …/[method:testReservedWordsAsModels(java.lang.String)]/[invoc:5]
```

Jupiter tests have `[engine:junit-jupiter]` and Jupiter's segments (`[method:…]`,
`[test-template:…]/[test-template-invocation:#1]`).

| Hook | `phase` |
|---|---|
| Class initialisation, TestNG `@BeforeClass`, Jupiter `@BeforeAll`; a data provider evaluated during the run (in its data-provider container) | `before_all` |
| TestNG `@BeforeMethod`, Jupiter `@BeforeEach` | `before_each` |
| The test method, one data-provider row | `test_body` |
| TestNG `@AfterMethod`, Jupiter `@AfterEach` | `after_each` |
| Between tests, TestNG `@AfterClass`, Jupiter `@AfterAll` | `after_all` |

**TestNG timing corrections.** `testng-engine` reports a TestNG test as started only after its
`@BeforeMethod` methods have run, as finished before its `@AfterMethod` methods run, and a test
class as finished before its `@AfterClass` methods run. Taken literally, set-up output would land in
the previous test or the class, and `@AfterClass` output at process scope. The harness corrects this
so that the phases mean what the table says:

- records emitted while a `@BeforeMethod` runs are held back and written, right after
  `test_started`, into the test they prepare (`before_each`);
- records of a data provider that TestNG evaluates during the run are written into the
  data-provider container that starts right after it (`before_all`);
- `test_finished` of a TestNG test is written once its `@AfterMethod` methods have run, and
  `container_finished` of a test class once its `@AfterClass` methods have run (at the next event of
  the run), so their output stays in `after_each` / `after_all`. `duration_ms` includes them.

Held-back records keep their emission `timestamp`; their `seq` is assigned when they are written, so
`seq` stays a total order without gaps.

**Test-body boundary.** `phase_started` comes from TestNG itself for TestNG tests
(`TestNgPhaseListener`, an `IInvokedMethodListener` called immediately around every test-method
invocation) and from a Jupiter extension (`PhaseExtension`) for Jupiter tests.

**TestNG outcomes.** A TestNG test that does not run because a configuration method failed (a
failing `@BeforeMethod` or `@BeforeClass`) is reported by `testng-engine` as `ABORTED`, with the
configuration failure as `reason`. Its session holds `test_started`, any set-up output and
`test_finished`, but no `phase_started` (the body never ran); the class's `container_finished` is
`FAILED`. `skipped` records come from Jupiter (`@Disabled`) only (section 8).

**Plan size.** `testng-engine` adds data-provider rows while the plan runs, so `plan_started`'s
`details.tests_found` counts fewer tests than `plan_finished` and `run.json`, which hold the final
count.

**Threads.** Records emitted on another thread while a test runs are attached to that test with
`attribution = concurrent`. The tests that run application code on thread pools are listed in
[FINDINGS.md §2](FINDINGS.md#2-concurrency); every other test logs on the test thread.

## 5. `ext` fields of records

Present on every record:

| Field | Type | Purpose |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at`, for per-JVM timelines. Millisecond precision on log records (Logback 1.2); slightly negative for the few events Logback stamped before the recorder started. |
| `markers` | string[] | SLF4J marker names of a `log` event; `["ONCE"]` for statements logged through `OnceLogger`; `[]` when none and for every other record type. |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`): `statement_id` without the template. `null` iff `caller` is `null`. |

**`location_id`.** openapi-generator builds many messages by concatenation
(`LOGGER.warn("Unknown type found in the schema: " + schema.getType())`). For those,
`message_template` is the rendered text, so the standard's `statement_id` changes with the data the
statement printed, for example the paths of random temp directories that `DefaultGenerator`'s
dry-run summary concatenates into its message. Use `location_id` as the event key when the data
may differ or when training sequence models on statement identity; use `statement_id` when the
template matters.

**`markers` and `OnceLogger`.** `org.openapitools.codegen.utils.OnceLogger` wraps some loggers
(`once(LOGGER)`) and drops a single-argument message it has already logged within a time window
(Surefire sets the window to 1,000 ms and the cache to 5,000 messages; the production defaults in
`OnceLogger` are 2,000 ms and 200). Messages it lets through carry the marker `ONCE`, so
`ext.markers` tells which records are subject to this de-duplication (section 8).

## 6. `run.json` `ext`

| Field | Purpose |
|---|---|
| `ext.phases[]` | The Maven invocation of the run: `label` (`selected`, `all`, `unit` or `it`), the Surefire `test` pattern (empty for the default includes), `maven_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class that ran; non-empty means exit code 2. |

Project-specific content of base `run.json` fields:

| Field | In this project |
|---|---|
| `project_version` | The version in the root `pom.xml` of the pinned commit. |
| `git_commit` | The `GIT_COMMIT` build argument (`tools/build.sh` passes the pinned commit). |
| `harness` | `{"name": "logextract", "version": "1.0.0"}` |
| `config` | Besides the standard keys: `runtime_opts`, `maven_offline`, `root_log_level`, `fork_count` (1), `reuse_forks` (true), `rerun_failing_tests_count` (0), `slf4j_binding` (`logback`), `test_modules` (`["openapi-generator"]`). |
| `complete` | False also when Maven itself failed (`maven_exit_code` ≠ 0). |

## 7. Decisions

What the harness does differently from the module's own `mvn test`, and why, starting from the
consequences in [FINDINGS.md §8](FINDINGS.md#8-consequences). Everything below happens inside the
image only; no file of the repository is changed.

1. **Logging configuration.** The test JVM uses
   [docker/logback-extract.xml](docker/logback-extract.xml) instead of the module's
   `src/test/resources/logback.xml`. It keeps the same console appender
   (`[%thread] %-5level %logger - %msg`) and root `INFO`, adds the JSONL appender, and sets
   `org.openapitools` to `LOG_LEVEL` (default `DEBUG`, so the generators' many debug statements are
   captured). The console appender only prints `INFO` and above, so `raw/console.log` shows what
   `mvn test` shows.
2. **SLF4J binding.** The module's test classpath has two SLF4J 1.7 bindings: `logback-classic`
   (test scope) and `slf4j-simple` (runtime scope, what the CLI uses in production). SLF4J 1.7 takes
   whichever comes first on the classpath and prints a "multiple bindings" warning. The harness
   removes `slf4j-simple` from the test classpath (`-Dmaven.test.dependency.excludes`), so the
   binding is Logback by construction, not by order ([P3](../../procedure/pitfalls.md)). Which
   statements log is unchanged; only Logback can feed the JSONL appender.
3. **Develocity extension removed.** `.mvn/extensions.xml` loads the Develocity Maven extension used
   by upstream CI (build scans, build cache). Its build cache can restore a goal's results instead
   of running it, which would replay tests without producing logs, and it contacts the network
   ([P1](../../procedure/pitfalls.md)). The image deletes the file.
4. **No re-runs of failing tests.** The root `pom.xml` sets `rerunFailingTestsCount` to 2. With the
   JUnit Platform provider a re-run is a second test plan in the same JVM: a failing test would
   appear in two or three sessions and the run would have several `plan_finished` records, which
   the standard forbids. The image removes that line from the root `pom.xml` (explicit plugin
   configuration cannot be overridden with `-D`; [P2](../../procedure/pitfalls.md)), so every test
   runs once and a failure is reported as it happened.
5. **JVM options.** The root `pom.xml`'s Surefire `<argLine>` is
   `@{argLine} -XX:+StartAttachListener`, where `@{argLine}` is filled by `jacoco:prepare-agent`.
   Surefire's late `@{…}` replacement only reads project properties, so a `-DargLine` from the
   command line cannot reach it. The image turns `@{argLine}` into `${argLine}`, which
   [docker/run-tests.sh](docker/run-tests.sh) sets to the harness options (`RUNTIME_OPTS`, the
   Logback configuration, Jupiter extension auto-detection). JaCoCo is not attached.
6. **How tests are started.** Classes are compiled when the image is built (`mvn install
   -DskipTests` of `openapi-generator` and `openapi-generator-core`); a run executes
   `mvn -o surefire:test` in the module. Without `TEST_CLASSES` no `-Dtest` is passed at all, so the
   selection is exactly Surefire's default includes, as in `mvn test`. A warm-up run at image build
   time puts Surefire's JUnit Platform provider and the Jupiter engine into the local repository,
   so that runs work offline.
7. **One test JVM.** This is the module's own Surefire setup; nothing is changed. Tests run one
   after another, as in `mvn test` (section 3).
8. **Runtime.** JDK 17 (Temurin), the newest JDK of the module's CI build
   (`.github/workflows/linux.yaml` builds on 11 and 17). Surefire's system properties for
   `OnceLogger` (expiry 1,000 ms, cache 5,000) come from the root `pom.xml` and are kept.
9. **No tests left out.** The tests that read live data, call missing tools or run application
   code on thread pools ([FINDINGS.md §8](FINDINGS.md#8-consequences)) run as in `mvn test`; they are
   listed in section 8.

## 8. Known gaps

- **Concatenated messages.** For statements that build their text with `+`, `message_template`
  equals the rendered message and `message_arguments` is `[]`; `ext.location_id` is the stable key
  (section 5).
- **OnceLogger is time-based.** Whether a repeated `OnceLogger` message is logged again depends on
  how much wall-clock time passed since it was last logged and on which tests ran before it in the
  JVM. Filter on `ext.markers` containing `ONCE` when comparing runs strictly; the measured effect is
  in [DETERMINISM.md §4.2](DETERMINISM.md#42-oncelogger-which-warnings-appear-time-and-neighbourhood).
- **Order from JDK immutable collections.** Code that logs while iterating a `Map.of` / `Set.of`
  emits its records in an order the JDK randomises per JVM
  ([DETERMINISM.md §4.1](DETERMINISM.md#41-jdk-immutable-collections-order-of-records-run-to-run)).
- **Millisecond timestamps of log records.** Logback 1.2 stamps events in milliseconds; lifecycle
  and console records are stamped in microseconds by the harness. A log record can therefore show an
  earlier `timestamp` than the record before it in `seq` order (the validator's `timestamp_order`
  warning, [P6](../../procedure/pitfalls.md)). `seq` is always the true order.
- **Discovery and test-class construction at process scope.** `testng-engine` discovers tests by
  letting TestNG instantiate the test classes and evaluate their data providers before
  `plan_started`, and TestNG instantiates each class again before `testng-engine` reports it
  started. Output of test-class constructors, field initialisers and discovery-time data providers
  is therefore at process scope (`session.scope = "process"`).
- **Disabled TestNG tests.** Methods with `@Test(enabled = false)` are not reported by
  `testng-engine` at all, so they get no session and no `skipped` record.
- **Classes without active tests** (for example `GlobalSettingsTest`, whose only test is commented
  out) produce no records; selecting one by name ends with exit code 2.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Surefire's
  `raw/surefire-reports/*.dumpstream` files hold what Surefire saw.
- **`java.util.logging`.** The Helidon generators' `VersionUtil` logs through `System.Logger`. Its
  output becomes log records only if `jul-to-slf4j` is on the test classpath (the extractor then
  installs the bridge); whether it is otherwise captured as `stderr` lines has not been checked.
- **Tests the whole suite would include that cannot run reproducibly**
  ([FINDINGS.md §6](FINDINGS.md#6-external-needs-and-timing-dependent-logging)): the Helidon
  generator tests, which download a version list from `helidon.io` and store it in the Java user
  preferences of the container; the tests that call `go`, `node` / `tsc` or `php`, none of which is
  in the image (they return early or throw TestNG's `SkipException`); and
  `DefaultCodegenTest#testExecutePostProcessor` and
  `CompositionDescriptorTest#isolatesCompositionStateAcrossParallelGeneratorInstances`, which run
  application code on thread pools (`concurrent` records, in an order that is not fixed).
