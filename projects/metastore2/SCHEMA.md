# metastore2: the extension of the log-record standard

What the metastore2 harness adds to the [log-record standard](../../log-record-standard/README.md).
The base record, the output files, the routing into `app-logs.jsonl` / `harness-logs.jsonl`, sessions,
phases, lifecycle events and `run.json` are defined there and not repeated here:
[record fields and routing](../../log-record-standard/docs/record.md),
[sessions and lifecycle events](../../log-record-standard/docs/sessions-and-lifecycle.md),
[output files and `run.json`](../../log-record-standard/docs/output-files.md). How to build, run and
read the output: [USAGE.md](USAGE.md).

## 1. Extension

- Name and version: `metastore2/1.0.0` (`schema_extension`), on base `1.0.0`.
- Schema: [schema/log-record.schema.json](schema/log-record.schema.json), authoritative where it and
  this page disagree; registered for the validator as
  [log-record-standard/extensions/metastore2.schema.json](../../log-record-standard/extensions/metastore2.schema.json).
- What it adds:
  - two fields under `ext` on every record, `elapsed_ms` and `location_id` (section 5);
  - narrower base values: `process.module` is always `metastore2` (one Gradle project, section 3)
    and `test.engine` is always `junit-vintage` (only JUnit 4 tests, section 4).
- Why: MetaStore2 and its libraries build some log messages by concatenation, so the standard's
  `statement_id`, which hashes the template, changes with the data; `location_id` is the stable event
  key for them ([P5](../../procedure/pitfalls.md)). `elapsed_ms` places records on a timeline of the
  test JVM. There is no `markers` field: MetaStore2 uses no SLF4J markers.

## 2. Origin rules

The emitting code is located from its class's code source, as the
[standard's routing](../../log-record-standard/docs/record.md#routing-app-vs-harness) requires. Package
and logger names cannot be used here: MetaStore2's tests share the `edu.kit.datamanager.metastore2`
packages with the code they test, and the KIT Data Manager libraries share the
`edu.kit.datamanager` prefix. The classpaths are recorded when the image is built (Gradle init
script [docker/classpaths.init.gradle](docker/classpaths.init.gradle)) into `/opt/logextract/`.

| Code location | `origin.category` | File |
|---|---|---|
| `build/classes/java/main`, `build/resources/main`: the single production project `metastore2` (`/opt/logextract/app-modules.txt`), including the OAI-PMH JAXB classes in `org.openarchives.oai._2` | `app` | **app** |
| Jar on the compile or runtime classpath of the main source set, or a jar of the test classpath that resolves one of those modules in another version (`/opt/logextract/app-classpath.txt`): `repo-core`, `service-base`, Spring Framework / Boot / Data / Security / Cloud, Hibernate, H2, JaVers, Tomcat, json-schema-validator, Xerces, Tika, Logback (Spring Boot's logging starter is a runtime dependency) | `app_library` | **app** |
| `build/classes/java/test`, `build/resources/test`, and anything loaded from `src/test` at run time | `test` | harness |
| Jar found only on the test classpath: Spring Test / Boot Test (MockMvc), REST Docs, Mockito, AssertJ, system-lambda, Guava, the JUnit Platform and Vintage engine the harness adds, Gradle's test-worker jars; and JUnit 4 and Hamcrest (the exception below) | `test_library` | harness |
| JDK code with no non-JDK caller (e.g. the JVM warning about `--illegal-access`) | `platform` | harness |
| The extractor itself; every lifecycle record | `harness` | harness |
| Code that cannot be located (generated classes): falls back on the logger name (`edu.kit.datamanager.metastore2.*`, `org.openarchives.oai._2.*` → `app`, known test tooling → `test_library`, other → `app_library`), else `unknown` | — | — |

`origin.module` is `metastore2` for MetaStore2's main and test code. `origin.artifact` is the jar file
name, or `classes` / `resources` for the main source set and `test-classes` / `test-resources` for
the test source set. `caller` is the first stack frame outside logging, console and capture code,
including Spring's and Gradle's logging and output plumbing.

**The exception to the classpath rule: JUnit 4 and Hamcrest.** `json-simple` 1.1.1, a production
dependency, declares `junit:junit:4.10` as a compile dependency (a known error in its POM), so
`junit-4.13.2.jar`, `hamcrest-core` and `hamcrest` are on the main runtime classpath although
MetaStore2's production code never uses them ([FINDINGS.md §8](FINDINGS.md#8-consequences)). Left
there, JUnit's own frames would count as `app_library`.
[docker/classpaths.init.gradle](docker/classpaths.init.gradle) leaves these three modules out of
`app-classpath.txt`, and fails the image build if JUnit stops arriving through `json-simple`, so the
exception is reviewed if the dependency changes.

Consequences worth knowing:

- **`repo-core` and `service-base` are libraries.** They are KIT Data Manager's base service
  libraries (data-resource service, versioning, access control, JWT filter), on the main runtime
  classpath, so their records are `app_library` in `app-logs.jsonl`. Filter on
  `origin.category = "app"` for MetaStore2's own statements only.
- **MockMvc's `print()` is test tooling.** The controller tests call `.andDo(print())`, which writes
  each request and response to `System.out` from `spring-test`: `test_library` in
  `harness-logs.jsonl`.
- **The Spring Boot banner** is printed by `spring-boot.jar` (`SpringBootBanner`) whenever a context
  starts: `app_library` `stdout` records in `app-logs.jsonl`.
- A MetaStore2 class called **by a test** still logs to `app-logs.jsonl`: those are the application's
  logs for that test.
- Console output (`System.out.println`, `printStackTrace`) is classified from its `println` call
  site. Console lines written by the Logback console appender are not recorded twice: the logging
  event itself is the record.
- `java.util.logging` calls are routed to SLF4J and Logback, and classified like every other log
  event.
- MetaStore2's code sets no SLF4J MDC, which `context` would carry.

## 3. Process model

- **One test JVM per run**: Gradle's test worker. `process.module` is always `metastore2`, the only
  Gradle project. MetaStore2 keeps Gradle's defaults (`maxParallelForks = 1`, `forkEvery = 0`), so
  test classes and methods run one after another, on the thread `Test worker`, and the JVM is never
  restarted.
- **Spring application contexts.** Each Spring test class starts its own context (its own H2
  database name, folders and `server.port` via `@TestPropertySource`); most close it again through
  `@DirtiesContext`. Every class with `webEnvironment = DEFINED_PORT` or `RANDOM_PORT`, nearly all
  Spring classes, starts an embedded Tomcat.
- **Background threads** log into whatever test is active, with `attribution = "concurrent"`
  ([FINDINGS.md §2](FINDINGS.md#2-concurrency)):
  - the monitoring scheduler (`monitoring-scheduler-N` threads of `MonitoringScheduler`), in the
    classes that enable monitoring;
  - Tomcat request threads, when production code calls the test's own server over HTTP
    (`MetadataControllerTest`, `MetadataControllerTestV2`);
  - H2 and HikariCP housekeeping, whose loggers are outside `edu.kit.datamanager` and so are
    silenced by the root level `OFF` while a context is open (section 7, decision 3).

  Filter on `attribution = "test_thread"` for strict causality.

## 4. Session mapping

MetaStore2's tests are JUnit 4 tests (most with `SpringRunner`) run by the JUnit Vintage engine.
Sessions nest like this:

```
process     the test JVM (Gradle test worker)    key  process:metastore2
└── container   test class                       key  [engine:junit-vintage]/[runner:edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest]
    └── test        one test method               key  …/[runner:…IIpMonitoringDaoTest]/[test:testCleanUp(edu.kit.datamanager.metastore2.dao.IIpMonitoringDaoTest)]
```

MetaStore2 has no `Parameterized` or `Enclosed` classes; with the harness, both nest as further
containers (checked with probe classes, check V7).

| `phase` | MetaStore2 code in it |
|---|---|
| `before_all` | class initialisation, `@BeforeClass`, `@ClassRule`, and the **Spring application-context start-up** (Spring Test loads the context in its before-class callbacks: banner, configuration, controllers) |
| `before_each` | instance creation, dependency injection, `@Rule` set-up, `@Before` (in MetaStore2 often test data created through the controllers) |
| `test_body` | the `@Test` method |
| `after_each` | `@After`, `@Rule` tear-down, Spring's `@DirtiesContext(AFTER_EACH_TEST_METHOD)` context close |
| `after_all` | between tests, `@AfterClass`, Spring's class-level `@DirtiesContext` context close |
| process scope | discovery: the Vintage engine constructs each class's runner while the test plan is built, and `SpringJUnit4ClassRunner`'s constructor resolves the test-context configuration and logs (`SpringBootTestContextBootstrapper`, `ProfileValueUtils`, component scanning) |

**Phase boundaries.** JUnit 4 has no callback around the test method, so the boundaries between
`before_each`, `test_body` and `after_each` come from the harness's Java agent (section 7, decision
2): it writes `phase_started` (`test_body`) when JUnit invokes the `@Test` method and
`phase_started` (`after_each`) when that call returns or throws. `SpringJUnit4ClassRunner` calls test
methods through the same JUnit 4 method (`FrameworkMethod#invokeExplosively`), so Spring tests get
the same boundaries. When `@Before` fails, the body never runs and `after_each` starts with the first
`@After` method. With `PHASE_AGENT=false` every JUnit 4 test is recorded entirely in `test_body`.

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
| `elapsed_ms` | number | Milliseconds since `process.started_at` (microsecond precision), for timelines. Slightly negative for a log event Logback stamped before the recorder started (section 8). |
| `location_id` | 16 hex \| null | First 16 hex chars of SHA-1(`<caller.class>#<caller.method>:<caller.line>`): the standard's `statement_id` without the template. `null` iff `caller` is `null`. |

**Why `location_id`.** MetaStore2 and `repo-core` build some messages by string concatenation
(`LOG.trace("Get ETag of " + id)`, `LOG.error("Error catching DataResource for " + …)`). For those,
`message_template` is the rendered text, so `statement_id` changes with the data and one code
location yields many `statement_id` values. Use `location_id` as the event key; use `statement_id`
only when the template matters.

## 6. `run.json` `ext`

| Field | Purpose |
|---|---|
| `ext.phases[]` | The Gradle invocation: `label` (`selected`, `all`, `unit`), `tests_filter` (the Gradle test filter, `null` for the whole suite) and `gradle_exit_code`. |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

Project-specific values of the standard's `run.json` fields:

- `project_version`: the `version=` line of `gradle.properties`, recorded when the image is built
  (`PROJECT_VERSION` overrides it); `git_commit` from the `GIT_COMMIT` build argument.
- `harness`: `{"name": "logextract", "version": "1.0.0"}`.
- `config`, besides the standard keys: `runtime_opts`, `gradle_offline`, `root_log_level`,
  `phase_agent`, `test_engine` (`junit-vintage`), `max_parallel_forks` (1), `fork_every` (0).
- `processes[]`: one entry, the Gradle test worker. `complete` is false if the JVM did not reach
  `plan_finished`, Gradle failed or no test JVM started.

## 7. Decisions

What the harness does differently from MetaStore2's own `./gradlew test` (CI runs
`./gradlew clean build`, and `./gradlew clean check jacocoTestReport` for coverage), and why. They
follow from the [consequences in FINDINGS.md](FINDINGS.md#8-consequences). Everything below happens
inside the image only, through the Gradle init script
[docker/logextract.init.gradle](docker/logextract.init.gradle) and the arguments of
[docker/run-tests.sh](docker/run-tests.sh); no file of the repository is changed.

1. **JUnit Platform with the Vintage engine.** Upstream, Gradle runs the JUnit 4 tests with its
   own JUnit 4 runner (no `useJUnitPlatform()`). The harness calls `useJUnitPlatform()` and adds
   `junit-vintage-engine` and `junit-platform-launcher` to the test runtime classpath, in the
   version Spring Boot 3.5.8's dependency management gives them (the JUnit release of
   `spring-boot-starter-test`), so the `TestExecutionListener` sees every class and test. The
   Vintage engine executes the same JUnit 4 runners (`SpringJUnit4ClassRunner`,
   `BlockJUnit4ClassRunner`); check V8 compares the test cases and outcomes with and without the
   harness. One visible side effect: the JUnit Platform prunes test-framework frames from the stack
   traces of test failures (section 8).
2. **Phase agent.** JUnit 4 offers no hook between `@Before`, the test method and `@After`. The
   extractor jar is loaded as a Java agent (`-javaagent:logextract.jar`, next to upstream's Mockito
   agent); with ByteBuddy (shaded into the jar) it adds advice to
   `org.junit.runners.model.FrameworkMethod#invokeExplosively`, through which JUnit 4 and
   `SpringJUnit4ClassRunner` call every `@Before`, `@Test`, `@After`, `@BeforeClass` and
   `@AfterClass` method, and writes `phase_started` records at the `@Test` method's boundaries.
   `PHASE_AGENT=false` turns it off.
3. **Logging configuration.** MetaStore2 ships no `logback-test.xml` / `logback.xml`. Upstream,
   Logback's default configuration (console, root `DEBUG`) is in force until the first Spring Boot
   context starts; Spring Boot then configures Logback with its own default configuration and the
   levels of `src/test/resources/test-config/application-test.properties`:
   `logging.level.root: OFF`, `logging.level.edu.kit.datamanager: TRACE`. These levels stay for the
   rest of the JVM. The harness passes [docker/logback-extract.xml](docker/logback-extract.xml) with
   `-Dlogback.configurationFile` (JVM start-up) and `-Dlogging.config` (Spring Boot): Spring Boot's
   console appender and patterns, the JSONL appender, root at `DEBUG` (the pre-Spring default;
   `LOGEXTRACT_ROOT_LEVEL`); Spring Boot then applies `root OFF` exactly as upstream.
   **`edu.kit.datamanager` is set to `LOG_LEVEL`, default `DEBUG`** (the standard's default), passed
   as `-Dlogging.level.edu.kit.datamanager`, which wins over the property file's `TRACE`.
   `LOG_LEVEL=TRACE` reproduces upstream's level ([README.md](README.md#results-of-the-reference-runs)
   gives its volume on the selection). The extractor routes `java.util.logging` to SLF4J.
4. **How tests are started.** Classes are compiled when the image is built; a run executes
   `./gradlew --offline --no-daemon -I logextract.init.gradle test` with every compile task
   excluded (`-x compileJava -x processResources -x classes -x compileTestJava
   -x processTestResources -x testClasses`) and three tasks that need nothing from the tests:
   `generateGitProperties` (needs `.git`, which is not in the image; it only feeds the actuator's
   `info` endpoint, which no test reads), `bootBuildInfo` and `jacocoTestReport`. The init script
   makes the `test` task never up to date, sets `ignoreFailures` (the exit code is computed from
   the records, [P7](../../procedure/pitfalls.md)), turns off `failOnNoMatchingTests` (unmatched
   names are reported by the harness, exit 2) and applies the selection with Gradle test filters
   (`TEST_CLASSES`, `Class#method` becomes `Class.method`).
5. **JVM options.** Upstream's stay: Mockito agent, `--add-opens=java.base/java.io=ALL-UNNAMED`,
   `--illegal-access=permit` (ignored by the JVM since 17, with a warning), `maxHeapSize = 8192m`,
   the environment variable `spring.config.location=classpath:/test-config/`. `RUNTIME_OPTS`
   (default empty) is added; an `-Xmx` in it replaces `maxHeapSize`. `build.gradle` sets
   `maxHeapSize` after the init script's callback, so the init script applies it after project
   evaluation ([P2](../../procedure/pitfalls.md)).
6. **JaCoCo off.** The `jacoco` plugin attaches its agent to the test JVM, for CI's coverage
   report. The harness disables it on the `test` task, after project evaluation (P2); coverage does
   not change logging.
7. **One test JVM.** Gradle's defaults, which MetaStore2 keeps: one test worker
   (`maxParallelForks = 1`), never restarted (`forkEvery = 0`) ([P9](../../procedure/pitfalls.md)).
   MetaStore2 has no build cache, configuration cache, Develocity plugin or test-retry plugin
   ([P1](../../procedure/pitfalls.md)), so nothing else was removed. The default `complete` profile
   is used (all tests), not the `minimal` one.
8. **Runtime.** JDK 23 (Temurin 23.0.2), the newest JDK of MetaStore2's CI matrix (21, 23); the
   code is compiled for Java 17 as `build.gradle` says. Gradle 9.2.1 from the wrapper.
9. **Clean state per run.** The image build ends with a warm-up run that downloads the Vintage
   engine and launcher; its output, Gradle's test reports, the REST Docs snippets and the files
   the tests store under `/tmp/metastore2` are deleted afterwards, so a fresh container starts with
   an empty `/tmp/metastore2`, as a fresh CI runner. Runs in the same container see the files the
   earlier runs left there.

## 8. Known gaps

- **Root level depends on the order of the classes.** Upstream's logging levels switch when the
  first Spring Boot context starts (section 7, decision 3): before it, every logger is at `DEBUG`
  (root); after it, only `edu.kit.datamanager` logs. A plain unit test therefore logs more when it
  runs before any Spring test of the same JVM (e.g. alone, or early in Gradle's class order) than
  after one. The harness keeps this behaviour, as upstream has it. Set `LOGEXTRACT_ROOT_LEVEL`
  (e.g. `OFF`) to make the root level the same throughout the run. The same switch silences, after
  the first context, every logger outside `edu.kit.datamanager`: Spring, Hibernate and Tomcat, and
  test loggers in other packages (a probe in package `logextractprobe` logged before, not after).
- **Timing-dependent scheduler records.** `ActuatorPrometheusTest` and `MonitoringSchedulerTest` set
  the monitoring cron to every second; `MonitoringScheduler` then logs on `monitoring-scheduler-N`
  threads as often as the scheduler runs, so the number of these records varies between runs.
  `IIpMonitoringDaoTest` enables monitoring with the hourly cron of the test configuration and never
  stops the scheduler, so in a JVM that is running at minute 3 of an hour the scheduler logs into
  whatever test is active then (from the sources, [FINDINGS.md §2](FINDINGS.md#2-concurrency)). These
  records are `concurrent`; filter on `attribution = "test_thread"` to remove them.
- **Tomcat request threads.** `MetadataControllerTest` and `MetadataControllerTestV2` make the
  production code call the class's own embedded server over HTTP; the controller code serving those
  requests logs on Tomcat threads, as `concurrent` records of the calling test.
- **Network.** Several tests and code paths fetch live resources: `JsonUtils` validation downloads
  the JSON Schema meta-schemas from `json-schema.org` (used by most JSON tests and by the controller
  tests that register JSON schemas); `DownloadUtilTest` reads `httpbin.org` and `www.example.org`;
  `DownloadUtilTest` and `MetadataControllerWithWrongRegistryTest` use unresolvable hosts. The
  fetched content is static, but its availability is not under the harness's control; without
  network these tests fail ([P11](../../procedure/pitfalls.md)).
- **Spring test-context set-up at process scope.** Logging while the Vintage engine builds the test
  plan (section 4) has no test session.
- **Concatenated messages.** For statements that build their text with `+`, `message_template`
  equals the rendered message and `message_arguments` is `[]`; see section 5 for the stable key.
- **Run-specific values in messages.** Record ids (UUIDs, random numeric ids), temp paths, ETags,
  timestamps, process ids and JWTs appear in message texts. Mask them
  ([standard masks](../../log-record-standard/docs/comparing-runs.md)) when comparing texts.
- **Failing `@BeforeClass`.** The Vintage engine reports the class as a FAILED container but does
  not report its tests at all: they count in `tests_found` but get no session and no outcome
  (Gradle's report shows one `initializationError`).
- **Pruned stack traces of test failures.** The JUnit Platform removes framework frames from
  failure stack traces (`junit.platform.stacktrace.pruning.enabled`, on by default); the
  `exception` of a `test_finished` record holds only the frames down to the test method. Logged
  exceptions are not affected.
- **`timestamp_order` warning.** The first log event of the JVM (Spring's test-context bootstrap,
  during discovery) is stamped by Logback before the recorder exists; it gets `seq` 2 after
  `process_started` but an earlier timestamp ([P6](../../procedure/pitfalls.md)). Order records by
  `seq`, never by `timestamp`.
- **Timeouts.** A test with `@Test(timeout=…)` or a `Timeout` rule would run its body on another
  thread (`concurrent` attribution, no phase boundaries). MetaStore2 has none.
- **Native JVM output** (crash reports, GC logs, `-verbose`) is not captured; Gradle's own output
  is in `raw/console.log`.
- **Whole suite.** The harness was checked ([Step 6](../../procedure/verification.md)) on the
  representative selection ([scripts/sample-classes.txt](scripts/sample-classes.txt)), on throw-away
  probe classes and on single classes; the **whole suite has not been run** with the harness. Of
  the whole suite, the network tests and the timing-dependent tests above cannot run reproducibly.
  [DETERMINISM.md §5](DETERMINISM.md#5-estimate-for-the-whole-suite) gives the estimate for it.
