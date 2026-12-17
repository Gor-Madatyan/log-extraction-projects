# swagger-core: usage

How to build the image, run tests, and read the extracted logs. The output follows the
[log-record standard](../../log-record-standard/README.md) 1.0.0; what swagger-core adds to it is in
[SCHEMA.md](SCHEMA.md). Commands are run from the repository root.

## 1. Build the image

```bash
tools/build.sh swagger-core
```

The build context is `projects/swagger-core/`; the upstream sources come from the pinned checkout
in `work/swagger-core/src`, passed as the named context `upstream`
([tools/build.sh](../../tools/build.sh) fetches it when needed). `tools/build.sh` also passes the
pinned commit as `GIT_COMMIT`, which ends up in `run.json` (`git_commit`), since `.git` is not part
of the build context.

The image `swagger-core-test-logs` contains:

- a JDK and Maven (`MAVEN_IMAGE` in the [Dockerfile](Dockerfile)); the build and the runs use the
  project's own wrapper, `./mvnw`
- the upstream sources (without `modules/swagger-gradle-plugin`, a separate Gradle build), with the
  `swagger-jaxrs2` build edit of [SCHEMA.md §7](SCHEMA.md#7-decisions) (decision 1); the modules in
  scope ([FINDINGS.md](FINDINGS.md#9-decision)) and the reactor modules they depend on compiled and
  installed (main classes, test classes and the `swagger-core` test jar)
- every Maven dependency and plugin in `/root/.m2`, so tests run with `-o` and nothing is downloaded
  at test time
- `/opt/logextract/`: `logextract.jar`, `run-tests.sh` (the entrypoint), `logback-extract.xml`,
  `jul-logging.properties`, `excluded-tests.txt`, and, per module in scope, the runtime classpath
  (`app-classpath-<module>.txt`, for the [origin rules](SCHEMA.md#2-origin-rules)), the test
  classpath and the catalog of test classes (`test-catalog-<module>.txt`, for the selection);
  `app-modules.txt` (the reactor modules), `project-version.txt` and the extension schema
  `log-record.schema.json`

Network: the build downloads the Maven wrapper's Maven, the dependencies and the plugins from Maven
Central, and its warm-up run (one class per module, online) loads Surefire's TestNG provider into
the image. Rebuilds after a change of the harness files reuse the dependency layers.

## 2. Run tests

The tests need no network, no Docker daemon and no privileges:

```bash
docker run --rm -v "$PWD/data/swagger-core/out:/output" swagger-core-test-logs
```

### Selecting tests

`TEST_CLASSES` takes comma- or space-separated simple or fully-qualified class names, with
Surefire's `*` and `?` wildcards in the class part, and `Class#method` (Surefire's method syntax,
including `#m1+m2`). Each name is matched against the test classes of both modules (the top-level
classes that use TestNG's `@Test`); a module where no class matches runs no test and starts no JVM.
A name that matches no test class, or only a test the harness excludes, makes the run exit with
code 2 (listed in `run.json` under `ext.unmatched_selection`).

```bash
# Two classes, from different modules (two test JVMs)
docker run --rm -v "$PWD/data/swagger-core/out:/output" \
  -e TEST_CLASSES=AnnotationsUtilsTest,DecoratorExtensionTest swagger-core-test-logs

# One method
docker run --rm -v "$PWD/data/swagger-core/out:/output" \
  -e TEST_CLASSES='ModelConverterTest#indirectPropertiesRecognized' swagger-core-test-logs

# Every test class of one package and its subpackages (* also matches dots)
docker run --rm -v "$PWD/data/swagger-core/out:/output" \
  -e TEST_CLASSES='io.swagger.v3.jaxrs2.annotations.*' swagger-core-test-logs
```

The tests the harness never runs are listed in [docker/excluded-tests.txt](docker/excluded-tests.txt)
([SCHEMA.md §7](SCHEMA.md#7-decisions), decision 2). A selected class with an excluded method runs
without that method.

`tools/run.sh swagger-core` runs the image as the project's `run.env` says: its `RUN_CLASSES_FILE`
names the classes file it runs (one class per line, the representative selection
`scripts/sample-classes.txt` of [verification](../../procedure/verification.md)), empty means the
whole suite. `--classes-file FILE`, `--suite` and `TEST_CLASSES=…` override it
([tools/run.sh](../../tools/run.sh) `--help`).

### Whole suite

When `TEST_CLASSES` is empty, the whole suite runs: Surefire's default includes in each module,
minus the excluded tests, one Maven invocation and one test JVM per module, `swagger-core` first.
This is upstream's Surefire selection.

```bash
tools/run.sh swagger-core --suite --validate
```

### Output

```
out/
├── app-logs.jsonl        # application: swagger-core's reactor modules and their runtime libraries
├── harness-logs.jsonl    # test classes, test libraries, JDK-only output, lifecycle events
├── run.json              # run manifest: selection, environment, config, processes, counts, exit code
└── raw/
    ├── console.log       # the container's own output (Maven, Surefire, run-tests.sh)
    └── surefire-reports/ # Surefire and TestNG reports, one folder per module, for cross-checking
```

All of it is replaced on every run. Use a different output directory for each run you want to keep.

## 3. Environment variables

The [standard variables](../../log-record-standard/docs/harness-interface.md#environment-variables),
with their meaning in swagger-core:

| Variable | Default | Effect |
|---|---|---|
| `TEST_CLASSES` | *(empty)* | Tests to run (section 2). Empty means the whole suite within `TEST_SCOPE`. |
| `TEST_SCOPE` | `all` | When `TEST_CLASSES` is empty: `all` and `unit` both run Surefire's default includes in each module; `it` exits with code 2 (the one integration test, `OpenApiResourceIT`, is excluded). |
| `OUTPUT_DIR` | `/output` | Output directory inside the container. |
| `RUN_ID` | random UUID | `run_id` of every record and of `run.json`. |
| `RUN_LABEL` | *(empty)* | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Level of the `io.swagger` Logback loggers (application and test classes). The root logger keeps each module's upstream level; JUL levels are not affected. |
| `CAPTURE_CONSOLE` | `true` | Capture `System.out`/`System.err` lines as `stdout`/`stderr` records. |
| `MAX_STACK_DEPTH` | `0` | Frames kept per throwable in `exception.stack_trace`; `0` = no limit. |
| `RUNTIME_OPTS` | *(empty)* | Extra options for the test JVMs. |

swagger-core-specific:

| Variable | Default | Effect |
|---|---|---|
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

Do not pass `apply-schema-resolution`, `binary-string-conversion`, `explicit-object-schema` or
`use-arbitrary-schema` to the container: the production code reads them, which changes what the
tests resolve and log ([SCHEMA.md §7](SCHEMA.md#7-decisions), decision 9).

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All tests passed. | true |
| `1` | At least one test or container failed. The logs are complete. | true |
| `2` | Bad selection (unknown `TEST_SCOPE` or `LOG_LEVEL`, a variable that is not `true`/`false` or not a number, a `TEST_CLASSES` name that matches no test or only an excluded one, `TEST_SCOPE=it`) or no test ran. | true |
| `3` | Harness error: a test JVM ended without `plan_finished` (crash, kill), or a Maven invocation failed. The output is incomplete; discard it. An output directory that is not writable also exits with 3, without writing anything. | false |

## 5. Validate the output

The standard's validator checks every record against the schemas, `run.json` against the manifest
schema, and every [invariant](../../log-record-standard/docs/conformance.md#invariants). The tools
folder is a uv project, which installs `jsonschema` itself:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/swagger-core/out --extension projects/swagger-core/schema/log-record.schema.json
```

It prints `OK` or the failed checks. `tools/run.sh --validate` runs the command that `RUN_VALIDATE`
in the project's `run.env` names. The warning that can be expected is `timestamp_order`, explained
in the [known gaps](SCHEMA.md#8-known-gaps).

## 6. Reading the logs

`seq` is shared by both files within a test JVM, and the JVMs run one after another, so the total
order of a run is `(process.started_at, seq)` after merging the two files. Some `jq` recipes, run in
the output directory:

```bash
# Outcome of every test: session id, test key, status, duration
jq -c 'select(.lifecycle.event=="test_finished") | {id:.session.id, key:.session.key, status:.lifecycle.status, ms:.lifecycle.duration_ms}' harness-logs.jsonl
```

```bash
# Application log lines per test session (count, session id)
jq -r 'select(.session.scope=="test") | .session.id' app-logs.jsonl | sort | uniq -c | sort -rn | head
```

```bash
# Event-key sequence of each test session, for sequence-based anomaly detection
jq -r 'select(.session.scope=="test") | [.session.key, .seq, .ext.location_id, .level, .message[:120]] | @tsv' app-logs.jsonl
```

```bash
# Application logs of the tests that failed
jq -r 'select(.lifecycle.event=="test_finished" and .lifecycle.status=="FAILED") | .session.id' harness-logs.jsonl > failed.txt
jq -c --rawfile ids failed.txt 'select(.session.id as $s | $ids | contains($s))' app-logs.jsonl
```

```bash
# Both files merged in emission order
jq -s -c 'sort_by(.process.started_at, .seq) | .[]' app-logs.jsonl harness-logs.jsonl > merged.jsonl
```

In Python (pandas), labelling every application line with its test's outcome and building one
event sequence per test:

```python
import pandas as pd
app = pd.read_json("app-logs.jsonl", lines=True)
har = pd.read_json("harness-logs.jsonl", lines=True)
sid = lambda df: df["session"].str["id"]
done = har[har["lifecycle"].str["event"] == "test_finished"]
outcome = pd.DataFrame({"session_id": sid(done), "status": done["lifecycle"].str["status"]})
app["session_id"] = sid(app)
app["started_at"] = app["process"].str["started_at"]
labelled = app.merge(outcome, on="session_id", how="left")   # status is NaN for class / process-scope lines
sessions = (labelled.sort_values(["started_at", "seq"])
            .groupby("session_id")["ext"].apply(lambda e: [x["location_id"] for x in e]))
```

Grouping choices:

| Group by | Gives |
|---|---|
| `session.id` | One batch per test execution (one method, or one data-provider row, with its `@BeforeMethod` and `@AfterMethod`), one per test class (`@BeforeClass`, between tests, `@AfterClass`), one per data provider, one per JVM (start-up, test-class construction, `@BeforeTest` / `@AfterTest`) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.key` | The same test across runs; data-provider rows by position (`/[invoc:N]`) |
| `session.phase` | `test_body` holds what the `@Test` method itself logged ([SCHEMA.md §4](SCHEMA.md#4-session-mapping)) |
| `process.module` | The test JVM of one Maven module |
| `origin.module` | The statements of one reactor module (`swagger-core`, `swagger-integration`, `swagger-jaxrs2`…) |
| `ext.logging_backend` | `logback` for swagger-core's own statements and Weld, `jul` for Jersey and other JUL users |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for formatted and concatenated messages contains data
([SCHEMA.md §5](SCHEMA.md#5-ext-fields-of-records)). Filter on
`session.attribution = "test_thread"` to drop the records of background threads.

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ resolves TEST_CLASSES against test-catalog-<module>.txt, minus excluded-tests.txt
               ├─ for each module with selected tests (swagger-core, then swagger-jaxrs2):
               │    ./mvnw -o surefire:test -pl modules/<module>
               │        [-Dtest=<fully-qualified classes>] or [-Dsurefire.excludesFile=excluded-tests.txt]
               │        -Dmaven.test.additionalClasspath=logextract.jar -Dmaven.test.failure.ignore=true
               │        -DargLine="$RUNTIME_OPTS -Dlogback.configurationFile=logback-extract.xml
               │                   -Djava.util.logging.config.file=jul-logging.properties"
               │
               │   one test JVM for the module (TestNG, sequential); inside it:
               │     TestNgListener  (TestNG listener, ServiceLoader) → lifecycle records, current session and phase
               │     JsonlAppender   (Logback appender)               → log records, backend logback
               │     JulHandler      (handler on the JUL root logger) → log records, backend jul
               │     ConsoleCapture  (tees System.out / err)          → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source and
               │                   app-classpath-<module>.txt → app-logs.jsonl or harness-logs.jsonl
               │   copies the module's surefire-reports to raw/surefire-reports/<module>
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `surefire:test`, so nothing is compiled or downloaded.
- The extractor's state (open files, sequence counter, current session) is static and owned by one
  class loader per JVM: a second copy loaded by another class loader stays inactive.
- Sources: [extractor/](extractor) (Java), [docker/](docker) (entrypoint, Logback and JUL
  configurations, excluded tests), [schema/](schema), [Dockerfile](Dockerfile),
  [Dockerfile.dockerignore](Dockerfile.dockerignore).

## 8. Differences from upstream's test command

Upstream's CI runs `./mvnw --no-transfer-progress -B install --file pom.xml` on the whole reactor.
The reasons for each difference are in [SCHEMA.md §7](SCHEMA.md#7-decisions).

| Aspect | Upstream | Harness |
|---|---|---|
| Maven goal | `install` (compiles, packages, runs Surefire and Failsafe) | `surefire:test` on classes compiled in the image, offline (`-o`) |
| Modules | Every reactor module | `swagger-core` and `swagger-jaxrs2`, one Maven invocation each |
| Test selection | Surefire's default includes; Failsafe's `*IT` with Jetty | Surefire's default includes minus [docker/excluded-tests.txt](docker/excluded-tests.txt); `-Dtest=<resolved classes>` for a selection; no Failsafe, no Jetty |
| Test engine | Surefire's TestNG provider | Same |
| Fork | One fork in `swagger-core`; none in `swagger-jaxrs2` (`forkCount` 0, tests in the Maven process) | One fork per module |
| Test classpath | POM dependencies | Plus `logextract.jar` |
| JVM options | `swagger-jaxrs2`: a JDWP agent and `--add-opens java.base/java.lang=ALL-UNNAMED` in `argLine`, not applied without a fork | `--add-opens java.base/java.lang=ALL-UNNAMED` in `swagger-jaxrs2`; in both modules the logging configuration files, `-Dfile.encoding=UTF-8`, `RUNTIME_OPTS` |
| Logging | Each module's `logback-test.xml`: `io.swagger` at `error` (`swagger-core`) or `INFO` (`swagger-jaxrs2`), console only errors; JUL defaults | `logback-extract.xml`: the modules' root levels and error-only console kept, `io.swagger` at `LOG_LEVEL` (`DEBUG`), capture appender added; JUL defaults plus `JulHandler` |
| Test failures | Fail the build | Ignored by Maven (`-Dmaven.test.failure.ignore=true`); the exit code comes from the records |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A `TEST_CLASSES` name matched no test class of `swagger-core` or `swagger-jaxrs2`, or only an excluded test. Check the spelling; a class of another module (`IntegrationTest` of `swagger-integration`), a fixture class without `@Test`, `OpenApiResourceIT` and `SpecFilterTest#cloneEverythingConcurrent` are not selectable. |
| Exit 2 with `TEST_SCOPE=it` | The harness runs no integration tests; use `all` or `unit`. |
| Exit 2, `Unknown LOG_LEVEL` / `TEST_SCOPE`, `MAX_STACK_DEPTH must be …`, `… must be true or false` | Fix the variable ([section 3](#3-environment-variables)). |
| Exit 3 with a non-zero `maven_exit_code` in `run.json` `ext.phases` | A build or fork error in that module's Maven invocation; Maven's output is in `raw/console.log`. With `MAVEN_OFFLINE=false` a missing network also ends here. |
| A test class has a `skipped` container record and no test records | Every method of the class is disabled (`@Ignore` or `@Test(enabled = false)`); `lifecycle.reason` gives the annotation ([SCHEMA.md §4](SCHEMA.md#4-session-mapping)). |
| A test logs or resolves differently in a selection than in the whole suite | Static state of `ModelResolver`, `ModelConverters` or `PrimitiveType` left by the classes that ran before it, or an `@AfterTest` that now runs at another point ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| Tests resolve differently than upstream's CI | One of the variables of [section 3](#3-environment-variables) that the production code reads is set in the container. |
| Hardly any application records with `LOG_LEVEL=INFO` | swagger-core's statements on normal paths are `debug` and `trace` ([FINDINGS.md §5](FINDINGS.md#5-logging)). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output. Usually a network problem (Maven Central). |
