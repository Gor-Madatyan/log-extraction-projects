# metastore2: findings from the sources

What reading MetaStore2's sources shows ([Step 2](../../procedure/survey-and-schema.md#2b-read-the-sources)
of the [procedure](../../PROCEDURE.md)), and which modules are in scope. How the harness handles each
point is in [SCHEMA.md](SCHEMA.md) (*Decisions*, *Known gaps*).

Paths are relative to the upstream checkout `work/metastore2/src/`. `main/…` stands for
`src/main/java/edu/kit/datamanager/metastore2/…` and `test/…` for
`src/test/java/edu/kit/datamanager/metastore2/…`.

## 1. Scope

- Upstream commit `7c8dec28896e310937a1e5b5f4d9621edbda2f96` ([upstream.env](upstream.env)).
- Modules read: the single module `metastore2` ([SURVEY.md](SURVEY.md)): `src/main`, `src/test`,
  the build files (`build.gradle`, `settings.gradle`, `gradle.properties`, `gradle/*.gradle`,
  `gradle/wrapper/gradle-wrapper.properties`), the CI workflows (`.github/workflows/`) and the test
  configuration (`src/test/resources/test-config/`).
- Not read: the sources of the runtime libraries (KIT Data Manager `repo-core` and `service-base`,
  Spring, Tomcat, HikariCP); they are not part of the checkout. What is said about them below comes
  from how MetaStore2 configures and calls them.
- This document was written after the harness was built. Where the harness's documents had already
  established a point (build adjustments, pitfalls, external needs), it was checked again in the
  sources named here.

## 2. Concurrency

Done as in the [concurrency check](../../procedure/survey-and-schema.md#concurrency-check).

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `metastore2` | `direct` | The production code schedules tasks on its own thread pool, and serves HTTP requests on server threads (below) | Exclude. The harness covers this module, the only one; the human decides (section 9) |

**Production code (`src/main`).**

- `main/Application.java`: `@EnableScheduling` on the application class.
- `main/runner/MonitoringScheduler.java`: a `@Component` that creates `new ThreadPoolTaskScheduler()`
  (pool size 2, thread prefix `monitoring-scheduler-`) and, in its `@PostConstruct` method, calls
  `initialize()` and `schedule(this::runUpdateMetrics, cronTrigger(...))` when
  `repo.monitoring.enabled` is true. The cron expression is `metastore.monitoring.cron4schedule`
  (`main/configuration/MetaStoreMonitoringConfiguration.java`). The task logs from
  `MonitoringScheduler` and from `main/service/MetaStoreMonitoringService.java` (`updateMetrics`).
  The scheduler is created with `new`, not as a Spring bean, so closing the application context
  does not stop it; only an explicit call of `shutdown()` does.
- `main/service/SchemaSynchronizationService.java`: `performSynchronization()` is
  `@Scheduled(cron = "${repo.schema.synchronization.cron.value:-}")`. The default `-` disables the
  trigger, and neither the test configuration nor any test sets the property.
- MetaStore2 is a Spring MVC service (`spring-boot-starter-web` in `build.gradle`). Every request that
  reaches it over HTTP runs on a thread of the embedded Tomcat, not on the caller's thread.
- Thread-safety hints only: `ConcurrentHashMap.newKeySet()` in
  `main/service/MetaStoreMonitoringService.java`, the `synchronized` method `getJsonNodeFromString`
  in `main/util/JsonUtils.java`.

**Tests of the module (`src/test`).**

- `test/runner/MonitoringSchedulerTest.java`: builds a `MonitoringScheduler` with monitoring enabled
  and the cron `* * * * * *` (every second) in `@Before`, sleeps twice for 3 s
  (`Thread.sleep(3000)`) in the test, and calls `shutdown()` in `@After`.
- `test/test/ActuatorPrometheusTest.java`: `@TestPropertySource` sets `repo.monitoring.enabled=true`
  and `metastore.monitoring.cron4schedule=* * * * * *`; `testActuator` sleeps 3 s to let the
  scheduler run at least once; `@After` calls `monitoringScheduler.shutdown()`.
- `test/dao/IIpMonitoringDaoTest.java`: sets `repo.monitoring.enabled=true` and keeps the cron of
  `src/test/resources/test-config/application-test.properties` (`0 3 * * * *`, minute 3 of every
  hour). It never calls `shutdown()`, so its scheduler thread outlives the class's context and runs
  at minute 3 of every hour for the rest of the test JVM.
- Embedded servers: almost every Spring Boot test class uses
  `@SpringBootTest(webEnvironment = DEFINED_PORT)` with its own `server.port`, a few use
  `RANDOM_PORT` (for example `test/test/MetadataControllerFilterTest.java`); both start Tomcat. Most
  requests go through MockMvc, on the test thread. Two classes make the production code call the
  class's own server over HTTP: `test/test/MetadataControllerTest.java`
  (`metastore.metadata.schemaRegistries=http://localhost:41401/…` with `server.port=41401`;
  `main/util/MetadataRecordUtil.java` fetches schemas through `SimpleServiceClient`) and
  `test/test/MetadataControllerTestV2.java` (`JSON_HTTP_SCHEMA_ID_URL`, a schema URL on the class's
  own port). The controller code that serves those requests runs on Tomcat threads.
- `test/oaipmh/web/OaiPmhControllerTest.java`: `Thread.sleep(1000)` between steps, on the test
  thread; no other thread.

**Libraries on tested paths.** Tomcat (embedded server, above); HikariCP, the connection pool of
`spring-boot-starter-data-jpa`, which runs a housekeeping thread; Spring's scheduling support behind
`@EnableScheduling`, which has no task to run while the synchronization cron is `-`. Messaging
(RabbitMQ), Elasticsearch, Eureka, Spring Cloud Config and DOIP are switched off in
`src/test/resources/test-config/application-test.properties` (`repo.messaging.enabled: false`,
`repo.search.enabled: false`, `eureka.client.enabled:false`, `spring.cloud.config.enabled:false`,
`repo.plugin.doip.enabled: false`). Whether the library threads log is not visible in the sources
read; after the first Spring context starts, the root logger is `OFF` (section 5), which silences
every logger outside `edu.kit.datamanager`.

**Build.** No parallel test execution: `build.gradle` and `gradle/profile-complete.gradle` set
neither `maxParallelForks` nor `forkEvery`, and `gradle.properties` sets no Gradle parallel or
caching option. Gradle's defaults apply: one test JVM, classes and methods one after another.

**Where the concurrent code is reached.** In the test configuration the scheduled paths are off by
default (`repo.monitoring.enabled: false`, synchronization cron `-`); the three classes above switch
monitoring on. Server threads run production code only for the HTTP calls of the two controller
classes above. Everything else runs on the test thread.

## 3. Build and runtime

- Build tool: Gradle, wrapper 9.2.1 (`gradle/wrapper/gradle-wrapper.properties`); one project
  (`settings.gradle`: `rootProject.name = 'metastore2'`); version in `gradle.properties`
  (`version=`).
- Plugins (`build.gradle`): Spring Boot 3.5.8 with dependency management, Lombok, Error Prone
  (compilation only), OWASP dependency check, Asciidoctor, release,
  `com.gorylenko.gradle-git-properties` (task `generateGitProperties`, which reads `.git`), `java`,
  `jacoco`. `springBoot { buildInfo() }` adds the task `bootBuildInfo`.
- Bytecode level: Java 17 (`sourceCompatibility` / `targetCompatibility` in `build.gradle`).
- Runtime: CI (`.github/workflows/gradle.yml`) builds with `./gradlew clean build` on JDK 21 and 23
  (Zulu) on Linux, macOS and Windows; a coverage job runs `./gradlew clean check jacocoTestReport`
  on JDK 21. The newest JDK tested is 23.
- Profiles (`build.gradle`): `-Dprofile=minimal` applies `gradle/profile-minimal.gradle` (only the
  `*SchemaRegistryControllerDocumentation*` tests); the default applies
  `gradle/profile-complete.gradle` (all tests).

## 4. Tests

- Framework: JUnit 4 (`testImplementation "junit:junit:4.13.2"`), run by Gradle's own JUnit 4
  runner: `build.gradle` does not call `useJUnitPlatform()`. No test uses JUnit Jupiter. Spring tests
  use `@RunWith(SpringRunner.class)` or `@RunWith(SpringJUnit4ClassRunner.class)`.
- Test kinds:
  - plain unit tests without a Spring context: domain and DTO classes (`test/domain/`,
    `test/dto/`), the OAI-PMH JAXB classes (`src/test/java/org/openarchives/oai/_2/`);
  - unit tests of service code that logs: `test/util/JsonUtilsTest.java`, `SchemaUtilsTest`,
    `DownloadUtilTest`, `MetadataSchemaRecordUtilTest`, `test/validation/impl/`;
  - Spring Boot tests (`@SpringBootTest`): REST controllers through MockMvc, V1 and V2 APIs, with
    and without authentication (`test/test/`); Spring Data JPA DAO tests on in-memory H2
    (`test/dao/`); Spring REST Docs (`test/documentation/`, `JUnitRestDocumentation` as `@Rule`);
    utilities with a context (`test/util/MetadataRecordUtilTest.java`, `DataResourceRecordUtilTest`);
    OAI-PMH (`test/oaipmh/web/`); command-line runners (`test/runner/ElasticIndexerRunnerTest.java`,
    `Migrate2DataciteTest`, `PurgeRunnerTest`); actuator endpoints (`test/test/ActuatorTest.java`,
    `ActuatorPrometheusTest`);
  - tests with scheduler threads (section 2);
  - static mocks: `test/service/MetaStoreMonitoringServiceTest.java` (`Mockito.mockStatic`), with
    the inline mock maker (`src/test/resources/mockito-extensions/org.mockito.plugins.MockMaker`)
    and the Mockito Java agent (`build.gradle`, configuration `mockitoAgent`);
  - disabled tests: `@Ignore` in
    `test/test/SchemaRegistryControllerTestAccessWithAuthenticationEnabled.java` and its `V2`;
  - assumption: `Assume.assumeFalse` on Windows in `test/dao/IIpMonitoringDaoTest.java`;
  - classes without active tests (all `@Test` methods commented out):
    `test/oaipmh/util/OAIPMHBuilderTest.java`, `test/oaipmh/service/MetastoreOAIPMHRepositoryTest.java`;
  - a runtime-dependent body: `ElasticIndexerRunnerTest.testElasticRunnerWithWrongParameter` runs
    its `catchSystemExit` block (system-lambda) only on JDK 17 or older.
- No `Parameterized`, `Enclosed` or `Theories` runner, no `@Test(timeout=…)` or `Timeout` rule.
- Spring contexts: each Spring class sets its own H2 database name and `server.port` with
  `@TestPropertySource`; most close their context after the class with
  `@DirtiesContext(classMode = AFTER_CLASS)`.
- Gradle test settings (`build.gradle`, `gradle/profile-complete.gradle`): `finalizedBy
  jacocoTestReport`; environment `spring.config.location=classpath:/test-config/`;
  `maxHeapSize = "8192m"`; `showStandardStreams = true`; test outputs never up to date
  (`outputs.upToDateWhen {false}`); JVM arguments `-javaagent:<mockito-core>`,
  `--illegal-access=permit`, `--add-opens=java.base/java.io=ALL-UNNAMED`; `include '**/*'`. The
  `jacoco` plugin attaches its agent to the test JVM. No retry plugin, no build cache, no
  `maxParallelForks` / `forkEvery`.
- Size of the suite: `test_classes` and `test_methods` in [SURVEY.md](SURVEY.md); there are no
  parameterised tests, so the test count is not larger at run time than the annotations say.

## 5. Logging

- API: SLF4J (`org.slf4j.Logger`) in production and test code. `java.util.logging` directly in
  three production error paths (`main/util/DataResourceRecordUtil.java`, `main/util/SchemaUtils.java`,
  `main/web/impl/SchemaRegistryControllerImplV2.java`: `Logger.getLogger(...).log(Level.SEVERE, …)`)
  and in `test/runner/Migrate2DataciteTest.java`.
- Backend: Logback, through `spring-boot-starter-logging`, which the Spring Boot starters of
  `build.gradle` bring in together with the bridges from JUL and Log4j 2 to SLF4J. No other SLF4J
  binding is declared in `build.gradle`. `src/main/resources/log4j.properties` is a Log4j 1
  configuration; `build.gradle` declares no Log4j 1 dependency.
- Test logging configuration: no `logback-test.xml` or `logback.xml` in `src/test/resources` or
  `src/main/resources`, so Logback's default configuration (console, root `DEBUG`) applies until a
  Spring Boot context starts. Spring Boot then applies
  `src/test/resources/test-config/application-test.properties`: `logging.level.root: OFF`,
  `logging.level.edu.kit.datamanager: TRACE`. The levels stay for the rest of the JVM.
- Console output: most controller tests print every MockMvc request and response
  (`.andDo(print())`, from `spring-test`); tests also print with `System.out.println`; Gradle shows
  the test streams (`showStandardStreams = true`).
- Messages built by concatenation, e.g. `LOG.error("Error catching DataResource for " + …)` in
  `main/util/MetadataRecordUtil.java` and `main/util/MetadataSchemaRecordUtil.java`.
- No SLF4J markers and no rate-limited loggers in `src/main`.

## 6. External needs and timing-dependent logging

- Network:
  - `main/util/JsonUtils.java` downloads the JSON Schema meta-schema of a schema's version from
    `json-schema.org` (`SimpleServiceClient.create(...)` on `version.getId()`); the JSON tests and
    the controller tests that register JSON schemas reach it.
  - `test/util/DownloadUtilTest.java` reads `https://www.example.org`, `https://httpbin.org/json`
    and the unresolvable `https://invalidhttpaddress.de`.
  - `test/test/MetadataControllerWithWrongRegistryTest.java` sets the schema registry to the
    unresolvable `http://any.domain.test/api/v1`.
  - `zenodo.org` appears only as data inside metadata documents
    (`test/test/JsonSchemaRegistryControllerTest.java`, `MetadataControllerWithWrongRegistryTest`).
- No Docker or Testcontainers. Database: in-memory H2. Files: `/tmp/metastore2/…`
  (`metastore.schema.schemaFolder`, `metastore.metadata.metadataFolder` in
  `application-test.properties` and in the classes' `@TestPropertySource`). A fixed TCP port per
  class (`server.port`).
- Timing-dependent logging: the monitoring scheduler of section 2. With the every-second cron
  (`MonitoringSchedulerTest`, `ActuatorPrometheusTest`) the number of its log lines depends on how
  long the scheduler runs; `IIpMonitoringDaoTest`'s scheduler logs only in a JVM that is running at
  minute 3 of an hour, into whatever test is active then.
- Time-dependent values: `ElasticIndexerRunnerTest.testElasticRunnerWithDate` passes a date derived
  from the current time; `main/runner/ElasticIndexerRunner.java` sleeps 5 s
  (`Thread.sleep(5000)`) on the calling thread after reindexing and after migrating.

## 7. Pitfalls

| # | Where it shows | How the harness handles it |
|---|---|---|
| [P1](../../procedure/pitfalls.md) | No retry plugin or build cache (`build.gradle`, `gradle.properties`); `build.gradle` already marks the test outputs never up to date | Nothing to remove; the init script also makes `test` never up to date |
| P2 | `build.gradle` sets `maxHeapSize` and applies `jacoco` after an init script's `plugins.withId('java')` callback has run | Both settings are changed after project evaluation |
| P3 | One binding, Logback, through the Spring Boot starters (`build.gradle`) | Nothing to exclude |
| P4 | SLF4J / Logback plus direct `java.util.logging` calls (section 5) | JUL is routed to SLF4J, so the Logback appender captures both |
| P5 | Concatenated messages (section 5) | `ext.location_id` |
| P6 | Logback timestamps its events itself; Spring's test-context resolution logs during discovery, before the harness's first lifecycle event | `timestamp_order` warning expected and explained in SCHEMA.md |
| P7 | Failing tests fail the Gradle build | `ignoreFailures`; exit code from the records |
| P8 | `--illegal-access=permit` (`gradle/profile-complete.gradle`) makes the JVM print a warning | Routed as `platform` |
| P9 | One test JVM, Spring contexts per class, closed by `@DirtiesContext` (section 4) | Kept as upstream |
| P10 | Scheduler and Tomcat threads (section 2); `SpringJUnit4ClassRunner` resolves the test context when the runner is built, during discovery | `concurrent` attribution; discovery logging at process scope |
| P11 | Network tests (section 6) | Listed in SCHEMA.md *Known gaps* |
| P12 | Not applicable: no containers | — |
| P13 | MockMvc `print()` in most controller tests; upstream's `edu.kit.datamanager` level `TRACE` | `LOG_LEVEL` default `DEBUG`; `CAPTURE_CONSOLE=false` drops console lines |
| P14 | Not applicable: no rate-limited loggers; the scheduler's timing dependence is P10 | — |

## 8. Consequences

Build adjustments the image needs (all inside the image, no source file changed):

- Run the JUnit 4 tests on the JUnit Platform with the Vintage engine, so a platform listener sees
  every class and test. JUnit 4 has no hook between `@Before`, the test method and `@After`, so a
  Java agent marks those boundaries.
- Skip `generateGitProperties` (needs `.git`), `bootBuildInfo` and `jacocoTestReport`; turn the
  JaCoCo agent off; apply heap and JaCoCo settings after project evaluation (P2).
- Keep JUnit 4 and Hamcrest out of the application classpath: `build.gradle` declares
  `com.googlecode.json-simple:json-simple:1.1.1`, whose POM brings `junit:junit` onto the main
  runtime classpath although the production code does not use it.
- A Logback configuration that adds the capture appender and keeps upstream's switch of the root
  level when the first Spring context starts.
- JDK 23, the newest JDK of the CI matrix.

Tests that cannot run reproducibly:

- Those that need the network (section 6).
- Those whose logs depend on timing: `ActuatorPrometheusTest` and `MonitoringSchedulerTest`
  (every-second scheduler), and every test that is active at minute 3 of an hour after
  `IIpMonitoringDaoTest` ran in the same JVM.

Gaps expected:

- Records of a test depend on the classes that ran before it in the same JVM, because the root
  level switches to `OFF` with the first Spring context (section 5).
- Logging during discovery (Spring test-context resolution) has no test session.
- Records from scheduler and Tomcat threads can only be attributed to the test active at the time.
- Concatenated messages put data into `message_template`.

## 9. Decision

Approved by the human: `metastore2` stays in scope despite its `direct` class (section 2).

- Modules in scope: `metastore2`, the only module.
- Reason: the production schedulers are not reached by the tests, except in the classes that switch
  monitoring on (`repo.monitoring.enabled=true`, or a `MonitoringScheduler` built by the test) and
  that are therefore left out (below). The other scheduled path is disabled in the test
  configuration, and requests run on the test thread (MockMvc).
- Test classes to leave out, because they run the production scheduler thread:
  `ActuatorPrometheusTest`, `MonitoringSchedulerTest`, `IIpMonitoringDaoTest`.
