# super-fields: findings from the sources

What reading the sources of the modules chosen in [SURVEY.md](SURVEY.md) shows, and which modules
are in scope ([procedure: read the sources](../../procedure/survey-and-schema.md#2b-read-the-sources)).
Written before any harness code. Paths are relative to the upstream checkout `work/super-fields/src`;
Java paths under `src/main/java` or `src/test/java` start at the package `org/vaadin/miki/`.

## 1. Scope

- Upstream commit `56f5b80660b18da58d2c6548c458a56e7216945d` ([upstream.env](upstream.env)).
- Module read: `superfields` ([SURVEY.md](SURVEY.md#decision)).
- Read as well, because every test class but `DatePatternTest` runs it: `MockVaadin` and the mock
  servlet environment of Karibu-Testing (`karibu-testing-v10`, version in `superfields/pom.xml`),
  read in the library's own repository at that version tag, because it is not in the checkout.

## 2. Concurrency

[Concurrency check](../../procedure/survey-and-schema.md#concurrency-check) of the module: its
production code, its tests, the libraries on the tested paths and the build.

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `superfields` | `none` | No construct that starts a thread in the module's `src/main` or `src/test`; Karibu-Testing runs Vaadin on the test thread (findings below) | Keep |

Findings:

| Where | File | Construct | Bearing |
|---|---|---|---|
| Production | `superfields/src/main/java` | No `new Thread`, `ExecutorService` / `Executors`, `ForkJoinPool`, `CompletableFuture`, `parallelStream()` / `.parallel()`, `Timer`, scheduled executor, `@Async`, `@Push` or `UI.access`. The components are server-side Vaadin components; the methods that browser code calls (`@ClientCallable`) run on the request thread | The module's own work runs on the calling thread |
| Tests | `superfields/src/test/java` | No thread, executor, latch, barrier, `Awaitility` or `sleep` | Run on the test thread |
| Library | Karibu-Testing `MockVaadin.kt`, `mock/MockVaadinHelper.kt` | `MockVaadin.setup()` creates the servlet, service, session and UI in memory and keeps them in `ThreadLocal`s; it calls `servlet.init` directly, so Vaadin's servlet container initialisers (and with them the development-mode front-end server) do not run. Tasks queued with `ui.access()` run on the test thread when the session is unlocked | Vaadin runs within the test thread; no server, browser or background worker |
| Build | `superfields/pom.xml`, root `pom.xml` | No Surefire configuration at all, so no `parallel`, `threadCount` or `forkCount`; JUnit 4 has no parallel execution of its own | Tests run sequentially in one fork |

## 3. Build and runtime

- **Build tool:** Maven, without a wrapper. The root `pom.xml` is an aggregator of `superfields` and
  `demo-v14` only; `superfields/pom.xml` has no parent and builds on its own.
- **Runtime:** JDK 11, the only version in the CI (`.github/workflows/maven.yml` and
  `.github/workflows/codequality.yml`, `java-version: 11`). The build command is
  `mvn -B package --file pom.xml` on the whole reactor; the code-quality workflow builds
  `superfields` alone (`mvn verify sonar:sonar -Psonar --file superfields/pom.xml`).
- **Compilation:** source and target 11 (`maven.compiler.source` / `target`).
- **Module dependencies:** none between project modules on the tested path; `demo-v14` depends on
  `superfields`, not the reverse. Building `demo-v14` needs the Vaadin front-end build (`frontend/`,
  `package.json`, `webpack.config.js`), which the tests of `superfields` do not need.
- **Plugins bound in the build:** only `maven-jar-plugin` (manifest entries); the profiles `sonar`
  and `directory` add the scanner and the packaging for Vaadin Directory and are off by default.
  Every other plugin, Surefire included, comes from Maven's default bindings, so its version is the
  one the Maven version in use binds.
- **Repositories:** Maven Central, `vaadin-prereleases` and `Vaadin Directory`
  (`maven.vaadin.com`), declared in `superfields/pom.xml`.

## 4. Tests

- **Frameworks and engines:** JUnit 4 (`junit` 4.13.2), run by Surefire's JUnit 4 provider; no
  JUnit Platform, no other engines. Karibu-Testing (`karibu-testing-v10`) mocks the Vaadin
  environment. No Mockito.
- **Surefire:** not configured (section 3): one fork, `reuseForks` default, `runOrder` default
  (`filesystem`), no includes, excludes, groups or `rerunFailingTestsCount`, no `argLine`.
- **Build extensions that change test execution:** none; there is no `.mvn/` directory.
- **Test kinds:** unit tests of components only, against the Karibu mock: number fields
  (`numbers/`), text fields with text selection (`text/`), collection fields, grid select, item grid,
  tabs, multi-click button, unload observer with a test route (`unload/SampleView.java`), date picker
  patterns and I18n (`dates/`), and `ReflectToolsTest`. `shared/dates/DatePatternTest` is a plain
  unit test without the mock.
- **Inherited tests:** the tests of `numbers/BaseTestsForIntegerNumbers.java`,
  `numbers/BaseTestsForFloatingPointNumbers.java` and `text/AbstractTestForTextSelection.java` are
  declared in base classes and run once in each concrete subclass (`SuperIntegerFieldTest`,
  `SuperLongFieldTest`, `SuperDoubleFieldTest`, `SuperBigDecimalFieldTest`; `SuperTextFieldTest`,
  `SuperTextAreaTest`). `test_methods` in `SURVEY.md` counts each declaration once.
- **Set-up and tear-down:** `@Before` with `MockVaadin.setup()` and `@After` with
  `MockVaadin.tearDown()` in every Karibu test class, except `collections/StringListCollectionFieldTest`
  and `collections/StringSetCollectionFieldTest`, which have `@Before` only. No `@BeforeClass` /
  `@AfterClass`, rules or runners.
- **Parameterised tests:** none; no `@RunWith(Parameterized)`, `@Ignore` or `@Category`. The number
  tests loop over sets of inputs inside one test method.
- **Method order:** no `@FixMethodOrder`, so JUnit 4's default order, which is fixed for a given
  class.

## 5. Logging

- **API:** SLF4J, through `private static final Logger LOGGER` fields, except `ContentAware`, which
  calls `LoggerFactory.getLogger(this.getClass())` in the method. No markers or MDC. Every statement
  uses `{}` placeholders.
- **Backend on the test classpath:** `slf4j-simple` (test scope, version from the Vaadin BOM),
  which writes to `System.err`. Vaadin Flow and Karibu-Testing log through SLF4J as well. Whether
  `vaadin-core` or `karibu-testing-v10` bring another binding transitively is to check with the
  dependency tree at image build.
- **Logging configuration:** none: no `simplelogger.properties`, `logback-test.xml` or
  `log4j2-test.xml`, so upstream writes `info` and above. The harness's own level (`LOG_LEVEL`,
  `DEBUG` by default in the [harness interface](../../log-record-standard/docs/harness-interface.md))
  also reaches the `debug` statements below, and the `debug` output of Vaadin Flow.
- **Statements on the tested paths:**
  - `superfields/numbers/AbstractSuperNumberField.java`: five `debug` statements (pattern updated,
    negative value turned positive, value selected, value formatted, raw value received), reached by
    the number field tests.
  - `shared/dates/DatePattern.java`: three `warn` statements when a separator is removed or a
    zero prefix is turned off without a separator, reached by `DatePatternTest`.
  - `shared/dates/DatePatterns.java`: the constants `YYYYMMDD` and `DDMMYY` call
    `withSeparator(DatePattern.NO_SEPARATOR)` in the static initialiser, so loading the class logs
    the first `warn` of `DatePattern` twice. Only `DatePatternDelegateTest` uses `DatePatterns`, in
    its `@Before`, so these two records fall into that set-up, once per JVM.
  - `superfields/dates/SuperDatePickerI18n.java`: `info` with the set of keys the resource bundle
    overrides, or `warn` when no bundle matches the locale's language. Reached by
    `SuperDatePickerI18nTest` (locale `pl_PL`) and `DatePatternDelegateTest`, which first builds a
    `SuperDatePicker` with `Locale.getDefault()` and then sets `pl_PL` (section 6).
- **Statements not reached by any test:** `shared/text/TextSelectionDelegate.java` (`warn` after
  failed re-initialisations, called only from the browser), `superfields/lazyload/ComponentObserver.java`
  and `superfields/contentaware/ContentAware.java` (both in `@ClientCallable` methods, without tests).
- **Test code that logs:** none.

## 6. External needs and timing-dependent logging

- **External needs:** none at test time: no network, database, containers or browser. The build
  needs the Maven and Vaadin repositories of section 3.
- **Locale:** the tests set `pl_PL` explicitly and assert Polish number and date formats (with
  no-break spaces as grouping separators), so their outcome depends on the JDK's locale data; the CI
  runs them on JDK 11. `DatePatternDelegateTest` also uses the JVM's default locale
  (`SuperDatePicker()` → `Locale.getDefault()`): whether `SuperDatePickerI18n` logs `info` or
  `warn`, and with which keys, depends on the locale of the container. Bundles exist for the root
  locale and for `de`, `en`, `fi`, `it` and `pl` (`superfields/src/main/resources`).
- **Data in messages:** only test data and constants (numbers, patterns, locales, the bundle's key
  set); no temporary paths, random values or clock readings. The key set is a `HashSet` of strings,
  whose iteration order is fixed for a given JDK.
- **Iteration order of test data** (added after the determinism study, which found it; the source
  reading had missed it): `BaseTestsForFloatingPointNumbers` iterates two `HashMap`s keyed by
  `Integer[]`, so the order of what `SuperDoubleFieldTest`'s limited-input tests log follows the
  JVM's identity hashes ([DETERMINISM.md §4.1](DETERMINISM.md#41-test-data-in-a-hashmap-keyed-by-arrays-order-latent)).
- **State shared between tests:** Vaadin's mock is kept in thread-locals; the two collection test
  classes do not tear it down, so it stays until the next `MockVaadin.setup()` replaces it. The
  static initialisation of `DatePatterns` (section 5) happens once per JVM.
- **Timing-dependent logging:** none: no rate-limited or de-duplicated loggers, retries or timeouts.

## 7. Pitfalls

| Pitfall | Where it shows | Handling |
|---|---|---|
| [P2](../../procedure/pitfalls.md) setting overridden by the build | No Surefire configuration: its version and defaults (`runOrder` `filesystem`) come from the Maven version in use | Pin the Maven version in the image and set Surefire's version and a fixed `runOrder` in the build file in the image; check in the test process that the order is fixed |
| [P3](../../procedure/pitfalls.md) competing bindings | `slf4j-simple` is the only binding declared; transitive bindings not yet checked (section 5) | Replace `slf4j-simple` with the capture backend on the test classpath, so it is the only SLF4J binding; check with the dependency tree at image build |
| [P8](../../procedure/pitfalls.md) platform output | Vaadin and Karibu use reflection on JDK 11, which may produce JVM warnings | Route any such output to `harness-logs.jsonl` as `platform` |
| [P9](../../procedure/pitfalls.md) fork strategy | One fork for the module; the class order depends on the file system | Keep one JVM for the module; fix the class order, and record this difference from upstream in `SCHEMA.md` |
| [P10](../../procedure/pitfalls.md) logging outside the test that caused it | The static initialiser of `DatePatterns` logs once per JVM, in the set-up of `DatePatternDelegateTest` (section 5) | It stays in that test's `before_each`, since no other test loads the class; document it as a known gap for selections that change this |
| [P13](../../procedure/pitfalls.md) volume from a few sources | At `DEBUG`, Vaadin Flow's own logging during `MockVaadin.setup()` in every Karibu test may outweigh the few statements of the module | Measure per class in Step 7; the records are `app_library`, separable from `app` |

Not applicable: P1 (no retries, no build cache), P5 (every statement uses placeholders and the
arguments are test data, so templates do not change between runs), P11 (no external needs), P12 (no
containers), P14 (no throttled loggers). P4 has one backend to hook; P6 and P7 depend on the capture
design, not on the sources.

## 8. Consequences

- **Build adjustments:** a JDK 11 image; build `superfields` alone (`--file superfields/pom.xml`),
  not the reactor, so that the front-end build of `demo-v14` is not needed; network for the Maven and
  Vaadin repositories at image build only; split the dependencies into runtime and test-only sets at
  image build (`vaadin-core` is `provided`, so it is on the test classpath but must count as a
  runtime library); replace `slf4j-simple` with the capture backend; pin Surefire and set a fixed
  `runOrder`; fix the JVM's default locale.
- **What the tests of the module log:** few `app` records: the `debug` lines of the number fields,
  the `warn` lines of `DatePattern`, and the I18n `info` or `warn`. Most records are expected from
  Vaadin Flow and Karibu-Testing (`app_library`) at `DEBUG`.
- **Tests that cannot run reproducibly:** none.
- **Gaps expected:** the `DatePatterns` records belong to the first test that loads the class
  (section 5); the default-locale I18n record depends on the image's locale setting; a small module
  with few log statements, so few `app` records per run.

## 9. Decision

Decided by Claude on the user's instruction to make the decisions of this step; the user can revise
them.

- **In scope:** `superfields`, concurrency class `none`. No test is left out.
- The modules not read are left out as decided in [SURVEY.md](SURVEY.md#decision).
