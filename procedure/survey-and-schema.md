# Steps 2–3: Survey and schema

Part of the [harness procedure](../PROCEDURE.md).

## Step 2: Survey the project

Read the upstream sources in `work/<project-id>/src` before writing anything. Record what you find:
it becomes the *Decisions* and *Known gaps* sections of `SCHEMA.md`, and the [pitfalls](pitfalls.md) list
tells you which findings matter.

| Question | Where to look |
|---|---|
| Build tool, modules, which modules have tests | `pom.xml` / `build.gradle`, module list |
| Runtime version | The CI configuration (`.github/workflows`, `Jenkinsfile`): use the newest version the project's main CI tests on |
| Test frameworks and engines | JUnit 4 / 5, TestNG, Spock; vintage or testng engines on the JUnit Platform |
| Logging API and backend(s) | SLF4J, Log4j 2, JUL, commons-logging, `System.Logger`; which binding is on the test classpath; duplicate bindings |
| Test logging configuration | `src/test/resources/logback-test.xml`, `log4j2-test.xml`… |
| Surefire / Failsafe settings | `forkCount`, `reuseForks`, `parallel`, `rerunFailingTestsCount`, `argLine` (JaCoCo `@{argLine}`), includes / excludes, groups |
| Build extensions that change test execution | `.mvn/extensions.xml` (Develocity build cache), Gradle build cache |
| Size of the suite | Number of test classes and `@Test` methods per module; parameterised tests and data providers |
| External needs of tests | Network, Docker / Testcontainers, databases, browsers, native tools, API keys, live data |
| Concurrency | Thread pools, async code, embedded servers, schedulers, `finalize()`; anything logging off the test thread |
| Timing-dependent logging | Rate-limited or de-duplicated loggers, timeouts, retries |

Output of the step: the project id, the modules in scope, the runtime version, the list of build
adjustments the image will need, and the test kinds that exist (needed for the selection in
[Step 6](verification.md)).

**Find a starting point.** Do not write the capture code from scratch. Look in `projects/*/` for the
newest harness with the same build tool, test framework and logging backend (for example, search
`projects/*/extractor` for a TestNG listener or a Log4j 2 appender), and adapt it. The
[README](../README.md) lists the projects.

## Step 3: Define the schema first

The base record, file names, routing, sessions and lifecycle events are fixed by the standard.
Before writing capture code, decide and write down what is project-specific:

1. **Extension schema.** Copy
   [extension.template.schema.json](../log-record-standard/schema/extension.template.schema.json)
   to `projects/<project-id>/schema/log-record.schema.json`, replace `PROJECT`, and define `ext`
   under the rules in [standard: writing an extension](../log-record-standard/docs/harness-interface.md#writing-an-extension).

   Reuse the field names other projects already use when the meaning is the same: search the
   registry in [log-record-standard/extensions/](../log-record-standard/extensions/) before naming
   a field. Examples of data that belongs in `ext`: elapsed time since process start, SLF4J markers
   and key-value pairs, tracing ids, which logging backend produced a record, and a hash of the
   code location only (no message template) as a stable event key (see [P5](pitfalls.md)).

   Add a field only for data the project really has. Narrow base enums where useful (allowed
   `process.module` values).
2. **Origin rules.** Which code is `app` (the production modules), and how runtime libraries
   (`app_library` → `app-logs.jsonl`) are told apart from test-only libraries (`test_library` →
   `harness-logs.jsonl`). Derive this from the build tool's classpaths at image build time
   (`mvn dependency:build-classpath -DincludeScope=compile|runtime|test`), never from package or
   logger names.
3. **Process model.** How many test processes a run has (one JVM, one per module, one per `*IT`
   class) and what `process.module` holds. Keep the project's own fork strategy ([P9](pitfalls.md)).
4. **Session mapping.** How the project's test framework maps onto the standard's sessions:
   containers (classes, nested classes, parameterised templates, data-provider methods), tests
   (methods, invocations, rows), and where each set-up / tear-down hook falls (`before_all`,
   `before_each`, `test_body`, `after_each`, `after_all`).

Keep these four decisions; they become the origin rules, process model, session mapping and `ext`
sections of `SCHEMA.md` ([section list](documents.md#schemamd-the-extension)), written once the
harness is implemented.
