# Findings: dm.ai

What reading the sources of dm.ai showed ([survey, step 2b](../../procedure/survey-and-schema.md#2b-read-the-sources)),
and which modules are in scope. Every finding names the file in the upstream sources
(`work/dm-ai/src`) that shows it; paths under `dmtools-core/src/main/java/com/github/istin/dmtools/`
are shortened to `main:…`, those under `dmtools-core/src/test/java/com/github/istin/dmtools/` to
`test:…`. The harness was built before this document was written: the findings were checked against
the sources afterwards, and where the harness's runs confirmed one, the document that records the
run is linked.

## 1. Scope

- Upstream commit `30e0bc11072db6ab65dabb364b50f73346b33469` ([upstream.env](upstream.env)).
- Module read: `dmtools-core` ([SURVEY.md](SURVEY.md#4-decision)): its production code
  (`src/main`) and its unit tests (`src/test`). Its `src/integrationTest` source set was read only
  for its external needs (section 6).
- `dmtools-mcp-annotations` and `dmtools-annotation-processor` have no tests; they were only checked
  for concurrency (section 2).

## 2. Concurrency

Searched for: threads and executors (`new Thread`, `Executors`, `ExecutorService`,
`ScheduledExecutorService`, `CompletableFuture.*Async`, `ForkJoinPool`, `parallelStream`, `Timer`),
embedded servers, asynchronous HTTP calls, latches and timeouts in tests, and parallel test settings
in the build files.

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `dmtools-core` | `direct` | Production code starts threads of its own: see the list below | The procedure's rule for `direct` is to exclude. **Included by the human's decision** (section 9) |
| `dmtools-mcp-annotations` | `none` | Annotation types and plain definition classes only (`dmtools-mcp-annotations/src/main/java/com/github/istin/dmtools/mcp/`) | Keep (not in scope: no tests) |
| `dmtools-annotation-processor` | `none` | `MCPToolProcessor` runs inside `javac` at compile time and generates source code; it starts no thread | Keep (not in scope: no tests) |

**Production code of `dmtools-core`** (each starts threads when its code path runs):

| File | Construct |
|---|---|
| `main:qa/TestCasesGenerator.java` | `Executors.newFixedThreadPool(params.getParallelTestCaseCheckThreads())` for parallel chunk checks when `isEnableParallelTestCaseCheck()`; a second `newFixedThreadPool` for parallel post-verification when `isEnableParallelPostVerification()` |
| `main:qa/InstructionsGenerator.java` | `Executors.newFixedThreadPool(threadCount)` and `executor.submit(…)` to generate instructions for chunks in parallel |
| `main:atlassian/jira/xray/XrayRestClient.java` | `Executors.newFixedThreadPool(parallelism)` with a `Semaphore` rate limiter for parallel GraphQL fetches |
| `main:atlassian/confluence/ConfluenceParallel.java` | `Executors.newFixedThreadPool(poolSize, …)` with threads named `confluence-parallel-N` (sequential when the pool size is 1) |
| `main:context/ContextOrchestrator.java` | A fixed thread pool created in the constructor and a completion service (`completionService.submit`) |
| `main:ai/TicketContext.java` | `Executors.newFixedThreadPool(threadPoolSize)` with `CompletableFuture.supplyAsync(() -> fetchSingleTicket(key), executorService)` |
| `main:job/AsyncJobWorkerPool.java` | `Executors.newFixedThreadPool(workers, …)` with daemon threads named `jsr-worker`: the JavaScript `runAsync` jobs of the job runner (`main:job/RunAsyncJobSupport.java`, `main:job/JobJavaScriptBridge.java`) |
| `main:teammate/CliExecutionHelper.java` | `Executors.newSingleThreadScheduledExecutor` with a daemon thread `teammate-timer-js` and `scheduleAtFixedRate` (`runWithTimer`) |
| `main:microsoft/common/auth/OAuth2AuthenticationFlow.java` | `HttpServer.create(…)` and `server.start()`: an embedded HTTP server for the OAuth redirect, which completes a `CompletableFuture` from its handler thread |

Child processes (not threads): `main:common/utils/CommandLineUtils.java` (`ProcessBuilder`, output
read on the calling thread), `main:job/CompileCommand.java`, `main:job/UpgradeCommand.java`.

**Tests of `dmtools-core`** also run code on other threads:

- Stub HTTP servers (`com.sun.net.httpserver.HttpServer.create`) in
  `test:networking/AbstractRestClientCoverageTest.java`, `test:networking/AbstractRestClientRetryTest.java`,
  `test:atlassian/jira/JiraClientHttpCoverageTest.java`, `test:github/GitHubNetworkCoverageTest.java`,
  `test:ai/bedrock/BedrockAIClientHttpCoverageTest.java`, `test:common/networking/RestClientDownloadFileTest.java`,
  `test:pack/AgentPackResolverTest.java`, `test:pack/RunCommandProcessorPackTest.java`,
  `test:job/AgentPackResolverTest.java`.
- Threads and latches: `test:microsoft/common/auth/OAuth2AuthenticationFlowTest.java`
  (`new Thread(…)`, `CountDownLatch`), `test:teammate/TeammateTimerJSActionTest.java` and
  `test:teammate/CliExecutionHelperTest.java` (`CountDownLatch` waiting for the timer thread).
- JUnit 4 `@Test(timeout = 10000)` in `test:cli/CliCommandExecutorTest.java`: JUnit 4 runs such a
  test body on a separate thread. (`test:job/JobRunnerMcpIntegrationTest.java` has a Jupiter
  `@Timeout(15)`, which runs on the test thread by default.)
- Tests that drive the concurrent production paths above, for example
  `test:qa/TestCasesGeneratorParallelTest.java` (`setEnableParallelTestCaseCheck(true)`),
  `test:job/RunAsyncJobTest.java` (`runAsync`), `test:atlassian/confluence/ConfluenceParallelTest.java`,
  `test:context/ContextOrchestratorTest.java`, `test:ai/TicketContextTest.java`.

**Libraries on tested paths:** HTTP calls go through OkHttp synchronously
(`main:networking/AbstractRestClient.java`: `client.newCall(request).execute()`); there is no
`enqueue` or `sendAsync` call. Log4j 2 is configured with a synchronous console appender
(`dmtools-core/src/main/resources/log4j2.xml`), so logging itself starts no thread. Threads that
OkHttp and GraalVM may start internally were not examined (their sources are not in the checkout).

**Build:** no parallel test execution. `dmtools-core/build.gradle` and the root `build.gradle` set
neither `maxParallelForks` nor `forkEvery` (Gradle's defaults: one test JVM, never restarted); there
is no `junit-platform.properties` under `dmtools-core/src/test/resources`, and no build file sets
`junit.jupiter.execution.parallel.*`.

Thread-safety hints: `main:atlassian/jira/xray/XrayRestClient.java` (`Semaphore`, `AtomicLong`),
`main:common/utils/PropertyReader.java` (`ThreadLocal` overrides, which
`AsyncJobWorkerPool.dispatch` copies to the `jsr-worker` threads).

The harness's runs confirm that these threads log: records on `pool-N-thread-N`, `jsr-worker`,
`Time-limited test` and `Thread-N` threads, interleaved with the test thread, are the order
differences analysed in [DETERMINISM.md, section 4.4](DETERMINISM.md#44-worker-threads-order-attribution).

## 3. Build and runtime

- Gradle, through the wrapper (`gradle/wrapper/gradle-wrapper.properties`: Gradle 9.9.2). Three
  projects (`settings.gradle`): `dmtools-core`, `dmtools-mcp-annotations` (an `api` dependency of
  `dmtools-core`) and `dmtools-annotation-processor` (an `annotationProcessor` dependency).
- Java 17: `sourceCompatibility` / `targetCompatibility` 17 in the root `build.gradle`.
- CI: `.github/workflows/unit-tests.yml` runs `./gradlew :dmtools-core:test --no-daemon -x integrationTest`
  on Temurin 17 (`actions/setup-java`, `java-version: '17'`), after configuring a git identity
  (`git config --global user.name / user.email`) and with `GITHUB_TOKEN` in the environment. The
  other workflow that runs the tests (`coverage.yml`) also uses 17, so 17 is the newest JDK the main
  CI tests on.

## 4. Tests

- **Frameworks and engines** (`dmtools-core/build.gradle`): JUnit 4 (`junit:junit:4.13.2`) run by
  the JUnit Vintage engine (`junit-vintage-engine`, version `versions.junit`), JUnit Jupiter through
  the JUnit BOM of the same version, `junit-platform-launcher`, Mockito (`mockito-core`,
  `mockito-junit-jupiter`). `useJUnitPlatform()` in both the root `subprojects { test { … } }`
  block and `dmtools-core`'s `test` block: both engines run in one JVM.
- **Test kinds:** plain unit tests; Mockito tests (`@RunWith(MockitoJUnitRunner.class)`,
  `@ExtendWith(MockitoExtension.class)`); `@ParameterizedTest`
  (`test:atlassian/confluence/index/ConfluencePagePathParserTest.java`, `test:job/MCPToolTransformationTest.java`);
  `@Disabled` (`test:github/GitHubWorkflowIntegrationTest.java`) and `@org.junit.Ignore`
  (`test:common/utils/LLMOptimizedJsonTest.java`); assumptions (`Assume` / `Assumptions`, e.g.
  `test:atlassian/jira/xray/XrayClientTest.java`); class-level set-up (`@BeforeClass` / `@BeforeAll`);
  `@TempDir`; stub HTTP servers and threads (section 2); child processes (`test:common/utils/PreCommitHookTest.java`,
  `test:job/SkillInstallerScriptsTest.java`, `test:job/DmtoolsShellWrapperTest.java` run git and shell
  scripts); the GraalVM JavaScript engine of the job runner (`test:job/JobJavaScriptBridgeTest.java`,
  `test:job/JsCrossRuntimeConformanceTest.java`); a test that loads the classpath again in its own
  `URLClassLoader` (`test:vacation/VacationsCoverageTest.java`). No `@Nested` class, no JUnit 4
  `Parameterized` runner, no Testcontainers.
- **Test task settings** (`dmtools-core/build.gradle`, `test`): `jvmArgs '-Djava.awt.headless=true',
  '-Dnet.bytebuddy.experimental=true', '-Xmx1536m'`; `testLogging` of every event and of standard
  out / err; `finalizedBy jacocoTestReport`; `filter { excludeTestsMatching '*CliJarSmokeTest' }`
  (that test needs the shadow jar and has its own task, `shadowJarSmokeTest`). The
  `integrationTest` task is separate and not part of `test`.
- **Build extensions that change test execution:** the `jacoco` plugin (root `subprojects` block and
  `dmtools-core/build.gradle`) attaches its agent to the test JVM. No build cache
  (`gradle.properties` has no `org.gradle.caching`), no Develocity, no test-retry plugin
  (`settings.gradle`, `build.gradle`).
- **Size:** see [SURVEY.md](SURVEY.md#2-size-per-module). The parameterised methods add rows the
  annotation count does not include.

## 5. Logging

- **APIs and backend** (`dmtools-core/build.gradle`): Log4j 2 API and core (`log4j-api`,
  `log4j-core`, `versions.log4j`) as the backend; the SLF4J API bridged to it by `log4j-slf4j2-impl`,
  the only SLF4J provider declared. Most classes log through `LogManager.getLogger`; a few through
  SLF4J (`main:common/utils/RetryUtil.java`, `main:job/JavaScriptExecutor.java`,
  `main:report/projectstatus/presentation/tables/LabelAnalysisGenerator.java`); one through
  `java.util.logging` (`main:file/SourceCodeReader.java`), which has no bridge to Log4j 2 and writes
  to `System.err`. A `logback.xml` lies in `dmtools-core/src/main/resources`, but no Logback
  dependency is declared.
- **Console output of application code:** `main:common/utils/RetryUtil.java` calls
  `e.printStackTrace()`.
- **Loggers passed in by the caller:** some application classes log through a logger they receive
  (`main:common/utils/CacheManager.java`, `main:common/kb/utils/KBStructureManager.java`,
  `main:networking/RetryPolicy.java`), and tests pass loggers named after the test class
  (`test:common/kb/utils/KBStructureManagerCoverageTest.java`:
  `LogManager.getLogger(KBStructureManagerCoverageTest.class)`).
- **Test logging configuration:** none. `dmtools-core/src/test/resources` holds only test data, so
  the tests use `dmtools-core/src/main/resources/log4j2.xml` (console appender on `SYSTEM_OUT`, root
  `DEBUG`). `log4j2-cli.xml` and `log4j2-debug.xml` in the same folder are used by the command-line
  tool.
- **Run-time level changes:** `main:mcp/cli/McpCliHandler.java`: the constructor calls
  `configureCLILogging()`, which sets every Log4j 2 level to `OFF` for the rest of the JVM
  (`Configurator.setAllLevels(…, Level.OFF)`, `Configurator.setRootLevel(Level.OFF)`) unless the
  system property `log4j2.configurationFile` contains `debug`. Tests change single levels and restore
  them: `test:common/utils/CommandLineUtilsTest.java` (`Configurator.setLevel`), and logger-level
  changes in `test:cli/CliCommandExecutorTest.java`, `test:microsoft/common/auth/OAuth2AuthenticationFlowTest.java`
  and `test:job/JobJavaScriptBridgeTest.java`.

## 6. External needs and timing-dependent logging

- **Live services:** the `integrationTest` source set (`dmtools-core/src/integrationTest`) calls
  Jira, Confluence, GitHub, AI providers and other services with credentials; upstream's CI does not
  run it (`-x integrationTest`). Among the unit tests, `test:github/GitHubWorkflowIntegrationTest.java`
  reads `GITHUB_TOKEN` and is `@Disabled`.
- **Network in unit tests:** the HTTP servers the tests use are local stubs (section 2).
- **Native tools:** git and a POSIX shell (`test:common/utils/PreCommitHookTest.java`,
  `test:job/SkillInstallerScriptsTest.java`, `test:job/DmtoolsShellWrapperTest.java`); git commands
  that expect a git work tree (`test:cli/CliCommandExecutorTest.java`, e.g.
  `git rev-parse --quiet --verify MERGE_HEAD`). Upstream's CI runs in a full checkout with a git
  identity configured.
- **Timing-dependent output:** messages that print measured durations
  (`main:networking/AbstractRestClient.java`, `main:job/JobJavaScriptBridge.java`,
  `main:context/ContextOrchestrator.java`); `test:common/utils/LLMOptimizedJsonTest.java` prints
  performance comparisons whose wording depends on the measured times; back-off and rate-limit waits
  (`main:common/utils/RetryUtil.java`, `XrayRestClient.enforceRateLimit`); the JUnit 4 timeouts of
  section 2. No rate-limited or log-once logger was found.

## 7. Pitfalls

| # | Applies | Where in the sources | Handling |
|---|---|---|---|
| P1 | Partly | No retry plugin and no build cache (section 4); Gradle's up-to-date check can still skip a `test` task whose inputs did not change | Mark the `test` task never up to date |
| P2 | Yes | `dmtools-core/build.gradle` sets `jvmArgs` and applies JaCoCo in its own `test` block, after an init script's callbacks run | Apply the harness settings to the `test` task after the project is evaluated, and check that they reach the test JVM |
| P3 | No | One SLF4J provider declared (`log4j-slf4j2-impl`); the `logback.xml` resource has no Logback to read it | Record the classpaths at image build time |
| P4 | One backend | Log4j 2, with SLF4J bridged to it; JUL (`SourceCodeReader`) and GraalVM write to `System.err` | One Log4j 2 appender; JUL and GraalVM output captured as console lines |
| P5 | Yes | Messages built by concatenation, e.g. `main:qa/TestCasesGenerator.java` (`logger.debug("[DEBUG-LINKING] testCasesToVerify count: " + …)`) | `ext.location_id` |
| P6 | Yes | Worker threads (section 2) log close in time to the test thread | Expect `timestamp_order`; order by `seq` |
| P7 | Yes | A failing test fails the Gradle build; with failures ignored, Gradle exits 0 | Exit code from the records |
| P8 | Yes | GraalVM's runtime warning and the JUnit Platform's discovery warning are printed outside the project's logging | Classify by caller: GraalVM is a runtime library, the JUnit Platform a test library |
| P9 | Yes | One test JVM by Gradle's defaults (section 2, build) | Keep it |
| P10 | Yes | The thread pools, servers and timers of section 2 log into whatever test is active | `attribution = concurrent`; report `test_thread`-only views |
| P11 | Yes | `integrationTest` (live services), git tests that need a work tree, `GITHUB_TOKEN` (section 6); `*CliJarSmokeTest` needs the shadow jar | Keep upstream's exclusions; list the rest as known gaps |
| P12 | No | No Testcontainers or Docker use in the tests | – |
| P13 | Yes | Root and `com.github.istin` loggers at `DEBUG` (`log4j2.xml`); the `McpCliHandler` switch changes the volume of everything that runs after it | Measure per class; make the level switch a harness option |
| P14 | No | No rate-limited or log-once logger | – |

## 8. Consequences

- **Build adjustments the image needs:** compile main and test classes at image build time and run
  only the `test` task offline; JaCoCo off for the test JVM; failures ignored and the `test` task
  never up to date; Gradle test filters for the selection, without failing on unmatched filters;
  the harness's Log4j 2 configuration in place of `log4j2.xml`; Jupiter extension auto-detection
  for phase boundaries and a Java agent for JUnit 4 phase boundaries; git installed with an
  identity, as in CI.
- **Tests that cannot run reproducibly:** the `integrationTest` source set; `CliCommandExecutorTest`
  tests that need a git work tree, when the image has none; `GitHubWorkflowIntegrationTest`
  (disabled upstream); `*CliJarSmokeTest` (excluded upstream). The comparisons
  `LLMOptimizedJsonTest` prints differ between runs.
- **Gaps expected:** logging switched off for the rest of the JVM once a test creates an
  `McpCliHandler`, so the application stream depends on test order; records of worker threads
  attributed to whatever test is active; JUL and GraalVM output only as console lines;
  run-specific values (durations, temp paths, ports) in messages; a test that loads the classpath
  again in its own class loader (`VacationsCoverageTest`) loads a second copy of the capture code.

How the harness handles each of these: [SCHEMA.md, decisions](SCHEMA.md#7-decisions) and
[known gaps](SCHEMA.md#8-known-gaps).

## 9. Decision

- **In scope:** `dmtools-core`, its `test` source set, as run by upstream's unit-test CI
  (`./gradlew :dmtools-core:test -x integrationTest`). This is the scope the harness was built for;
  the human chose it when the harness was started, before the concurrency check of section 2 was
  part of the procedure.
- **Excluded:** `dmtools-mcp-annotations` and `dmtools-annotation-processor` (no tests); the
  `integrationTest` source set (live services and credentials); `*CliJarSmokeTest` (upstream's own
  exclusion).
- **Decision on the `direct` class:** section 2 classes `dmtools-core` as `direct`, for which the
  procedure recommends exclusion. The human decided to include the module explicitly, despite the
  class. Reason: the concurrency affects only the order of records written by worker threads
  relative to the test thread; the set of records is the same from run to run. The harness records
  this with `attribution = concurrent` and `timestamp_order` ([SCHEMA.md, known gaps](SCHEMA.md#8-known-gaps)),
  and the determinism study measures the effect ([DETERMINISM.md](DETERMINISM.md#44-worker-threads-order-attribution)).
  Users of the logs compare sequences on the test thread only and the other records as a multiset
  ([DETERMINISM.md, recommendations](DETERMINISM.md#6-recommendations-for-using-these-logs)).
