# pf4j extension of the LogPath log-record standard

The harness writes **LogPath log-record standard 1.0.0** (`schema_version: "1.0.0"`) with the extension
**`pf4j/1.0.0`** (`schema_extension`). The standard lives in `log-record-standard/`, at the root of this repository
in the LogPath workspace. Its README defines every field, the routing rules, sessions, lifecycle events, `run.json` and the
harness interface. This page lists only what pf4j adds or narrows, as section 12 of the standard requires.

| File | Content |
|---|---|
| [schema/log-record.schema.json](schema/log-record.schema.json) | Extension schema. A copy of `log-record-standard/extensions/pf4j.schema.json`; it `$ref`s the base schema `https://logpath.local/schemas/log-record/1.0.0/base.schema.json`. |
| [schema/log-record.md](schema/log-record.md) | Short guide to reading pf4j's output. |

## Constraints the extension adds

| Field | pf4j value |
|---|---|
| `project` | `pf4j` |
| `schema_extension` | `pf4j/1.0.0` |
| `test.engine` | `junit-jupiter` |
| `ext` | always `{}`: pf4j defines no extension fields |

## Origin rules

`origin.category` is decided from the **code location** of the emitting class (its `CodeSource`), never from its
package: pf4j's main and test classes share the `org.pf4j` packages. The image lays out the classpath so that
each location has one meaning:

| Location in the image | `origin.category` | `origin.module` | `origin.artifact` |
|---|---|---|---|
| `pf4j/target/classes`, `pf4j/target/pf4j.jar` | `app` | `pf4j` | `classes` / `pf4j.jar` |
| `lib/app/` (pf4j's runtime dependencies: `slf4j-api`, `java-semver`, `asm`) | `app_library` | null | jar name |
| `pf4j/target/test-classes` | `test` | `pf4j` | `test-classes` |
| Classes loaded by pf4j's `PluginClassLoader` from elsewhere (test plugins built in temporary directories) | `test` | `pf4j` | null (the path changes every run) |
| `lib/test/` (test-only dependencies: JUnit, Mockito, compile-testing, the JUnit launcher...) | `test_library` | null | jar name |
| `lib/harness/log-capture.jar` (the capture code) | `harness` | null | `log-capture.jar` |
| JDK classes | `platform` if no non-JDK frame is on the stack; otherwise the first non-JDK caller's category, with resolution `platform_caller` | | |
| Classes defined at run time without a code source (mocks, in-memory compiled classes) | the category of their class loader's own code; `unknown` if that loader is the JDK's | | |
| Any other location on the classpath | `test_library` | null | file name |

The runtime and test-only split comes from Maven when the image is built:
`dependency:copy-dependencies -DincludeScope=runtime` fills `lib/app`, `-DincludeScope=test` minus those jars fills
`lib/test`. `slf4j-simple` is left out; the capture's SLF4J provider takes its place.

Records whose caller cannot be found (a console line still buffered without a newline at the end of the run)
are `unknown` / `unresolved`. All lifecycle records are `harness` / `harness`.

So `app-logs.jsonl` holds pf4j's own log statements and anything its runtime libraries log. In the reference run
every app record is `app`: the runtime libraries log nothing.

## Process model

pf4j runs its whole suite **sequentially in one JVM**. A run therefore has exactly one process:

- `process.id` is a random UUID, distinct from `run_id`;
- `process.pid` is the JVM's pid (1 in the container);
- `process.module` is `pf4j`, so the process session key is `process:pf4j`;
- `process.started_at` is when the capture code was first loaded, before discovery.

Attribution follows the standard rule for sequential runs: every record is attached to the single active node.
`session.attribution` is `test_thread` when the record comes from the thread on which JUnit started that node,
`concurrent` otherwise. In the reference run all application records are `test_thread`.

Sessions: every node below the JUnit engine root is a session, a test class, a nested class or a parameterised
template is a `container`, and each test is a `test`. pf4j's suite has only top-level classes (47) and plain test
methods (341), so `class_session_id` is always the parent of a test session. A skipped test or class gets its own
session, which holds only its `skipped` record (2 tests in the reference run, both `@EnabledOnOs(WINDOWS)`).

## Lifecycle details

| Event | `details` written by pf4j |
|---|---|
| `process_started` | `runtime_version`, `runtime_vendor`, `os` (name, version, arch), `log_level` |
| `plan_started` | `tests_found` |
| `phase_started` | `phase` |
| `plan_finished` | the seven standard counts |

`run.json.config` adds two pf4j keys to the standard ones: `log_echo` (the `LOG_ECHO` setting) and `runtime_opts`
(`RUNTIME_OPTS`, or null). `run.json.selection.resolved` lists the top-level test classes that ran, also for a
suite run. `run.json.ext` is `{}`.

## Extension fields

None. `ext` is always `{}`. SLF4J markers are not recorded (pf4j uses none); MDC, which pf4j does not use either,
is recorded in the base field `context`.

## Known gaps

- **Native JVM output.** Messages the JVM writes directly to file descriptor 2 bypass `System.err` and are not
  captured, for example the CDS warning printed when Mockito attaches its agent.
- **Mocked logger.** `LoggingPluginStateListenerTest` replaces `LoggerFactory` with a mock, so the one statement it
  exercises produces no record.
- **Parallel execution.** The context is global. If JUnit parallel execution were switched on, records would be
  attributed to whichever node started last. The suite does not enable it.
- **Background threads.** A thread that outlives its test is attributed to whatever node is active when it logs
  (with `attribution: concurrent`). None does so in the reference run.
