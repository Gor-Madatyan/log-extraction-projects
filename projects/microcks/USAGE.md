# microcks: usage

How to build the image, run tests, and read the extracted logs. The output follows the
[log-record standard](../../log-record-standard/README.md) 1.0.0; what microcks adds to it is in
[SCHEMA.md](SCHEMA.md). Commands are run from the repository root.

## 1. Build the image

```bash
tools/build.sh microcks
```

The build context is `projects/microcks/`; the upstream sources come from the pinned checkout in
`work/microcks/src`, passed as the named context `upstream` ([tools/build.sh](../../tools/build.sh)
fetches it when needed). `tools/build.sh` also passes the pinned commit as `GIT_COMMIT`, which ends
up in `run.json` (`git_commit`), since `.git` is not part of the build context.

The image `microcks-test-logs` contains:

- JDK 25 and Maven 3.9 (`maven:3.9.11-eclipse-temurin-25`)
- the sources of the modules in scope ([FINDINGS.md](FINDINGS.md#9-decision)), already compiled
  (main and test classes), the runtime classpath of each, and the POMs of the other reactor modules
- every Maven dependency and plugin in `/root/.m2`, so tests run with `mvn -o` and nothing is
  downloaded for the build at test time
- `/opt/logextract/`: `logextract.jar`, `logback-extract.xml`, `run-tests.sh` (the entrypoint) and
  the extension schema `log-record.schema.json`

Network: the build downloads the Maven dependencies and plugins, and its warm-up run (a few
unit-test classes, online) loads Surefire's JUnit Platform provider into the image
([Dockerfile](Dockerfile)). Rebuilds after a change of the Microcks sources reuse the dependency
layers.

## 2. Run tests

The tests need no Docker daemon and no privileges:

```bash
docker run --rm -v "$PWD/data/microcks/out:/output" microcks-test-logs
```

### Selecting tests

`TEST_CLASSES` takes Surefire `-Dtest` syntax: comma- or space-separated simple or fully-qualified
class names, wildcards, and `Class#method`. A class name without wildcard that matches no test class
makes the run exit with code 2 (listed in `run.json` under `ext.unmatched_selection`).

```bash
# Two classes
docker run --rm -v "$PWD/data/microcks/out:/output" -e TEST_CLASSES=TemplateEngineTest,OpenAPISchemaValidatorTest microcks-test-logs

# One method, plus every class of a package
docker run --rm -v "$PWD/data/microcks/out:/output" \
  -e TEST_CLASSES='TemplateEngineTest#testSimpleTemplate,io/github/microcks/util/graphql/*' \
  microcks-test-logs
```

The harness has no representative selection file (`scripts/sample-classes.txt`).

### Whole suite

When `TEST_CLASSES` is empty, the whole suite runs: every `*Test` class of the modules in
`TEST_MODULES`, in one Surefire invocation, one JVM per module.

`tools/run.sh` and `tools/run-repeated.sh` take their defaults from [run.env](run.env): the whole
suite. Repeated runs for the determinism study are in
[DETERMINISM.md](DETERMINISM.md#7-reproducing).

### Output

```
out/
├── app-logs.jsonl        # application: Microcks code and its runtime libraries
├── harness-logs.jsonl    # test classes, test libraries, JDK-only output, lifecycle events
├── run.json              # run manifest: selection, environment, config, processes, counts, exit code
└── raw/
    ├── console.log       # the container's own output (Maven, Surefire, run-tests.sh)
    └── surefire-reports/ # Surefire XML/TXT reports per module, for cross-checking
```

All of it is replaced on every run. Use a different output directory for each run you want to keep.

## 3. Environment variables

The [standard variables](../../log-record-standard/docs/harness-interface.md#environment-variables),
with their meaning in microcks:

| Variable | Default | Effect |
|---|---|---|
| `TEST_CLASSES` | *(empty)* | Tests to run (Surefire `-Dtest` syntax, comma- or space-separated). Empty means the whole suite within `TEST_SCOPE`. |
| `TEST_SCOPE` | `all` | When `TEST_CLASSES` is empty: `all` and `unit` both run every `*Test` class (the default Maven suite); `it` (`*IT`) runs nothing, since the modules in scope have no `*IT` class, and exits with code 2. |
| `OUTPUT_DIR` | `/output` | Output directory inside the container. |
| `RUN_ID` | random UUID | `run_id` of every record and of `run.json`. |
| `RUN_LABEL` | *(empty)* | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Level of the `io.github.microcks` loggers (application and test classes). |
| `CAPTURE_CONSOLE` | `true` | Capture `System.out`/`System.err` lines as `stdout`/`stderr` records. |
| `MAX_STACK_DEPTH` | `0` | Frames kept per throwable in `exception.stack_trace`; `0` = no limit. Dropped frames are counted in `exception.frames_omitted`. |
| `RUNTIME_OPTS` | `-Xmx1g` | Extra options for the test JVMs. |

microcks-specific:

| Variable | Default | Effect |
|---|---|---|
| `TEST_MODULES` | the modules in scope ([FINDINGS.md](FINDINGS.md#9-decision)) | Comma-separated Maven modules whose tests run. |
| `LOGEXTRACT_HARNESS_LEVEL` | `INFO` | Level of the test-tooling loggers. |
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Root level. Other third-party levels follow the production `logback.xml`. |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

Renamed for the standard (the old names are ignored, with a warning): `LOGEXTRACT_APP_LEVEL` →
`LOG_LEVEL`, `LOGEXTRACT_CAPTURE_CONSOLE` → `CAPTURE_CONSOLE`, `LOGEXTRACT_MAX_STACK_DEPTH` →
`MAX_STACK_DEPTH` (whose default changed from 64 to 0), `TEST_JVM_OPTS` → `RUNTIME_OPTS`.

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All tests passed. | true |
| `1` | At least one test or container failed. The logs are complete. | true |
| `2` | Bad selection (unknown `TEST_SCOPE` / `LOG_LEVEL`, a `MAX_STACK_DEPTH` that is not a number, a `TEST_CLASSES` name that matches no test) or no test ran. | true |
| `3` | Harness error: a test JVM ended without `plan_finished` (crash, kill) or a Maven invocation failed. The output is incomplete; discard it. | false |

## 5. Validate the output

The standard's validator checks every record against the schemas, `run.json` against the manifest
schema, and every [invariant](../../log-record-standard/docs/conformance.md#invariants). The tools
folder is a uv project, which installs `jsonschema` itself:

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/microcks/out --extension projects/microcks/schema/log-record.schema.json
```

It prints `OK` or the failed checks. The expected warning is `timestamp_order`, explained in the
[known gaps](SCHEMA.md#known-gaps).

`tools/run.sh --validate` uses the project's own wrapper, [analysis/validate.py](analysis/validate.py),
which runs the same validator with the same extension schema in the Python that starts it. Without
`jsonschema` installed in that Python, the validator skips the schema checks:

```bash
python3 projects/microcks/analysis/validate.py data/microcks/out
```

## 6. Reading the logs

`seq` is shared by both files within a process, and processes run one after another, so the total
order of a run is `(process.started_at, seq)` after merging the two files. Some `jq` recipes, run in
the output directory:

```bash
# Outcome of every test session
jq -c 'select(.lifecycle.event=="test_finished") | {id:.session.id, key:.session.key, status:.lifecycle.status}' harness-logs.jsonl

# statement_id sequence of every test session (log-key sequences for sequence models)
jq -r 'select(.session.scope=="test") | [.session.id, .statement_id] | @tsv' app-logs.jsonl

# Application log sessions of failed tests only
jq -r 'select(.lifecycle.event=="test_finished" and .lifecycle.status=="FAILED") | .session.id' harness-logs.jsonl > failed.txt
jq -c --rawfile ids failed.txt 'select(.session.id as $s | $ids | contains($s))' app-logs.jsonl

# All application logs of one test, in emission order
jq -c 'select(.test.method=="testValidateJsonFailure")' app-logs.jsonl
```

In Python, rebuilding the sessions of both files in emission order, with each test's outcome and its
number of application records:

```python
import json, collections
sessions = collections.defaultdict(list)
for f in ("app-logs.jsonl", "harness-logs.jsonl"):
    for line in open(f):
        r = json.loads(line)
        sessions[r["session"]["id"]].append(r)
for sid, recs in sessions.items():
    recs.sort(key=lambda r: (r["process"]["started_at"], r["seq"]))
    end = next((r for r in recs if (r["lifecycle"] or {}).get("event") == "test_finished"), None)
    app = [r for r in recs if r["stream"] == "app"]
    print(recs[0]["session"]["key"], end and end["lifecycle"]["status"], len(app), "app records")
```

Grouping choices:

| Group by | Gives |
|---|---|
| `session.id` | One batch per test execution (one parameterised invocation, with its `@BeforeEach` / `@AfterEach`), one per test class or nested class (class set-up, between tests), one per parameterised method, one per JVM (start-up, shutdown) |
| `session.class_session_id` | One batch per outermost test class, including everything its tests and nested classes logged |
| `session.key` | The same test across runs |
| `session.attribution` | `test_thread` keeps only what the test's own thread logged; `concurrent` records come from other threads ([session mapping](SCHEMA.md#session-mapping)) |

## 7. How it works

```
docker run ──► run-tests.sh ──► mvn -o surefire:test -pl <modules>
                                  │  -Dmaven.test.additionalClasspath=logextract.jar
                                  │  -DargLine="-Dlogback.configurationFile=… -Dlogging.config=…
                                  │             -Djunit.jupiter.extensions.autodetection.enabled=true"
                                  ▼
                  forked test JVM (one per module)
     ┌──────────────────────────────────────────────────────────────────────────────────────┐
     │ LogExtractListener (JUnit Platform, ServiceLoader) → current session + lifecycle     │
     │ PhaseExtension (Jupiter, auto-detected)            → phase_started test_body/after_each│
     │ JsonlAppender (Logback, all loggers; JUL bridged)  → log records                     │
     │ ConsoleCapture (System.out/err tee)                → stdout / stderr records         │
     │ Recorder: stack walk → origin category → app-logs.jsonl | harness-logs.jsonl         │
     └──────────────────────────────────────────────────────────────────────────────────────┘
                                  │
                        after Maven: RunManifest (java -cp logextract.jar) → run.json, exit code
```

- **No Microcks source or POM is modified.** The extractor jar is added only to the Surefire
  test classpath. The logging configuration is replaced only through system properties.
- `-Dlogging.config` makes Spring Boot apply the extraction Logback configuration (instead of
  `logback-test.xml`) when it re-initialises logging for each application context.
- The extractor's own state (open files, sequence counter, current session) is static, so it
  survives those Logback re-initialisations.
- `java.util.logging` is bridged to SLF4J.

The extractor sources are in [extractor/](extractor/). It is a standalone Maven project, built
inside the image.

## 8. Differences from upstream's test command

Upstream's CI runs `mvn -B clean install`, then `mvn -Pit test` in `webapp`. The reasons for each
difference are in [SCHEMA.md](SCHEMA.md#differences-from-upstreams-test-command).

| Aspect | Upstream | Harness |
|---|---|---|
| Maven goal | `clean install` / `test` (compiles) | `surefire:test` on classes compiled in the image, offline (`-o`) |
| Modules | Every reactor module | `TEST_MODULES`, the modules in scope; `webapp` excluded, so no `-Pit` run |
| Test selection | `*Test` by default, `*IT` with `-Pit` | `*Test` (POM includes); `-Dtest=$TEST_CLASSES` for a selection |
| Fork reuse | Default `reuseForks=true` | Same |
| Test classpath | POM dependencies | Plus `logextract.jar` (`-Dmaven.test.additionalClasspath`) |
| Logging | `logback-test.xml` (root `ERROR`, `io.github.microcks` `INFO`) | [docker/logback-extract.xml](docker/logback-extract.xml) through `-DargLine` (`io.github.microcks` at `LOG_LEVEL`) |
| JUnit extensions | As declared | Auto-detection on, for `PhaseExtension` |
| Test failures | Fail the build | Ignored by Maven (`-Dmaven.test.failure.ignore=true`, `-fae`); the exit code comes from the records |
| Spotless, git hooks | Run | Skipped |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A `TEST_CLASSES` name without wildcard matched no test class of `TEST_MODULES`, for example a class of `webapp`, which is not in scope. |
| Exit 2 with `TEST_SCOPE=it` | The modules in scope have no `*IT` class; use `all` or `unit`. |
| Exit 2, `Unknown LOG_LEVEL` / `TEST_SCOPE` or `MAX_STACK_DEPTH must be a number` | Fix the variable ([section 3](#3-environment-variables)). |
| Warning `<NAME> is no longer read; use <NEW NAME>` | An old variable name; see the renamed variables in [section 3](#3-environment-variables). |
| Exit 3 with a non-zero `maven_exit_code` in `run.json` `ext.phases` | A build or fork error in that Surefire invocation; Maven's output is in `raw/console.log`. |
| Validator tests with `raw.githubusercontent.com` base URIs fail | They need network access and the remote files ([SCHEMA.md](SCHEMA.md#known-gaps)). |
