# microcks extension of the LogPath log-record standard

The harness writes the **LogPath log-record standard 1.0.0** (base record, `run.json`, file layout,
variables, exit codes), defined in the `log-record-standard/` folder at the root of this repository
(`log-record-standard/README.md`). This page lists only what microcks adds or decides on top of it,
as the standard's section 12 asks.

| | |
|---|---|
| Extension | `microcks/1.0.0` (`schema_extension` of every record and of `run.json`) |
| Extension schema | [schema/log-record.schema.json](schema/log-record.schema.json), a copy of `log-record-standard/extensions/microcks.schema.json`; it `$ref`s the base schema `https://logpath.local/schemas/log-record/1.0.0/base.schema.json` |
| `project` | `microcks` |
| Capture code | `logextract` 2.0.0 ([extractor/](extractor/)), `harness` in `run.json` |

## Origin rules

`origin.category` is decided from the **code source** of the class that issued the statement
(`Class.getProtectionDomain().getCodeSource()`), never from the package: Microcks test classes share
the `io.github.microcks` packages with production code.

| `origin.category` | Code location in microcks | `origin.module` / `origin.artifact` |
|---|---|---|
| `app` | `<module>/target/classes` of `commons/util`, `commons/model`, `commons/util-el`, `webapp`, and the installed `microcks-*` jars of the commons modules (seen by `webapp` tests) | Maven artifactId (`microcks-app`...) / `classes` or the jar name |
| `app_library` | A jar listed in the module's **runtime** classpath | null / jar name |
| `test` | `<module>/target/test-classes` | artifactId / `test-classes` |
| `test_library` | A jar **not** in the module's runtime classpath: JUnit, Surefire, Mockito, AssertJ, Spring Test, Testcontainers, `mongo-java-server` (in-memory MongoDB of repository tests)... | null / jar name |
| `platform` | JDK code (`java.*`, `jdk.*`, `sun.*`, `com.sun.*`, boot / platform class loader) with no non-JDK caller on the stack | null / null |
| `harness` | `logextract.jar`, and every lifecycle record | null / `logextract.jar` |
| `unknown` | A class without code source (Groovy script, generated proxy) whose logger name cannot be resolved; console lines from such classes | null / null |

- **Runtime vs test-only libraries.** The image runs
  `mvn dependency:build-classpath -DincludeScope=runtime -Dmdep.outputFile=target/runtime-classpath.txt`
  for every module at build time. A jar on that list is `app_library`, any other jar `test_library`.
  The MongoDB driver is a runtime dependency (its logs go to `app-logs.jsonl`); `mongo-java-server`
  is test-only (`harness-logs.jsonl`).
- **Platform callers.** When the statement is in JDK code (a `java.util.logging` logger of the JDK
  HTTP client, `Thread.dispatchUncaughtException`...), the first non-JDK frame on the stack is
  classified instead and `origin.resolution = platform_caller`. The JVM warning printed when
  Mockito's byte-buddy agent attaches dynamically has no non-JDK caller: it is `platform` and goes
  to `harness-logs.jsonl` (4 lines per test JVM that uses Mockito inline mocks).
- **Logger-name fallback** (`origin.resolution = logger_name`), only when the emitting class has no
  code source: the logger name is loaded as a class and classified; otherwise `io.github.microcks.*`
  → `app`, a known test-tool prefix (`org.junit.`, `org.mockito.`, `org.testcontainers.`, `tc.`,
  `org.springframework.test.`, `de.bwaldvogel.`...) → `test_library`, anything else → `app_library`.
  The reference runs contain no such record.

## Process model

- Tests run with Surefire (`surefire:test`), sequentially (`forkCount=1`, no JUnit parallel
  execution), so the standard's attribution rule holds: every record is attached to the one active
  node of its JVM.
- **Unit tests** (`*Test`): one JVM per Maven module (`reuseForks=true`, the Maven default).
- **Integration tests** (`*IT`): one fresh JVM per class (`reuseForks=false`, as the project's `it`
  profile does; the ITs share a static MongoDB container and leak state into each other otherwise).
  `REUSE_FORKS=true|false` forces one behaviour for every selected test.
- With `TEST_SCOPE=all` the unit phase runs first, then the IT phase. A full run has 4 unit
  processes plus one per `*IT` class; several processes share `session.key = process:microcks-app`.
- `process.module` is the Maven artifactId of the module whose tests the JVM runs:
  `microcks-util` (`commons/util`), `microcks-model` (`commons/model`), `microcks-el`
  (`commons/util-el`), `microcks-app` (`webapp`). The extension schema restricts it to these.
- `process.started_at` is when the extractor initialised in the JVM: the first log event or the
  start of the test plan, whichever comes first.

## Extension fields

### Records: `ext`

| Field | Type | Purpose |
|---|---|---|
| `ext.elapsed_ms` | number | Milliseconds between `process.started_at` and `timestamp`, microsecond precision. |
| `ext.trace` | `{trace_id, span_id}` \| null | OpenTelemetry / Micrometer ids, read from the MDC keys `traceId` / `trace_id` and `spanId` / `span_id`. The full MDC is in `context`. |
| `ext.key_values` | object | SLF4J 2 fluent-API key/value pairs (`log.atInfo().addKeyValue(...)`), values as strings. `{}` when none. |
| `ext.markers` | string[] | SLF4J marker names. `[]` when none. |

### `run.json`

| Field | Purpose |
|---|---|
| `config.runtime_opts` | `RUNTIME_OPTS` passed to the test JVMs. |
| `config.modules` | `TEST_MODULES`. |
| `config.docker_mode` | Docker daemon used by Testcontainers after `auto` resolution: `dind`, `socket` or `none`. |
| `config.reuse_forks` | `REUSE_FORKS` (`auto`, `true`, `false`). |
| `config.maven_offline` | `MAVEN_OFFLINE`. |
| `config.harness_log_level`, `config.root_log_level` | `LOGEXTRACT_HARNESS_LEVEL`, `LOGEXTRACT_ROOT_LEVEL`. |
| `ext.phases[]` | One entry per Surefire invocation: `{label, test, reuse_forks, maven_exit_code}`. `label` is `unit`, `it` or `selected`; `test` the `-Dtest` value (null = pom includes). A non-zero `maven_exit_code` (build or fork error; test failures are ignored by Maven) makes the run incomplete, exit code 3. |
| `ext.unmatched_selection` | Names of `TEST_CLASSES` (without wildcards) that matched no executed test class; non-empty means exit code 2. |
| `selection.resolved` | Outermost test classes that actually ran (fully qualified), in both `suite` and `explicit` mode. |
| `git_commit` | From the `GIT_COMMIT` build argument (`.git` is not in the build context). |
| `project_version` | `<version>` of the root `pom.xml`. |

### Lifecycle `details`

Besides the standard keys: `reporting_entry` carries the entry's key/value pairs as `details`.
`process_started` carries `runtime_version`, `runtime_vendor`, `os` and `log_level`.

## Decisions within the standard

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
- **Phases.** `PhaseExtension`, a Jupiter extension auto-detected through
  `junit.jupiter.extensions.autodetection.enabled=true`, writes `phase_started` from
  `BeforeTestExecutionCallback` (→ `test_body`) and `AfterTestExecutionCallback` (→ `after_each`).
  A test whose `@BeforeEach` fails never reaches `test_body`.
- **Dynamic tests** (`@TestFactory`) get no before/after-test-execution callbacks: they start in
  `test_body`, with `phase_started` right after `test_started`. Their `test.method` is the
  `@TestFactory` method.
- **Skipped nodes** (`@Disabled`, failed assumptions in a container) get their own session holding
  only the `skipped` record. The tests of a skipped class are not reported individually by JUnit,
  so they have no record.
- **`tests_found` / `containers_found`** in `plan_finished` count the nodes of the discovered test
  plan plus dynamically registered ones (engine roots excluded).

## Known gaps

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
- **Concurrency.** Records from background threads (HTTP server threads, async executors, MongoDB
  driver monitors, Testcontainers log consumers) are attached to the node active when they log
  (`attribution = concurrent`), which may be a later test than the one that caused them.
- **Timestamps.** `timestamp` is taken before the record acquires its `seq`, so it goes backwards in
  `seq` order a few dozen times per full run (validator warning `timestamp_order`). Order by `seq`.
