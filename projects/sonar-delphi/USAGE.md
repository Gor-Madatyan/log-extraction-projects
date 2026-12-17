# sonar-delphi: usage

How to build the image, run tests, and read the extracted logs. The output follows the
[log-record standard](../../log-record-standard/README.md) 1.0.0; what sonar-delphi adds to it is in
[SCHEMA.md](SCHEMA.md). Commands are run from the repository root.

## 1. Build the image

```bash
tools/build.sh sonar-delphi
```

The build context is `projects/sonar-delphi/`; the upstream sources come from the pinned checkout in
`work/sonar-delphi/src`, passed as the named context `upstream`
([tools/build.sh](../../tools/build.sh) fetches it when needed). `tools/build.sh` also passes the
pinned commit as `GIT_COMMIT`, which ends up in `run.json` (`git_commit`), since `.git` is not part
of the build context.

The image `sonar-delphi-test-logs` contains:

- a JDK and Maven (`MAVEN_IMAGE` in the [Dockerfile](Dockerfile))
- the upstream sources, with the POM edits of [SCHEMA.md §7](SCHEMA.md#7-decisions) (decisions 1
  and 2); the project's Maven plug-ins, `delphi-frontend`, `delphi-checks` and the module in scope,
  `sonar-delphi-plugin` ([FINDINGS.md](FINDINGS.md#9-decision)), built and installed in the local
  repository, with the module's test classes compiled
- every Maven dependency and plugin in `/root/.m2`, so tests run with `mvn -o` and nothing is
  downloaded at test time
- `/opt/logextract/`: `logextract.jar`, `run-tests.sh` (the entrypoint),
  `log4j2-sonar-delphi-plugin.xml`, the plugin's classpath `app-classpath-sonar-delphi-plugin.txt`
  (for the [origin rules](SCHEMA.md#2-origin-rules)), `project-version.txt` and the extension schema
  `log-record.schema.json`

Network: the build downloads the Maven dependencies and plugins from Maven Central, and its warm-up
run (two classes, online) loads Surefire's JUnit Platform provider into the image. Rebuilds after a
change of the harness files reuse the dependency layers. `tools/run.sh` does not rebuild an existing
image when only harness files changed: rebuild with `tools/build.sh sonar-delphi` (or
`tools/run.sh --build`) after changing them.

## 2. Run tests

The tests need no network, no Docker daemon and no privileges:

```bash
docker run --rm -v "$PWD/data/sonar-delphi/out:/output" sonar-delphi-test-logs
```

### Selecting tests

`TEST_CLASSES` takes Surefire `-Dtest` syntax: comma- or space-separated simple or fully-qualified
class names, wildcards, and `Class#method`. A class name without wildcard that matches no test class
makes the run exit with code 2 (listed in `run.json` under `ext.unmatched_selection`), and so does a
selection that matches no test at all.

```bash
# Two classes
docker run --rm -v "$PWD/data/sonar-delphi/out:/output" -e TEST_CLASSES=DelphiSensorTest,DelphiNUnitSensorTest sonar-delphi-test-logs

# One method
docker run --rm -v "$PWD/data/sonar-delphi/out:/output" \
  -e TEST_CLASSES='DelphiSensorTest#testWhenShouldExecuteOnProjectReturnsTrueThenExecutorIsCalled' \
  sonar-delphi-test-logs
```

`tools/run.sh sonar-delphi` runs the image as [run.env](run.env) says: its `RUN_CLASSES_FILE` names
the classes file it runs (one class per line), empty means the whole suite. `--classes-file FILE`,
`--suite` and `TEST_CLASSES=…` override it ([tools/run.sh](../../tools/run.sh) `--help`). The
representative selection is [scripts/sample-classes.txt](scripts/sample-classes.txt):

```bash
tools/run.sh sonar-delphi --classes-file projects/sonar-delphi/scripts/sample-classes.txt --out data/sonar-delphi/output/sample --validate
```

### Whole suite

When `TEST_CLASSES` is empty, the whole suite runs: Surefire's default includes, in one Maven
invocation and one test JVM. This is upstream's selection.

```bash
tools/run.sh sonar-delphi --suite --validate
```

### Output

```
out/
├── app-logs.jsonl        # application: sonar-delphi's modules and the plugin's libraries (sonar-analyzer-commons)
├── harness-logs.jsonl    # test classes, test libraries, JDK-only output, lifecycle events
├── run.json              # run manifest: selection, environment, config, processes, counts, exit code
└── raw/
    ├── console.log       # the container's own output (Maven, Surefire, run-tests.sh, native JVM warnings)
    └── surefire-reports/ # Surefire XML/TXT reports (sonar-delphi-plugin/), for cross-checking
```

All of it is replaced on every run. Use a different output directory for each run you want to keep.

## 3. Environment variables

The [standard variables](../../log-record-standard/docs/harness-interface.md#environment-variables),
with their meaning in sonar-delphi:

| Variable | Default | Effect |
|---|---|---|
| `TEST_CLASSES` | *(empty)* | Tests to run (Surefire `-Dtest` syntax, comma- or space-separated). Empty means the whole suite within `TEST_SCOPE`. |
| `TEST_SCOPE` | `all` | When `TEST_CLASSES` is empty: `all` and `unit` both run Surefire's default includes; `it` selects nothing (the module has no Failsafe / `*IT` tests) and exits with code 2. |
| `OUTPUT_DIR` | `/output` | Output directory inside the container. |
| `RUN_ID` | random UUID | `run_id` of every record and of `run.json`. |
| `RUN_LABEL` | *(empty)* | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Level of sonar-delphi's own Log4j 2 loggers (`au.com.integradev.delphi`, which covers `delphi-frontend` too). Other loggers are not affected. |
| `CAPTURE_CONSOLE` | `true` | Capture `System.out`/`System.err` lines as `stdout`/`stderr` records. |
| `MAX_STACK_DEPTH` | `0` | Frames kept per throwable in `exception.stack_trace`; `0` = no limit. |
| `RUNTIME_OPTS` | *(empty)* | Extra options for the test JVM. |

sonar-delphi-specific:

| Variable | Default | Effect |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Level of the Log4j 2 root logger (`sonar-analyzer-commons`, the plugin API, test libraries); `INFO` is upstream's (`slf4j-simple`'s default). `OFF` is accepted. |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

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
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/sonar-delphi/out --extension projects/sonar-delphi/schema/log-record.schema.json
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
# The same without the progress-report threads
jq -r 'select(.session.scope=="test" and .session.attribution=="test_thread") | [.session.key, .seq, .ext.location_id, .message] | @tsv' app-logs.jsonl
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
| `session.id` | One batch per test execution (one method with its `@BeforeEach` and `@AfterEach`), one per test class (between tests, including test-instance construction), one for the JVM (start-up, discovery) |
| `session.class_session_id` | One batch per test class, including everything its tests logged |
| `session.key` | The same test across runs |
| `session.phase` | `before_each` holds the set-up of the sensor's context, `test_body` the sensor run ([SCHEMA.md §4](SCHEMA.md#4-session-mapping)) |
| `session.attribution` | `test_thread` for the test's own thread, `concurrent` for the `ProgressReport` threads |
| `origin.category` / `origin.module` | `app` for sonar-delphi's modules (the module in `origin.module`), `app_library` for `sonar-analyzer-commons` and the other libraries the plugin packages |

For keys: `ext.location_id` is the code location alone; `statement_id` (the standard's key) also
includes the template ([SCHEMA.md §5](SCHEMA.md#5-ext-fields-of-records)).

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint)
               ├─ validates variables, prepares OUTPUT_DIR, tees the console to raw/console.log
               ├─ mvn -o -f sonar-delphi-plugin/pom.xml surefire:test [-Dtest=$TEST_CLASSES]
               │      -Dmaven.test.additionalClasspath=logextract.jar -Dmaven.test.failure.ignore=true
               │      -DargLine="$RUNTIME_OPTS -Djunit.jupiter.extensions.autodetection.enabled=true
               │                 -Dlog4j2.configurationFile=log4j2-sonar-delphi-plugin.xml"
               │
               │   one test JVM (JUnit Platform, Jupiter engine, sequential, alphabetical class order); inside it:
               │     LogExtractListener  (JUnit Platform listener, ServiceLoader) → lifecycle records, current session
               │     PhaseExtension      (Jupiter extension, auto-detected)       → phase_started test_body / after_each
               │     Log4j2JsonlAppender (Log4j 2 plugin LogExtractJsonl)         → log records, backend log4j2
               │     ConsoleCapture      (tees System.out / err)                  → stdout / stderr records
               │     every record: caller from the stack → origin from the class's code source and
               │                   app-classpath-sonar-delphi-plugin.txt → app-logs.jsonl or harness-logs.jsonl
               │   copies surefire-reports to raw/surefire-reports/sonar-delphi-plugin
               └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- The module's main and test classes, and the modules it depends on, are built when the image is
  built; a run only executes `surefire:test`, so nothing is compiled or downloaded.
- The extractor's state (open files, sequence counter, current session) is static and owned by one
  class loader per JVM: a second copy loaded by another class loader stays inactive.
- Sources: [extractor/](extractor) (Java 17), [docker/](docker) (entrypoint, Log4j 2
  configuration), [schema/](schema), [analysis/](analysis) (comparison of runs),
  [Dockerfile](Dockerfile), [Dockerfile.dockerignore](Dockerfile.dockerignore).

## 8. Differences from upstream's test command

Upstream's CI runs `mvn clean install -Pci --batch-mode --no-transfer-progress` on the whole
reactor. The reasons for each difference are in [SCHEMA.md §7](SCHEMA.md#7-decisions).

| Aspect | Upstream | Harness |
|---|---|---|
| Maven goal | `clean install` (compiles, tests, packages every module) | `surefire:test` on `sonar-delphi-plugin`, on classes built in the image, offline (`-o`) |
| Modules tested | Every module; `its` with the `ci` profile | `sonar-delphi-plugin` only |
| Build plug-ins | Spotless `apply`, JaCoCo agent and report | Spotless and JaCoCo skipped |
| Test selection | Surefire's default includes | Same; `-Dtest=$TEST_CLASSES` for a selection |
| Class order | `runOrder` `random` | `runOrder` `alphabetical` |
| Test output | `redirectTestOutputToFile` (per-class files in `target/surefire-reports`) | On the console (`raw/console.log`) |
| Fork reuse | One fork for the module | Same |
| Test classpath | POM dependencies, `slf4j-simple` as the SLF4J binding | `log4j-slf4j-impl` and `log4j-core` instead of `slf4j-simple`; plus `logextract.jar` |
| JVM options | JaCoCo agent (`argLine`) | Jupiter extension auto-detection, the Log4j 2 configuration file, `RUNTIME_OPTS` |
| Logging | `slf4j-simple` defaults: `INFO` and above of every logger to `System.err` | Capture appender only; `au.com.integradev.delphi` at `LOG_LEVEL` (`DEBUG`), root at `INFO` |
| Test failures | Fail the build | Ignored by Maven (`-Dmaven.test.failure.ignore=true`); the exit code comes from the records |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A `TEST_CLASSES` name without wildcard matched no test class. Check the spelling; only classes of `sonar-delphi-plugin` can be selected. |
| Exit 2, `processes` empty in `run.json` | The selection matched no test, so Surefire started no test JVM. |
| Exit 2 with `TEST_SCOPE=it` | The module has no `*IT` tests; use `all` or `unit`. |
| Exit 2, `Unknown LOG_LEVEL` / `TEST_SCOPE`, `MAX_STACK_DEPTH must be a number`, `… must be true or false` | Fix the variable ([section 3](#3-environment-variables)). |
| Exit 3 with a non-zero `maven_exit_code` in `run.json` `ext.phases` | A build or fork error in the Maven invocation; Maven's output is in `raw/console.log`. With `MAVEN_OFFLINE=false` a missing network also ends here. |
| The `… to be indexed` / `… to be analyzed` line sits at another position in `DelphiSensorTest` than in an earlier run | It is logged by a `ProgressReport` thread while the test thread goes on ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)); filter on `session.attribution = "test_thread"` to leave it out. |
| Every test is recorded entirely in `before_each`, without `phase_started` records | `PhaseExtension` was not loaded: check that `junit.jupiter.extensions.autodetection.enabled=true` reaches the test JVM (a `RUNTIME_OPTS` that sets it to `false` turns it off). |
| A class's tests are missing and its container is `FAILED` | Its `@BeforeAll` failed; Jupiter does not report the tests ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| `Sharing is only supported for boot loader classes…` in `raw/console.log` but in no record | The JVM writes it natively when Mockito attaches its agent ([SCHEMA.md §8](SCHEMA.md#8-known-gaps)). |
| Output files owned by root on Linux | The entrypoint hands them to the owner of the mounted directory; if that is root too, `chown` them afterwards. |
| Build fails in the warm-up step | The warm-up run must pass with exit 0; see the build output. Usually a network problem (Maven Central). |
| Build fails with `upstream POM changed`, `… matched N times` or `competing SLF4J binding` | The pinned upstream POMs no longer match the edits of [SCHEMA.md §7](SCHEMA.md#7-decisions); adapt the [Dockerfile](Dockerfile) to the new lines. |
