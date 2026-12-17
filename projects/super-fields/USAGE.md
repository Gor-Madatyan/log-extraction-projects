# super-fields: usage

How to build the image, run tests, and read the extracted logs. The output follows the
[log-record standard](../../log-record-standard/README.md) 1.0.0; what super-fields adds to it is in
[SCHEMA.md](SCHEMA.md). Commands are run from the repository root.

## 1. Build the image

```bash
tools/build.sh super-fields
```

The build context is `projects/super-fields/`; the upstream sources come from the pinned checkout in
`work/super-fields/src`, passed as the named context `upstream`
([tools/build.sh](../../tools/build.sh) fetches it when needed). `tools/build.sh` also passes the
pinned commit as `GIT_COMMIT`, which ends up in `run.json` (`git_commit`), since `.git` is not part
of the build context.

The image `super-fields-test-logs` contains:

- a JDK and Maven (`MAVEN_IMAGE` in the [Dockerfile](Dockerfile))
- the sources of the module in scope, `superfields` ([FINDINGS.md](FINDINGS.md#9-decision)), with
  the POM edits of [SCHEMA.md §7](SCHEMA.md#7-decisions) (decisions 1–3); main and test classes
  compiled
- every Maven dependency and plugin in `/root/.m2`, so tests run with `mvn -o` and nothing is
  downloaded at test time
- `/opt/logextract/`: `logextract.jar`, `run-tests.sh` (the entrypoint), `log4j2-superfields.xml`,
  `jul-logging.properties`, the application classpath `app-classpath-superfields.txt` (for the
  [origin rules](SCHEMA.md#2-origin-rules)), `project-version.txt` and the extension schema
  `log-record.schema.json`

Network: the build downloads the Maven dependencies and plugins from Maven Central and the Vaadin
repositories `superfields/pom.xml` declares (`maven.vaadin.com`), and its warm-up run (two classes,
online) loads Surefire's JUnit Platform provider into the image. Rebuilds after a change of the
harness files reuse the dependency layers.

## 2. Run tests

The tests need no network, no Docker daemon and no privileges:

```bash
docker run --rm -v "$PWD/data/super-fields/out:/output" super-fields-test-logs
```

### Selecting tests

`TEST_CLASSES` takes Surefire `-Dtest` syntax: comma- or space-separated simple or fully-qualified
class names, wildcards, and `Class#method`. A class name without wildcard that matches no test class
makes the run exit with code 2 (listed in `run.json` under `ext.unmatched_selection`).

```bash
# Two classes
docker run --rm -v "$PWD/data/super-fields/out:/output" -e TEST_CLASSES=DatePatternTest,SuperIntegerFieldTest super-fields-test-logs

# One method
docker run --rm -v "$PWD/data/super-fields/out:/output" \
  -e TEST_CLASSES='SuperDatePickerI18nTest#setProperlyInitialised' \
  super-fields-test-logs
```

`tools/run.sh super-fields` runs the image as [run.env](run.env) says: its `RUN_CLASSES_FILE` names
the classes file it runs (one class per line), empty means the whole suite. `--classes-file FILE`,
`--suite` and `TEST_CLASSES=…` override it ([tools/run.sh](../../tools/run.sh) `--help`). The
representative selection is [scripts/sample-classes.txt](scripts/sample-classes.txt):

```bash
tools/run.sh super-fields --classes-file projects/super-fields/scripts/sample-classes.txt --out data/super-fields/output/sample --validate
```

### Whole suite

When `TEST_CLASSES` is empty, the whole suite runs: Surefire's default includes, in one Maven
invocation and one test JVM. This is upstream's selection.

```bash
tools/run.sh super-fields --suite --validate
```

### Output

```
out/
├── app-logs.jsonl        # application: super-fields and its runtime libraries (Vaadin)
├── harness-logs.jsonl    # test classes, test libraries (Karibu-Testing), JDK-only output, lifecycle events
├── run.json              # run manifest: selection, environment, config, processes, counts, exit code
└── raw/
    ├── console.log       # the container's own output (Maven, Surefire, run-tests.sh)
    └── surefire-reports/ # Surefire XML/TXT reports (superfields/), for cross-checking
```

All of it is replaced on every run. Use a different output directory for each run you want to keep.

## 3. Environment variables

The [standard variables](../../log-record-standard/docs/harness-interface.md#environment-variables),
with their meaning in super-fields:

| Variable | Default | Effect |
|---|---|---|
| `TEST_CLASSES` | *(empty)* | Tests to run (Surefire `-Dtest` syntax, comma- or space-separated). Empty means the whole suite within `TEST_SCOPE`. |
| `TEST_SCOPE` | `all` | When `TEST_CLASSES` is empty: `all` and `unit` both run Surefire's default includes; `it` selects nothing (the module has no Failsafe / `*IT` tests) and exits with code 2. |
| `OUTPUT_DIR` | `/output` | Output directory inside the container. |
| `RUN_ID` | random UUID | `run_id` of every record and of `run.json`. |
| `RUN_LABEL` | *(empty)* | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Level of super-fields' own Log4j 2 loggers (`org.vaadin.miki`). Vaadin, Karibu-Testing and JUL levels are not affected. |
| `CAPTURE_CONSOLE` | `true` | Capture `System.out`/`System.err` lines as `stdout`/`stderr` records. |
| `MAX_STACK_DEPTH` | `0` | Frames kept per throwable in `exception.stack_trace`; `0` = no limit. |
| `RUNTIME_OPTS` | *(empty)* | Extra options for the test JVM. |

super-fields-specific:

| Variable | Default | Effect |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Level of the Log4j 2 root logger (Vaadin, Atmosphere, Karibu-Testing); `INFO` is upstream's (`slf4j-simple`'s default). `OFF` is accepted. |
| `PHASE_AGENT` | `true` | `true`: the Java agent marks the `test_body` / `after_each` boundaries of every test. `false`: no agent; each test is recorded entirely in `test_body`. |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

The test JVM's default locale is fixed to `en_US` ([SCHEMA.md §7](SCHEMA.md#7-decisions), decision
6). `RUNTIME_OPTS` comes after it, so `-Duser.language=… -Duser.country=…` there override it.

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All tests passed. | true |
| `1` | At least one test or container failed. The logs are complete. | true |
| `2` | Bad selection (unknown `TEST_SCOPE`, `LOG_LEVEL` or `LOGEXTRACT_ROOT_LEVEL`, a variable that is not `true`/`false` or not a number, a `TEST_CLASSES` name that matches no test, `TEST_SCOPE=it`) or no test ran. | true |
| `3` | Harness error: the test JVM ended without `plan_finished` (crash, kill), or the Maven invocation failed. The output is incomplete; discard it. An output directory that is not writable also exits with 3, without writing anything. | false |

## 5. Validate the output

The standard's validator checks every record against the schemas, `run.json` against the manifest
schema, and every [invariant](../../log-record-standard/docs/conformance.md#invariants). The tools
folder is a uv project, which installs `jsonschema` itself:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/super-fields/out --extension projects/super-fields/schema/log-record.schema.json
```

It prints `OK` or the failed checks. `tools/run.sh --validate` runs the same command (`RUN_VALIDATE`
in [run.env](run.env)). The warning that can be expected is `timestamp_order`, explained in the
[known gaps](SCHEMA.md#8-known-gaps).

## 6. Reading the logs

`seq` is shared by both files within the test JVM, so the total order of a run is `seq` after merging
the two files. Some `jq` recipes, run in the output directory:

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
jq -s -c 'sort_by(.seq) | .[]' app-logs.jsonl harness-logs.jsonl > merged.jsonl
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
labelled = app.merge(outcome, on="session_id", how="left")   # status is NaN for class / process-scope lines
sessions = (labelled.sort_values("seq")
            .groupby("session_id")["ext"].apply(lambda e: [x["location_id"] for x in e]))
```

Grouping choices:

| Group by | Gives |
|---|---|
| `session.id` | One batch per test execution (one method with its instance creation, `@Before` and `@After`, including the set-up of the Vaadin mock and the construction of the component), one per test class (between tests), one for the JVM (start-up, discovery) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.key` | The same test across runs |
| `session.phase` | `before_each` holds the construction of the component under test, `test_body` what the test does with it ([SCHEMA.md §4](SCHEMA.md#4-session-mapping)) |
| `origin.category` | `app` for super-fields' own statements, `app_library` for Vaadin |
| `ext.logging_backend` | `log4j2` for everything on SLF4J, `jul` for Commons Logging and direct JUL calls |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template ([SCHEMA.md §5](SCHEMA.md#5-ext-fields-of-records)). Filter on
`session.attribution = "test_thread"` to drop the records of other threads.

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ mvn -o -f superfields/pom.xml surefire:test [-Dtest=$TEST_CLASSES]
               │      -Dmaven.test.additionalClasspath=logextract.jar -Dmaven.test.failure.ignore=true
               │      -DargLine="-Duser.language=en -Duser.country=US $RUNTIME_OPTS -javaagent:logextract.jar
               │                 -Dlog4j2.configurationFile=log4j2-superfields.xml
               │                 -Djava.util.logging.config.file=jul-logging.properties"
               │
               │   one test JVM (JUnit Platform, Vintage engine, sequential, alphabetical class order); inside it:
               │     LogExtractListener  (JUnit Platform listener, ServiceLoader) → lifecycle records, current session
               │     Junit4PhaseAgent    (Java agent, advice on FrameworkMethod)  → phase_started test_body / after_each
               │     Log4j2JsonlAppender (Log4j 2 plugin LogExtractJsonl)         → log records, backend log4j2
               │     JulHandler          (handler on the JUL root logger)         → log records, backend jul
               │     ConsoleCapture      (tees System.out / err)                  → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source and
               │                   app-classpath-superfields.txt → app-logs.jsonl or harness-logs.jsonl
               │   copies surefire-reports to raw/surefire-reports/superfields
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `surefire:test`, so nothing is compiled or downloaded.
- The extractor's state (open files, sequence counter, current session) is static and owned by one
  class loader per JVM: a second copy loaded by another class loader stays inactive.
- Sources: [extractor/](extractor) (Java 11, ByteBuddy shaded), [docker/](docker) (entrypoint,
  Log4j 2 and JUL configurations), [schema/](schema), [analysis/](analysis) (comparison of runs),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

## 8. Differences from upstream's test command

Upstream's CI runs `mvn -B package` on the whole reactor. The reasons for each difference are in
[SCHEMA.md §7](SCHEMA.md#7-decisions).

| Aspect | Upstream | Harness |
|---|---|---|
| Maven goal | `package` (compiles, packages) | `surefire:test` on classes compiled in the image, offline (`-o`) |
| Modules | `superfields` and `demo-v14` | `superfields` only, from its own POM |
| Test selection | Surefire's default includes | Same; `-Dtest=$TEST_CLASSES` for a selection |
| Surefire | Version of Maven's default bindings, `runOrder` `filesystem` | Pinned version, `runOrder` `alphabetical` |
| Test engine | Surefire's JUnit 4 provider | JUnit Platform with the Vintage engine (`junit-vintage-engine` added to the test dependencies) |
| Fork reuse | One fork (`forkCount=1`, `reuseForks=true`) | Same |
| Test classpath | POM dependencies, `slf4j-simple` as the SLF4J binding | `log4j-slf4j-impl` and `log4j-core` instead of `slf4j-simple`; plus `logextract.jar` |
| JVM options | None | Default locale `en_US`, `-javaagent:logextract.jar`, the logging configuration files, `RUNTIME_OPTS` |
| Logging | `slf4j-simple` defaults: `INFO` and above of every logger to `System.err`; JUL defaults | Capture appender only; `org.vaadin.miki` at `LOG_LEVEL` (`DEBUG`), root at `INFO`; JUL defaults plus `JulHandler` |
| Test failures | Fail the build | Ignored by Maven (`-Dmaven.test.failure.ignore=true`); the exit code comes from the records |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A `TEST_CLASSES` name without wildcard matched no test class. Check the spelling; abstract base classes (`BaseTestsForIntegerNumbers`, `AbstractTestForTextSelection`) are not test classes, select a subclass. |
| Exit 2 with `TEST_SCOPE=it` | The module has no `*IT` tests; use `all` or `unit`. |
| Exit 2, `Unknown LOG_LEVEL` / `TEST_SCOPE`, `MAX_STACK_DEPTH must be a number`, `… must be true or false` | Fix the variable ([section 3](#3-environment-variables)). |
| Exit 3 with a non-zero `maven_exit_code` in `run.json` `ext.phases` | A build or fork error in the Maven invocation; Maven's output is in `raw/console.log`. With `MAVEN_OFFLINE=false` a missing network also ends here. |
| The Vaadin `DEBUG MODE` notice or the `DatePatterns` warnings appear in another test than usual | They are logged once per JVM by the first test that reaches the code; a different selection moves them ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| `SuperDoubleFieldTest#testValidLimitedFloatingPointInputs` or `#testInvalidLimitedFloatingPointInputs` log other patterns and values than in an earlier run | The tests iterate a `HashMap` keyed by arrays, whose order follows the JVM's identity hashes; another CPU count, collector or JDK changes them. Compare messages only between runs on the same JVM configuration ([DETERMINISM.md §4.1](DETERMINISM.md#41-test-data-in-a-hashmap-keyed-by-arrays-order-latent)). |
| Tests with Polish number or date formats fail | The image's JDK has other locale data than upstream's JDK 11; keep `MAVEN_IMAGE` on JDK 11. |
| Every test is recorded entirely in `test_body` | `PHASE_AGENT=false`, or the agent did not load; check `raw/console.log` for an agent error. |
| A class's tests are missing and its container is `FAILED` | Its `@BeforeClass` failed; the Vintage engine does not report the tests ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output. Usually a network problem (Maven Central, `maven.vaadin.com`). |
