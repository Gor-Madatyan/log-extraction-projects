# microcks: schema extension

The harness writes the [log-record standard](../../log-record-standard/README.md) 1.0.0 with the
microcks extension. The base record, the output files, routing, sessions, lifecycle events and
`run.json` are defined there; this page documents only what microcks adds or decides on top of it
([standard: writing an extension](../../log-record-standard/docs/harness-interface.md#writing-an-extension)).

## Extension

| | |
|---|---|
| Name and version | `microcks/1.0.0`, the `schema_extension` of every record and of `run.json`; `project` is `microcks` |
| Schema | [schema/log-record.schema.json](schema/log-record.schema.json), registered as [log-record-standard/extensions/microcks.schema.json](../../log-record-standard/extensions/microcks.schema.json); it `$ref`s the base schema 1.0.0 |
| Capture code | [extractor/](extractor/), reported as `harness` `logextract` in `run.json` (version in [extractor/pom.xml](extractor/pom.xml)) |

What the extension adds, and why:

- `ext` on every record keeps the Logback / SLF4J 2 data the base record has no field for: time
  since the process started, tracing ids from the MDC, SLF4J 2 key/value pairs and markers
  ([`ext` fields](#ext-fields-of-records)).
- It narrows `process.module` to the Maven artifactIds of the modules whose tests run
  ([process model](#process-model)).
- `run.json` `ext` records the Surefire invocations and the names of a selection that matched
  nothing ([`run.json` `ext`](#runjson-ext)).

## Origin rules

`origin.category` is decided from the **code source** of the class that issued the statement
(`Class.getProtectionDomain().getCodeSource()`), never from the package or logger name: Microcks
test classes share the `io.github.microcks` packages with production code.

| `origin.category` | Code location in microcks | `origin.module` / `origin.artifact` | Example |
|---|---|---|---|
| `app` | `<module>/target/classes` of `commons/util`, `commons/model`, `commons/util-el`, `webapp`, and the installed `microcks-*` jars of the commons modules (seen by `webapp` tests) | Maven artifactId / `classes` or the jar name | `io.github.microcks.util.ReferenceResolver` |
| `app_library` | A jar on the module's **runtime** classpath | null / jar name | Spring, the MongoDB driver, protoc-jar |
| `test` | `<module>/target/test-classes` | artifactId / `test-classes` | `io.github.microcks.web.AbstractBaseIT` |
| `test_library` | A jar **not** on the module's runtime classpath | null / jar name | JUnit, Surefire, Mockito, AssertJ, Spring Test, Testcontainers, `mongo-java-server` (in-memory MongoDB of the Spring-context tests) |
| `platform` | JDK code (`java.*`, `jdk.*`, `sun.*`, `com.sun.*`, boot / platform class loader) with no non-JDK caller on the stack | null / null | The JVM warning printed when Mockito's byte-buddy agent attaches dynamically |
| `harness` | `logextract.jar`, and every lifecycle record | null / `logextract.jar` | |
| `unknown` | A class without code source (Groovy script, generated proxy) whose logger name cannot be resolved; console lines from such classes | null / null | |

- **Runtime vs test-only libraries.** The image runs
  `mvn dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=target/runtime-classpath.txt`
  for every module at build time ([Dockerfile](Dockerfile)). A jar on that list is `app_library`,
  any other jar `test_library`. So the MongoDB driver, a runtime dependency, logs to
  `app-logs.jsonl`, and `mongo-java-server`, a test dependency, to `harness-logs.jsonl`.
- **Platform callers.** When the statement is in JDK code (a `java.util.logging` logger of the JDK
  HTTP client, `Thread.dispatchUncaughtException`...), the first non-JDK frame on the stack is
  classified instead (`origin.resolution = platform_caller`): an HTTP call made by application code
  lands in `app-logs.jsonl`, one made by a test in `harness-logs.jsonl`.
- **Logger-name fallback** (`origin.resolution = logger_name`), only when the emitting class has no
  code source: the logger name is loaded as a class and classified; otherwise `io.github.microcks.*`
  is `app`, a known test-tool prefix (`org.junit.`, `org.mockito.`, `org.testcontainers.`, `tc.`,
  `org.springframework.test.`, `de.bwaldvogel.`...) is `test_library`, anything else `app_library`.

## Process model

- Tests run with Surefire (`surefire:test`), sequentially: one fork at a time and no JUnit parallel
  execution, so the standard's attribution rule holds and every record is attached to the one
  active node of its JVM.
- **Unit tests** (`*Test`): one JVM per Maven module (`reuseForks=true`, the Maven default).
- **Integration tests** (`*IT`): one fresh JVM per class (`reuseForks=false`, as the project's `it`
  profile does: the ITs share a static MongoDB container and leak state into each other otherwise).
  `REUSE_FORKS=true|false` forces one behaviour for every selected test.
- With `TEST_SCOPE=all` the unit phase runs first, then the IT phase. A whole-suite run has one unit
  process per module plus one per `*IT` class; all `webapp` processes share
  `session.key = process:microcks-app`.
- `process.module` is the Maven artifactId of the module whose tests the JVM runs:
  `microcks-util` (`commons/util`), `microcks-model` (`commons/model`), `microcks-el`
  (`commons/util-el`), `microcks-app` (`webapp`). The extension schema restricts it to these.
- `process.started_at` is when the extractor initialised in the JVM: the first log event or the
  start of the test plan, whichever comes first.

## Session mapping

The engine is JUnit Jupiter on the JUnit Platform. `LogExtractListener`, a JUnit Platform
`TestExecutionListener` found through `ServiceLoader`, maps the test plan onto the standard's
[sessions](../../log-record-standard/docs/sessions-and-lifecycle.md#sessions):

| JUnit node | Session |
|---|---|
| Top-level test class | container |
| `@Nested` class | container, child of its enclosing class |
| `@ParameterizedTest` method | container (test template); each invocation is a test |
| `@TestFactory` method | container; each dynamic test is a test, whose `test.method` is the factory method |
| Test method | test |

Where the project's set-up and tear-down fall:

| `phase` | In microcks |
|---|---|
| `before_all` | Class initialisation, `@BeforeAll`, static Testcontainers start-up (the MongoDB container of `AbstractBaseIT`, static `@Container` fields) |
| `before_each` | Test instance creation, Spring context load or injection, `@BeforeEach` |
| `test_body` | The test method |
| `after_each` | `@AfterEach`, `@DirtiesContext(AFTER_EACH_TEST_METHOD)` teardown |
| `after_all` | Between tests and in `@AfterAll` |
| process scope | JVM start-up, test-plan discovery, shutdown hooks such as Spring contexts closed at JVM exit |

- **Phase boundaries.** `PhaseExtension`, a Jupiter extension auto-detected through
  `junit.jupiter.extensions.autodetection.enabled=true`, writes `phase_started` from
  `BeforeTestExecutionCallback` (→ `test_body`) and `AfterTestExecutionCallback` (→ `after_each`),
  right around the test method invocation. A test whose `@BeforeEach` fails never reaches
  `test_body`.
- **Dynamic tests** get no before / after test-execution callbacks: they start in `test_body`, with
  `phase_started` right after `test_started`.
- **Skipped classes.** JUnit does not report the tests of a skipped class individually, so they have
  no record; the class has its own session with the `skipped` record.
- **`tests_found` / `containers_found`** in `plan_finished` count the nodes of the discovered test
  plan plus dynamically registered ones (engine roots excluded).
- **Attribution.** A record emitted on another thread than the one running the active node (async
  executor, embedded server, MongoDB driver monitor, Testcontainers log consumer) gets
  `attribution = concurrent`.

## `ext` fields of records

| Field | Type | Purpose |
|---|---|---|
| `ext.elapsed_ms` | number | Milliseconds between `process.started_at` and `timestamp`, microsecond precision. |
| `ext.trace` | `{trace_id, span_id}` \| null | OpenTelemetry / Micrometer ids, read from the MDC keys `traceId` / `trace_id` and `spanId` / `span_id`. The full MDC is in `context`. |
| `ext.key_values` | object | SLF4J 2 fluent-API key/value pairs (`log.atInfo().addKeyValue(...)`), values as strings. `{}` when none. |
| `ext.markers` | string[] | SLF4J marker names. `[]` when none. |

## `run.json` `ext`

| Field | Purpose |
|---|---|
| `ext.phases[]` | One entry per Surefire invocation: `{label, test, reuse_forks, maven_exit_code}`. `label` is `unit`, `it` or `selected`; `test` the `-Dtest` value (null = POM includes). A non-zero `maven_exit_code` (build or fork error; test failures are ignored by Maven) makes the run incomplete, exit code 3. |
| `ext.unmatched_selection` | Names of `TEST_CLASSES` (without wildcards) that matched no executed test class; non-empty means exit code 2. |

Harness-specific keys of the standard's `config`:

| Field | Purpose |
|---|---|
| `config.runtime_opts` | `RUNTIME_OPTS` passed to the test JVMs. |
| `config.modules` | `TEST_MODULES`. |
| `config.docker_mode` | Docker daemon used by Testcontainers after `auto` resolution: `dind`, `socket` or `none`. |
| `config.reuse_forks` | `REUSE_FORKS` (`auto`, `true`, `false`). |
| `config.maven_offline` | `MAVEN_OFFLINE`. |
| `config.harness_log_level`, `config.root_log_level` | `LOGEXTRACT_HARNESS_LEVEL`, `LOGEXTRACT_ROOT_LEVEL`. |

How standard fields are filled: `selection.resolved` lists the outermost test classes that ran
(fully qualified) in both `suite` and `explicit` mode; `git_commit` comes from the `GIT_COMMIT`
build argument, since `.git` is not in the build context; `project_version` is the `<version>` of
the root `pom.xml`.

## Decisions

### Differences from upstream's test command

Upstream's CI runs `mvn -B clean install` and then `mvn -Pit test` in `webapp`
([FINDINGS.md](FINDINGS.md#3-build-and-runtime)). The harness differs as follows, starting from the
[consequences](FINDINGS.md#8-consequences) of the source reading:

| Decision | Why |
|---|---|
| `mvn -o surefire:test -pl <modules>` on classes compiled in the image | Tests run without network for the build and without recompiling; every run uses the same classes |
| Only `commons/util`, `commons/model`, `commons/util-el`, `webapp` | The modules in scope ([FINDINGS.md](FINDINGS.md#9-decision)) |
| `TEST_SCOPE=all`: a unit phase (POM includes, `reuseForks=true`), then an IT phase (`-Dtest=*IT`, `reuseForks=false`) | Same fork strategy as upstream's default and `it` profile ([P9](../../procedure/pitfalls.md)); the ITs share a static MongoDB container |
| `-Dmaven.test.additionalClasspath=logextract.jar` | Adds the extractor to the test classpath without changing a POM |
| `-DargLine` with `-Dlogback.configurationFile` and `-Dlogging.config` set to [docker/logback-extract.xml](docker/logback-extract.xml) | Every test JVM logs through the capture appender; `-Dlogging.config` makes Spring Boot re-apply it, not `logback-test.xml`, whenever it re-initialises logging for an application context |
| `-Djunit.jupiter.extensions.autodetection.enabled=true` | Loads `PhaseExtension` for the phase boundaries |
| `io.github.microcks` loggers at `LOG_LEVEL` (`DEBUG`), test tooling at `INFO`, root at `INFO`, other third-party levels as in the production `logback.xml` | Captures every application statement; upstream's `logback-test.xml` keeps `io.github.microcks` at `INFO` and the root at `ERROR` |
| The extractor installs the `java.util.logging` → SLF4J bridge in every test JVM | JUL output of the JDK HTTP client and gRPC is captured ([P4](../../procedure/pitfalls.md)) |
| `-Dmaven.test.failure.ignore=true`, `-fae` | Every module runs even when tests fail; the exit code is computed from the records ([P7](../../procedure/pitfalls.md)) |
| `-Dsurefire.failIfNoSpecifiedTests=false` | A selection does not fail the modules where it matches nothing; unmatched names are reported in `ext.unmatched_selection` |
| `-Dgit.hooks.skip=true -Dspotless.check.skip=true` | The image has no `.git`, and the formatting check does not concern the tests |
| A Docker daemon inside the container (`--privileged`), or the host's socket | Testcontainers-based tests need one ([P12](../../procedure/pitfalls.md)); inside the container, mapped ports are on `localhost` as on a developer machine |
| `*Fuzz` classes are not run | Upstream runs them only in the `fuzz` profile |

No Microcks source file or POM is modified.

### How base fields are filled

- **`message_template`** is Logback's raw message (`ILoggingEvent.getMessage()`), and
  `message_arguments` the `String.valueOf` of `getArgumentArray()`. Messages from bridged
  frameworks (JUL, JCL, JBoss logging) arrive pre-formatted, so their template is the final string.
- **`exception.stack_trace`** follows `Throwable.printStackTrace()`: causes (`Caused by:`),
  suppressed exceptions (`Suppressed:`), and `... n more` for frames shared with the enclosing trace
  (Logback's common-frame count for log records). With `MAX_STACK_DEPTH > 0`, each throwable keeps
  at most that many own frames and a line `... n frames omitted (MAX_STACK_DEPTH)` marks the cut.
- **`caller`** is the first stack frame outside the logging plumbing (Logback, SLF4J, JUL, JCL,
  Spring / JBoss / Netty / MongoDB logging adapters, Groovy runtime). For console lines, the first
  frame outside `java.io`, `PrintStream` plumbing and `Throwable.printStackTrace`.
- **`thread.id`** is null when the Logback event was created on another thread than the one
  appending it (asynchronous appenders); `thread.name` is then the event's thread name.

## Known gaps

- **Background threads.** In `webapp`, HTTP server threads, `@Async` listeners, schedulers, the gRPC
  server, MongoDB driver monitors and Testcontainers log consumers log while a test is active
  ([FINDINGS.md](FINDINGS.md#2-concurrency)). Their records are attached to the node active when
  they log (`attribution = concurrent`), which may be a later test than the one that caused them.
- **No location-only event key.** The extension has no `ext.location_id`
  ([P5](../../procedure/pitfalls.md)). `statement_id` includes `message_template`, which for
  bridged JUL / JCL / JBoss messages is the formatted message, so it can change with the data.
- **`SafeLogger`.** `io.github.microcks.util.SafeLogger` is not part of the logging plumbing, so for
  the classes that log through it `caller` is the wrapper's method, not the call site; `logger`
  still names the calling class. Their
  `statement_id` then identifies the wrapper method and the template: two call sites with the same
  template share one id.
- **Native JVM output.** Lines the JVM writes directly to file descriptors 1 / 2 (HotSpot warnings
  such as `OpenJDK 64-Bit Server VM warning: ...`, crash reports) bypass `System.out` / `System.err`
  and are not captured. They are in `raw/console.log` when Surefire forwards them.
- **Before initialisation.** Console output written before the extractor initialises in a JVM
  (first log event or test-plan start) is not captured; in practice only Surefire's own start-up.
- **Outside the test JVMs.** Maven, Surefire's reporting, `dockerd` and the containers started by
  Testcontainers are not recorded as records. Container output appears only when a test attaches a
  log consumer (it is then a `test_library` record), and Maven output is in `raw/console.log`.
- **Logback-internal status** messages are silenced (`NopStatusListener`).
- **Mocked or replaced loggers.** A test that mocks a logger, or code that logs through a framework
  not bridged to SLF4J, produces no record.
- **Timestamps.** `timestamp` is taken before the record acquires its `seq`, so with concurrent
  threads it can go backwards in `seq` order (validator warning `timestamp_order`). Order by `seq`.
- **Tests the whole suite includes that cannot run reproducibly** ([FINDINGS.md](FINDINGS.md#6-external-needs-and-timing-dependent-logging)):
  tests that download from `gitlab.com` or resolve `$ref`s on `raw.githubusercontent.com`,
  `TestControllerIT` (container images with moving tags), and
  `RestControllerIT#testDelayStrategyRangedRandom` (wall-clock bounds on a random delay). No
  `TEST_SCOPE` or exclusion leaves them out.
