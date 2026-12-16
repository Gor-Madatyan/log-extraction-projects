# pf4j: findings from the sources

What reading the sources of the modules chosen in [SURVEY.md](SURVEY.md) shows
([procedure, Step 2b](../../procedure/survey-and-schema.md#2b-read-the-sources)), and which modules
are in scope. These findings were written after the harness had been built: they are taken from the
sources, and where the existing documents already stated something, it was checked against the
sources. Paths are relative to the upstream checkout (`work/pf4j/src`).

## 1. Scope

- Upstream commit: `beb598090b6f58ce78988cb781ee71c289131df1` ([upstream.env](upstream.env)).
- Module read: `pf4j` (`pf4j/src/main`, `pf4j/src/test`), the only module with tests
  ([SURVEY.md](SURVEY.md#2-size-per-module)).

## 2. Concurrency

Checked as in the [concurrency check](../../procedure/survey-and-schema.md#concurrency-check):
production code, the module's tests, the libraries on the tested paths and the build.

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `pf4j` | `none` | No construct that starts a thread or task in `pf4j/src/main` or `pf4j/src/test`; no parallel test execution in the build (findings below) | Keep |

Findings:

| Where | File | Construct | Bearing |
|---|---|---|---|
| Production | `pf4j/src/main/java` | No `new Thread`, `ExecutorService` / `Executors`, `ForkJoinPool`, `CompletableFuture`, `parallelStream()` / `.parallel()`, `Timer`, scheduled executor or `WatchService` | Nothing starts threads |
| Production | `pf4j/src/main/java/org/pf4j/BasePluginRepository.java` | `getPluginPaths()` sorts the plugin files on a sequential stream with `Comparator.comparingLong(File::lastModified)` (set in the constructor) | Ordering, not concurrency: plugins whose files have the same modification time keep the order of `File.listFiles()` ([DETERMINISM.md](DETERMINISM.md#4-sources-of-non-determinism)) |
| Production | `pf4j/src/main/java/org/pf4j/DefaultPluginRepository.java` | `extractZipFiles()` expands the zip plugins one after another (`forEach` on a sequential stream) before the sort above | Ordering only: sets the modification times the sort compares |
| Production (hints only) | `AbstractPluginManager.java` (`synchronized` `addPluginStateListener`, `removePluginStateListener`, `firePluginStateEvent`), `PluginClassLoader.java` (`synchronized (getClassLoadingLock(className))`), `AbstractExtensionFinder.java` (`volatile` caches `entries`, `extensionInfos`), `processor/ExtensionAnnotationProcessor.java` (`synchronized init`) | Thread-safety constructs | Start nothing; they make the library safe for callers that use threads |
| Production | `pf4j/src/main/java` | No `finalize` and no `Cleaner` | Nothing logs from the JVM's finalizer or reference threads |
| Tests | `pf4j/src/test/java/org/pf4j/PluginClassLoaderTest.java` | `collectClassLoader()` calls `System.gc()`, `System.runFinalization()` and `Thread.sleep(100)` | Waits for the JVM's own garbage collector; runs no pf4j code on another thread (see [External needs](#6-external-needs-and-timing-dependent-logging) for the timing) |
| Tests | `pf4j/src/test/java/org/pf4j/JarPluginManagerTest.java` | Imports `java.util.concurrent.CompletableFuture` but never uses it | None |
| Tests | `pf4j/src/test/java/org/pf4j/DefaultPluginManagerTest.java` | `stopPluginsDoesNotThrowConcurrentModificationException()`: a list modified while it is iterated, on one thread | None: the name refers to `ConcurrentModificationException` |
| Tests | `pf4j/src/test/java` | No latches, barriers, Awaitility, servers or clients started by tests | None |
| Libraries | `pf4j/pom.xml` | Runtime dependencies `slf4j-api`, `java-semver`, `asm`: no thread is started on pf4j's paths through them | None |
| Libraries (test tooling) | `pf4j/pom.xml` | `mockito-core` (inline mock maker, which loads its agent into the test JVM), `compile-testing` (runs `javac` in the test thread) | Test tooling; neither runs pf4j code on another thread |
| Build | `pom.xml`, `pf4j/pom.xml` | Surefire and Failsafe 2.22.1 without `parallel`, `threadCount` or `forkCount` settings; no `junit-platform.properties` (`pf4j/src/test/resources` holds only `simplelogger.properties`), so `junit.jupiter.execution.parallel.enabled` is not set | Tests run sequentially |

## 3. Build and runtime

- **Build tool:** Maven. The reactor (`pom.xml`) has the modules `pf4j`, `demo/maven` and
  `maven-archetypes/quickstart`; `demo/gradle` is a separate Gradle build. `.mvn/` holds only the
  Maven wrapper.
- **Runtime:** JDK 17 (Temurin), the version of both jobs of `.github/workflows/build.yml`. The CI
  command is `cd pf4j && mvn -B verify`.
- **Compilation:** `maven.compiler.release` 8 (`pom.xml`); `pf4j/pom.xml` compiles
  `module-info.java` separately with release 9 into the multi-release output, turns annotation
  processing off (`-proc:none`), and generates `org.pf4j.Pf4jInfo` from
  `pf4j/src/main/java-templates` (templating-maven-plugin).
- **Other plugins in `mvn verify`** (`pf4j/pom.xml`): JaCoCo 0.8.11 (`prepare-agent`, `report` in
  the `test` phase), a test-jar, japicmp (`cmp` in `verify`); javadoc and source
  jars from `pom.xml`.

## 4. Tests

- **Framework and engine:** JUnit Jupiter 5.4.0 only (`junit-jupiter-engine`, `junit.version` in
  `pom.xml`); no Vintage engine, and `compile-testing` excludes `junit:junit` (`pf4j/pom.xml`). Test
  libraries: Hamcrest 2.1, Mockito 5.14.2, compile-testing 0.21.0, `kotlin-stdlib` 2.0.21.
- **Surefire / Failsafe** (`pom.xml` pluginManagement, `pf4j/pom.xml`): version 2.22.1 for both.
  Surefire has no configuration, so it runs its default includes in one fork. Failsafe runs
  `integration-test` and `verify` in a fork of its own and sets the system property `pf4j.jar` to the
  packaged jar. JaCoCo's `prepare-agent` adds its agent to the forks' `argLine`. No
  `rerunFailingTestsCount`, no groups, no includes or excludes.
- **Build extensions that change test execution:** none (no `.mvn/extensions.xml`).
- **Test kinds:**
  - plain unit tests, most of them working in fresh temporary directories (`@TempDir`,
    `Files.createTempDirectory`);
  - method-level set-up and tear-down (`@BeforeEach`, `@AfterEach` in many classes); class-level
    set-up only in `PluginClassLoaderTest` (`@BeforeAll setUpGlobal`); no `@AfterAll`;
  - tests that build plugin zips and jars in temporary directories (`org/pf4j/test/PluginZip.java`,
    `PluginJar.java`) and load them through pf4j's `PluginClassLoader`;
  - tests that compile Java sources at run time (`ExtensionAnnotationProcessorTest`,
    `org/pf4j/test/JavaSources.java` with compile-testing; `org/pf4j/test/JavaFileObjectClassLoader.java`
    defines the compiled classes in memory);
  - mocks, including a static mock of SLF4J's `LoggerFactory` (`LoggingPluginStateListenerTest`,
    `Mockito.mockStatic`);
  - OS-conditional tests: `JarPluginManagerTest#releaseBrokenJarOnWindows` and
    `LegacyExtensionFinderTest#shouldUnlockFileAfterReadingExtensionsFromPlugin` are
    `@EnabledOnOs(WINDOWS)`;
  - one Failsafe integration test, `MultiReleaseJarIT`, which opens the packaged jar named by
    `pf4j.jar` with `java.util.jar` and calls no pf4j code.
- **Not present:** parameterised tests, repeated tests, test factories, nested classes, `@Disabled`,
  assumptions, `@ExtendWith`.

## 5. Logging

- **API:** SLF4J 2.0.6 (`slf4j-api`, `slf4j.version` in `pom.xml`), through
  `private static final Logger log = LoggerFactory.getLogger(...)` fields, plus the instance logger
  `log` of `org/pf4j/Plugin.java` (`LoggerFactory.getLogger(getClass())`) that plugin classes inherit.
  No JUL, Log4j, commons-logging or `System.Logger` in `pf4j/src/main`. No SLF4J markers, no MDC, no
  fluent API.
- **Backend on the test classpath:** `slf4j-simple` 2.0.6, test scope (`pf4j/pom.xml`): the only
  SLF4J provider.
- **Test logging configuration:** `pf4j/src/test/resources/simplelogger.properties`:
  `defaultLogLevel=debug`, date and time `HH:mm:ss`; SimpleLogger writes to `System.err`.
- **Other output:** `DefaultPluginManagerTest` prints lines with `System.out.println`. The annotation
  processor (`processor/ExtensionAnnotationProcessor.java`) reports through the compiler's
  `Messager`, not through SLF4J.

## 6. External needs and timing-dependent logging

- **External needs:** none: no network, containers, databases, browsers or credentials. Tests that
  compile sources need a JDK, not a JRE. `MultiReleaseJarIT` needs the packaged jar (built by
  `package`) and the `pf4j.jar` property.
- **Platform:** the two `@EnabledOnOs(WINDOWS)` tests are skipped on Linux.
- **Timing-dependent logging:** no rate-limited or de-duplicated loggers, retries or timeouts in
  `pf4j/src/main`. Timing enters through the plugin sort by `File.lastModified` (section 2): files
  written within the same millisecond tie, so the order of per-plugin messages can change between
  runs.
- **Timing-dependent outcome:** `PluginClassLoaderTest#collectClassLoader` asserts that a closed class
  loader is garbage-collected after `System.gc()` and a 100 ms sleep, which depends on the JVM.
- **Random values in messages:** temporary directory names and, in `AbstractExtensionFinderTest`,
  `UUID.randomUUID()` plugin ids.

## 7. Pitfalls

| Pitfall | Where it shows | Handling |
|---|---|---|
| [P2](../../procedure/pitfalls.md) build settings | Failsafe sets `pf4j.jar`; JaCoCo's `prepare-agent` fills `argLine` (`pf4j/pom.xml`) | The harness runs no Maven at test time: [run-tests.sh](run-tests.sh) sets `-Dpf4j.jar` itself, and no JaCoCo agent is loaded |
| [P3](../../procedure/pitfalls.md) competing bindings | `slf4j-simple` on the test classpath (`pf4j/pom.xml`) | Left out of the image's classpath, so the capture provider is the only SLF4J provider |
| [P4](../../procedure/pitfalls.md) one hook per backend | SLF4J is the only API (section 5) | One capture hook, an SLF4J provider; no `ext.logging_backend` |
| [P5](../../procedure/pitfalls.md) identity depends on data | Templates built from values: `log.error(e.getMessage(), e)` in `DefaultPluginFactory`, `AbstractPluginManager`, `AbstractExtensionFinder`, `IndexedExtensionFinder`, `ServiceProviderExtensionFinder`, `PluginClassLoader`, `DefaultPluginRepository`, `DefaultPluginStatusProvider`, `CompoundPluginDescriptorFinder` (also `log.debug(e.getMessage())`), `CompoundPluginLoader` (`log.error(e.getMessage())`); `log.debug("   " + extension)` in `AbstractExtensionFinder`; `log.warn("Failed to unzip " + pluginPath, e)` in `DefaultPluginManager`; `log.debug("Found point " + pointClassName)` in `asm/ExtensionVisitor` | The harness has no `ext.location_id`: a known gap of [SCHEMA.md](SCHEMA.md#8-known-gaps) |
| [P7](../../procedure/pitfalls.md) build exit status | Maven's exit status | The runner derives the exit code from the test outcomes |
| [P8](../../procedure/pitfalls.md) platform output | The JVM's own warning when Mockito loads its agent (written natively to file descriptor 2) | Not capturable from Java; a known gap. JDK code that prints with no project caller is `platform` |
| [P9](../../procedure/pitfalls.md) fork strategy | Surefire runs the unit tests in one fork, Failsafe `MultiReleaseJarIT` in another. `PluginClassLoaderTest#setUpGlobal` writes resources (under `META-INF/`, including the legacy extensions index) into the first classpath directory, deleted only at JVM exit (`deleteOnExit`), so every later test class of the same JVM sees them | The harness keeps Surefire's classpath order (test classes first) but runs both groups in one JVM: a decision of [SCHEMA.md](SCHEMA.md#7-decisions) |
| [P11](../../procedure/pitfalls.md) tests that cannot run in a container | The two `@EnabledOnOs(WINDOWS)` tests | Skipped on Linux by JUnit itself; listed in the known gaps |

Not applicable: P1 (no retries, no build cache), P6 (one capture point timestamps every record),
P10 (pf4j starts no background threads; records emitted outside any test are process scope), P12 (no containers), P14 (no throttled loggers). P13 is a
question of measured volume, not of the sources.

## 8. Consequences

- **Build adjustments:** package the module with tests skipped and JaCoCo, javadoc and source jars
  off; split the dependencies into runtime and test-only sets at image build; drop `slf4j-simple`;
  ship the JUnit Platform Launcher, which Surefire normally provides; keep the packaged jar for
  `MultiReleaseJarIT` and pass its path as `pf4j.jar`; run on a JDK 17 image.
- **Tests that cannot run reproducibly:** the two Windows-only tests (always skipped on Linux);
  `PluginClassLoaderTest#collectClassLoader` (outcome depends on garbage collection); tests that load
  several plugins (outcome stable, order of per-plugin messages can vary).
- **Gaps expected:** `statement_id` depends on data for the statements of P5; the statement of
  `LoggingPluginStateListener` produces no record in its own test, because the test mocks
  `LoggerFactory`; annotation-processor messages are compiler diagnostics, not log records; output
  the JVM writes natively is not captured.

## 9. Decision

These findings were written after the harness was built, so they record the scope it covers:

- **In scope:** `pf4j`, concurrency class `none`.
- **Excluded:** the `demo/` modules and the `maven-archetypes` template sources: they have no tests
  ([SURVEY.md](SURVEY.md#4-decision)).
