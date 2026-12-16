# dm-ai extension

What the dm-ai harness adds to the [log-record standard](../../log-record-standard/README.md) when
it captures the logs of dm.ai's `dmtools-core` tests. The base record, the two output files, the
routing between them, sessions, lifecycle events and `run.json` are defined by the standard and are
not repeated here: [record fields and routing](../../log-record-standard/docs/record.md),
[output files and `run.json`](../../log-record-standard/docs/output-files.md),
[sessions and lifecycle events](../../log-record-standard/docs/sessions-and-lifecycle.md).
Building, running and reading the output: [USAGE.md](USAGE.md). Results of runs:
[README.md](README.md#results-of-the-reference-runs).

## 1. Extension

| | |
|---|---|
| Name and version | `dm-ai/1.0.0` (`schema_extension`), extending base 1.0.0 |
| Schema | [schema/log-record.schema.json](schema/log-record.schema.json), registered as [log-record-standard/extensions/dm-ai.schema.json](../../log-record-standard/extensions/dm-ai.schema.json). Authoritative where it and this page disagree |

What it adds, and why:

- **`ext.elapsed_ms` and `ext.location_id`** on every record (section 5). `location_id` is a stable
  event key for statements that concatenate values into their message, which `dmtools-core` does
  often ([P5](../../procedure/pitfalls.md), [FINDINGS.md](FINDINGS.md#7-pitfalls)).
- **`process.module`** narrowed to `dmtools-core`, the only Gradle project whose tests run
  (section 3).
- **`test.engine`** narrowed to `junit-jupiter` and `junit-vintage`, the two engines of
  `dmtools-core`'s tests.
- **`run.json` `ext`** (section 6).

Not defined, because `dmtools-core` has no use for them: `ext.markers` (no Log4j 2 or SLF4J
markers are used) and `ext.logging_backend` (there is one backend, Log4j 2; SLF4J calls reach it
through `log4j-slf4j2-impl`).

## 2. Origin rules

The general rules, which decide `origin.category` from where the emitting code was loaded from and
skip JDK frames, are in the [standard](../../log-record-standard/docs/record.md#routing-app-vs-harness).
For dm.ai, the classpaths are recorded when the image is built, by
[docker/classpaths.init.gradle](docker/classpaths.init.gradle), into `/opt/logextract/`
(`app-modules.txt`, `app-classpath.txt`, `test-classpath.txt`). Package and logger names cannot be
used: `dmtools-core`'s tests share the `com.github.istin.dmtools` packages with the code they test,
and some tests pass loggers named after the test class into application code.

| Code location | `origin.category` |
|---|---|
| `dmtools-core/build/classes/java/main` and `build/resources/main` (module `dmtools-core`, including the `MCPToolExecutor` that `dmtools-annotation-processor` generates), and the classes / jar of `dmtools-mcp-annotations`, an `api` dependency of `dmtools-core` (module `dmtools-mcp-annotations`); both listed in `app-modules.txt` | `app` |
| A jar on the compile or runtime classpath of `dmtools-core`'s main source set, or a jar of the test classpath that resolves one of those modules in another version (`app-classpath.txt`): Log4j 2 and the SLF4J bridge, OkHttp, GraalVM polyglot / Truffle, Jackson, Gson, POI, PDFBox and the other runtime dependencies | `app_library` |
| `dmtools-core/build/classes/java/test`, `build/resources/test`, and anything loaded from `src/test` at run time | `test` |
| A jar found only on the test classpath: JUnit 4, Jupiter, Vintage, the JUnit Platform launcher, Mockito / ByteBuddy, Gradle's test-worker jars | `test_library` |
| JDK code with no non-JDK caller | `platform` |
| The extractor itself; every lifecycle record | `harness` |
| Code that cannot be located (generated classes): by logger name, `com.github.istin.dmtools.*` → `app`, known test tooling → `test_library`, anything else → `app_library` (resolution `logger_name`); otherwise `unknown` | – |

`origin.module` names the Gradle project of dm.ai's own code (`dmtools-core`, main or test, or
`dmtools-mcp-annotations`) and is `null` otherwise. `origin.artifact` is the jar file name, or
`classes` / `resources` (main source set) and `test-classes` / `test-resources`. The image build
fails if JUnit or Mockito ever reach `dmtools-core`'s main classpath, since they would then count as
`app_library`.

Examples:

- **`app`:** `KBOrchestrator` logging in the body of a test. Also a record whose logger is named
  after a test class: `KBStructureManager`, `CacheManager` and `RetryPolicy` log through a logger the
  caller hands them, and tests pass `LogManager.getLogger(SomeTest.class)`; the statement is in
  application code, so the record is `app`. Use `caller`, not `logger`, to see whose statement it
  is. `RetryUtil`'s `e.printStackTrace()` gives `stderr` records with category `app`.
- **`app_library`:** each new GraalVM JavaScript context prints Truffle's fallback-runtime warning
  ("The polyglot engine uses a fallback runtime…") to `System.err` through Truffle's own stream
  handler; the records are `stderr`, attributed to the Truffle jar.
- **`test`:** console output of test classes, for example `LLMOptimizedJsonTest`'s performance
  report.
- **`test_library`:** the JUnit Platform's discovery warning (the Vintage engine is deprecated),
  printed through `java.util.logging` on `System.err` at process scope; resolution
  `platform_caller`.

A `dmtools-core` class called by a test logs to `app-logs.jsonl`: those are the application's logs
for that test. Lines that Log4j 2's console appender prints are not recorded a second time as
console lines; the logging event itself is the record.

## 3. Process model

- **One test JVM per run:** Gradle's test worker for `:dmtools-core:test`, with the defaults dm.ai
  keeps (`maxParallelForks = 1`, `forkEvery = 0`). `process.module` is always `dmtools-core`, the
  process session key `process:dmtools-core`, and `run.json` `processes[]` has one entry.
- Both engines run in that JVM, the Jupiter engine first, then the Vintage engine. Tests run
  sequentially (no JUnit parallel execution is configured), so one node is active at a time, as the
  [standard's attribution rule](../../log-record-standard/docs/sessions-and-lifecycle.md#sessions)
  assumes.
- **One recorder per JVM, whatever the class loader** ([decision 11](#7-decisions)): a test that
  loads the classpath again in its own class loader does not open a second process.

## 4. Session mapping

How `dmtools-core`'s tests map onto the
[standard's sessions](../../log-record-standard/docs/sessions-and-lifecycle.md#sessions):

```
process     the test JVM (Gradle test worker)          key  process:dmtools-core
├── container   Jupiter test class                     key  [engine:junit-jupiter]/[class:…KBOrchestratorTest]
│   ├── test        one test method                    key  …/[method:testSourceCleanupIsInvoked()]
│   ├── container   @ParameterizedTest method          key  …/[test-template:parsePath(java.lang.String)]
│   │   └── test        one invocation                 key  …/[test-template-invocation:#1]
│   └── container   @Nested class                      key  …/[nested-class:Inner]   (dmtools-core has none)
└── container   JUnit 4 test class (Vintage engine)    key  [engine:junit-vintage]/[runner:…JiraClientCoverageTest]
    └── test        one test method                    key  …/[test:testGetTicket(…JiraClientCoverageTest)]
```

`test.class` is the outermost test class.

| `phase` | Jupiter | JUnit 4 |
|---|---|---|
| `before_all` | class initialisation, `@BeforeAll` | class initialisation, `@BeforeClass` |
| `before_each` | instance creation, `@TempDir`, `MockitoExtension`, `@BeforeEach` | instance creation, the runner's set-up, `@Before` |
| `test_body` | the test method | the `@Test` method |
| `after_each` | `@AfterEach` | `@After` |
| `after_all` | between tests, `@AfterAll` | between tests, `@AfterClass` |

The boundaries between `before_each`, `test_body` and `after_each` come from two parts of the
harness ([decision 2](#7-decisions)): for Jupiter tests the auto-detected `PhaseExtension`, whose
before / after test-execution callbacks run immediately around the test method; for JUnit 4 tests
the `Junit4PhaseAgent` Java agent, which marks the `@Test` method's call in
`FrameworkMethod#invokeExplosively`. When a JUnit 4 `@Before` fails, `after_each` starts with the
first `@After` method; when a Jupiter `@BeforeEach` fails, the `@AfterEach` output stays in
`before_each` (section 8). With `PHASE_AGENT=false` every JUnit 4 test is recorded entirely in
`test_body`.

**Attribution.** Production code and tests start threads ([FINDINGS.md](FINDINGS.md#2-concurrency)):
executor pools (`pool-N-thread-M` of `TestCasesGenerator`, `XrayRestClient`, `InstructionsGenerator`,
`ContextOrchestrator`, `TicketContext`; `confluence-parallel-N`; `jsr-worker` of
`AsyncJobWorkerPool`; `teammate-timer-js`), embedded HTTP servers (`OAuth2AuthenticationFlow` and the
tests' stub servers) and threads started by tests (`Thread-N`). Their records are
`attribution = "concurrent"` in the session of whatever node is active. A JUnit 4
`@Test(timeout = …)` body runs on JUnit's `Time-limited test` thread: `concurrent`, without phase
boundaries.

**Lifecycle events.** Besides the required events, the harness writes `plan_started`, and
`reporting_entry` for Jupiter `TestReporter` entries (`dmtools-core` publishes none).
`process_started` carries `details.runtime_version`, `runtime_vendor`, `os` and `log_level`.
`@Disabled` and `@Ignore` nodes get a `skipped` record in their own session, with the annotation's
text in `reason`.

## 5. `ext` fields of records

The `dm-ai/1.0.0` extension defines exactly these keys under `ext`, present on every record:

| Field | Type | Meaning |
|---|---|---|
| `elapsed_ms` | number | Milliseconds since `process.started_at`, microsecond precision; for timelines. Slightly negative for the few events Log4j 2 stamps before the recorder started. |
| `location_id` | 16 hex \| null | First 16 hex characters of SHA-1(`<caller.class>#<caller.method>:<caller.line>`): `statement_id` without the template. `null` iff `caller` is `null`. |

**Why `location_id`.** `dmtools-core` builds many messages by string concatenation
(`logger.debug("Stored in simple cache for key: " + key)`). For those, `message_template` is the
rendered text, so the standard's `statement_id` changes with the data, while the code location does
not. Use `location_id` as the event key, and `statement_id` only when the template matters.

## 6. `run.json` `ext`

| Field | Content |
|---|---|
| `ext.phases[]` | The Gradle invocation: `label` (`selected`, `all`, `unit`), `tests_filter` (the Gradle test filter; `null` for the whole suite) and `gradle_exit_code`. Empty when the run stopped before Gradle (a bad variable). |
| `ext.unmatched_selection` | Names in `TEST_CLASSES` that matched no test class (exit code 2). |

Project-specific content of standard fields:

| Field | Content |
|---|---|
| `config` | Besides the standard keys: `runtime_opts`, `gradle_offline`, `root_log_level` (`LOGEXTRACT_ROOT_LEVEL`), `phase_agent`, `preserve_log_levels` (`LOGEXTRACT_PRESERVE_LOG_LEVELS`), `test_engines` (`junit-jupiter`, `junit-vintage`), `max_parallel_forks` and `fork_every` (Gradle's defaults, section 3). |
| `project_version` | The `version=` line of upstream's `gradle.properties`, recorded when the image is built; `PROJECT_VERSION` overrides it. |
| `git_commit` | The `GIT_COMMIT` build argument; `tools/build.sh` passes the pinned commit. |
| `harness.name` | `logextract`. |
| `complete` | `false` if the test JVM did not reach `plan_finished`, Gradle failed, or no test JVM started. |

## 7. Decisions

What the harness does differently from upstream's unit-test command
(`.github/workflows/unit-tests.yml`: `./gradlew :dmtools-core:test --no-daemon -x integrationTest`
on JDK 17), and why; they follow from the consequences in
[FINDINGS.md](FINDINGS.md#8-consequences). Everything happens inside the image only, through the
Gradle init script [docker/logextract.init.gradle](docker/logextract.init.gradle) and the arguments
of [docker/run-tests.sh](docker/run-tests.sh); no upstream file is changed.

1. **Only `dmtools-core`.** dm.ai has three Gradle projects; `dmtools-mcp-annotations` and
   `dmtools-annotation-processor` have no tests. The harness runs `dmtools-core`'s `test` task, the
   suite upstream's CI runs. Its `integrationTest` source set (tests against live Jira, Confluence,
   GitHub, AI providers and other services, with credentials) is not part of that command and is not
   run: `TEST_SCOPE=it` ends with exit code 2, and `TEST_SCOPE=unit` and `all` are the same suite.
   Upstream's exclusion of `*CliJarSmokeTest` (it needs the shadow jar) stays.
2. **Phase boundaries.** Both engines already run on the JUnit Platform upstream
   (`useJUnitPlatform()`, `junit-vintage-engine` declared in `build.gradle`), so the
   `TestExecutionListener` sees every test without changing the engines. For the phases, Jupiter
   extension auto-detection is turned on (`junit.jupiter.extensions.autodetection.enabled=true`) so
   that `PhaseExtension` is registered; `dmtools-core`'s test classpath has no other auto-detectable
   extension. For JUnit 4, the extractor jar is loaded as a Java agent (`-javaagent:logextract.jar`);
   with ByteBuddy (shaded) it adds advice to `org.junit.runners.model.FrameworkMethod#invokeExplosively`.
   `PHASE_AGENT=false` turns the agent off.
3. **Logging configuration.** Upstream, Log4j 2 finds `dmtools-core/src/main/resources/log4j2.xml`
   on the test classpath (`src/test/resources` has no Log4j 2 file): console appender, root at
   `DEBUG`. The harness passes [docker/log4j2-extract.xml](docker/log4j2-extract.xml) with
   `-Dlog4j2.configurationFile`: the same console appender and pattern, root at `DEBUG`
   (`LOGEXTRACT_ROOT_LEVEL`), `com.github.istin` at `LOG_LEVEL` (default `DEBUG`, the same as
   upstream), plus the JSONL appender. Level changes the code under test makes at run time are kept
   (section 8): by default the run logs exactly what upstream logs.
4. **`LOGEXTRACT_PRESERVE_LOG_LEVELS` (opt-in, default `false`).** `McpCliHandler`'s constructor
   calls `configureCLILogging()`, which sets every Log4j 2 level to `OFF` for the rest of the JVM
   unless `log4j2.configurationFile` contains `debug` (the CLI's `--debug` mode). With `true`, the
   harness passes the same Log4j 2 file under a path that contains `debug`
   (`/opt/logextract/debug-mode/log4j2-extract.xml`), so levels stay as configured; the handler then
   logs one `ERROR` line "[DEBUG] Debug mode enabled, preserving log configuration" each time it is
   created. **This can change outcomes:** the handler's debug mode also makes error messages include
   stack traces, so some `McpCliHandlerTest` tests (`testErrorMessagesWithoutStackTrace`,
   `testVerboseFlagExplicitlyIgnored`, `testUnifiedJsonParsing`) fail with `true` and pass with
   `false`. Compare only runs with the same value.
5. **How tests are started.** Classes are compiled when the image is built; a run executes
   `./gradlew --offline --no-daemon -I logextract.init.gradle :dmtools-core:test` with every compile
   task excluded (`-x compileJava -x processResources -x classes -x compileTestJava
   -x processTestResources -x testClasses`) and `-x jacocoTestReport`. The init script makes the
   `test` task never up to date ([P1](../../procedure/pitfalls.md)), sets `ignoreFailures` (the exit
   code is computed from the records, [P7](../../procedure/pitfalls.md)), turns off
   `failOnNoMatchingTests` (unmatched names are reported by the harness, exit 2) and applies the
   selection with Gradle test filters (`TEST_CLASSES`; `Class#method` becomes `Class.method`).
6. **JVM options.** Upstream's stay: `-Djava.awt.headless=true -Dnet.bytebuddy.experimental=true
   -Xmx1536m`. The harness adds `-javaagent:logextract.jar`, `-Dlog4j2.configurationFile=…`, the
   Jupiter auto-detection property and `RUNTIME_OPTS` (default empty) after upstream's options, so an
   `-Xmx` there wins. `build.gradle` sets these options after an init script's callbacks run, so the
   harness applies its own once the project is evaluated ([P2](../../procedure/pitfalls.md)).
7. **JaCoCo off.** The `jacoco` plugin attaches its agent to the test JVM and `test` is
   `finalizedBy jacocoTestReport`, for coverage. The harness disables both; coverage does not change
   logging.
8. **One test JVM.** Gradle's defaults, which dm.ai keeps: one test worker (`maxParallelForks = 1`),
   never restarted (`forkEvery = 0`) ([P9](../../procedure/pitfalls.md)). No build cache,
   configuration cache, Develocity or test-retry plugin is used, so nothing else was removed.
9. **Runtime and tools.** JDK 17 (Temurin base image), the JDK of upstream's unit-test CI; Gradle
   from upstream's wrapper. `git` is installed and given an identity, as upstream's CI does before
   the tests (`PreCommitHookTest`, `SkillInstallerScriptsTest` and the shell-wrapper tests run git
   and shell scripts).
10. **Clean state per run.** The image build ends with a warm-up run (`ChangelogTest`,
    `AIPromptConfigTest`, `ConversationObserverTest`); its output and Gradle's test reports are
    deleted afterwards. Each container starts from the image, so files the tests write
    (`dmtools-core/temp/`, `dmtools-core/.dmtools-logs/`, `/root/.dmtools/cache`, `/tmp/junit*`)
    never carry over to a run in another container. Runs in the same container see them.
11. **One recorder per JVM, whatever the class loader.** `VacationsCoverageTest` builds a child
    `URLClassLoader` with the whole classpath, which loads a second copy of the extractor and of
    Log4j 2 (with the JSONL appender). That copy would open a second "process" with the same `pid`
    that never sees `plan_finished`, so `run.json` would say `complete: false` (exit 3). The first
    `Recorder` therefore sets the JVM-wide system property `logextract.recorder.owner`, and a
    `Recorder` created later in another class loader disables itself. What code logs inside that
    child loader is not captured (section 8).

## 8. Known gaps

- **Logging switched off part-way through the run (order-dependent, as upstream).** The first
  `McpCliHandler` created in the JVM (directly by `McpCliHandler*Test` and `UpgradeCommandTest`, or
  through `JobRunner` / `JobJavaScriptBridge` code paths) sets every Log4j 2 level to `OFF` for the
  rest of the JVM ([decision 4](#7-decisions)). The Jupiter engine runs first, in package order,
  then the Vintage engine; so after the switch, every remaining Jupiter class and all JUnit 4
  classes log nothing through Log4j 2 (console lines and lifecycle records are still captured).
  Upstream's own runs behave the same way. `LOGEXTRACT_PRESERVE_LOG_LEVELS=true` keeps the levels.
  Other tests change single logger levels and restore them (`CommandLineUtilsTest`,
  `CliCommandExecutorTest`, `OAuth2AuthenticationFlowTest`, `JobJavaScriptBridgeTest`).
- **Records of worker threads** (section 4) are attributed to whichever test is active when they
  are written, and their order relative to the test thread's records can change between runs.
  Filter on `session.attribution = "test_thread"` for strict causality and stable order.
- **Jupiter `@AfterEach` after a failing `@BeforeEach`.** Jupiter does not call the after-test-
  execution callback when the test method never ran, so that `@AfterEach` output is recorded in
  `before_each`. JUnit 4 `@After` methods are recognised by the agent.
- **Failing `@BeforeAll` / `@BeforeClass`.** The class is a `FAILED` container; Jupiter does not
  report its tests at all, the Vintage engine reports them as one failure.
- **`java.util.logging` output is console output.** `SourceCodeReader` logs through JUL, the JUnit
  Platform reports discovery issues through JUL, Truffle logs through its own stream handler. These
  reach `System.err` and become `stderr` records (with the emitting class as `caller`, no level, no
  template), not `log` records.
- **Output of child commands in files.** `CommandLineUtils` stores the full output of the shell
  commands it runs under `.dmtools-logs/cli/` (`DMTOOLS_CLI_LOG_DIR`); those files are command
  output, not log statements, and are not captured. What `CommandLineUtils` logs about the commands
  is captured.
- **Concatenated messages.** For statements that build their text with `+`, `message_template`
  equals the rendered message and `message_arguments` is `[]`; see section 5 for the stable key.
- **Run-specific values in messages.** Temp directories (`/tmp/junit-…`), timestamps in file names,
  ports of the stub servers, durations, random Mockito class names and object hashes appear in
  message texts. Mask them ([standard masks](../../log-record-standard/docs/comparing-runs.md),
  plus the project masks in [DETERMINISM.md](DETERMINISM.md#6-recommendations-for-using-these-logs))
  when comparing texts. `LLMOptimizedJsonTest` prints timing comparisons ("…% faster" /
  "…% slower") whose wording, and number of lines, changes between runs.
- **`timestamp_order` warning ([P6](../../procedure/pitfalls.md)).** A log event's timestamp is
  taken by Log4j 2 when the event is created; `seq` is assigned when the record is written. When a
  worker thread and the test thread log within microseconds, the later `seq` can carry a slightly
  earlier timestamp, and the validator warns. Order records by `seq`, never by `timestamp`.
- **Pruned stack traces of test failures.** The JUnit Platform removes framework frames from
  failure stack traces; the `exception` of a `test_finished` record holds only the frames down to
  the test method. Logged exceptions are not affected.
- **Timeouts.** A Jupiter `@Timeout(threadMode = SEPARATE_THREAD)` or a JUnit 4 `@Test(timeout = …)`
  runs the body on another thread (`concurrent` attribution, no phase boundaries).
- **Native JVM output** (crash reports, GC logs) is not captured; Gradle's own output is in
  `raw/console.log`.
- **Logging inside a test's own class loader.** Records logged by a second copy of the code
  ([decision 11](#7-decisions)), such as Apache POI's lines in `VacationsCoverageTest`, are not
  captured.
- **Tests that cannot run reproducibly in the whole suite** ([P11](../../procedure/pitfalls.md)):
  the `CliCommandExecutorTest` tests that run git commands fail with "not a git repository", because
  the upstream checkout the image is built from has no `.git` directory (upstream's CI runs in a
  full checkout); with `LOGEXTRACT_PRESERVE_LOG_LEVELS=true`, the `McpCliHandlerTest` tests of
  decision 4 fail as well. Not part of the suite: the `integrationTest` source set (decision 1) and
  `*CliJarSmokeTest`. `GitHubWorkflowIntegrationTest` needs `GITHUB_TOKEN` and is disabled upstream.
