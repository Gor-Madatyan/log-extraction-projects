# sonar-delphi: findings from the sources

What reading the sources of the modules chosen in [SURVEY.md](SURVEY.md) shows, and which modules
are in scope ([procedure: read the sources](../../procedure/survey-and-schema.md#2b-read-the-sources)).
Written before any harness code. Paths are relative to the upstream checkout `work/sonar-delphi/src`;
Java paths under `src/main/java` or `src/test/java` start at the package `au/com/integradev/delphi/`.

## 1. Scope

- Upstream commit `223a6c32e27e99c7b86078a66aaab51b587d6c3e` ([upstream.env](upstream.env)).
- Module read: `sonar-delphi-plugin` ([SURVEY.md](SURVEY.md#decision)).
- Read as well, because the tests of `sonar-delphi-plugin` run them: in `delphi-frontend`,
  `symbol/SymbolTableBuilder.java`, `symbol/Search.java`, `nunit/DelphiNUnitParser.java`,
  `executor/DelphiMasterExecutor.java` and `utils/DelphiUtils.java`; and the class
  `org.sonarsource.analyzer.commons.ProgressReport` of `sonar-analyzer-commons`
  (`sonar-analyzer-commons.version` in the root `pom.xml`), read in the library's own repository at
  that version tag, because it is not in the checkout.

## 2. Concurrency

[Concurrency check](../../procedure/survey-and-schema.md#concurrency-check) of the module: its
production code, its tests, the libraries on the tested paths and the build.

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `sonar-delphi-plugin` | `indirect` | No construct that starts a thread in the module's own `src/main` or `src/test`. `DelphiSensor.execute` and the `SymbolTableBuilder.build` of `delphi-frontend` it calls each start a `ProgressReport` of `sonar-analyzer-commons`, which runs a daemon thread that logs (findings below) | Keep the module; mark the progress threads' records as concurrent ([P10](../../procedure/pitfalls.md)) |

Findings:

| Where | File | Construct | Bearing |
|---|---|---|---|
| Production | `sonar-delphi-plugin/src/main/java` | No `new Thread`, `ExecutorService` / `Executors`, `ForkJoinPool`, `CompletableFuture`, `parallelStream()` / `.parallel()`, `Timer` or scheduled executor. The sensors analyse files one after the other in a `for` loop (`DelphiSensor.executeOnFiles`) | The module's own work runs on the calling thread |
| Library | `sonar-delphi-plugin/.../DelphiSensor.java`, `delphi-frontend/.../symbol/SymbolTableBuilder.java` | `new ProgressReport(...)` with a period of 10 s, then `progressReport.start(...)` before the loop over the source files and `DelphiUtils.stopProgressReport` (`stop()` or `cancel()`) after it | `ProgressReport` creates a daemon `Thread` named after its title (`Report about progress of DelphiSensor analysis`, `Report about progress of Symbol Table construction`). `start()` returns at once without waiting. The thread logs `N source file(s) to be <adjective>` as soon as it runs, a progress line after each 10 s period, and, on `stop()` only, `N/N source file(s) has/have been <adjective>`; `stop()` and `cancel()` interrupt and join it. Everything it logs goes through SLF4J at `info`, on its own thread |
| Tests | `sonar-delphi-plugin/.../DelphiSensorTest.java` | `testWhenShouldExecuteOnProjectReturnsTrueThenExecutorIsCalled` runs `DelphiSensor.execute` on one source file in a temporary directory, with the executor and `DelphiProjectHelper` mocked; the symbol table is built for real from a minimal `System.pas` and `SysInit.pas` | Both progress threads start and stop within the test method, because `stop()` joins them. Two `to be` lines are logged on the progress threads while the test thread goes on. Only the symbol table's line has test-thread records to race with: the two `debug` lines `SymbolTableBuilder.indexUnit` logs for the source file between `start()` and `stop()`. Between the sensor's `start()` and `stop()` the test thread logs nothing, because the executor is a mock. The completion lines are logged before `stop()` returns, so they keep their place. The 10 s progress line is not reached with this input |
| Tests | the other four test classes | No thread-starting construct; no `ProgressReport` on their paths | Run on the test thread |
| Build | root and module `pom.xml` | No `parallel`, `threadCount` or `forkCount` setting for Surefire; no `junit-platform.properties`, so JUnit Jupiter's parallel execution is off | Tests run sequentially; Surefire's `runOrder` is set to `random` ([Tests](#4-tests)) |

The class is `indirect` rather than `direct`: the analysis itself is sequential, and the only thread
reports progress. The count and content of its records do not depend on timing as long as a test
finishes within the 10 s period; only the position of the symbol table's `to be` line relative to
two `debug` lines can. The repeated runs never showed that line elsewhere
([DETERMINISM.md §4.2](DETERMINISM.md#42-not-sources-of-variation)).

## 3. Build and runtime

- **Build tool:** Maven, without a wrapper (`mvn` in the CI). The root `pom.xml` lists the modules;
  `its` is skipped by default (`skipITs` `true`) and run by the profile `ci`.
- **Runtime:** JDK 17, the only version in `.github/workflows/build.yml` (`java-version: '17'`,
  Temurin). The CI command is `mvn clean install -Pci --batch-mode --no-transfer-progress`.
- **Compilation:** `release` 11 with Error Prone as a compiler plug-in, `-Werror` and `-J--add-exports` /
  `-J--add-opens` for `jdk.compiler` (root `pom.xml`).
- **Module dependencies:** `sonar-delphi-plugin` depends on `delphi-frontend` and `delphi-checks`
  (module `pom.xml`), so their production code runs in its tests. Building them needs the project's
  own Maven plug-ins: `delphi-frontend` generates its parser with `antlr3-maven-plugin` and
  `delphi-tokens-generator-maven-plugin`, and both `delphi-frontend` and `delphi-checks` bind the
  module `license-maven-plugin` (`add`, at `process-sources`).
- **Plugins bound in the build:** the enforcer (Maven and JDK versions only), Spotless `apply` at
  `process-sources`, which reformats the sources, JaCoCo `prepare-agent` and `report`, and in
  `sonar-delphi-plugin` the `sonar-packaging-maven-plugin` and `maven-shade-plugin` at `package`.
- **Repositories:** Maven Central only.

## 4. Tests

- **Frameworks and engines:** JUnit Jupiter (`junit.version`) on the JUnit Platform; no vintage or
  other engines in `sonar-delphi-plugin`. Mockito and AssertJ; `SensorContextTester`, `MapSettings`
  and `TestInputFileBuilder` from `sonar-plugin-api-impl` (test scope).
- **Surefire:** `surefire-plugin.version` with `redirectTestOutputToFile` `true` and `runOrder`
  `random` (root `pom.xml`). No `forkCount` or `reuseForks`, so one fork per module; no `parallel`,
  includes, excludes, groups or `rerunFailingTestsCount`. The `argLine` is the JaCoCo agent set by
  `prepare-agent`.
- **Build extensions that change test execution:** none; there is no `.mvn/` directory. The CI
  caches `~/.m2` (dependencies), not test results.
- **Test kinds:** unit tests only, one class per production class: `DelphiPluginTest` (the
  extensions the plugin registers), `DelphiExclusionsFileFilterTest` (exclusion patterns),
  `DelphiSensorTest`, `DelphiCoverageSensorTest` and `DelphiNUnitSensorTest` (the sensors, against a
  `SensorContextTester`, Mockito mocks and the files in `src/test/resources/.../coverage` and
  `.../nunit`). `DelphiRulesDefinition`, `DelphiSonarWayProfile`, `DelphiCheckRegistrar` and
  `DelphiSonarWayResourcePath` have no test of their own.
- **Set-up and tear-down:** `@BeforeEach` in `DelphiPluginTest`, `DelphiSensorTest`,
  `DelphiCoverageSensorTest` and `DelphiNUnitSensorTest`; `@AfterEach` in `DelphiSensorTest`, which
  deletes the temporary directory created in `@BeforeEach`. No `@BeforeAll` / `@AfterAll`.
- **Parameterised tests:** none; no `@ParameterizedTest`, `@Nested`, `@Disabled` or `@Tag` in the
  module.

## 5. Logging

- **API:** SLF4J (`slf4j.version` 1.7.30, `provided` scope), through `private static final Logger
  LOG` fields. No markers or MDC.
- **Backend on the test classpath:** `slf4j-simple` (test scope) in `sonar-delphi-plugin`, and in
  `delphi-frontend` and `delphi-checks` for their own tests. `slf4j-simple` writes to `System.err`.
  Whether `sonar-plugin-api`, `sonar-plugin-api-impl` or `sonar-analyzer-commons` bring another
  SLF4J version or binding transitively is to check with the dependency tree at image build.
- **Logging configuration:** none: no `simplelogger.properties`, `logback-test.xml` or
  `log4j2-test.xml` in any module, so `slf4j-simple` writes `info` and above. With
  `redirectTestOutputToFile`, upstream writes it to Surefire's per-class output files. The harness's
  own level (`LOG_LEVEL`, `DEBUG` by default in the
  [harness interface](../../log-record-standard/docs/harness-interface.md)) also reaches the `debug`
  statements listed below.
- **Statements on the tested paths, module `sonar-delphi-plugin`:**
  - `DelphiSensor`: `info` lines for platform, architecture, compiler version and conditional
    defines on each run; `error` per file that cannot be constructed.
  - `DelphiCoverageSensor`: `info` `Adding coverage reports.`; `info` when no report is set;
    `error` with the exception when a report path cannot be walked.
  - `DelphiNUnitSensor`: `info` `NUnit sensor execute...`; `info` when no report path is set;
    `warn` `Report path not found {}`.
  - The other production classes have no log statements.
- **Statements of the dependencies reached by the tests:**
  - `delphi-frontend`, `SymbolTableBuilder`: `info` `Indexing System unit...` and
    `Indexing SysInit unit...`, `debug` per file indexed and per unit processed; `DelphiNUnitParser`:
    `info` per reports directory and XML count, `debug` per report parsed.
  - `sonar-analyzer-commons`, `ProgressReport`: the `info` lines of section 2, two per progress report.
  - `delphi-frontend`, `Search`: thirteen `info` statements guarded by the constant
    `TRACE = false`, so they never run. `tools/count-size.py` counts them in `delphi-frontend`'s
    `main_log`.
- **Test code that logs:** none.

## 6. External needs and timing-dependent logging

- **External needs:** none: no network, database, containers, browser or Delphi installation; the
  tests write a minimal `System.pas` and `SysInit.pas` themselves.
- **Data in messages:** values that change between runs:
  - `DelphiSensorTest` creates its directory with `Files.createTempDirectory("baseDir")`, whose
    random name appears in the `debug` lines of `SymbolTableBuilder` (`Indexing file: {}`).
  - `DelphiNUnitSensorTest#testExecuteWithInvalidReportPath` sets a `UUID.randomUUID()` path, which
    appears in `DelphiNUnitSensor`'s `warn` line.
  - `DelphiCoverageSensorTest#testWhenBadCoverageReportDoNotInvokeParser` sets a `UUID.randomUUID()`
    path, then `</invalidPath`; each produces an `error` with a stack trace whose exception message
    holds the path.
  - Absolute paths of the test resources (`DelphiNUnitParser`), which depend on where the module is
    built but not on the run.
- **State shared between tests:** none found; every test class builds its sensor, settings and
  context in `@BeforeEach` or field initialisers.
- **Timing-dependent logging:** the `ProgressReport` threads (section 2): the position of the
  symbol table's `to be` line relative to two `debug` lines of `SymbolTableBuilder`, and a progress
  line if one analysis ever takes longer than 10 s. No rate-limited or
  de-duplicated loggers, retries or timeouts in the module.

## 7. Pitfalls

| Pitfall | Where it shows | Handling |
|---|---|---|
| [P2](../../procedure/pitfalls.md) setting overridden by the build | `runOrder` `random` and `redirectTestOutputToFile` in the root `pom.xml`; the JaCoCo agent as `argLine` | Change the build file in the image rather than overriding on the command line, and check in the test process that the order is fixed |
| [P3](../../procedure/pitfalls.md) competing bindings | `slf4j-simple` is the only binding declared; transitive bindings not yet checked (section 5) | Replace `slf4j-simple` with the capture backend on the test classpath, so it is the only SLF4J binding; check with the dependency tree at image build |
| [P5](../../procedure/pitfalls.md) identity depends on data | `ProgressReport` builds its messages by concatenation (`count + " source " + ...`); the temporary directory and UUID paths of section 6 | Add `ext.location_id` |
| [P8](../../procedure/pitfalls.md) platform output | Mockito's inline mock maker attaches a Java agent at run time, which the JVM may warn about | Route it to `harness-logs.jsonl` as `platform` |
| [P9](../../procedure/pitfalls.md) fork strategy | One fork for the module; `runOrder` `random` changes the order of the classes in that fork on every run | Keep one JVM for the module; fix the class order, and record this difference from upstream in `SCHEMA.md` |
| [P10](../../procedure/pitfalls.md) logging outside the test | The `ProgressReport` threads log during `DelphiSensorTest#testWhenShouldExecuteOnProjectReturnsTrueThenExecutorIsCalled`, from their own threads (section 2) | Mark their records `attribution = concurrent`; report `test_thread`-only views in `DETERMINISM.md` |

Not applicable: P1 (no retries, no build cache), P11 (no external needs), P12 (no containers), P13
(a small suite whose largest source is the symbol table of two minimal units), P14 (no throttled
loggers). P4 has one backend to hook; P6 and P7 depend on the capture design, not on the sources.

## 8. Consequences

- **Build adjustments:** a JDK 17 image; build the reactor up to `sonar-delphi-plugin` with tests
  skipped, so that the project's Maven plug-ins, `delphi-frontend` and `delphi-checks` are installed;
  skip Spotless, JaCoCo and the `ci` profile; split the dependencies into runtime and test-only sets
  at image build; replace `slf4j-simple` with the capture backend on the test classpath; set a fixed
  `runOrder` and leave `redirectTestOutputToFile` out.
- **What the tests of the module log:** at the harness's `DEBUG` level, the sensors' `info` lines,
  the symbol table and NUnit lines of `delphi-frontend` and the `ProgressReport` lines; `warn` and
  `error` only in the tests that pass invalid report paths. Whether the records of `delphi-frontend`
  and `delphi-checks`, project modules outside the scope, count as `app` or as `app_library` is for
  the origin rules of Step 3.
- **Tests that cannot run reproducibly:** none. The progress threads of `DelphiSensorTest` can change
  only the position of one record within their test.
- **Gaps expected:** the position of the symbol table's `ProgressReport` `to be` line relative to
  two `debug` lines of the test thread; message text that holds random paths (section 6), whose
  templates use `{}` placeholders and so stay stable; `ProgressReport`'s concatenated messages,
  whose stable key is `ext.location_id`; a small suite, so few records per run.

## 9. Decision

Decided by Claude on the user's instruction to make the decisions of this step; the user can revise
them.

- **In scope:** `sonar-delphi-plugin`, concurrency class `indirect`. The only threads on its tested
  paths are the `ProgressReport` threads of `sonar-analyzer-commons`; they log a fixed set of lines
  within the test that starts them, and only the position of the symbol table's first line relative
  to two `debug` lines can depend on timing ([Concurrency](#2-concurrency)). No test is left out.
- The modules not read are left out as decided in [SURVEY.md](SURVEY.md#decision).
