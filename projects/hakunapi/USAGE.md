# hakunapi: usage

How to build the image, run tests, and read the extracted logs. The output follows the
[log-record standard](../../log-record-standard/README.md) 1.0.0; what hakunapi adds to it is in
[SCHEMA.md](SCHEMA.md). Commands are run from the repository root.

## 1. Build the image

```bash
tools/build.sh hakunapi
```

The build context is `projects/hakunapi/`; the upstream sources come from the pinned checkout in
`work/hakunapi/src`, passed as the named context `upstream` ([tools/build.sh](../../tools/build.sh)
fetches it when needed). `tools/build.sh` also passes the pinned commit as `GIT_COMMIT`, which ends
up in `run.json` (`git_commit`), since `.git` is not part of the build context.

The image `hakunapi-test-logs` contains:

- a JDK and Maven (`MAVEN_IMAGE` in the [Dockerfile](Dockerfile))
- the upstream sources, with the two test-dependency edits of
  [SCHEMA.md §7](SCHEMA.md#7-decisions) (decisions 1 and 3); the modules in scope
  ([FINDINGS.md](FINDINGS.md#9-decision)) and the modules they depend on compiled and installed
  (main and test classes, and the webapp's `-classes` jar)
- every Maven dependency and plugin in `/root/.m2`, so tests run with `mvn -o` and nothing is
  downloaded at test time
- `/opt/logextract/`: `logextract.jar`, `run-tests.sh` (the entrypoint), one Log4j 2 configuration
  per module (`log4j2-<module>.xml`), `jul-logging.properties`, the runtime classpath of each module
  (`app-classpath-<module>.txt`, for the [origin rules](SCHEMA.md#2-origin-rules)),
  `project-version.txt` and the extension schema `log-record.schema.json`

Network: the build downloads the Maven dependencies and plugins from Maven Central and GeoTools from
the OSGeo repository (`repo.osgeo.org`), and its warm-up run (one class per module, online) loads
Surefire's JUnit Platform provider into the image. Rebuilds after a change of the harness files
reuse the dependency layers.

## 2. Run tests

The tests need no network, no Docker daemon and no privileges:

```bash
docker run --rm -v "$PWD/data/hakunapi/out:/output" hakunapi-test-logs
```

### Selecting tests

`TEST_CLASSES` takes Surefire `-Dtest` syntax: comma- or space-separated simple or fully-qualified
class names, wildcards, and `Class#method`. The same filter is passed to every module in
`TEST_MODULES`; a module where it matches nothing runs no test. A class name without wildcard that
matches no test class in any module makes the run exit with code 2 (listed in `run.json` under
`ext.unmatched_selection`).

```bash
# Two classes, from different modules (two test JVMs)
docker run --rm -v "$PWD/data/hakunapi/out:/output" -e TEST_CLASSES=GpkgSimpleSourceTest,SchemaMetadataTest hakunapi-test-logs

# One method
docker run --rm -v "$PWD/data/hakunapi/out:/output" \
  -e TEST_CLASSES='OgcApiFeaturesPart1CoreTest#testUnconfiguredCrsIsBadRequest' \
  hakunapi-test-logs

# Every test of one module
docker run --rm -v "$PWD/data/hakunapi/out:/output" -e TEST_MODULES=hakunapi-simple-webapp-test-jakarta hakunapi-test-logs
```

`tools/run.sh hakunapi` runs the image as [run.env](run.env) says: its `RUN_CLASSES_FILE` names the
classes file it runs (one class per line), empty means the whole suite. `--classes-file FILE`,
`--suite` and `TEST_CLASSES=…` override it ([tools/run.sh](../../tools/run.sh) `--help`).

### Whole suite

When `TEST_CLASSES` is empty, the whole suite runs: Surefire's default includes in every module of
`TEST_MODULES`, one Maven invocation and one test JVM per module, in reactor order. This is
upstream's selection.

```bash
tools/run.sh hakunapi --suite --validate
```

### Output

```
out/
├── app-logs.jsonl        # application: hakunapi modules and their runtime libraries
├── harness-logs.jsonl    # test classes, test libraries, JDK-only output, lifecycle events
├── run.json              # run manifest: selection, environment, config, processes, counts, exit code
└── raw/
    ├── console.log       # the container's own output (Maven, Surefire, run-tests.sh)
    └── surefire-reports/ # Surefire XML/TXT reports, one folder per module, for cross-checking
```

All of it is replaced on every run. Use a different output directory for each run you want to keep.

## 3. Environment variables

The [standard variables](../../log-record-standard/docs/harness-interface.md#environment-variables),
with their meaning in hakunapi:

| Variable | Default | Effect |
|---|---|---|
| `TEST_CLASSES` | *(empty)* | Tests to run (Surefire `-Dtest` syntax, comma- or space-separated). Empty means the whole suite within `TEST_SCOPE`. |
| `TEST_SCOPE` | `all` | When `TEST_CLASSES` is empty: `all` and `unit` both run Surefire's default includes in every module; `it` selects nothing (the modules have no Failsafe / `*IT` tests) and exits with code 2. |
| `OUTPUT_DIR` | `/output` | Output directory inside the container. |
| `RUN_ID` | random UUID | `run_id` of every record and of `run.json`. |
| `RUN_LABEL` | *(empty)* | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Level of hakunapi's own Log4j 2 loggers (`fi.nls.hakunapi`, application and test classes), except `fi.nls.hakunapi.telemetry`, whose level upstream sets. JUL levels are not affected. |
| `CAPTURE_CONSOLE` | `true` | Capture `System.out`/`System.err` lines as `stdout`/`stderr` records. |
| `MAX_STACK_DEPTH` | `0` | Frames kept per throwable in `exception.stack_trace`; `0` = no limit. |
| `RUNTIME_OPTS` | *(empty)* | Extra options for the test JVMs. |

hakunapi-specific:

| Variable | Default | Effect |
|---|---|---|
| `TEST_MODULES` | every module in scope, in reactor order | Comma-separated artifactIds of the modules whose tests run, in this order. Only the modules in scope are accepted ([FINDINGS.md](FINDINGS.md#9-decision); the `process.module` values of the [extension schema](schema/log-record.schema.json)); any other name exits with code 2. |
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Level of the Log4j 2 root logger (libraries); `INFO` is upstream's. `OFF` is accepted. |
| `PHASE_AGENT` | `true` | `true`: the Java agent marks the `test_body` / `after_each` boundaries of every test. `false`: no agent; each test is recorded entirely in `test_body`. |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

Do not pass any `HAKUNA*` variable to the container: `HakunaContextListener` reads them before
system properties, which changes the outcome and the logs of `HakunaContextListenerTest`
([SCHEMA.md §7](SCHEMA.md#7-decisions), decision 9).

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All tests passed. | true |
| `1` | At least one test or container failed. The logs are complete. | true |
| `2` | Bad selection (unknown `TEST_SCOPE`, `LOG_LEVEL`, `LOGEXTRACT_ROOT_LEVEL` or `TEST_MODULES` name, a variable that is not `true`/`false` or not a number, a `TEST_CLASSES` name that matches no test, `TEST_SCOPE=it`) or no test ran. | true |
| `3` | Harness error: a test JVM ended without `plan_finished` (crash, kill), or a Maven invocation failed. The output is incomplete; discard it. An output directory that is not writable also exits with 3, without writing anything. | false |

## 5. Validate the output

The standard's validator checks every record against the schemas, `run.json` against the manifest
schema, and every [invariant](../../log-record-standard/docs/conformance.md#invariants). The tools
folder is a uv project, which installs `jsonschema` itself:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/hakunapi/out --extension projects/hakunapi/schema/log-record.schema.json
```

It prints `OK` or the failed checks. `tools/run.sh --validate` runs the same command (`RUN_VALIDATE`
in [run.env](run.env)). The warning that can be expected is `timestamp_order`, explained in the
[known gaps](SCHEMA.md#8-known-gaps).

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
jq -r 'select(.session.scope=="test") | [.session.key, .seq, .ext.location_id, .level, .message] | @tsv' app-logs.jsonl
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
| `session.id` | One batch per test execution (one method with its instance creation, `@Rule`, `@Before` and `@After`; for the `JerseyTest` classes this includes the service start-up), one per test class (`@BeforeClass`, between tests), one per JVM (start-up, discovery) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.key` | The same test across runs |
| `session.phase` | `before_each` holds the service start-up of the integration tests, `test_body` the requests ([SCHEMA.md §4](SCHEMA.md#4-session-mapping)) |
| `process.module` | The test JVM of one Maven module |
| `origin.module` | The statements of one hakunapi module (`hakunapi-core`, `hakunapi-source-gpkg`…) |
| `ext.logging_backend` | `log4j2` for hakunapi's own statements and the libraries on SLF4J, `jul` for Jersey, HK2 and GeoTools |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template, which for concatenated messages contains data
([SCHEMA.md §5](SCHEMA.md#5-ext-fields-of-records)). Filter on
`session.attribution = "test_thread"` to drop the records of background threads.

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ for each module in TEST_MODULES (reactor order):
               │    mvn -o surefire:test -pl <module> [-Dtest=$TEST_CLASSES]
               │        -Dmaven.test.additionalClasspath=logextract.jar -Dmaven.test.failure.ignore=true
               │        -DargLine="-javaagent:logextract.jar -Dlog4j2.configurationFile=log4j2-<module>.xml
               │                   -Djava.util.logging.config.file=jul-logging.properties $RUNTIME_OPTS"
               │
               │   one test JVM for the module (JUnit Platform, Vintage engine, sequential); inside it:
               │     LogExtractListener  (JUnit Platform listener, ServiceLoader) → lifecycle records, current session
               │     Junit4PhaseAgent    (Java agent, advice on FrameworkMethod)  → phase_started test_body / after_each
               │     Log4j2JsonlAppender (Log4j 2 plugin LogExtractJsonl)         → log records, backend log4j2
               │     JulHandler          (handler on the JUL root logger)         → log records, backend jul
               │     ConsoleCapture      (tees System.out / err)                  → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source and
               │                   app-classpath-<module>.txt → app-logs.jsonl or harness-logs.jsonl
               │   copies the module's surefire-reports to raw/surefire-reports/<module>
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `surefire:test`, so nothing is compiled or downloaded.
- The extractor's state (open files, sequence counter, current session) is static and owned by one
  class loader per JVM: a second copy loaded by another class loader stays inactive.
- Sources: [extractor/](extractor) (Java, ByteBuddy shaded), [docker/](docker) (entrypoint, Log4j 2
  and JUL configurations), [schema/](schema), [analysis/](analysis) (comparison of runs),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

## 8. Differences from upstream's test command

Upstream's CI runs `mvn --batch-mode --update-snapshots verify` on the whole reactor. The reasons
for each difference are in [SCHEMA.md §7](SCHEMA.md#7-decisions).

| Aspect | Upstream | Harness |
|---|---|---|
| Maven goal | `verify` (compiles, packages) | `surefire:test` on classes compiled in the image, offline (`-o`) |
| Modules | Every reactor module | `TEST_MODULES`, the modules in scope, one Maven invocation each |
| Test selection | Surefire's default includes | Same; `-Dtest=$TEST_CLASSES` for a selection |
| Test engine | JUnit 4 provider in `hakunapi-source-gpkg` and `hakunapi-simple-webapp-jakarta`, Vintage engine in `hakunapi-simple-webapp-test-jakarta` | Vintage engine in every module (`junit-vintage-engine` added to the test dependencies) |
| Fork reuse | One fork per module (`forkCount=1`, `reuseForks=true`) | Same |
| Test classpath | POM dependencies | Plus `logextract.jar`; plus Log4j 2 (`log4j-slf4j2-impl`, `log4j-core`) in `hakunapi-source-gpkg` |
| JVM options | None | `-javaagent:logextract.jar`, the logging configuration files, `RUNTIME_OPTS` |
| Logging | Log4j 2 `log4j2.xml` / `log4j2-test.xml`, root `INFO`; no SLF4J provider in `hakunapi-source-gpkg`; JUL defaults | The same configurations with the capture appender added, `fi.nls.hakunapi` at `LOG_LEVEL` (`DEBUG`); capture-only configuration in `hakunapi-source-gpkg`; JUL defaults plus `JulHandler` |
| Test failures | Fail the build | Ignored by Maven (`-Dmaven.test.failure.ignore=true`); the exit code comes from the records |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A `TEST_CLASSES` name without wildcard matched no test class of `TEST_MODULES`. Check the spelling, and that the class's module is in `TEST_MODULES`; a class of an excluded module (for example `PostGISSimpleSourceTest`) is not in the image's selection. |
| Exit 2 with `TEST_SCOPE=it` | The modules have no `*IT` tests; use `all` or `unit`. |
| Exit 2, `Unknown module '…' in TEST_MODULES` | Use artifactIds of the modules in scope ([section 3](#3-environment-variables)), not directory paths. |
| Exit 2, `Unknown LOG_LEVEL` / `TEST_SCOPE`, `MAX_STACK_DEPTH must be a number`, `… must be true or false` | Fix the variable ([section 3](#3-environment-variables)). |
| Exit 3 with a non-zero `maven_exit_code` in `run.json` `ext.phases` | A build or fork error in that module's Maven invocation; Maven's output is in `raw/console.log`. With `MAVEN_OFFLINE=false` a missing network also ends here. |
| `HakunaContextListenerTest` fails or logs other configuration paths | A `HAKUNA*` variable is set in the container, or a selection runs it after classes that leave `HAKUNA_APPLICATION_JSON` / `hakuna.config.path` set ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| No Jersey request / response lines | Jersey's traffic logging is at `FINE`, below JUL's `INFO` ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| Every test is recorded entirely in `test_body` | `PHASE_AGENT=false`, or the agent did not load; check `raw/console.log` for an agent error. |
| A class's tests are missing and its container is `FAILED` | Its `@BeforeClass` failed; the Vintage engine does not report the tests ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output. Usually a network problem (Maven Central, `repo.osgeo.org`). |
