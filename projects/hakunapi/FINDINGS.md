# hakunapi: findings from the sources

What reading the sources of the modules chosen in [SURVEY.md](SURVEY.md) shows, and which modules
are in scope ([procedure: read the sources](../../procedure/survey-and-schema.md#2b-read-the-sources)).
Written before any harness code. Paths are relative to the upstream checkout `work/hakunapi/src`;
Java paths under `src/main/java` or `src/test/java` start at the package `fi/nls/hakunapi/`.

## 1. Scope

- Upstream commit `8a24c0ee9e2649c4e4f81bd4aee40be2e0d1f3d0` ([upstream.env](upstream.env)).
- Modules read: `src/hakunapi-source-postgis`, `webapp-jakarta/hakunapi-simple-webapp-jakarta`
  and, in place of `hakunapi-source-postgis` once that was excluded, `src/hakunapi-source-gpkg`
  ([SURVEY.md](SURVEY.md#decision)).
- Read as well, because they decide what the tests of those modules reach:
  `webapp-jakarta/hakunapi-simple-webapp-test-jakarta` (the integration-test module that runs
  `hakunapi-simple-webapp-jakarta`), `webapp-jakarta/hakunapi-simple-servlet-jakarta` (its JAX-RS
  resources), `src/hakunapi-gpkg` and `src/hakunapi-proj-gt` (the GeoPackage and projection code
  that `hakunapi-source-gpkg`'s tests run) and the logging classes of `src/hakunapi-core` that the
  tested paths call.

## 2. Concurrency

[Concurrency check](../../procedure/survey-and-schema.md#concurrency-check) of each module: its
production code, its tests, the libraries on the tested paths and the build.

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `src/hakunapi-source-postgis` | `none` | No construct that starts a thread in `src/main` or `src/test`. HikariCP starts pool threads, but only when `PostGISSimpleSource.readDataSource` creates a `HikariDataSource`, which no test of the module reaches (findings below) | Keep as far as concurrency goes; see [Consequences](#8-consequences) for what its tests log |
| `webapp-jakarta/hakunapi-simple-webapp-jakarta` | `none` | No construct that starts a thread in `src/main` or `src/test`; its own tests call `HakunaContextListener` methods directly on the test thread | Keep |
| `webapp-jakarta/hakunapi-simple-webapp-test-jakarta` (tests of `hakunapi-simple-webapp-jakarta`) | `none` (was `unclear` before the first runs) | No thread-starting construct in its tests; its `JerseyTest` classes serve requests through Jersey's in-memory connector, which handles each request on the calling thread (findings below) | Keep |
| `src/hakunapi-source-gpkg` | `indirect` | No construct that starts a thread in `src/main` or `src/test`; the tested paths open a HikariCP pool and decode coordinate reference systems with GeoTools, both libraries that run threads of their own (findings below) | Keep: the module's own statements are logged on the test thread; mark records of library threads as `concurrent` ([P10](../../procedure/pitfalls.md)). At the levels the harness captures by default, neither HikariCP's nor GeoTools' threads wrote a record in the runs of [DETERMINISM.md](DETERMINISM.md) |

Findings:

| Where | File | Construct | Bearing |
|---|---|---|---|
| Production | `src/hakunapi-source-postgis/src/main/java` | No `new Thread`, `ExecutorService` / `Executors`, `ForkJoinPool`, `CompletableFuture`, `parallelStream()` / `.parallel()`, `Timer` or scheduled executor | Nothing starts threads |
| Library | `src/hakunapi-source-postgis/.../simple/postgis/PostGISSimpleSource.java` | `readDataSource` builds `new HikariDataSource(config)`; `close()` closes the pools | HikariCP's housekeeping and connection threads start only here, and they log through SLF4J. Not on a tested path: the tests call only `getDataSourcePath`, `getInlinedDBProperties` and `loadProperties` |
| Production | `webapp-jakarta/hakunapi-simple-webapp-jakarta/src/main/java` | No thread-starting construct. `HakunaContextListener.contextInitialized` calls `telemetry.start()`; with no `telemetry.mode` property `TelemetryConfigParser.parse` (`src/hakunapi-core/.../core/telemetry/TelemetryConfigParser.java`) returns `ServiceTelemetry.NOP`, whose `start()` does nothing | Nothing starts threads |
| Production (dependency) | `webapp-jakarta/hakunapi-simple-servlet-jakarta/.../operation/GetCollectionItemsOperation.java` | A Caffeine `LoadingCache` with `refreshAfterWrite`, built only when a collection has cache settings; `CacheManager` holds the caches in a `ConcurrentHashMap` | Caffeine refreshes on its own executor. No test configuration (`hakuna/hakuna.properties`, `hakuna_schema/hakuna.properties`, the inline configuration of `UnknownSridStartupTest`) sets cache settings, so the path is not tested |
| Tests | `webapp-jakarta/hakunapi-simple-webapp-jakarta/src/test/java/.../simple/webapp/jakarta/HakunaContextListenerTest.java` | `Mockito.spy`, `System.setProperty`; no latches, servers or clients | Runs on the test thread |
| Tests | `src/hakunapi-source-postgis/src/test/java` | Plain calls of static and instance helpers | Runs on the test thread |
| Tests (integration module) | `webapp-jakarta/hakunapi-simple-webapp-test-jakarta/.../features/OgcApiFeaturesPart1CoreTest.java`, `SchemaMetadataTest.java` | `extends JerseyTest`, with only the in-memory container provider on the test classpath (`jersey-test-framework-provider-inmemory`, module `pom.xml`) | Whether the in-memory connector serves each request on the calling thread is a property of the Jersey library, which is not in the checkout. Settled after the first runs, from the library itself: in `jersey-test-framework-provider-inmemory`, `InMemoryConnector.apply(ClientRequest)` calls `ApplicationHandler.handle` directly, and its asynchronous variant calls the synchronous one, so every request runs on the test thread ([Decision](#9-decision)) |
| Production | `src/hakunapi-source-gpkg/src/main/java` | No `new Thread`, `ExecutorService` / `Executors`, `ForkJoinPool`, `CompletableFuture`, `parallelStream()` / `.parallel()`, `Timer` or scheduled executor | Nothing starts threads |
| Library | `src/hakunapi-source-gpkg/.../source/gpkg/GpkgSimpleSource.java` | `getDataSource` builds one `HikariDataSource` per GeoPackage file (`readDataSource`: `maximumPoolSize` 50, `idleTimeout` 45 s, `maxLifetime` 60 s, no `minimumIdle`) and keeps it in the source instance; `GpkgSimpleSourceTest` never closes the source | HikariCP starts the pool on the calling thread, then fills it towards `minimumIdle`, which defaults to `maximumPoolSize`, on its own connection-adder thread, and runs a housekeeping thread until the JVM exits. Both log through SLF4J |
| Library | `src/hakunapi-proj-gt/.../proj/gt/GeoToolsProjectionTransformerFactory.java`, `src/hakunapi-gpkg/.../gpkg/GPKGSpatialRefSystems.java` | `CRS.decode(...)`; `HakunaConfigParser.getProjection` (`src/hakunapi-core/.../core/config/HakunaConfigParser.java`) instantiates `GeoToolsProjectionTransformerFactory` by default, and `hakunapi-proj-gt` is a test dependency of the module | Decoding reads GeoTools' EPSG database (`gt-epsg-hsql`, an embedded HSQLDB). Which threads GeoTools and HSQLDB start for it is not visible in the checkout. In the runs of [DETERMINISM.md](DETERMINISM.md), at the harness's default levels, no thread but the test thread wrote a record |
| Tests | `src/hakunapi-source-gpkg/src/test/java/.../source/gpkg/GpkgSimpleSourceTest.java`, `ResultSetValueProviderDateTest.java` | A shared `GpkgSimpleSource` built in `@BeforeClass`; an in-memory SQLite connection (`jdbc:sqlite::memory:`) opened with `DriverManager` | Runs on the test thread |
| Build | `pom.xml`, `src/pom.xml`, `webapp-jakarta/pom.xml`, the three module `pom.xml` files | No Surefire or Failsafe configuration at all; no `junit-platform.properties` | Tests run sequentially |

## 3. Build and runtime

- **Build tool:** Maven. The root `pom.xml` aggregates `src`, `src-community` and `webapp-jakarta`,
  each an aggregator POM of its own modules. No `.mvn/` directory and no Maven wrapper.
- **Runtime:** JDK 25, the newest version of the matrix `java: ['21','25']` in
  `.github/workflows/build-and-test.yml`. The CI command is
  `mvn --batch-mode --update-snapshots verify`.
- **Compilation:** `maven.compiler.release` is `${java.version}`, 21 (root `pom.xml`).
- **Packaging:** `hakunapi-simple-webapp-jakarta` is a `war` (`finalName` `features`) with
  `attachClasses` set, so its classes are also published as the `classes` artifact that
  `hakunapi-simple-webapp-test-jakarta` depends on in test scope. `hakunapi-source-postgis` and
  `hakunapi-source-gpkg` are jars.
- **Other plugins in `mvn verify`:** none beyond Maven's defaults and the war and jar plugins. The
  `release` profile (sources, javadoc, signing) and the `dependency-track` profile (CycloneDX) are
  off by default.
- **Repositories:** GeoTools comes from the OSGeo release repository
  (`https://repo.osgeo.org/repository/release/`), declared in `src/hakunapi-gpkg/pom.xml` and
  `src/hakunapi-proj-gt/pom.xml`; the image build needs it as well as Maven Central.

## 4. Tests

- **Frameworks and engines:**
  - `hakunapi-source-postgis`, `hakunapi-source-gpkg` and `hakunapi-simple-webapp-jakarta`: JUnit
    4.13.2 only
    (`junit.version` in the root `pom.xml`), so Surefire picks its JUnit 4 provider.
    `hakunapi-simple-webapp-jakarta` also uses Mockito 4.11.0 (`mockito.version`).
  - `hakunapi-simple-webapp-test-jakarta`: JUnit 4 tests run through `junit-vintage-engine` 5.12.2
    on the JUnit Platform, with the Jersey test framework (`jersey-test-framework-core` and the
    in-memory provider, Jersey 3.1.11) and `json-path-assert` 2.9.0.
- **Surefire / Failsafe:** not configured anywhere, so the Surefire version is the one bound by the
  Maven version in use, with its defaults: one fork per module (`forkCount=1`, `reuseForks=true`),
  default includes, no `argLine`, no `rerunFailingTestsCount`, no groups. Failsafe is not bound.
- **Build extensions that change test execution:** none (no `.mvn/extensions.xml`). The CI caches
  `~/.m2` (dependencies), not test results.
- **Test kinds:**
  - `hakunapi-source-postgis`: plain unit tests of helpers with no database
    (`PostGISSimpleSourceTest`, `SimpleJoinGraphTest`, `filter/SQLLikeTest`).
    `PostGISSimpleSourceTest#testAbsolutePath` is `@Ignore("Windows specific")`;
    `testReadingExternalDBProperties` reads `src/test/resources/test.properties` and sets and restores
    the system property `my.prop`.
  - `hakunapi-source-gpkg`: `GpkgSimpleSourceTest` reads a collection from the GeoPackage file
    `src/test/resources/sample_feature_table.gpkg` (configured by `sample_feature_table.properties`)
    and fetches a feature from it through the module's feature producer; `ResultSetValueProviderDateTest`
    checks date parsing against an in-memory SQLite database. No database server is needed.
  - `hakunapi-simple-webapp-jakarta`: one class, `HakunaContextListenerTest`, testing how the
    configuration path is found (`getConfigPath`) and how `HAKUNA_APPLICATION_JSON` is applied
    (`applyAppJson`). It uses a Mockito spy to stub `getEnv`, and sets system properties.
  - `hakunapi-simple-webapp-test-jakarta`: `JerseyTest` classes that start the whole service in
    memory (`OgcApiFeaturesPart1CoreTest`, `SchemaMetadataTest`), a start-up failure test with a
    `TemporaryFolder` rule (`UnknownSridStartupTest`), and a test data source
    (`fi/nls/hakunapi/source/HakunaTestSource*.java`) selected by `db.classes` in the test
    configurations.
- **Set-up and tear-down:** `GpkgSimpleSourceTest` has a `@BeforeClass setup` that builds the shared
  configuration and source; it opens no connection, so the pool is created by whichever test method
  runs first. No other `@BeforeClass` / `@AfterClass` and no `@Before` / `@After` in the modules
  read. `JerseyTest` calls `configure()` from its constructor and starts and stops its test
  container in its own `@Before setUp` and `@After tearDown`. JUnit 4 builds a new test instance for
  every test method, so `configure()`, and with it `HakunaContextListener.contextInitialized` and
  `new SimpleFeaturesApplication(...)`, run once per test method, before `setUp`.
- **Not present:** parameterised tests (`@RunWith(Parameterized)`), theories, `@FixMethodOrder`,
  assumptions. Test method order is JUnit 4's default `MethodSorters.DEFAULT`, which is fixed for
  given method names.

## 5. Logging

- **API:** SLF4J 2.0.18 (`slf4j.version`), through `private static final Logger LOG` fields in the
  production classes. No markers, MDC or fluent API in the modules read.
- **Backends on the test classpaths:**
  - `hakunapi-source-postgis`: none. Its dependencies (`hakunapi-core`, HikariCP, `postgresql`,
    JUnit) bring `slf4j-api` only, so SLF4J falls back to its no-operation provider.
  - `hakunapi-source-gpkg`: none for SLF4J either (`hakunapi-gpkg`, `sqlite-jdbc`, HikariCP,
    GeoTools, `hakunapi-proj-gt`, JUnit), and no logging configuration in `src/test/resources`.
    GeoTools logs through JUL by default.
  - `hakunapi-simple-webapp-jakarta`: Log4j 2.26.1 (`log4j-core`) through `log4j-slf4j2-impl`, both
    in compile scope, so they belong to the application, not to the tests. `log4j-1.2-api` is also
    in compile scope, with the comment "for freemarker" (module `pom.xml`).
  - `hakunapi-simple-webapp-test-jakarta`: the same Log4j 2 setup, through its dependency on the
    webapp's `classes` artifact.
  - JUL: Jersey and HK2 log through `java.util.logging`, and no JUL bridge (`log4j-jul`,
    `jul-to-slf4j`) is declared, so their output goes to the JDK's default console handler. In the
    integration module `JerseyTest` enables `TestProperties.LOG_TRAFFIC` and `DUMP_ENTITY`, which
    register Jersey's `LoggingFeature` on JUL. *Corrected after the implementation:* `JerseyTest`
    registers the feature without a level, so it logs at `LoggingFeature.DEFAULT_LOGGER_LEVEL`,
    `FINE` (seen in the bytecode of `jersey-test-framework-core` and `jersey-common` 3.1.11 in the
    image), below the `INFO` of the JDK's default JUL configuration: requests and responses are not
    logged upstream, and not by the harness, which keeps the JUL levels.
- **Logging configuration:**
  - `hakunapi-simple-webapp-jakarta/src/main/resources/log4j2.xml` is the production configuration
    and also the one its own tests use (the module has no test configuration): root level `INFO`,
    console on `SYSTEM_OUT`, `status="INFO"`. The `debug` statements of `HakunaContextListener` are
    therefore not written.
  - `hakunapi-simple-webapp-test-jakarta/src/test/resources/log4j2-test.xml`, which Log4j prefers
    over `log4j2.xml`: root `INFO` to the console, and logger `fi.nls.hakunapi.telemetry` to a second
    console appender, not additive.
- **Statements on the tested paths:**
  - `hakunapi-source-postgis`: every statement is in `SimplePostGIS` (connection and query),
    `PostGISSimpleSource` (queries and SRID detection) and `BufferedResultSet` (fetching rows), all
    of them on database paths. None is reached by the module's tests, and none by the integration
    tests, which replace the default source `PostGISSimpleSource` with `HakunaTestSource` through
    `db.classes`.
  - `hakunapi-source-gpkg`: reached by `GpkgSimpleSourceTest`: `GpkgSimpleSource.getNullability`
    logs the SQL it prepares at `info` on every `readCollection` (both test methods), and
    `GpkgSimpleFeatureProducer.getFeatures` logs the feature query at `info` (`testReadingFeatures`).
    Not reached: the query at `debug` in `GpkgSimpleFeatureProducer` (feature by id),
    `GpkgSimpleSource`'s SRID warning (the test configuration sets no `srid.storage`), and
    `BufferedResultSet`'s error. The tested path also reaches `HakunaConfigParser`'s statements,
    and HikariCP's pool start-up lines on the test thread.
  - `hakunapi-simple-webapp-jakarta`: every statement is in `HakunaContextListener`. The module's own
    tests reach those of `getConfigPathByProperty` and `getLegacyHakunaConfigPath`; those of
    `contextInitialized` and `getSources` (start-up, source classes, failures) are reached only by
    the integration tests. `contextInitialized` also reaches the statements of
    `HakunaConfigParser`, `TelemetryConfigParser` and `HakunaApplicationJson` in `hakunapi-core`.
- **Test code that logs:** the classes of `hakunapi-simple-webapp-test-jakarta` log the responses
  (`LOG.info(response)`) and the parsing of the test source (`HakunaTestSource`,
  `HakunaTestSourceSchemaParser`).

## 6. External needs and timing-dependent logging

- **External needs:** none for the tests: no network, database server, containers or browser.
  PostgreSQL is needed only by the paths no test reaches. `hakunapi-source-gpkg` needs the native
  SQLite library that `sqlite-jdbc` bundles and extracts to a temporary directory, and GeoTools'
  EPSG database, which it unpacks to a temporary directory on first use.
- **Environment:** `HakunaContextListener.getProperty` reads environment variables before system
  properties (`HAKUNA_CONFIG_PATH`, `HAKUNAPI_CONFIG_PATH`, `<CONTEXT>_HAKUNA_CONFIG_PATH`,
  `<CONTEXT>_HAKUNAPI_CONFIG_PATH`), and `applyAppJson` reads `HAKUNA_APPLICATION_JSON` from the
  environment first. `HakunaContextListenerTest` stubs only some of these calls, so any of these
  variables set in the container changes its outcome and its log lines.
- **State shared between tests:** `HakunaContextListenerTest#testApplyAppJson` and
  `#testOverrideWithAppJson` set the system property `HAKUNA_APPLICATION_JSON` and never clear it;
  `testGetConfigPathHakunapi` asserts that no configuration path is set when it starts. The
  integration tests set `hakuna.config.path` and do not restore it. The outcome and logs of a test
  can therefore depend on which tests ran before it in the same JVM.
- **Data in messages:** absolute paths of the test resources and of `TemporaryFolder` directories
  (`HakunaContextListener` `"{} = {}"`, `"{} file doesn't exist!"`), and object identities in
  `"Source: " + source.getType() + " instance " + source` (default `toString()`). In
  `hakunapi-source-gpkg` the whole message is the statement as the SQLite driver renders it
  (`ps.toString()`).
- **Timing-dependent logging:** no rate-limited or de-duplicated loggers, retries or timeouts in the
  modules read. HikariCP's connection-adder and housekeeping threads log on their own schedule,
  so their records, at whatever level they are captured, vary in number and position between runs.
  At the harness's default levels (`com.zaxxer.hikari` under the root level `INFO`) they wrote
  nothing in the runs of [DETERMINISM.md](DETERMINISM.md), and slowing the container down did not
  change that.

## 7. Pitfalls

| Pitfall | Where it shows | Handling |
|---|---|---|
| [P3](../../procedure/pitfalls.md) competing bindings | `log4j-slf4j2-impl` is the only SLF4J provider in the webapp modules; `hakunapi-source-postgis` and `hakunapi-source-gpkg` have none | Make the capture backend the only candidate in each test classpath |
| [P4](../../procedure/pitfalls.md) one hook per backend | SLF4J into Log4j 2, the Log4j 1.2 API into Log4j 2, and JUL from Jersey, HK2 and GeoTools (section 5) | Capture at Log4j 2 for SLF4J and the Log4j APIs, and add a JUL hook if the output of those libraries is wanted; record the backend in `ext.logging_backend` |
| [P5](../../procedure/pitfalls.md) identity depends on data | Templates built from values: `LOG.info("Source: class list " + ...)`, `LOG.error("Source: class not found " + ...)`, `LOG.info("Source: " + ... + " instance " + source)`, `LOG.warn(e.getMessage(), e)` in `HakunaContextListener`; `LOG.debug(ps.toString())` in `SimplePostGIS` and `PostGISSimpleSource`; `LOG.info(ps.toString())` in `GpkgSimpleSource` and `LOG.debug(ps.toString())` in `GpkgSimpleFeatureProducer`; `LOG.info("collectionIds " + ...)`, `LOG.info("collection " + ...)` in `HakunaConfigParser`; `LOG.info("Telemetry not found " + ...)`, `LOG.info("Using telemetry " + ...)` in `TelemetryConfigParser`; `LOG.warn("Invalid HAKUNA_APPLICATION_JSON " + e)` in `HakunaApplicationJson` | Add `ext.location_id` |
| [P8](../../procedure/pitfalls.md) platform output | Log4j's own status logger (`status="INFO"` in both configurations); JUL output of Jersey and HK2 | Route to `harness-logs.jsonl` as `platform`, or as library output by the origin rules |
| [P9](../../procedure/pitfalls.md) fork strategy | One JVM per module upstream; system properties leak between test classes and methods of one JVM (section 6) | Keep one JVM per module; do not merge the modules' tests into one JVM |
| [P10](../../procedure/pitfalls.md) logging outside the test | `JerseyTest` runs `contextInitialized` while JUnit builds the test instance, before `@Before` (section 4). In `hakunapi-source-gpkg`, HikariCP's connection-adder and housekeeping threads, which outlive the test that opened the pool, and any threads of GeoTools' EPSG database (section 2) | Map the instantiation to the test it belongs to in the session mapping, or document it as a known gap; mark records of library threads `attribution = concurrent` and report `test_thread`-only views |
| [P11](../../procedure/pitfalls.md) tests that cannot run in a container | `PostGISSimpleSourceTest#testAbsolutePath` (`@Ignore`, Windows paths) | Skipped by JUnit itself; listed in the known gaps |

Not applicable: P1 (no retries, no build cache), P2 (no Surefire or plugin settings to override),
P12 (no containers), P14 (no throttled loggers). P6 and P7 depend on the capture design, not on the
sources. P13 is a question of measured volume, not of the sources.

## 8. Consequences

- **Build adjustments:** a JDK 25 image; build the modules with tests skipped, including the
  webapp's `classes` artifact; split the dependencies into runtime and test-only sets at image
  build; keep Log4j 2 as the application backend with the capture appender added; leave the
  `HAKUNA*` environment variables unset in the container; resolve GeoTools from the OSGeo
  repository at image build, and give the test JVM a writable temporary directory for the SQLite
  native library and the EPSG database. Check at the first build that Mockito
  4.11.0, and the Byte Buddy version it brings, can create the spy in `HakunaContextListenerTest`
  on JDK 25.
- **What the tests of the modules in scope log:**
  - The tests of `hakunapi-source-postgis` reach none of its log statements, so as it stands the
    module yields no application records. Its statements are reachable only with a PostgreSQL /
    PostGIS database, through `HakunaContextListener` with the default source.
  - The tests of `hakunapi-source-gpkg` reach its two `info` query statements, against the
    GeoPackage file in its test resources.
  - The tests of `hakunapi-simple-webapp-jakarta` reach only its configuration-path statements. Its
    start-up statements are reached only by the tests of `hakunapi-simple-webapp-test-jakarta`.
- **Tests that cannot run reproducibly:** `PostGISSimpleSourceTest#testAbsolutePath` (always
  ignored). Tests of `HakunaContextListenerTest` depend on the environment variables and on the
  system properties left by earlier tests (section 6); with the environment fixed and JUnit 4's
  fixed method order they run the same way each time.
- **Gaps expected:** `statement_id` depends on data for the statements of P5; Jersey, HK2 and
  GeoTools output on JUL is not captured unless a JUL hook is added; the start-up records of the
  integration tests fall before `@Before` of each test; HikariCP's pool start-up records belong to
  whichever `GpkgSimpleSourceTest` method runs first, and its background-thread records cannot be
  attributed to a test.

## 9. Decision

- **In scope:** `webapp-jakarta/hakunapi-simple-webapp-jakarta`, concurrency class `none`. Its
  tests are its own and those of `webapp-jakarta/hakunapi-simple-webapp-test-jakarta`, because only
  the latter reach its start-up logging. The concurrency class of those integration tests was
  `unclear` when the sources were read; it is `none`, because Jersey's in-memory connector serves
  each request on the test thread (settled after the first runs, [Concurrency](#2-concurrency)).
- **In scope:** `src/hakunapi-source-gpkg`, concurrency class `indirect`, kept because its own
  statements are logged on the test thread; the records of HikariCP's and GeoTools' threads are
  marked as concurrent ([Pitfalls](#7-pitfalls)). It replaces `hakunapi-source-postgis`.
- **Excluded:** `src/hakunapi-source-postgis`. Its concurrency class is `none`, but its tests reach
  none of its log statements ([Logging](#5-logging)), so they produce no application records.
- The modules not read are left out as decided in [SURVEY.md](SURVEY.md#decision).
