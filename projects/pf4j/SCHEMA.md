# pf4j: extension of the log-record standard

What the pf4j harness adds to the [log-record standard](../../log-record-standard/README.md). The
base record, the files, routing, sessions, lifecycle events and `run.json` are defined there and
are not repeated here
([standard: writing an extension](../../log-record-standard/docs/harness-interface.md#writing-an-extension)).
How to build, run and read the harness is in [USAGE.md](USAGE.md); what the sources showed is in
[FINDINGS.md](FINDINGS.md).

## 1. Extension

| | |
|---|---|
| Name and version | `pf4j/1.0.0` (`schema_extension`), on base `1.0.0` (`schema_version`) |
| Schema | [schema/log-record.schema.json](schema/log-record.schema.json); it `$ref`s the base schema. Registered as [log-record-standard/extensions/pf4j.schema.json](../../log-record-standard/extensions/pf4j.schema.json) |

The extension adds constraints only:

| Field | Constraint | Why |
|---|---|---|
| `project` | `pf4j` | |
| `schema_extension` | `pf4j/1.0.0` | |
| `test.engine` | `junit-jupiter` when `test` is not null | pf4j's tests run on the Jupiter engine only ([FINDINGS.md](FINDINGS.md#4-tests)) |
| `ext` | an object without fields | pf4j logs through one API and one backend, uses no SLF4J markers, and its MDC (which pf4j does not use) is the base field `context` ([FINDINGS.md](FINDINGS.md#5-logging)); no project data needs a field of its own |

The schema does not narrow `process.module`; the harness's own validator,
[validate_logs.py](validate_logs.py), checks that it is `pf4j`
([USAGE.md](USAGE.md#5-validate-the-output)).

## 2. Origin rules

The production module is `pf4j` (`pf4j/src/main` of the upstream sources). `origin.category` is
decided from the **code location** (the `CodeSource`) of the emitting class, never from its package:
pf4j's main and test classes share the `org.pf4j` packages. The image puts each kind of code in its
own location ([Dockerfile](Dockerfile)), and [run-tests.sh](run-tests.sh) passes these locations to
the capture code. Each emitting class is classified once
([CodeOrigin.java](capture/src/main/java/logextract/capture/CodeOrigin.java)), in this order:

1. **JDK classes** (boot or platform class loader) are `platform`. A record whose caller is JDK
   code takes the category of the first non-JDK frame above it, with resolution `platform_caller`;
   with no such frame it stays `platform`.
2. **Classes without a code source**, defined at run time (Mockito's generated classes, classes
   that tests compile in memory), take their category from the code of their class loader: a loader
   from `app` or `test` code gives `test` (module `pf4j`), a loader from `app_library`,
   `test_library` or `harness` code gives that category, and a JDK loader gives `unknown`.
3. **Every other class** by its location:

| Location in the image | `origin.category` | `origin.module` | `origin.artifact` | Example |
|---|---|---|---|---|
| `pf4j/target/classes`, `pf4j/target/pf4j.jar` | `app` | `pf4j` | `classes` / `pf4j.jar` | `org.pf4j.DefaultPluginFactory` |
| `pf4j/target/test-classes` | `test` | `pf4j` | `test-classes` | `org.pf4j.DefaultPluginManagerTest`, the helpers in `org.pf4j.test` |
| `lib/harness/log-capture.jar` (the capture code) | `harness` | null | `log-capture.jar` | the capture classes; their frames are skipped when a caller is looked up |
| `lib/app/`: pf4j's runtime dependencies | `app_library` | null | jar name | `java-semver`, `asm` |
| `lib/test/`: test-only dependencies | `test_library` | null | jar name | JUnit, Mockito, compile-testing, the JUnit Platform Launcher |
| Elsewhere, loaded by a class loader from `app` code (pf4j's `PluginClassLoader`) | `test` | `pf4j` | null (the path changes every run) | plugin classes that tests build in temporary directories |
| Any other location on the classpath | `test_library` | null | file name | |

**Runtime and test-only libraries** are told apart by Maven when the image is built
([Dockerfile](Dockerfile)): `dependency:copy-dependencies -DincludeScope=runtime` fills `lib/app`;
`-DincludeScope=test` without `slf4j-simple`, minus the jars already in `lib/app`, fills `lib/test`;
the capture code's own runtime dependency (the JUnit Platform Launcher) also goes to `lib/test`.

Frames of SLF4J and of the capture code are skipped when the caller is looked up, so a log record
is attributed to the class that called the logger. Lifecycle records are `harness` / `harness`. A
console line still buffered without a newline at the end of the run has no caller: `unknown` /
`unresolved`.

## 3. Process model

A run has **one process**: one JVM runs every selected class sequentially, unit tests and the
Failsafe integration test alike ([decision 2](#7-decisions)).

| Field | Value |
|---|---|
| `process.id` | random UUID, distinct from `run_id` |
| `process.pid` | the JVM's pid; the entrypoint `exec`s `java`, so it is 1 in the container |
| `process.module` | `pf4j`; the process session key is `process:pf4j` |
| `process.started_at` | when the runner starts, before test discovery |

Attribution follows the standard's rule for sequential runs
([sessions](../../log-record-standard/docs/sessions-and-lifecycle.md#sessions)): one global context
([TestContext.java](capture/src/main/java/logextract/capture/TestContext.java)) holds the active
node, and every record is attached to it. `session.attribution` is `test_thread` when the record
comes from the thread on which JUnit started the node, `concurrent` otherwise.

## 4. Session mapping

A JUnit Platform listener
([CaptureListener.java](capture/src/main/java/logextract/capture/junit/CaptureListener.java)) keeps
the context and writes the lifecycle records; a Jupiter extension
([PhaseTrackingExtension.java](capture/src/main/java/logextract/capture/junit/PhaseTrackingExtension.java)),
registered through Jupiter's extension auto-detection, marks the `test_body` and `after_each`
phases.

| JUnit Platform node | Session |
|---|---|
| Engine root | none: records outside every class are process scope |
| Test class | `container`; `session.key` is the JUnit unique id |
| Nested class, test template (parameterised or repeated test) | `container` under its parent (pf4j's suite has neither, so `class_session_id` is always the parent of a test session) |
| Test method or template invocation | `test` |
| Skipped node | a session of its own under the innermost active container, holding only the `skipped` record; phase `before_each` for a test, `before_all` for a container |

| Phase | From | Until | What runs there |
|---|---|---|---|
| `before_all` | `container_started` | the first child finishes | `@BeforeAll` (in pf4j only `PluginClassLoaderTest`) |
| `before_each` | `test_started` | Jupiter's before-test-execution callback | instance creation, `@TempDir` injection, `@BeforeEach` |
| `test_body` | `phase_started` `test_body` | Jupiter's after-test-execution callback | the test method |
| `after_each` | `phase_started` `after_each` | `test_finished` | `@AfterEach` |
| `after_all` | the first child has finished | `container_finished` | between tests, `@AfterAll` |

Optional lifecycle content the harness writes:

| Event | `details` |
|---|---|
| `process_started` | `runtime_version`, `runtime_vendor`, `os` (name, version, architecture), `log_level` |
| `plan_started` | `tests_found` |
| `phase_started` | `phase` |
| `plan_finished` | the seven standard counts |

No `reporting_entry` records are written.

## 5. `ext` fields of records

None: `ext` is always `{}`. SLF4J markers passed to a logger are not recorded; the MDC is recorded
in the base field `context`.

## 6. `run.json` `ext`

None: `run.json` `ext` is always `{}`. Outside `ext`, the harness fills the standard fields as
follows:

| Field | Value |
|---|---|
| `config` | the standard keys plus `log_echo` (`LOG_ECHO`) and `runtime_opts` (`RUNTIME_OPTS`, or null) |
| `selection.resolved` | the top-level test classes that ran, also for a suite run |
| `harness` | name `logextract-capture`; version from the capture jar's manifest (the version in [capture/pom.xml](capture/pom.xml)) |
| `project_version` | the upstream pom's version, recorded at image build; `PROJECT_VERSION` overrides it |
| `git_commit` | `GIT_COMMIT`, lower-cased; null unless it is 7–64 hex characters |

## 7. Decisions

Every way a run differs from upstream's own test command (`cd pf4j && mvn -B verify`,
`.github/workflows/build.yml`), starting from the consequences in
[FINDINGS.md](FINDINGS.md#8-consequences):

| # | Upstream | Harness | Why |
|---|---|---|---|
| 1 | Maven runs the tests through Surefire and Failsafe | No Maven at run time: the runner ([TestRunner.java](capture/src/main/java/logextract/capture/junit/TestRunner.java)) calls the JUnit Platform Launcher. Everything is compiled and resolved at image build | The run needs no network, and the runner controls selection, exit code and `run.json` |
| 2 | Two test JVMs: Surefire's fork for the unit tests, Failsafe's for `MultiReleaseJarIT` | One JVM for both | `MultiReleaseJarIT` only opens the packaged jar and calls no pf4j code ([FINDINGS.md](FINDINGS.md#4-tests)), so a process of its own would add a process session without application records. This differs from the project's fork strategy ([P9](../../procedure/pitfalls.md)) |
| 3 | Surefire's and Failsafe's default includes; their own class order | The same name patterns as regular expressions over a scan of `target/test-classes`; `TEST_SCOPE` picks `unit` (Surefire's) or `it` (Failsafe's). Class order is the Launcher's scan of the image, so it is fixed for one image | Same set of classes as upstream |
| 4 | Surefire's classpath order and working directory | The same: test classes, main classes, dependencies; working directory `pf4j/` | Lookups behave as under Maven: `PluginClassLoaderTest` writes into the first classpath directory ([FINDINGS.md](FINDINGS.md#7-pitfalls)), and relative paths such as pf4j's default plugins directory resolve against the module directory |
| 5 | `slf4j-simple` with `simplelogger.properties` | `slf4j-simple` left out; the capture's SLF4J provider is the only provider. `LOG_LEVEL` defaults to `DEBUG`, the level of `simplelogger.properties` | The captured backend wins by construction ([P3](../../procedure/pitfalls.md)) |
| 6 | Failsafe sets `pf4j.jar` to the packaged jar | [run-tests.sh](run-tests.sh) sets `pf4j.jar` to the copy of the packaged jar in the image | `MultiReleaseJarIT` reads it ([P2](../../procedure/pitfalls.md)) |
| 7 | JaCoCo agent in the forks; javadoc and source jars; japicmp; Sonar analysis in CI | None of them: the image packages with `-DskipTests -Djacoco.skip=true -Djavadoc.disabled=true -Dsource.disabled=true` and runs no `verify` | They are not test execution; the JaCoCo agent would only add instrumentation |
| 8 | Jupiter extension auto-detection off (default) | On | Registers the phase extension without changing test code; pf4j's tests register no extensions through `META-INF/services` |
| 9 | Maven's exit status | Exit code from the test outcomes; aborted tests do not change it, as in Maven ([P7](../../procedure/pitfalls.md)) | The build tool's status is not the test outcome |
| 10 | JDK 17 in CI | JDK 17 image (`eclipse-temurin:17-jdk`), a JDK and not a JRE | CI's runtime; tests compile sources at run time |

## 8. Known gaps

- **`statement_id` can depend on data.** Several statements build their template from values
  ([FINDINGS.md, P5](FINDINGS.md#7-pitfalls)), for example `log.error(e.getMessage(), e)` and
  `log.warn("Failed to unzip " + pluginPath, e)`. Their template, and with it `statement_id`,
  changes whenever the value does (a temporary path, for example). The harness has no
  `ext.location_id`; group such statements by `caller` instead. Whether this happened in repeated
  runs: [DETERMINISM.md](DETERMINISM.md).
- **Native JVM output.** Messages the JVM writes directly to file descriptor 2 bypass `System.err`
  and are not captured, for example the class-data-sharing warning printed when Mockito loads its
  agent.
- **Mocked logger.** `LoggingPluginStateListenerTest` replaces `LoggerFactory` with a static mock, so
  the statement of `LoggingPluginStateListener` it exercises produces no record.
- **Annotation-processor messages.** `ExtensionAnnotationProcessor` reports through the compiler's
  `Messager`; in `ExtensionAnnotationProcessorTest` these are diagnostics of an in-memory
  compilation, not log records.
- **Parallel execution.** The context is global. If JUnit parallel execution were switched on,
  records would be attributed to whichever node started last. pf4j does not switch it on.
- **Background threads.** A thread that outlives its test would be attributed to whatever node is
  active when it logs, with `attribution: concurrent`. pf4j's code starts no threads
  ([FINDINGS.md](FINDINGS.md#2-concurrency)).
- **Tests the whole suite includes that cannot run reproducibly:**
  `JarPluginManagerTest#releaseBrokenJarOnWindows` and
  `LegacyExtensionFinderTest#shouldUnlockFileAfterReadingExtensionsFromPlugin` are Windows-only and
  always skipped in the Linux container; `PluginClassLoaderTest#collectClassLoader` depends on
  garbage collection; tests that load several plugins can log their per-plugin messages in another
  order ([DETERMINISM.md](DETERMINISM.md#4-sources-of-non-determinism)). No test needs network
  access or credentials.
