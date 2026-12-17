# Plugin Modernizer Tool log-record extension

`plugin-modernizer-tool/1.0.0` extends the [log-record standard](../../log-record-standard/README.md).
The [schema](schema/log-record.schema.json) adds the backend, SLF4J markers, a stable call-site ID,
elapsed time and the Surefire execution ID.

## Origin rules

The emitting class's code source determines its origin. Core `target/classes` is `app`, and
`target/test-classes` is `test`. For example, `GHService` is application code and `GHServiceTest`
is test code. Application libraries are the JARs on the core's Maven compile or runtime classpath,
such as OpenRewrite and JGit. Test-only JARs include WireMock, Jupiter and Mockito. A synchronous
stack walk identifies the caller. If it cannot resolve the caller, the extractor tries to resolve
the logger name as a class and leaves an unknown origin if that also fails.

## Process model

`process.module` is `plugin-modernizer-core`. The main `default-test` execution and the three
`settings-*` executions run sequentially. Each selected execution starts a fresh JVM with its own
process session. The Surefire execution ID is in `ext.surefire_execution`, including when several
process sessions share the same module key.

## Session mapping

The [standard session rules](../../log-record-standard/docs/sessions-and-lifecycle.md) use Jupiter
unique IDs for class and test sessions. A Jupiter extension delimits the method body after
`@BeforeEach` and before `@AfterEach`. Class initialization and class hooks are captured in the
active class or process session. Output from WireMock's server threads during a test can have the
active session and `concurrent` attribution.

## Extension fields

| Field | Meaning |
|---|---|
| `elapsed_ms` | Milliseconds between recorder startup and the event timestamp. |
| `logging_backend` | `logback`, `jul` or `null` when the record is lifecycle or console output. |
| `location_id` | First 16 hex digits of the SHA-1 of `class#method:line`, or `null` without a caller. Use this as the event key when values are embedded in the template. |
| `markers` | Ordered, unique SLF4J marker names, including referenced markers. An empty array means no markers apply. |
| `surefire_execution` | Upstream execution ID for the JVM. |

## `run.json` extension

`phases` records the execution ID, module, explicit filter and Maven exit code for each invocation.
`unmatched_selection` records invalid, ambiguous or excluded entries in `TEST_CLASSES`.
`offline_exclusions` lists the core test methods excluded by the image.

## Decisions

- The image compiles just the core module on JDK 21 and preloads Maven dependencies, including the
  [fixed OpenRewrite fixtures](docker/recipe-artifacts.txt). The build skips the publishing and Git
  metadata hooks because it uses a pinned source snapshot.
- The entrypoint runs the existing Surefire executions individually and retains their order,
  class filters and environment. For an explicit selection it resolves the requested Jupiter
  methods before starting a test JVM and sends each selector to the corresponding execution.
- Logback uses a synchronous appender at the test classpath's default `DEBUG` root level. `LOG_LEVEL`
  changes the project's logger threshold. A separate JUL handler preserves JUL event parameters.
- The offline exclusion list applies to both the whole eligible suite and explicit selections.

## Known gaps

- The CLI and its tests are outside the scope. `CommandLineITCase` runs the CLI in a separate
  process against a Git server in Docker. `CommaSeparatedParameterConsumerTest`,
  `ConsoleLogFilterTest`, `PluginLoggerDiscriminatorTest` and `PluginOptionsTest` exercise CLI
  helper code without reaching its log statements.
- The [offline exclusion list](docker/offline-exclusions.txt) names the exact core methods that are
  omitted and groups them by reason. Recipes that select the newest parent POM or BOM depend on
  repository metadata, even when the source commit and input POM remain fixed.
- Native JVM output can appear in the raw console. Records already captured by the Logback
  appender or JUL handler are omitted from console capture to avoid duplicates.
- The first backend event can precede recorder startup. Order each process's records by `seq` if
  the validator reports `timestamp_order`.
