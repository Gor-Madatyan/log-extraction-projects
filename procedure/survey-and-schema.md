# Steps 2–3: Survey and schema

Part of the [harness procedure](../PROCEDURE.md).

## Step 2: Survey the project

The survey has two parts, each ending with a report to the human: measure the whole project and let
the human choose the modules, then read the sources of those modules only and report what they show.

### 2a: Measure and choose modules

Measure size, test count and log-statement density per module, so the human can see where the
log statements are and which tests can reach them. Run from the repository root:

```bash
mkdir -p data/<project-id> && python3 tools/count-size.py --json data/<project-id>/count-size.json <project-id>
```

The metrics and how they are counted are described in the header of
[tools/count-size.py](../tools/count-size.py). The tool reads Maven / Gradle layouts with Java and
Kotlin sources only; for another stack, measure by hand and say so in `SURVEY.md`.

Write `projects/<project-id>/SURVEY.md` from the output ([sections](documents.md#surveymd-size-and-module-choice)).
Keep it short: the tool's table, a few notes and the decision. The notes point out only what bears
on the choice of modules:

- which modules hold most of the log statements (`main_log`);
- modules with log statements but no tests: their logs appear only if tests of other modules run
  their code;
- modules with tests but no production code, which exercise other modules (integration-test
  modules);
- modules without any log statements;
- limits of the counts that matter for this project: logging through a project-specific wrapper is
  not matched, `test_methods` counts annotations, not parameterised rows.

**Stop and report.** Give the table, the notes and the modules you recommend. The human decides
which modules are in scope, or drops the project. Fill in the *Decision* section of `SURVEY.md`
with the answer, then go on to 2b.

### 2b: Read the sources

Read the upstream sources in `work/<project-id>/src` for the modules in scope, before writing
anything. Answer each question below, and check each problem in the [pitfalls](pitfalls.md) list
against the sources.

| Question | Where to look |
|---|---|
| Build tool, modules, which modules have tests | `pom.xml` / `build.gradle`, module list |
| Runtime version | The CI configuration (`.github/workflows`, `Jenkinsfile`): use the newest version the project's main CI tests on |
| Test frameworks and engines | JUnit 4 / 5, TestNG, Spock; vintage or testng engines on the JUnit Platform |
| Logging API and backend(s) | SLF4J, Log4j 2, JUL, commons-logging, `System.Logger`; which binding is on the test classpath; duplicate bindings |
| Test logging configuration | `src/test/resources/logback-test.xml`, `log4j2-test.xml`… |
| Surefire / Failsafe settings | `forkCount`, `reuseForks`, `parallel`, `rerunFailingTestsCount`, `argLine` (JaCoCo `@{argLine}`), includes / excludes, groups |
| Build extensions that change test execution | `.mvn/extensions.xml` (Develocity build cache), Gradle build cache |
| Size of the suite | `test_classes` and `test_methods` in `SURVEY.md`; parameterised tests and data providers, which the counts do not expand |
| External needs of tests | Network, Docker / Testcontainers, databases, browsers, native tools, API keys, live data |
| Concurrency | Thread pools, async code, embedded servers, schedulers, `finalize()`; anything logging off the test thread |
| Timing-dependent logging | Rate-limited or de-duplicated loggers, timeouts, retries |

**Find a starting point.** Do not write the capture code from scratch. Look in `projects/*/` for the
newest harness with the same build tool, test framework and logging backend (for example, search
`projects/*/extractor` for a TestNG listener or a Log4j 2 appender), and adapt it. The
[README](../README.md) lists the projects.

Write what you found into `projects/<project-id>/FINDINGS.md`
([sections](documents.md#findingsmd-what-the-sources-show)): the answer to each question, the pitfalls
that apply, and what follows from them. Name the file in the sources that shows each finding, so the
human can check it. `FINDINGS.md` is the record of the survey; the *Decisions* and *Known gaps*
sections of `SCHEMA.md` are written from it in Step 5 and state what the harness finally does.

**Stop and report.** Summarise `FINDINGS.md` for the human: the runtime version, the build
adjustments the image will need, the tests that cannot run reproducibly, the gaps you already
expect, and the harness you will start from. Wait for confirmation before Step 3; record any change
the human asks for in `FINDINGS.md`.

Output of the step: `SURVEY.md` with the modules in scope and `FINDINGS.md` with the runtime
version, the build adjustments the image will need, and the test kinds that exist (needed for the
selection in [Step 6](verification.md)).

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
