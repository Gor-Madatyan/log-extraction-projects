# swagger-core: findings from the sources

What reading the sources of the modules chosen in [SURVEY.md](SURVEY.md) shows, and which modules
are in scope ([procedure: read the sources](../../procedure/survey-and-schema.md#2b-read-the-sources)).
Written before any harness code. Paths are relative to the upstream checkout `work/swagger-core/src`;
Java paths under `src/main/java` or `src/test/java` start at the package `io/swagger/v3/`.

## 1. Scope

- Upstream commit `fe918cc9a1294c52116c1158acf2f6540657c812` ([upstream.env](upstream.env)).
- Modules read: `modules/swagger-core`, `modules/swagger-integration` and `modules/swagger-jaxrs2`
  ([SURVEY.md](SURVEY.md#decision)).
- Read as well, because they decide what the tests of those modules do: `Schema.java` in
  `modules/swagger-models` (the names of the system properties and environment variables the
  production code reads), and `modules/swagger-jaxrs2/src/test/webapp/WEB-INF/web.xml` (the web
  application of the integration tests).

## 2. Concurrency

[Concurrency check](../../procedure/survey-and-schema.md#concurrency-check) of each module: its
production code, its tests, the libraries on the tested paths and the build.

| Module | Class | Evidence | Recommendation |
|---|---|---|---|
| `modules/swagger-core` | `tests` | No construct that starts a thread in `src/main`. One test method, `SpecFilterTest#cloneEverythingConcurrent`, runs the module's `SpecFilter` on ten threads it starts and does not wait for (findings below) | Keep the module; leave that test method out |
| `modules/swagger-integration` | `none` | No construct that starts a thread in `src/main` or `src/test` | Keep as far as concurrency goes; see [Logging](#5-logging) for what its test logs |
| `modules/swagger-jaxrs2` | `tests` | No construct that starts a thread in `src/main`. `OpenApiResourceIT` sends HTTP requests to a Jetty server that runs the module's servlets on Jetty's own threads, in another process; `CDIAutodiscoveryTest` boots an embedded Weld container through Arquillian (findings below) | Keep the module; leave `OpenApiResourceIT` out; keep `CDIAutodiscoveryTest` and confirm at the first run which threads Weld logs on |

Findings:

| Where | File | Construct | Bearing |
|---|---|---|---|
| Production | `modules/swagger-core/src/main/java` | No `new Thread`, `ExecutorService` / `Executors`, `ForkJoinPool`, `CompletableFuture`, `parallelStream()` / `.parallel()`, `Timer` or scheduled executor | Nothing starts threads. Hints only: `synchronized (ModelConverters.class)` in `core/converter/ModelConverters.java`, `ConcurrentHashMap` in `core/util/PrimitiveType.java` and `core/jackson/AbstractModelConverter.java`, a `ThreadLocal` in `core/util/PrettyPrintHelper.java` |
| Tests | `modules/swagger-core/.../core/filter/SpecFilterTest.java` | `cloneEverythingConcurrent` starts ten `new Thread(tg, "SpecFilterTest")` that each call `new SpecFilter().filter(...)`, then a `FailureHandler` thread that joins them and asserts; the test method returns at once | The threads run production code after the test method has ended, so whatever they log falls into the tests that run next, and their assertions never reach TestNG |
| Production | `modules/swagger-integration/src/main/java` | No thread-starting construct. Hints only: `ConcurrentHashMap` in `oas/integration/GenericOpenApiContext.java` and `OpenApiContextLocator.java`, a `synchronized getInstance` in `OpenApiContextLocator` | Nothing starts threads |
| Tests | `modules/swagger-integration/.../oas/integration/IntegrationTest.java` | One test that builds a `GenericOpenApiContext` and reads it | Runs on the test thread |
| Production | `modules/swagger-jaxrs2/src/main/java` | No thread-starting construct. `jaxrs2/integration/OpenApiServlet.java` and the JAX-RS resources in `jaxrs2/integration/resources/` run on whatever thread their container serves a request on | Nothing starts threads; the servlet and resources are concurrent only when a server runs them |
| Tests | `modules/swagger-jaxrs2/.../jaxrs2/it/OpenApiResourceIT.java` | REST Assured requests to `localhost:${jetty.port}`; the `jetty-maven-plugin` starts Jetty in the Maven process in `pre-integration-test` with the web application `src/test/webapp/WEB-INF/web.xml` (Jersey's `ServletContainer` and `OpenApiServlet`), and Failsafe runs the test in a fork (module `pom.xml`) | The production code under test runs on Jetty's request threads in the Maven process, not in the test process, so its logs cannot be captured with the test that caused them |
| Tests / library | `modules/swagger-jaxrs2/.../jaxrs2/cdi2/CDIAutodiscoveryTest.java` | `extends Arquillian` with `arquillian-weld-embedded` and `weld-core-impl` 3.1.9 (module `pom.xml`); the test only checks which classes the test extension `DiscoveryTestExtension` saw | Whether Weld deploys on the test thread or on worker threads of its own is a property of the library, not visible in the checkout. The deployment reaches no log statement of the module; to confirm at the first run |
| Build | root `pom.xml`, the three module `pom.xml` files | No `parallel`, `threadCount` or `parallel=` setting for Surefire or TestNG; no `testng.xml`; `singleThreaded = true` on the two methods of `jaxrs2/BinaryParameterResourceTest.java`, which changes nothing without parallel execution | Tests run sequentially |

## 3. Build and runtime

- **Build tool:** Maven, through the wrapper (`mvnw`, Maven 3.9.5 in
  `.mvn/wrapper/maven-wrapper.properties`). The root `pom.xml` lists the modules; the profile
  `java-17-modules`, active on JDK 17 and later, adds `modules/swagger-java17-support`.
  `modules/swagger-gradle-plugin` has its own Gradle build, outside the reactor.
- **Runtime:** JDK 17, the newest version of the matrix `java: [ 11, 17 ]` in
  `.github/workflows/maven.yml` and `maven-pulls.yml`. The CI command is
  `./mvnw --no-transfer-progress -B install --file pom.xml`, followed by the Gradle build of
  `swagger-gradle-plugin`.
- **Compilation:** `maven.compiler.release` is 8 (root `pom.xml`).
- **Module dependencies:** `swagger-integration` depends on `swagger-core` and `swagger-models`;
  `swagger-jaxrs2` depends on `swagger-integration`, so the production code of `swagger-core` and
  `swagger-integration` also runs in the tests of `swagger-jaxrs2`. `swagger-core` also builds a
  `test-jar`.
- **Plugins bound in the build:** the enforcer (`DependencyConvergence`, at `validate`), `bnd-maven-plugin`
  (OSGi manifests), `maven-dependency-plugin` `copy-dependencies` at `package`, and the source and
  javadoc jars at `verify`. JaCoCo is only in `pluginManagement`, not bound. In `swagger-jaxrs2`,
  `build-helper-maven-plugin` reserves two ports and `jetty-maven-plugin` starts and stops Jetty
  around `integration-test`.
- **Repositories:** Maven Central only.

## 4. Tests

- **Frameworks and engines:** TestNG 7.10.2 (`testng-version`) in all three modules, run by
  Surefire's TestNG provider; no JUnit. `swagger-jaxrs2` also uses Mockito 2.28.2, REST Assured 4.5.1
  (only in `OpenApiResourceIT`) and Arquillian TestNG with embedded Weld (only in
  `CDIAutodiscoveryTest`).
- **Surefire / Failsafe:**
  - `swagger-core` and `swagger-integration`: Surefire is not configured, so they get the version
    Maven 3.9.5 binds by default, with its defaults: one fork per module (`forkCount=1`,
    `reuseForks=true`), default includes, no `argLine`, no `rerunFailingTestsCount`, no groups.
  - `swagger-jaxrs2`: Surefire `${surefire-version}` (3.5.0) with `forkCount` 0, so its tests run
    inside the Maven process itself, and `argLine`
    `-Xdebug -Xrunjdwp:transport=dt_socket,server=y,suspend=n,address=5005 --add-opens java.base/java.lang=ALL-UNNAMED`,
    which Surefire does not apply without a fork. Failsafe 2.22.2 (`failsafe-plugin-version`) runs
    `*IT` classes in a fork with `--add-opens java.base/java.lang=ALL-UNNAMED` and the system property
    `jetty.port`.
- **Build extensions that change test execution:** none. `.mvn/` holds only the wrapper; the root
  `pom.xml` declares only wagon extensions (deployment transports). The CI caches `~/.m2`
  (dependencies), not test results.
- **Test kinds:**
  - `swagger-core`: unit tests that resolve Java classes into OpenAPI schemas (`core/resolving`,
    `core/converting`), serialise and deserialise models (`core/serialization`,
    `core/deserialization`), filter specifications (`core/filter`) and test the utilities
    (`core/util`). They compare against JSON and YAML files in `src/test/resources`. Most classes
    under `src/test/java` are fixtures (models the tests resolve), not tests.
  - `swagger-integration`: one class, `IntegrationTest`, that builds and reads a context.
  - `swagger-jaxrs2`: unit tests that read annotated JAX-RS resource classes with `Reader`
    (`ReaderTest`, `PetResourceTest`, the `annotations/` packages) and compare the result with YAML
    files; scanner tests of `GenericOpenApiContext` with `JaxrsApplicationAndAnnotationScanner` and
    friends (`integration/`); `ServletUtilsTest` with Mockito mocks; the CDI test
    `CDIAutodiscoveryTest`; and the HTTP integration test `OpenApiResourceIT` (Failsafe, Jetty).
- **Set-up and tear-down:** `@BeforeMethod` / `@AfterMethod` in a few classes of both modules.
  `@BeforeTest` / `@AfterTest` in `swagger-core` (`core/resolving/Ticket2189Test`, `Ticket3030Test`,
  `Ticket3063Test`, `Ticket3853Test`, `Ticket3197Test`, `InheritedBeanTest`,
  `JsonSubTypesAndSchemaOneOfTest`, `core/converting/EnumPropertyTest`) and in `swagger-jaxrs2`
  (`BinaryParameterResourceTest`). Surefire runs all classes of a module as one TestNG `<test>`, so
  these hooks run once before the first class and once after the last, not around their own class.
  The `@AfterTest` hooks reset static flags of `ModelResolver` (for example
  `composedModelPropertiesAsSibling`), which therefore stay set for every class that runs after the
  one that set them.
- **Parameterised tests:** four `@DataProvider` methods in `swagger-core`
  (`core/util/AnnotationsUtilsTest`, `core/resolving/AnnotationsUtilsHeadersTest`,
  `AnnotationsUtilsExtensionsTest`), whose rows the counts in `SURVEY.md` do not expand. No
  `@Factory`, `invocationCount`, `threadPoolSize`, `retryAnalyzer`, `dependsOn*` or `priority` in
  the modules read.
- **Disabled tests:** `core/converting/ModelConverterTest#directPropertiesRecognized` carries
  TestNG's `@Ignore`. `OpenApiResourceIT` throws `SkipException("Jetty not configured")` when the
  Jetty port is not set.

## 5. Logging

- **API:** SLF4J (`slf4j-version` 2.0.9), through `private static final Logger LOGGER` fields.
  No markers, MDC or fluent API in the modules read.
- **Backends on the test classpaths:**
  - `swagger-core` and `swagger-jaxrs2`: Logback 1.5.22 (`logback-classic` and `logback-core`) in
    `provided` scope, so it is on the test classpath but not a runtime dependency of the published
    jars. Because `provided` is not transitive, `swagger-jaxrs2` declares it again itself.
  - `swagger-integration`: none. It inherits `slf4j-api` from `swagger-core`, but not Logback, so
    SLF4J falls back to its no-operation provider.
  - Weld and Arquillian in `swagger-jaxrs2` log through JBoss Logging, which picks a backend at run
    time; with Logback and SLF4J present it normally uses them. Whether any other SLF4J provider
    comes in transitively (REST Assured, Groovy, Weld) is to check with the dependency tree at image
    build.
- **Logging configuration:**
  - `swagger-core/src/test/resources/logback-test.xml`: root and `io.swagger` at `error`, console.
  - `swagger-jaxrs2/src/test/resources/logback-test.xml`: root at `INFO`, console with a
    `ThresholdFilter` at `ERROR`.
  - Upstream therefore writes only errors; the harness's own level (`LOG_LEVEL`, `DEBUG` by
    default in the [harness interface](../../log-record-standard/docs/harness-interface.md))
    reaches the `debug` and `trace` statements listed below.
- **Statements on the tested paths:**
  - `swagger-core`: most statements are `error` or `warn` on exception paths (cloning, JSON and
    YAML conversion, reflection failures). On normal paths: `ModelConverters` (`debug` per
    `readAll`, `warn` in `addClassToSkip`), `ModelConverterContextImpl` (`debug` per resolved type,
    `trace` per model defined and per converter tried), `ModelResolver` (`debug` when a data type is
    overridden, `trace`), and `PrettyPrintHelper.emit`, which `Json`, `Yaml`, `Json31` and `Yaml31`
    call from `prettyPrint` to log the whole pretty-printed document at `debug`. Logging through
    `PrettyPrintHelper` is a project-specific wrapper: `tools/count-size.py` counts its two logger
    calls, not the twelve call sites in `Json*` and `Yaml*`.
    `ModelConverters.init` logs one `debug` line per `ModelConverter` service it loads; none of the
    modules read registers one.
  - `swagger-integration`: all seven statements are `error` or `warn` in `catch` blocks of
    `GenericOpenApiContext`, `GenericOpenApiScanner`, `ContextUtils` and
    `StringOpenApiConfigurationLoader`. `IntegrationTest` takes none of those paths, and with no
    backend nothing would be written anyway. The same code runs in the tests of `swagger-jaxrs2`,
    where it logs only if configuration or class loading fails.
  - `swagger-jaxrs2`: on normal paths, `Reader` logs `debug` per parameter read (`getParameters for
    {}`, `trying extension {}`), `OpenAPIExtensions` `debug` per extension loaded, and
    `JaxrsAnnotationScanner` `trace` with the size of the scan; the rest are `error` or `warn` on
    exception paths. `OpenApiServlet` and the `BaseOpenApiResource` statements are reached only by
    `OpenApiResourceIT`.
- **Test code that logs:** `SwaggerTestBase.prettyPrint` (`debug`), separators in
  `OpenAPI3_1SerializationTest` (`debug`), and `error` statements in the matchers and comparison
  helpers of both modules, on failures only.

## 6. External needs and timing-dependent logging

- **External needs:** none for the unit tests: no network, database, containers or browser; the URLs
  in the tests are data. `OpenApiResourceIT` needs the Jetty server that the Maven build starts on a
  reserved local port.
- **Environment:** the production code reads environment variables named
  `apply-schema-resolution`, `binary-string-conversion`, `explicit-object-schema` and
  `use-arbitrary-schema` (constants in `swagger-models/.../oas/models/media/Schema.java`; read in
  `core/converter/ModelConverters.java`, `core/jackson/ModelResolver.java`,
  `core/util/PrimitiveType.java`, `core/util/ModelDeserializer.java`). Setting any of them in the
  container changes what the tests resolve and log.
- **State shared between tests:** `ModelConverters` keeps singletons that tests reset
  (`ModelConverters.reset()`), `ModelResolver` has static flags that tests set and clear only in
  `@AfterTest` (section 4), and `PrimitiveType` keeps static sets of custom and excluded classes.
  Tests set and clear the system properties `apply-schema-resolution` (`Ticket4771Test`) and
  `binary-string-conversion` (`BinaryParameterResourceTest`). What a test resolves, and logs, can
  therefore depend on the classes that ran before it in the same JVM; TestNG's order is fixed for a
  given set of classes and methods.
- **Data in messages:** whole pretty-printed JSON and YAML documents (`PrettyPrintHelper.emit`),
  `toString()` of types and models (`"resolve %s"`, `"defineModel %s %s"`), and exception messages
  concatenated into templates. `SpecFilterTest` names its thread group with `System.currentTimeMillis()`.
- **Timing-dependent logging:** no rate-limited or de-duplicated loggers, retries or timeouts in the
  modules read. `GenericOpenApiContext` caches the read specification with a TTL (`cacheTTL`); the
  tests do not set one, so the cache never goes stale within a test.

## 7. Pitfalls

| Pitfall | Where it shows | Handling |
|---|---|---|
| [P2](../../procedure/pitfalls.md) setting overridden by the build | `swagger-jaxrs2` fixes `forkCount` 0 and an `argLine` with a JDWP agent on port 5005 in its `pom.xml` | Change the build file in the image rather than overriding on the command line, and check the setting in the test process |
| [P3](../../procedure/pitfalls.md) competing bindings | Logback is the only SLF4J provider declared; JBoss Logging chooses its backend at run time; transitive providers not yet checked (section 5) | Make the capture backend the only SLF4J provider on each test classpath; check with the dependency tree at image build |
| [P4](../../procedure/pitfalls.md) one hook per backend | SLF4J into Logback in both modules; JBoss Logging from Weld in `CDIAutodiscoveryTest` | Capture at Logback; confirm at the first run that JBoss Logging goes through SLF4J, or add a hook; record `ext.logging_backend` |
| [P5](../../procedure/pitfalls.md) identity depends on data | `String.format("defineModel %s %s", ...)` and `String.format("resolve %s", ...)` in `ModelConverterContextImpl`; `logger.debug(message)` in `PrettyPrintHelper.emit`, where the message is the whole document; `String.format("Failed to resolve '%s' into class", ...)` in `ReflectionUtils`; `"failed on " + ...` in `ParameterProcessor`; `"Unable to load validator processor class: " + ...` in `ModelResolver`; `"... listener [" + ... + "]"` in `jaxrs2/Reader`; `"...: " + e.getMessage()` in `GenericOpenApiContext`, `GenericOpenApiScanner`, `ContextUtils`, `StringOpenApiConfigurationLoader`, `ServletOpenApiConfigurationLoader` and `JaxrsAnnotationScanner` | Add `ext.location_id` |
| [P8](../../procedure/pitfalls.md) platform output | The JDWP agent of the `argLine` prints its listening line to stdout if the test process is forked with it; Logback's own status messages | Leave the JDWP agent out; route remaining platform output to `harness-logs.jsonl` as `platform` |
| [P9](../../procedure/pitfalls.md) fork strategy | One fork per module for `swagger-core`; `swagger-jaxrs2` runs in the Maven process (`forkCount` 0); static state is shared between the classes of one JVM (section 6) | Keep one JVM per module and all classes of a module in it; running `swagger-jaxrs2` in a forked JVM rather than in Maven's own is a difference from upstream to record in `SCHEMA.md` |
| [P10](../../procedure/pitfalls.md) logging outside the test | `SpecFilterTest#cloneEverythingConcurrent`'s threads outlive the test (section 2); `@BeforeTest` / `@AfterTest` hooks run before the first class and after the last (section 4) | Leave the concurrent test method out; map the suite-level hooks to process scope in the session mapping, or document them as a known gap |
| [P11](../../procedure/pitfalls.md) tests that cannot run in a container | `OpenApiResourceIT` needs the Jetty server the Maven build starts, and its server-side logs are in that process | Leave it out; list it in the known gaps |
| [P13](../../procedure/pitfalls.md) volume from a few sources | At `debug`, `PrettyPrintHelper.emit` logs every pretty-printed document, and `ModelConverterContextImpl` one line per type resolved | Measure per class at the cost gate; a less verbose level is the smaller option |

Not applicable: P1 (no retries, no build cache), P12 (no containers), P14 (no throttled loggers).
P6 and P7 depend on the capture design, not on the sources.

## 8. Consequences

- **Build adjustments:** a JDK 17 image; build the reactor with tests skipped, without the enforcer,
  javadoc and source jars where they get in the way, so that the module jars and the `swagger-core`
  test jar are installed; split the dependencies into runtime and test-only sets at image build;
  keep Logback as the backend with the capture appender added; in `swagger-jaxrs2`, run the tests in
  a forked JVM, without the JDWP agent and with `--add-opens java.base/java.lang=ALL-UNNAMED`, and
  do not run the Failsafe and Jetty executions; leave the four environment variables of section 6
  unset in the container.
- **What the tests of the modules in scope log:** at the harness's `DEBUG` level, the type resolution
  of `swagger-core` (`ModelConverterContextImpl`, `ModelConverters`, `ModelResolver`), the
  pretty-printed documents, and `Reader`'s parameter lines in `swagger-jaxrs2`; errors and warnings
  only where a test drives an exception path. Upstream's own configurations write only errors.
- **Tests that cannot run reproducibly:** `SpecFilterTest#cloneEverythingConcurrent` (threads that
  outlive the test), `OpenApiResourceIT` (server in another process). Tests that depend on static
  state left by earlier classes (section 6) run the same way each time as long as the set and order
  of classes is the same.
- **Gaps expected:** `statement_id` depends on data for the statements of P5; the `@BeforeTest` /
  `@AfterTest` hooks fall outside the class that declares them; records of Weld's threads, if any,
  cannot be attributed to a test; `swagger-integration`'s statements appear only on error paths of
  the `swagger-jaxrs2` tests.

## 9. Decision

Decided by Claude on the user's instruction to make the decisions of this step; the user can revise
them.

- **In scope:** `modules/swagger-core`, concurrency class `tests`, with
  `SpecFilterTest#cloneEverythingConcurrent` left out, because its threads run production code
  after the test has ended and its assertions never reach TestNG ([Concurrency](#2-concurrency)).
- **In scope:** `modules/swagger-jaxrs2`, concurrency class `tests`, with `OpenApiResourceIT` left
  out, because the code it tests runs in the Jetty server of the Maven process, not in the test
  process. `CDIAutodiscoveryTest` is kept; the first run confirms which threads Weld logs on, and it
  is left out if they are not the test thread.
- **Excluded:** `modules/swagger-integration`. Its concurrency class is `none`, but its one test
  reaches none of its log statements, which are all on exception paths, and its test classpath has
  no logging backend ([Logging](#5-logging)), so its tests produce no application records. Its code
  still runs, as a dependency, in the tests of `swagger-jaxrs2`.
- The modules not read are left out as decided in [SURVEY.md](SURVEY.md#decision).
