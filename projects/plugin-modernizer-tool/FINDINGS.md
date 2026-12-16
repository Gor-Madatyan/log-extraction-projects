# plugin-modernizer-tool: findings from the sources

What reading the sources of the modules chosen in [SURVEY.md](SURVEY.md) shows, and which modules
are in scope ([procedure: read the sources](../../procedure/survey-and-schema.md#2b-read-the-sources)).
Written before any harness code. Paths are relative to the upstream checkout
`work/plugin-modernizer-tool/src`; Java paths under `src/main/java` or `src/test/java` start at the
package `io/jenkins/tools/pluginmodernizer/`.

## 1. Scope

- Upstream commit `583361308d028165531eea44dfc1594ffb3a6bcf` ([upstream.env](upstream.env)).
- Modules read: `plugin-modernizer-cli` and `plugin-modernizer-core` ([SURVEY.md](SURVEY.md#decision)).
- Read as well, because they decide how the tests of those modules run: the parent POM
  `org.jenkins-ci:jenkins:1.127` (from `https://repo.jenkins-ci.org/public/`, not in the checkout),
  `.mvn/`, the `Jenkinsfile`, and `plugin-modernizer-core/src/main/resources/` (the recipe definitions
  and the pinned versions the tests compare against).

## 2. Concurrency

[Concurrency check](../../procedure/survey-and-schema.md#concurrency-check) of each module: its
production code, its tests, the libraries on the tested paths and the build.

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `plugin-modernizer-core` | `indirect` | No construct that starts a thread in `src/main`. On tested paths, only libraries start threads: the WireMock server that `PluginServiceTest` starts in the test JVM, and the JDK `HttpClient` that `JsonUtils.fromUrl` and `CSVUtils` use to call it. The module's own statements on those paths run on the test thread (findings below) | Keep. Confirm at the first run that every application record comes from the test thread, and see which records WireMock writes |
| `plugin-modernizer-cli` | `tests` | No construct that starts a thread in `src/main`. Only `CommandLineITCase` runs the module's code elsewhere: in a CLI process that Maven starts, against a WireMock server and a Git server in a Docker container. The other test classes reach none of the module's log statements ([Logging](#5-logging)) | Exclude the module: without `CommandLineITCase` its tests produce no application records of its own, and with it the records are in another process |

Findings:

| Where | File | Construct | Bearing |
|---|---|---|---|
| Production | `plugin-modernizer-core/src/main/java` | No `new Thread`, `ExecutorService` / `Executors`, `ForkJoinPool`, `CompletableFuture`, `parallelStream()` / `.parallel()`, `Timer` or scheduled executor. Hints only: `AtomicReference` in `core/impl/MavenInvoker.java`, `AtomicBoolean` as the scan accumulator of `core/recipes/SetupDependabot.java` and `RemoveReleaseDrafter.java`; `Thread.sleep(5000)` in `core/github/GHService.java` (`forkPlugin`) | Nothing starts threads in the module itself |
| Production / library | `core/impl/MavenInvoker.java` | Runs Maven as a child process through `maven-invoker`; the output and error handlers, which `maven-invoker` calls from its own stream-reading threads, log every line (`LOG.info(plugin.getMarker(), message)`, `LOG.error(...)`) | These records would come from library threads, not the caller's. No test of the module runs this code: `core/model/PluginTest.java` uses a Mockito mock of `MavenInvoker`, and nothing in the tests calls `PluginModernizer` |
| Tests / library | `core/utils/PluginServiceTest.java` | `@WireMockTest` starts a WireMock (Jetty) server in the test JVM; three tests let `PluginService` download from it through `JsonUtils.fromUrl` and `CSVUtils` with the JDK `HttpClient` | The production code waits for the response on the test thread and logs there; the server answers on its own threads, and the JDK client has a selector thread. Whether WireMock logs, and through which API, is to confirm at the first run |
| Tests | `core/github/GHServiceTest.java` | Mockito mocks of `GitHub`, `Config` and `Plugin`; `mockStatic(Git.class)` for the clone paths | Runs on the test thread; no network and no Git server |
| Tests / library | `core/recipes/*Test.java`, `core/visitors/*Test.java`, `core/extractor/FetchMetadataTest.java` | OpenRewrite `RewriteTest.rewriteRun`, which parses the sources and runs the recipe in the test JVM; Maven POMs are resolved through `MavenPomDownloader` | Runs on the test thread as far as the sources show; to confirm at the first run that OpenRewrite starts no thread that logs |
| Tests | `plugin-modernizer-cli/.../cli/CommandLineITCase.java` | `@WireMockTest`, `@Testcontainers(disabledWithoutDocker = true)` with the Git server in `cli/utils/GitHubServerContainer.java`, and `maven-invoker` running the CLI through `exec` in another JVM | The code under test runs in a child process; its logs cannot be captured with the test that caused them |
| Tests | `plugin-modernizer-cli/.../cli/*Test.java`, `cli/options/PluginOptionsTest.java` | Plain unit tests with Mockito mocks | Run on the test thread |
| Build | root `pom.xml`, the two module `pom.xml` files, parent `org.jenkins-ci:jenkins:1.127` | No `parallel`, `threadCount` or `forkCount` setting for Surefire or Failsafe; no `junit-platform.properties` | Tests run sequentially |

## 3. Build and runtime

- **Build tool:** Maven, with no wrapper (`.mvn/` holds only `extensions.xml` and `maven.config`).
  The parent POM enforces Maven 3.9.6 or later; `core/config/Settings.java` asks for 3.9.7 at run
  time (`MAVEN_MINIMAL_VERSION`), which the tests do not check. The root `pom.xml` lists the two
  modules; `plugin-modernizer-cli` depends on `plugin-modernizer-core`, but excludes OpenRewrite and
  the Jenkins plugins from it.
- **Runtime:** JDK 21, the only version in the `Jenkinsfile` (`buildPlugin` with
  `[platform: 'linux', jdk: 21]` and `[platform: 'windows', jdk: 21]`). The CI command itself comes
  from the Jenkins shared library and is not in the checkout. `.github/workflows/` holds only
  release, lint and updatecli workflows, none of which runs the tests.
- **Compilation:** `maven.compiler.release` 17 from the parent POM; the root `pom.xml` also sets
  `maven.compiler.source` and `target` to 21, which `release` overrides.
- **`.mvn/maven.config`:** `-Pconsume-incrementals -Pmight-produce-incrementals
  -Dchangelist.format=%d.v%s`. The first adds the repository `https://repo.jenkins-ci.org/incrementals/`,
  the second the `flatten` plugin and incrementals enforcer rules. The version is
  `${changelist}`, `999999-SNAPSHOT` by default. `.mvn/extensions.xml` loads
  `git-changelist-maven-extension` 1.8, which computes the version from Git history only when
  `-Dset.changelist` is given.
- **Plugins bound in the build:** the enforcer (`display-info` at `validate`: Maven and Java
  versions, banned dependencies, `requireUpperBoundDeps`, `enforceBytecodeVersion`), Spotless check
  (on in the root `pom.xml`), SpotBugs at `verify`, `jte-maven-plugin` at `generate-sources`
  (core), `picocli-codegen` as annotation processor and the assembly of a jar with dependencies at
  `package` (cli). JaCoCo only in the profile `enable-jacoco`.
- **Build steps the tests depend on:**
  - core: `maven-dependency-plugin` `copy` at `validate` puts `stapler`, the servlet APIs and two
    versions of `ssh-slaves` into `target/openrewrite-jars`. `DeclarativeRecipesTest.collectRewriteTestDependencies`
    and the Java recipe tests read that directory by the relative path `target/openrewrite-jars`,
    so they must run with the module directory as working directory.
  - core: the resources `versions.properties` and `urls.properties` are filtered; the profile
    `recipes-dependencies`, active by default, adds `org.jenkins-ci.plugins:ssh-slaves`.
  - cli: `maven-dependency-plugin` `unpack` at `process-test-resources` unpacks Maven 3.9.9 into
    `target/apache-maven-3.9.9`, which Surefire passes as `MAVEN_HOME` and `M2_HOME`.
- **Repositories:** `https://repo.jenkins-ci.org/public/` (root `pom.xml`) and its incrementals
  repository, besides Maven Central; the Jenkins BOM `bom-2.479.x` is imported in the core.

## 4. Tests

- **Frameworks and engines:** JUnit Jupiter 5.11.4 (`junit-bom` of the parent POM) in both modules,
  with `junit-jupiter-params`; Mockito 5.14.2 (`mockito-bom` of the parent POM) with
  `mockito-junit-jupiter`; WireMock 3.10.0 (`wiremock-standalone`, test scope in every module).
  The core adds OpenRewrite's `rewrite-test`, `system-stubs-jupiter` 2.1.7 and `yaml-path`; the cli
  adds Testcontainers. No JUnit 4, vintage engine or TestNG.
- **Surefire 3.5.2 / Failsafe 3.5.2:** default forking (`forkCount=1`, `reuseForks=true`), no
  `argLine`, no `rerunFailingTestsCount`, no groups. Without `-Dtest`, the parent's profile
  `all-tests` sets `maven.test.redirectTestOutputToFile=true`; with `-Dtest`, the profile
  `specific-test` sets `surefire.failIfNoSpecifiedTests=false` instead.
  - core: Surefire passes the environment variables `GH_TOKEN=fake-token`, `GH_OWNER=fake-owner`
    and `GH_TARGET_ORGANISATION=jenkinsci` to every execution, and runs four executions, each in its
    own JVM: `default-test` with `**/Settings*Test.java` excluded, then `settings-env`
    (`SettingsEnvTest`), `settings-home-cache-dir` (`SettingsHomeDirTest`) and
    `settings-user-cache-dir` (`SettingsUserDirTest`). The three `Settings*Test` classes change
    environment variables or system properties with System Stubs before `Settings` is loaded, and
    `Settings` reads them once, in its static initialiser; in a JVM where `Settings` is already
    loaded, their assertions fail.
  - cli: Surefire excludes `**/*ITCase.java` and sets `MAVEN_HOME` and `M2_HOME`; Failsafe runs
    `**/*ITCase.java` at `verify` with the same variables as the core.
- **Build extensions that change test execution:** none. `git-changelist-maven-extension` sets the
  version only; there is no build cache extension.
- **Test kinds:**
  - core, OpenRewrite recipe tests (`core/recipes/`, `core/recipes/code/`, `core/visitors/`,
    `core/extractor/FetchMetadataTest`): `rewriteRun` with POM, Java, Groovy (`Jenkinsfile`), YAML
    and text sources before and after. `DeclarativeRecipesTest` runs the declarative recipes of
    `src/main/resources/META-INF/rewrite/recipes.yml`; three of its methods are
    `@EnabledOnOs(OS.LINUX)`.
  - core, service tests with Mockito: `GHServiceTest` (GitHub API and JGit mocked), `PluginTest`
    (`MavenInvoker`, `GHService` and `Config` mocked), `PluginServiceTest` (with WireMock).
  - core, unit tests of models and utilities: `CacheManagerTest` (in a `@TempDir`), `JDKTest`,
    `JsonUtilsTest`, `TemplateUtilsTest` (JTE templates), `ConfigTest`.
  - core, `Settings*Test`: static configuration under changed environment variables and system
    properties, one JVM each (above).
  - cli, unit tests: `CommaSeparatedParameterConsumerTest`, `ConsoleLogFilterTest`,
    `PluginLoggerDiscriminatorTest`, `PluginOptionsTest`.
  - cli, end-to-end: `CommandLineITCase` (Failsafe), one `@ParameterizedTest` over six local plugin
    projects in `src/test/resources/` and plain tests of each CLI command.
- **Set-up and tear-down:** `@BeforeEach` only (`CacheManagerTest`, `PluginServiceTest`,
  `GHServiceTest`, `FetchMetadataTest`, `ConsoleLogFilterTest`, `CommandLineITCase`). No
  `@BeforeAll`, `@AfterAll`, `@Nested`, `@TestFactory`, `@RepeatedTest` or `@Order`.
- **Parameterised tests:** none in the core. In the cli, only `CommandLineITCase#testBuildMetadata`
  (`@MethodSource("testsPlugins")`, six rows), which the counts in `SURVEY.md` count once.
- **Count of the survey:** `test_classes` in `SURVEY.md` counts every type declaration under
  `src/test`, nested ones and helpers (`cli/utils/`) included; the cli has four unit test classes
  and `CommandLineITCase`.

## 5. Logging

- **API:** SLF4J 2.0.16 through `private static final Logger LOG` fields (one named `Log`, in
  `core/visitors/UpdateScmUrlVisitor.java`). Markers: `Plugin.getMarker()` returns
  `MarkerFactory.getMarker(<plugin name>)`, used by `Plugin.addError(String, Exception)` and by
  `MavenInvoker`. No MDC and no fluent API.
- **Backends on the test classpaths:**
  - core: Logback 1.5.16 (`logback-classic`, test scope); the published module has only
    `slf4j-api`.
  - cli: Logback (compile scope), `jcl-over-slf4j` and `jul-to-slf4j`. The JUL bridge is
    installed only in `cli/Main.java` (`SLF4JBridgeHandler.install()`), which no unit test runs.
  - Libraries that do not log through SLF4J on tested paths: the JDK `HttpClient` (`System.Logger`,
    so JUL), Guice (JUL). WireMock standalone shades its dependencies. Whether any other SLF4J
    provider comes in transitively (OpenRewrite, JGit, Apache SSHD, github-api, Testcontainers) is
    to check with the dependency tree at image build.
- **Logging configuration:**
  - core: no `logback-test.xml` or `logback.xml` on the test classpath, so Logback's default
    configuration applies: every logger at `DEBUG` to the console.
  - cli: `src/test/resources/logback-test.xml`: root at `TRACE`, `io.jenkins.tools.pluginmodernizer`
    at `TRACE`, console, and a `LevelChangePropagator` that resets JUL levels.
    `src/main/resources/logback.xml` (console filter `cli/ConsoleLogFilter.java`, per-plugin files
    by marker through `cli/PluginLoggerDiscriminator.java`) is used by the CLI itself, not by the
    tests.
- **Statements on the tested paths (core):**
  - Recipes, visitors and metadata extraction (`core/recipes/`, `core/visitors/`,
    `core/extractor/`): `info` and `debug` per decision a recipe takes (for example
    `UpdateBomVersionVisitor`, `MigrateToJenkinsBaseLineProperty`, `EnsureIndexJelly`), `trace` and
    `debug` per metadata flag (`MetadataFlag`).
  - `GHService`, the largest share of the module's statements: `info` and `debug` per branch of the
    fork, sync, fetch, commit, push and pull-request logic that `GHServiceTest` drives with mocks.
  - `Plugin`: `info` per build step (`compile`, `verify`, `format`), and `Plugin.addError`, which
    logs every error twice (once with the plugin's marker, once without).
  - `CacheManager` and `CacheEntry`: `debug` per cache lookup, with the `@TempDir` path in the
    arguments.
  - `JsonUtils` and `CSVUtils`: `debug` before and after each download.
- **Statements no test of the module reaches:** `core/impl/PluginModernizer.java`,
  `core/impl/MavenInvoker.java` and `core/utils/JdkFetcher.java`. They run only in the CLI process
  of `CommandLineITCase`.
- **cli:** the module's statements are in the picocli commands (`cli/command/`) and in
  `cli/options/PluginOptions.config`, which logs only when `--plugin-path` is set. None of the cli
  unit tests reaches any of them, and `PluginOptionsTest#testWithoutPluginSetToDefault` reaches no
  logging statement of the core either.
- **Test code that logs:** `DeclarativeRecipesTest`, `UpgradeJenkinsVersionTest` and
  `FetchMetadataTest` (`debug`); `CommandLineITCase`, `cli/utils/GitHubServerContainer.java` and
  `cli/utils/ModernizerTestWatcher.java`.

## 6. External needs and timing-dependent logging

- **Network at test time (core):** OpenRewrite resolves the parent POMs, BOMs and dependencies of
  the test POMs through `MavenPomDownloader`, from the local repository and otherwise from the
  repositories in each POM (`https://repo.jenkins-ci.org/public/`, Maven Central). Several recipes
  ask for the newest version in the repository's metadata:
  - `UpgradeParentVersion` (`newVersion: 4.X`) and `UpgradeNextMajorParentVersion` (`5.X`) in
    `recipes.yml`;
  - `UpdateBom` through `core/visitors/UpdateBomVersionVisitor.java` (`downloadMetadata`,
    newest release).

  `DeclarativeRecipesTest` and `UpgradeJenkinsVersionTest` compare those results with versions
  pinned in `src/main/resources/versions.properties` (`jenkins.parent.version`, `bom.version`,
  through `Settings.getJenkinsParentVersion()` and `getBomVersion()`). Upstream keeps those pins at
  the newest release with `updatecli/updatecli.d/` (for example `jenkins-bom.yaml`), so at a fixed
  commit the expectations fall behind the live repository and these tests change outcome with time.
  `UpdateBomTest` uses the BOM line `bom-2.440.x`, whose newest release no longer changes once the
  line is retired, but still needs the repository.
- **Network at test time (cli):** none for the unit tests. `CommandLineITCase` needs Docker, WireMock
  and Maven with the network to run the CLI.
- **Environment:** `core/config/Settings.java` reads, once per JVM, `CACHE_DIR`, `SSH_PRIVATE_KEY`,
  `GH_TOKEN` / `GITHUB_TOKEN`, `GH_OWNER` / `GITHUB_OWNER`, `GH_APP_PRIVATE_KEY_FILE`,
  `GH_TARGET_ORGANISATION`, `GH_HOST` / `GITHUB_HOST`, `JENKINS_UC`, `JENKINS_PLUGIN_INFO`,
  `JENKINS_PHS`, `JENKINS_PLUGINS_STATS_INSTALLATIONS_URL`, `MAVEN_HOME` / `M2_HOME`,
  `MAVEN_LOCAL_REPO` and the system properties `user.home` and `user.dir`. `ConfigTest` compares
  configuration defaults with those values, so the container's environment (for example a
  `MAVEN_HOME` set by a Maven base image) is part of what the tests see.
- **State shared between tests:** the static `Settings` (above); the public static `Config.DEBUG`,
  which `ConsoleLogFilterTest` sets and does not reset; the Logback level that `ConsoleLogFilter`
  changes on itself.
- **Data in messages:** `@TempDir` paths (random per run) as arguments in `CacheManager`,
  `CacheEntry` and `GHServiceTest` paths; whole JSON documents in `CacheEntry`
  (`LOG.warn(JsonUtils.toJson(this))`) and `PluginModernizer`; Maven output lines in
  `MavenInvoker`.
- **Timing-dependent logging:** no rate-limited or de-duplicated loggers. Two `GHServiceTest`
  methods (`shouldForkRepoToMyself`, `shouldForkRepoToOrganisation`) reach `Thread.sleep(5000)` in
  `GHService.forkPlugin`, which costs time but changes no record. `CacheManager` expires entries by
  file age against `Clock.systemDefaultZone()`; `CacheManagerTest` uses a fixed clock for the
  expiry tests.

## 7. Pitfalls

| Pitfall | Where it shows | Handling |
|---|---|---|
| [P2](../../procedure/pitfalls.md) setting overridden by the build | The core's four Surefire executions with their own `includes` / `excludes`; a `-Dtest` selection replaces them in every execution, so `Settings*Test` can land in a JVM where `Settings` is already loaded, and an execution whose filter matches nothing fails unless `surefire.failIfNoSpecifiedTests=false`. `-Dtest` also switches the parent's profiles (`all-tests` to `specific-test`) | Select tests in a way that keeps one JVM per execution and keeps `Settings*Test` in their own; check in the test process that the environment variables of the `pom.xml` arrive |
| [P3](../../procedure/pitfalls.md) competing bindings | Logback is the only SLF4J provider declared; transitive providers not yet checked (section 5) | Make Logback the only SLF4J provider on the test classpath; check with the dependency tree at image build |
| [P4](../../procedure/pitfalls.md) one hook per backend | SLF4J into Logback for the module; JUL for the JDK `HttpClient` and Guice, not bridged in the core | Capture at Logback; route JUL through `jul-to-slf4j` or a second hook, recorded in `ext.logging_backend` |
| [P5](../../procedure/pitfalls.md) identity depends on data | `"Creating index.jelly at " + ...` in `core/recipes/EnsureIndexJelly.java`; `LOG.warn(JsonUtils.toJson(this))` and `LOG.debug(location.toString())` in `core/model/CacheEntry.java`; `LOG.error(message)` in `Plugin.addError`, whose messages callers build; `String.format(...)` and raw Maven output in `MavenInvoker`; concatenations in `PluginModernizer.printResults` | Add `ext.location_id` |
| [P8](../../procedure/pitfalls.md) platform output | Mockito's inline mock maker (needed for `mockStatic` in `GHServiceTest`) attaches its agent at run time, which JDK 21 reports on stderr; JUL output of the JDK `HttpClient` and Guice; Logback's own status messages | Route to `harness-logs.jsonl` as `platform`, or load Mockito as a `-javaagent` |
| [P9](../../procedure/pitfalls.md) fork strategy | Four JVMs in the core, one per Surefire execution, each with its own `Settings` state (section 4) | Keep the four executions and their order; record `process.module` per execution |
| [P10](../../procedure/pitfalls.md) logging outside the test | WireMock's server threads in `PluginServiceTest`; `Settings`' static initialiser runs at first use, inside whichever test loads it | Mark records from other threads as `concurrent`; treat class initialisation as it falls, and confirm at the first run |
| [P11](../../procedure/pitfalls.md) tests that cannot run in a container | Recipe tests that resolve POMs and metadata from the live repositories, of which those comparing with `versions.properties` depend on the newest releases (section 6); `CommandLineITCase` (Docker, child processes, network) | Run the tests without network on a local repository filled at image build, and leave out the tests whose expectations depend on the newest live versions; find the exact set at the first run; list them in the known gaps |
| [P12](../../procedure/pitfalls.md) infrastructure of their own | `CommandLineITCase` starts a Git server with Testcontainers | Not needed if the cli is excluded and `CommandLineITCase` left out |
| [P13](../../procedure/pitfalls.md) volume from a few sources | The core has no Logback configuration for tests, so every library that logs through SLF4J does so at `DEBUG` (for example OpenRewrite on the recipe paths); `GHServiceTest` and the recipe tests drive the module's most verbose classes | Measure per class at the cost gate; a less verbose level for libraries is the smaller option |

Not applicable: P1 (no retries in the build files, no build cache), P14 (no throttled loggers).
P6 and P7 depend on the capture design, not on the sources.

## 8. Consequences

- **Build adjustments:** a JDK 21 image with Maven 3.9.9 (at least 3.9.6 for the enforcer); keep
  or drop `.mvn/maven.config` and `.mvn/extensions.xml` (the incrementals profiles need the
  incrementals repository at build time only); build with tests skipped and without Spotless,
  SpotBugs, the enforcer and the jar-with-dependencies assembly where they get in the way; run the
  core's `validate` phase so that `target/openrewrite-jars` exists, and run the tests from the
  module directory; fill the local repository at image build with everything the recipe tests
  resolve, so that the test phase can run offline; split the dependencies into runtime and
  test-only sets; keep Logback with the capture appender, add a test Logback configuration for the
  core, and bridge JUL; keep the core's four Surefire executions, their environment variables and
  their order; leave the variables of section 6 that the `pom.xml` does not set unset in the
  container, and fix `MAVEN_HOME`.
- **What the tests of the core log:** at `DEBUG`, the recipe and metadata decisions of the
  OpenRewrite tests, the GitHub service paths of `GHServiceTest`, the build-step and error lines of
  `Plugin`, and the cache lookups; `Plugin.addError` writes each error twice.
- **Tests that cannot run reproducibly:** the recipe tests whose expectations come from
  `versions.properties` while the recipe asks the live repository for the newest version (in
  `DeclarativeRecipesTest` and `UpgradeJenkinsVersionTest`); any further recipe test that fails
  offline, to find at the first run; `CommandLineITCase`.
- **Gaps expected:** the core's statements in `PluginModernizer`, `MavenInvoker` and `JdkFetcher`
  are reached by no test that can run in the harness; `statement_id` depends on data for the
  statements of P5; `@TempDir` paths make messages differ between runs while templates stay the
  same; records from WireMock's threads, if any, cannot be attributed to a test.

## 9. Decision

- **In scope:** `plugin-modernizer-core`, concurrency class `indirect`: only libraries start
  threads on its tested paths, and its own statements on those paths run on the test thread
  ([Concurrency](#2-concurrency)).
- **Excluded:** `plugin-modernizer-cli`, concurrency class `tests`. Its log statements are reached
  only by `CommandLineITCase`, which runs the CLI in a child process against Docker, WireMock and the
  network; its unit tests reach none of them ([Logging](#5-logging)), so without that test the module
  produces no application records of its own.
- **Open question, not decided yet:** how the harness handles the core's recipe tests that resolve
  POMs and version metadata from the live repositories ([External needs](#6-external-needs-and-timing-dependent-logging),
  [P11](#7-pitfalls)). The options are:
  1. Fill the local repository at image build, run the tests offline, and leave out the tests that
     still fail, among them those whose expectations come from `versions.properties` while the
     recipe asks for the newest live version.
  2. Give the tests network access at test time, so that these tests depend on live data and their
     outcome can change between runs.

  To be decided by the human before Step 3.
