# microcks: findings from the sources

What reading the sources of the modules chosen in [SURVEY.md](SURVEY.md#decision) shows, and which
modules are in scope ([procedure: read the sources](../../procedure/survey-and-schema.md#2b-read-the-sources)).
Paths are relative to the upstream checkout `work/microcks/src`; Java paths under `src/main/java` or
`src/test/java` start at the package `io/github/microcks/`.

## 1. Scope

- Upstream commit `dada0b444657328a0a78161c58bb425bf579af9f` ([upstream.env](upstream.env)).
- Modules read: `commons/util`, `commons/model`, `commons/util-el`, `webapp`
  ([SURVEY.md](SURVEY.md#decision)); `minions/async` was read afterwards for the concurrency check only.
- This record was written after the harness was built. It confirms in the sources what the harness
  documents state, and adds the concurrency check.

## 2. Concurrency

[Concurrency check](../../procedure/survey-and-schema.md#concurrency-check) of each module: its
production code, its tests, the libraries on the tested paths and the build.

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `commons/util` | `none` | No construct that starts a thread or task in `src/main` or `src/test`. The libraries it calls (json-schema-validator, Avro, graphql-java for schema parsing in `util/graphql/GraphQLSchemaValidator.java`, Jackson) run on the caller's thread | Keep |
| `commons/model` | `none` | Domain and event classes only (`domain/`, `event/`), no log statements; its one test class, `util/SanitizerTest.java`, is a plain unit test | Keep (excluded for having no log statements, [Decision](#9-decision)) |
| `commons/util-el` | `none` | No construct that starts a thread or task. `util/el/EvaluationContext.java` keeps variables in a `ConcurrentHashMap`, a thread-safety construct that starts nothing | Keep |
| `webapp` | `direct` | The production code starts threads, executors, scheduled and asynchronous tasks and servers (below) | Exclude |
| `minions/async` | `direct` | The production code starts its own threads, a Quartz scheduler, message listeners and WebSocket server endpoints (below) | Exclude |

**Parallel test execution set by the build:** none. No POM sets `parallel`, `threadCount` or
`forkCount`, and no module has a `junit-platform.properties`; Surefire runs the test classes of a
fork one after another.

### `minions/async`: evidence

Production code (`minions/async/src/main/java/io/github/microcks/minion/async/`):

- `AsyncAPITestManager.java`: the inner class `AsyncAPITestThread extends Thread` owns an
  `Executors.newSingleThreadExecutor()` on which the consumption tasks of a test run.
- `handler/KafkaRequestReplyHandler.java`: `new Thread(this::consumeLoop, "kafka-request-reply-…")`,
  a consumer loop on a thread of its own.
- `ProducerScheduler.java`: `@Scheduled(every = "24h")` and a Quartz scheduler that triggers the
  mock producers on timers.
- `AsyncMockProducerTrigger.java`, `AsyncMockDefinitionUpdater.java`: `@Incoming` channels, which
  SmallRye Reactive Messaging delivers on its own threads.
- `producer/WebSocketProducerManager*.java`: `@ServerEndpoint` classes, served on server threads.
- `producer/GooglePubSubProducerManager.java`: an `InstantiatingExecutorProvider` with its own executor
  thread.
- `consumer/*MessageConsumptionTask.java`: broker callbacks (MQTT, AMQP `basicConsume`, NATS,
  Kafka, WebSocket) and `Thread.sleep(specification.getTimeoutMS())`, timeout-driven waits for
  messages from a broker.

Tests (`minions/async/src/test/java`): the `*IT` classes start Testcontainers brokers, and some tests
start threads or executors themselves (`consumer/AMQPMessageConsumptionTaskIT.java`,
`consumer/GooglePubSubMessageConsumptionTaskIT.java`, `consumer/AmazonSNSMessageConsumptionTaskIT.java`).

Parallel test execution set by the build: none (no `parallel`, `threadCount` or `forkCount` in
`pom.xml`, root or module).

### `webapp`: evidence

Production code (`webapp/src/main`):

- `MicrocksApplication.java`: `@EnableAsync` and `@EnableScheduling`.
  `resources/config/application.properties`: `spring.threads.virtual.enabled=true`.
- `@Async` event listeners, run off the publishing thread: `onApplicationEvent` of
  `listener/DailyStatisticsFeeder.java`, `listener/TestConformanceMetricConfigurer.java`,
  `listener/TestConformanceMetricUpdater.java`, `listener/CallbackTrigger.java` and
  `listener/ServiceChangeEventPublisher.java`. Request processing publishes the events with
  `applicationContext.publishEvent` (for example `web/RestInvocationProcessor.java`,
  `web/MockControllerCommons.java`, `service/ServiceService.java`).
- `@Async` methods returning `CompletableFuture`: `service/TestRunnerService.java`
  (`launchTestsInternal`), `service/AICopilotRunnerService.java` (`generateSamplesForService`).
  `service/TestService.java` retries concurrent updates of one test result: it catches
  `OptimisticLockingFailureException` and waits a random time (`waitSomeRandomMS`).
- Executors: the constructor of `listener/DailyStatisticsFeeder.java` calls
  `Executors.newSingleThreadScheduledExecutor()` and `scheduleAtFixedRate(this::flushToDatabase, ...)`;
  `web/McpController.java` sends SSE events on `Executors.newSingleThreadExecutor()`.
- `@Scheduled` methods: `task/TriggerWebhookTask.java` (three fixed rates),
  `task/ImportServiceDefinitionTask.java` (cron `services.update.interval`),
  `web/TraceSubscriptionManager.java` (`sendHeartbeats`).
- Threads and servers: `util/grpc/GrpcServerStarter.java` starts, from `@PostConstruct`, a platform
  thread `grpc-server-starter` that builds and starts a gRPC (Netty) server, a non-daemon
  `grpc-server-awaiter` thread and a shutdown-hook thread.
- Asynchronous HTTP: `listener/CallbackTrigger.java` calls `HttpClient.sendAsync`.
- Kafka producers (`listener/KafkaEventPublicationChannel.java`,
  `config/KafkaProducersConfiguration.java`) are conditional on `async-api.enabled`, which
  `webapp/src/test/resources/config/test.properties` sets to `false`: they are not on the tested
  paths.
- Thread-safety hints: `ConcurrentHashMap` (`DailyStatisticsFeeder`, `McpController`,
  `AICopilotController`), `synchronized` (`MockControllerCommons`, `SpanStorageService`), atomics
  (`GrpcServerStarter`, `TestService`).

Tests (`webapp/src/test`):

- Every `*IT` class extends `web/AbstractBaseIT.java`: `@SpringBootTest(webEnvironment = RANDOM_PORT)`
  starts the whole application (embedded server, `@EnableAsync`, `@EnableScheduling`, gRPC server)
  and the tests call it over HTTP; a static `MongoDBContainer` is started in a static initialiser.
- `web/TestControllerIT.java`: Awaitility `await()` polling in `waitForTestCompletion`, four
  `@Container` `GenericContainer`s.
- `web/McpControllerIT.java`, `web/TracingControllerIT.java`: SSE clients on
  `Executors.newSingleThreadExecutor()`, `Thread.sleep`.
- `listener/CallbackTriggerTest.java`: runs `onApplicationEvent` on a `new Thread` and interrupts it.
- `service/SpanStorageServiceTest.java`: `Executors.newFixedThreadPool` with a `CountDownLatch`.
- Spring-context unit tests (`@SpringJUnitConfig` with `repository/RepositoryTestsConfiguration.java`)
  start an in-memory `MongoServer` (mongo-java-server) on a local port. They do not load
  `MicrocksApplication`, so `@Async` and `@Scheduled` are inactive there, but
  `listener/DailyStatisticsFeederTest.java` builds the feeder, whose constructor starts its scheduled
  flush.
- `security/OAuth2AuthorizeClientProviderTest.java`: a Keycloak Testcontainer.

Libraries on the tested paths that run their own threads: the MongoDB driver and mongo-java-server
(`repository/RepositoryTestsConfiguration.java`), the embedded servlet container and Testcontainers
(`web/AbstractBaseIT.java`), `grpc-netty-shaded` (`util/grpc/GrpcServerStarter.java`) and the JDK
`HttpClient` (`listener/CallbackTrigger.java`).

## 3. Build and runtime

- Maven reactor: `pom.xml` lists `commons/util`, `commons/model`, `commons/util-el`, `webapp`,
  `minions/async` and `distro`.
- Runtime: JDK 25 (Temurin), from `.github/workflows/build-verify.yml` (`actions/setup-java`,
  `java-version: '25'`); `webapp/pom.xml` sets `java.version` 25.
- Spring Boot BOM `spring-boot.version` and Surefire `maven-surefire-plugin.version` in `pom.xml`.
- Build steps that matter for a test run: Spotless `check` is bound to `compile` (`pom.xml`); the
  `git-hooks` profile runs `git config` when `.git` exists (switch: `git.hooks.skip`); `webapp`
  tests read files from `../samples` (for example `util/MockRepositoryImporterFactoryTest.java`).
- CI test commands (`.github/workflows/build-verify.yml`): `mvn -B clean install` (default
  Surefire includes), then `mvn -Pit test` in `webapp` and `minions/async`, and `mvn -Pfuzz test`
  in `webapp`.

## 4. Tests

- Framework: JUnit Jupiter (`junit-jupiter` in the commons POMs, `spring-boot-starter-test` in
  `webapp/pom.xml`); no JUnit 4 tests. `webapp` also has Jazzer (`jazzer-junit`) for
  `MicrocksApplicationFuzz.java` (`@FuzzTest`).
- Kinds of tests:
  - plain unit tests, and Mockito tests (`@ExtendWith(MockitoExtension.class)`, for example
    `web/JobControllerTest.java`);
  - Spring-context tests with an in-memory MongoDB (`@SpringJUnitConfig`,
    `@DirtiesContext(AFTER_EACH_TEST_METHOD)`, for example `service/ServiceServiceTest.java`);
  - integration tests `*IT`, the whole application on a random port with a MongoDB Testcontainer
    (`web/AbstractBaseIT.java`);
  - one unit test that needs Docker, `security/OAuth2AuthorizeClientProviderTest.java`;
  - a fuzz test, `MicrocksApplicationFuzz.java`.
- Parameterised tests (`@ParameterizedTest` with `@ValueSource`, `@CsvSource`, `@MethodSource`) in
  `commons/util` (`util/openapi/OpenAPISchemaValidatorTest.java`) and `webapp`; `@Nested` classes in
  `webapp` (for example `service/SpanStorageServiceTest.java`); `@BeforeAll` / `@AfterAll` in
  `webapp` (for example `util/openapi/OpenAPIMcpToolConverterTest.java`). No `@TestFactory`,
  `@Disabled` or assumption in the modules read.
- Surefire: `pom.xml` pins the version without configuration. `webapp/pom.xml` includes
  `**/*Test.java` by default and has three profiles: `it` (`**/*IT.java`, `reuseForks=false`),
  `coverage` (both, `reuseForks=false`, JaCoCo) and `fuzz` (`**/*Fuzz.java`, `reuseForks=false`,
  `JAZZER_FUZZ=1`). No `rerunFailingTestsCount`, no `argLine` configuration (JaCoCo's agent only in
  the `coverage` profile), no `.mvn/extensions.xml`.

## 5. Logging

- API: SLF4J (`slf4j-api` in `commons/util/pom.xml` and `commons/util-el/pom.xml`; `webapp`
  through the Spring Boot starters).
- Backend: Logback, through the Spring Boot starters; `spring-boot-starter-data-mongodb` brings
  them onto the test classpath of every module (a dependency of `commons/model`, a test dependency
  of `commons/util` and `commons/util-el`, a dependency of `webapp`). The POMs declare no other
  SLF4J binding.
- Other logging APIs on tested paths: `java.util.logging` (JDK `HttpClient` in
  `listener/CallbackTrigger.java` and `task/TriggerWebhookTask.java`; gRPC).
- Wrapper: `webapp` classes such as `web/WebhookController.java` log through
  `util/SafeLogger.java`, which encodes user-controlled data before calling SLF4J.
- Console output from production code: `util/DispatchCriteriaHelper.java` (`webapp`) calls
  `System.err.println`.
- Configuration: `webapp/src/main/resources/logback.xml` (console and an OpenTelemetry appender);
  `webapp/src/test/resources/logback-test.xml` (root `ERROR`, `io.github.microcks` `INFO`); the
  commons modules have no test logging configuration.

## 6. External needs and timing-dependent logging

- Network at test time:
  - `service/ServiceServiceTest.java` imports files from `gitlab.com`;
  - importer tests resolve remote `$ref`s on `raw.githubusercontent.com`
    (`util/openapi/OpenAPIImporterTest.java`, `util/asyncapi/AsyncAPIImporterTest.java`,
    `util/asyncapi/AsyncAPI3ImporterTest.java`, `util/grpc/ProtobufImporterTest.java`), some of them
    on moving branches (`refs/heads/master` of `googleapis`);
  - the `commons/util` validator tests pass `raw.githubusercontent.com` base URIs for relative
    `$ref`s (`util/openapi/OpenAPISchemaValidatorTest.java`,
    `util/asyncapi/AsyncAPISchemaValidatorTest.java`).
- Docker (Testcontainers): `web/AbstractBaseIT.java` (`mongo:4.4`), `web/TestControllerIT.java`
  (images on `quay.io`, two of them with the moving tags `latest` and `nightly`),
  `web/GrpcServerCallHandlerIT.java` (grpcurl), `security/OAuth2AuthorizeClientProviderTest.java`
  (Keycloak). `web/TestControllerIT.java` builds endpoints as `http://localhost:<mapped port>`.
- Native tool: `util/grpc/ProtobufImporter.java` runs `protoc` through protoc-jar
  (`Protoc.runProtoc`).
- Timing-dependent logging:
  - `web/TestControllerIT.java` polls until a contract test completes, and each poll is a request
    that logs;
  - `web/RestControllerIT.java` (`testDelayStrategyRangedRandom`) asserts wall-clock bounds on a
    randomised mock delay (`util/delay/RandomRangedDelayApplier.java`);
  - `listener/DailyStatisticsFeeder.java` derives its statistic keys from the wall clock and flushes
    on a fixed rate; `web/McpController.java` logs when an SSE connection times out;
  - `commons/util-el` has functions whose output changes per call (`NowELFunction`, `UUIDELFunction`,
    the `Random*ELFunction` classes).
- No rate-limited or de-duplicated logger was found in the modules read.

## 7. Pitfalls

| Pitfall | Where in the sources | Handling in the harness |
|---|---|---|
| [P1](../../procedure/pitfalls.md) retries, result caches | None: no `rerunFailingTestsCount`, no `.mvn/extensions.xml` | None needed |
| P2 build overrides a setting | JaCoCo's agent only in the `coverage` profile; `reuseForks` set only in profiles | `-DargLine` and `-Dtest` on the command line ([run-tests.sh](docker/run-tests.sh)) |
| P3 several bindings | Logback is the only SLF4J binding declared | Logback captured; logging configuration replaced through `-Dlogback.configurationFile` and `-Dlogging.config` |
| P4 several backends | One backend (Logback); `java.util.logging` used by the JDK `HttpClient` and gRPC, both in `webapp` | One appender; JUL bridged to SLF4J by the extractor; no `ext.logging_backend` |
| P5 data in `statement_id` | Bridged JUL messages arrive pre-formatted; `util/SafeLogger.java` sits between the call site and SLF4J; both in `webapp` | Not applicable to the modules in scope; the extension has no `ext.location_id` |
| P6 clock resolution | Logback and lifecycle timestamps | `timestamp_order` warning, explained in [SCHEMA.md](SCHEMA.md#known-gaps) |
| P7 exit status | Maven exits 0 with `-Dmaven.test.failure.ignore=true`, which the harness needs so that every module runs | Exit code computed from the records |
| P8 platform output | JVM warning when Mockito attaches its agent (`commons/util` uses Mockito) | `platform` category, `harness-logs.jsonl` |
| P9 fork strategy | `it` and `coverage` profiles use `reuseForks=false` for `*IT`; every `*IT` class is in `webapp` | Not applicable: one JVM per module, the Maven default |
| P10 logging outside the test | `webapp` background threads ([Concurrency](#2-concurrency)) | `webapp` excluded ([Decision](#9-decision)); the modules in scope start no thread |
| P11 tests that cannot run in isolation | Network and moving container tags ([section 6](#6-external-needs-and-timing-dependent-logging)) | In scope: the `commons/util` validator tests with `raw.githubusercontent.com` base URIs. Not excluded: they run and their outcome depends on the remote service |
| P12 infrastructure of their own | Testcontainers in `*IT` classes and `OAuth2AuthorizeClientProviderTest`, all in `webapp` | Not applicable: no Docker daemon needed |
| P13 volume | Not measured per class | – |
| P14 throttled logging | None found | – |

## 8. Consequences

These follow from the modules in scope ([Decision](#9-decision)).

- Build adjustments the image needs ([Dockerfile](Dockerfile)): compile main and test classes of the
  modules in scope; record each module's runtime classpath for the origin rules; resolve every
  dependency and plugin and Surefire's JUnit Platform provider in advance so that tests run with
  `mvn -o`; skip Spotless and the git hooks. Maven reads every module POM of the reactor, so the
  image needs the POMs of the modules left out, but not their sources.
- Tests that cannot run reproducibly: the `commons/util` validator tests that pass
  `raw.githubusercontent.com` base URIs
  ([section 6](#6-external-needs-and-timing-dependent-logging)).
- Expected gaps: no event key that leaves the template out.
- The output of the `Random*ELFunction`, `NowELFunction` and `UUIDELFunction` classes of
  `commons/util-el` changes per call, so log messages that contain it differ between runs.

## 9. Decision

- **In scope:** `commons/util` and `commons/util-el`, both of concurrency class `none`.
- **Excluded:** `commons/model`, which has no log statements ([SURVEY.md](SURVEY.md#size-per-module)),
  so its tests cannot produce application log records.
- **Excluded:** `webapp` and `minions/async`, concurrency class `direct` ([Concurrency](#2-concurrency)). For `webapp`, its
  asynchronous listeners, schedulers, executors and servers log on background threads, so their
  records cannot be attributed to the test that caused them, and their order and count depend on
  timing. An earlier version of this decision kept `webapp` in scope against the recommendation; the
  human reversed it.
- The modules not read are left out as decided in [SURVEY.md](SURVEY.md#decision).
