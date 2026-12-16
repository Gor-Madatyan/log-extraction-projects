# openapi-generator: findings from the sources

What reading the sources of the modules chosen in [SURVEY.md](SURVEY.md) shows
([survey, step 2b](../../procedure/survey-and-schema.md#2b-read-the-sources)). Like the survey, it was
written after the harness had been built: it records the sources' side of the decisions the harness
already makes ([SCHEMA.md §7](SCHEMA.md#7-decisions)). Paths are relative to
`work/openapi-generator/src`; test and main classes are named relative to
`org/openapitools/codegen/`.

## 1. Scope

- Upstream commit `16ca4215876e9960d21528de5aca88890f27743c` ([upstream.env](upstream.env)).
- Read: `modules/openapi-generator` (`src/main`, `src/test`, `pom.xml`), the production code of
  `modules/openapi-generator-core`, which it depends on, the root `pom.xml`, `.mvn/extensions.xml`
  and `.github/workflows/linux.yaml`.

## 2. Concurrency

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `modules/openapi-generator` | `tests` | **Tests that run production code on other threads:** `DefaultCodegenTest#testExecutePostProcessor` submits three calls of `DefaultCodegen.executePostProcessor` (which logs at `INFO` / `ERROR`) to `Executors.newFixedThreadPool(1)`; `cppboostbeast/CompositionDescriptorTest#isolatesCompositionStateAcrossParallelGeneratorInstances` runs eight `CppBoostBeastClientCodegen.processOpts()` / `preprocessOpenAPI()` tasks on `Executors.newFixedThreadPool(4)` (`invokeAll`), and `AbstractCppCodegen.processOpts()` logs two `INFO` lines per task. **Production code (`src/main`):** no thread, executor, timer, scheduler or parallel stream. `DefaultCodegen.executePostProcessor` starts a child process (`Runtime.exec`) and waits for it on the calling thread; generators call it only when file post-processing is enabled and an `*_POST_PROCESS_FILE` environment variable is set. `utils/JsonCacheImpl.flushOnShutdown` would register a shutdown-hook thread, but nothing calls it. **Libraries on tested paths:** the Caffeine caches of `utils/OnceLogger.java`, `utils/StringUtils.java` and `DefaultCodegen.java` (`sanitizedNameCache`) set no `executor(…)`, so Caffeine runs its cache maintenance on `ForkJoinPool.commonPool()` (its default; library code, not in these sources); the cached functions do not log, and `OnceLogger` decides on the calling thread. `languages/JavaHelidonCommonCodegen.java` (`VersionUtil`) uses `java.net.http.HttpClient` and `java.util.prefs.Preferences`, which start JDK threads of their own; neither logs through SLF4J. | Keep the module. Only the two tests above run application code concurrently: their records are `concurrent`, and the order of `CompositionDescriptorTest`'s records across four threads is not fixed. Leave both tests out of repeated whole-suite runs, or filter on `session.attribution = test_thread`. The library threads do not log, so they need nothing. |
| `modules/openapi-generator-core` (production code only) | `none` | No thread, executor, timer, process or parallel-stream construct in `src/main`. Its own tests are not run by the harness. | Keep (its code runs inside the tests of `modules/openapi-generator`). |

**Parallel test execution set by the build.** The root `pom.xml` configures Surefire with
`<parallel>classes</parallel>` and `<threadCountClasses>3</threadCountClasses>`. Surefire reads these
only in its TestNG and JUnit 4.7 providers; `testng-engine` and `junit-jupiter-api` put the JUnit
Platform on the module's test classpath, so Surefire runs the module on its JUnit Platform provider,
which ignores them (the harness's session keys, `[engine:testng]/…`, confirm the provider). There is
no `junit-platform.properties` in `src/test/resources`, no `junit.jupiter.execution.parallel.*`
setting, and no TestNG `parallel`, `threadPoolSize`, `invocationCount` or `timeOut` attribute in the
module's tests. `forkCount` and `reuseForks` are not set (Surefire's defaults: one reused JVM).

Hints only (thread-safety constructs, which start nothing): `OnceLogger` counts messages in
`AtomicInteger`s; `VersionUtil` guards its singleton with a `ReentrantLock`; `TemplateManager` opens
template resources without caches, with a comment about concurrent Gradle workers (the Gradle
plugin, outside this module's tests). `kotlin/KotlinTestUtils.java` embeds the Kotlin compiler
(`kotlin-compiler-embeddable`, test scope) to compile generated code; whether the compiler starts
threads is not visible in these sources, and it does not run the module's code.

## 3. Build and runtime

- Maven multi-module build (root `pom.xml`, Maven wrapper). `modules/openapi-generator` depends on
  `modules/openapi-generator-core`; both are compiled for Java 11 (`maven.compiler.source` /
  `target` in the root `pom.xml`).
- Runtime: **JDK 17**, the newest JDK of the main CI build, `.github/workflows/linux.yaml`
  (matrix `java: [11, 17]`, Temurin), which runs `./mvnw … install` on the whole build.
- `.mvn/extensions.xml` loads the Develocity Maven extension (build scans, build cache) and its
  common custom user data extension; CI passes `DEVELOCITY_ACCESS_KEY`.
- The root `pom.xml` sets Surefire's `<argLine>` to `@{argLine} -XX:+StartAttachListener`, where
  `@{argLine}` is filled by `jacoco:prepare-agent`.

## 4. Tests

- **Frameworks and engines.** TestNG (version managed in the root `pom.xml`) for almost every
  class, run on the JUnit Platform through `org.junit.support:testng-engine` (test scope in the
  module's `pom.xml`). JUnit Jupiter (`junit-jupiter-api` only; Surefire adds the engine) in
  `ArchUnitRulesTest` and `cppboostbeast/DependentRequiredParserRetentionTest`. Surefire's
  `junitArtifactName` is `none:none`, `testNGArtifactName` is `org.testng:testng`.
- **Test kinds.** Plain unit tests; `@BeforeClass` / `@BeforeMethod` / `@AfterMethod` /
  `@AfterClass` set-up; `@BeforeTest` (`utils/OnceLoggerTest`, `kotlin/KotlinReservedWordsTest`);
  TestNG data providers (`@DataProvider`); disabled tests (`@Test(enabled = false)`); `priority`
  ordering (`languages/features/DocumentationProviderFeaturesTest`); options tests derived from
  `AbstractOptionsTest` with Mockito; generator tests that parse a spec and generate code into
  `Files.createTempDirectory` directories; tests that compile the generated code (javac through
  `ToolProvider.getSystemJavaCompiler()`, Kotlin through `KotlinTestUtils`); tests that call
  external tools (section 6); ArchUnit rules on the production classes; and the two tests with
  thread pools of section 2.
- **Surefire settings** (root `pom.xml`, Surefire 3.2.5): `parallel` / `threadCountClasses`
  (section 2), `useSystemClassLoader=false`, `rerunFailingTestsCount=2`, the `argLine` above, the
  JaCoCo agent as a plugin dependency, and system properties for `OnceLogger`
  (`…oncelogger.expiry=1000`, `…oncelogger.cachesize=5000`). Default includes, no groups, no
  Failsafe.
- **Build extensions** that change test execution: the Develocity build cache
  (`.mvn/extensions.xml`).
- **Size:** `test_classes` and `test_methods` of `modules/openapi-generator` in
  [SURVEY.md](SURVEY.md); data-provider rows are not counted there.

## 5. Logging

- **API:** SLF4J 1.7 (`slf4j-api`, and `slf4j-ext`, whose `LoggerWrapper` `OnceLogger` extends).
  `languages/JavaHelidonCommonCodegen.java` (`VersionUtil`) logs through `System.Logger`, which goes
  to `java.util.logging` unless a bridge is present; the module declares no `jul-to-slf4j`.
- **Backends on the test classpath:** `logback-classic` 1.2 (test scope) and `slf4j-simple`
  (runtime scope, the binding of the CLI). Two SLF4J 1.7 bindings: the winner depends on classpath
  order ([P3](../../procedure/pitfalls.md)).
- **Test logging configuration:** `modules/openapi-generator/src/test/resources/logback.xml`
  (console appender, root `INFO`). The module's `pom.xml` excludes `logback.xml` from the main
  resources.
- **Wrappers:** `utils/OnceLogger.java` wraps a logger (`once(LOGGER).warn(…)`), drops a message it
  has already logged within the expiry window and marks the messages it lets through with the SLF4J
  marker `ONCE`.
- **Console output:** generators print to `System.out` (for example the closing banner of
  `postProcess()`); `config/CodegenConfigurator.java` prints `[error]` lines to `System.err`.
- No MDC is set anywhere in the production code.

## 6. External needs and timing-dependent logging

- **Live network data:** `JavaHelidonCommonCodegen.VersionUtil` downloads
  `https://helidon.io/cli-data/versions.xml` the first time a Helidon generator needs a version
  (tests: `java/helidon/JavaHelidonCommonCodegenTest`,
  `java/helidon/JavaHelidonCommonCodegenPackagePrefixTest`, `languages/HelidonCommonCodegenTest`).
  It stores the result in the Java user preferences and falls back to the stored or built-in list
  when offline, so its result depends on the network and on what an earlier run in the same
  container stored.
- **Native tools:** `go/GoClientCodegenTest` runs `go` (returns early when it is missing or older
  than 1.23), `typescript/fetch/TypeScriptFetchClientCodegenTest` runs `node` and `tsc`, and
  `php/PhpSymfonyServerCodegenTest` runs `php -l` (both throw `SkipException` when the tool is
  missing). The [Dockerfile](Dockerfile) installs none of them.
  `DefaultCodegenTest#testExecutePostProcessor` runs `echo`.
- **No** remote specs, databases, containers or browsers: the tests read their specs from
  `src/test/resources`.
- **Timing-dependent logging:** `OnceLogger` keeps its counters in a Caffeine cache with
  `expireAfterWrite` on the system clock (defaults in `OnceLogger.java`: 2,000 ms, 200 entries;
  Surefire overrides them, section 4). Whether a repeated message is logged depends on the time
  since it was last logged and on what ran before in the JVM. The other Caffeine caches
  (`StringUtils`, `DefaultCodegen.sanitizedNameCache`) expire on access, but the functions they
  cache do not log.
- **Order:** some code iterates JDK immutable collections, whose order is randomised per JVM, for
  example the `Map.of` of HTTP methods that `OpenAPINormalizer` filters and logs per operation.
- **Run-specific values:** messages that concatenate temp-directory paths; generators that put the
  date (`AbstractTypeScriptClientCodegen` snapshot versions) or random values
  (`UUID.randomUUID()` in `AspNetServerCodegen`, `CSharpFunctionsServerCodegen`,
  `CSharpClientCodegen`, `EiffelClientCodegen`; `Math.random()` in `JavaCXFExtServerCodegen`) into
  what they generate.

## 7. Pitfalls

| Pitfall | Where in the sources | Handling in the harness |
|---|---|---|
| [P1](../../procedure/pitfalls.md) retries and result caches | `rerunFailingTestsCount=2` in the root `pom.xml`; Develocity build cache in `.mvn/extensions.xml` | The image removes the line and the file |
| [P2](../../procedure/pitfalls.md) settings the build overrides | `@{argLine}` in the root `pom.xml` cannot be reached by `-DargLine`; explicit `rerunFailingTestsCount` cannot be overridden by `-D` | The image edits the root `pom.xml` (`@{argLine}` → `${argLine}`, line removed) |
| [P3](../../procedure/pitfalls.md) several bindings | `logback-classic` (test) and `slf4j-simple` (runtime) in the module's `pom.xml` | `slf4j-simple` is excluded from the test classpath |
| [P4](../../procedure/pitfalls.md) one hook per backend | Logback for SLF4J; `java.util.logging` through `System.Logger` in `VersionUtil` | Logback appender; JUL is bridged only if `jul-to-slf4j` is on the test classpath, otherwise its console output is captured as `stderr` lines |
| [P5](../../procedure/pitfalls.md) data in templates | Statements that concatenate values (`LOGGER.warn("Unknown type found in the schema: " + schema.getType())`) | `ext.location_id` |
| [P6](../../procedure/pitfalls.md) clock resolution | Logback 1.2 stamps events in milliseconds | Expected `timestamp_order` warning |
| [P7](../../procedure/pitfalls.md) build exit status | Maven's exit status does not tell test failures from build errors once test failures are ignored, as the harness must to keep the output | `run-tests.sh` derives the exit code from the records |
| [P8](../../procedure/pitfalls.md) platform output | JVM warnings; JUL console output with no application caller | `platform` in `harness-logs.jsonl` |
| [P9](../../procedure/pitfalls.md) fork strategy | One reused Surefire JVM (defaults) | Kept |
| [P10](../../procedure/pitfalls.md) logging outside the test | The two thread-pool tests of section 2; testng-engine instantiates test classes and evaluates data providers during discovery | `concurrent` attribution; discovery output at process scope (known gap) |
| [P11](../../procedure/pitfalls.md) tests that cannot run isolated | Helidon version download; `go`, `node` / `tsc`, `php` | Tools not installed; listed in the known gaps |
| [P12](../../procedure/pitfalls.md) infrastructure | None: no Testcontainers or Docker use | – |
| [P13](../../procedure/pitfalls.md) volume | `DefaultCodegen.fromProperty` logs every property schema and its result at `DEBUG` (`"debugging fromProperty for {}: {}"`, `"debugging from property return: {}"`), so generator tests with large specs log the most | `LOG_LEVEL=INFO` as the smaller option |
| [P14](../../procedure/pitfalls.md) throttled logging | `OnceLogger` | `ext.markers = ["ONCE"]`; experiments B and C |

## 8. Consequences

- **Build adjustments** for the image: no `.mvn/extensions.xml`; no `rerunFailingTestsCount`;
  `@{argLine}` replaced so that the harness's JVM options reach the test JVM (JaCoCo not attached);
  `slf4j-simple` excluded from the test classpath; a Logback configuration that keeps the module's
  console output and adds the capture appender; JDK 17; classes compiled once and tests run with
  `surefire:test` offline, which needs Surefire's JUnit Platform provider and the Jupiter engine in
  the local repository beforehand.
- **Tests that cannot run reproducibly:** the Helidon generator tests (live data, and preferences
  left in the container); the tests that call `go`, `node` / `tsc` or `php` (they return early or
  throw `SkipException` in the image); the two thread-pool tests of section 2 (order across
  threads).
- **Expected gaps:** concatenated messages make `statement_id` data-dependent; `OnceLogger` makes
  records depend on timing and on earlier tests; JDK immutable collections reorder records between
  JVMs; discovery-time output has no test session; JUL output, if any, is not a log record unless
  bridged.

## 9. Decision

Modules in scope: the tests of `modules/openapi-generator`, with the production code of
`openapi-generator` and `openapi-generator-core` as the application. Excluded: every other module,
as recorded in [SURVEY.md](SURVEY.md#4-decision). No test of the module is excluded: the two
thread-pool tests of section 2 belong to the whole suite, and neither is in the representative
selection ([scripts/sample-classes.txt](scripts/sample-classes.txt)).
