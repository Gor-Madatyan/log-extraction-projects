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

- JDK 25 and Maven 3.9 (`maven:3.9.11-eclipse-temurin-25`), plus a Docker engine for
  Docker-in-Docker
- the Microcks sources needed by the tests (`commons/*`, `webapp`, `samples`), already compiled
  (main and test classes), and the runtime classpath of each module
- every Maven dependency and plugin in `/root/.m2`, so tests run with `mvn -o` and nothing is
  downloaded for the build at test time
- the protoc binary cache used by `ProtobufImporter`
- `/opt/logextract/`: `logextract.jar`, `logback-extract.xml`, `run-tests.sh` (the entrypoint) and
  the extension schema `log-record.schema.json`

Network: the build downloads the Maven dependencies and plugins and the Docker engine packages, and
its warm-up run (a few unit-test classes, online) loads Surefire's JUnit Platform provider and the
protoc binary cache into the image ([Dockerfile](Dockerfile)). Rebuilds after a change of the
Microcks sources reuse the dependency layers.

## 2. Run tests

### Docker modes

Testcontainers-based tests (every `*IT` class and `OAuth2AuthorizeClientProviderTest`) need a Docker
daemon. `DOCKER_MODE=auto` (the default) picks the host socket if it is mounted, else a daemon inside
the container if the container is privileged, else none.

Recommended, full fidelity (Docker-in-Docker):

```bash
docker run --rm --privileged \
  -v microcks-test-logs-docker:/var/lib/docker \
  -v "$PWD/data/microcks/out:/output" \
  microcks-test-logs
```

- `--privileged` lets the container run its own Docker daemon. The Testcontainers-based tests start
  MongoDB, Keycloak, Postman runtime, gRPC and contract-testing demo containers inside it. Their
  ports are published on the container's own `localhost`, as on a developer workstation, which
  tests that hard-code `http://localhost:<port>` rely on.
- The named volume `microcks-test-logs-docker` caches pulled images between runs. The first run
  pulls them and is slower.

Alternative, the host's Docker socket:

```bash
docker run --rm \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -v "$PWD/data/microcks/out:/output" \
  microcks-test-logs
```

No privileges are needed, but Testcontainers' containers become siblings of the test container, so
their mapped ports are reached through `host.docker.internal`. The four tests of `TestControllerIT`
that hard-code `localhost:<mapped port>` fail in this mode. Their logs are still captured.

Without Docker:

```bash
docker run --rm -v "$PWD/data/microcks/out:/output" -e TEST_SCOPE=unit microcks-test-logs
```

The unit tests run; `OAuth2AuthorizeClientProviderTest`, the one unit test that needs Testcontainers,
fails.

### Selecting tests

`TEST_CLASSES` takes Surefire `-Dtest` syntax: comma- or space-separated simple or fully-qualified
class names, wildcards, and `Class#method`. A class name without wildcard that matches no test class
makes the run exit with code 2 (listed in `run.json` under `ext.unmatched_selection`).

```bash
# Two classes
docker run --rm -v "$PWD/data/microcks/out:/output" -e TEST_CLASSES=URIBuilderTest,OpenAPIImporterTest microcks-test-logs

# One method, plus every class of a package
docker run --rm -v "$PWD/data/microcks/out:/output" \
  -e TEST_CLASSES='ServiceServiceTest#testImportServiceDefinition,io/github/microcks/util/graphql/*' \
  microcks-test-logs
```

The harness has no representative selection file (`scripts/sample-classes.txt`).

### Whole suite

When `TEST_CLASSES` is empty, the whole suite within `TEST_SCOPE` runs: all `*Test` and `*IT` classes
of `commons/util`, `commons/model`, `commons/util-el` and `webapp`. It runs in two Surefire phases:
first the unit tests, one JVM per module, then the integration tests, one fresh JVM per `*IT` class,
as the project's `it` profile does.

`tools/run.sh` and `tools/run-repeated.sh` take their defaults from [run.env](run.env): the whole
suite, with the Docker-in-Docker arguments above. Repeated runs for the determinism study are in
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
| `TEST_SCOPE` | `all` | When `TEST_CLASSES` is empty: `all` (`*Test` + `*IT`), `unit` (`*Test`, the default Maven suite), `it` (`*IT`). |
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
| `TEST_MODULES` | `commons/util,commons/model,commons/util-el,webapp` | Maven modules whose tests run. |
| `DOCKER_MODE` | `auto` | `dind`, `socket` or `none`. `auto` picks `socket` if the socket is mounted, else `dind` if privileged, else `none`. |
| `REUSE_FORKS` | `auto` | `auto`: unit tests (`*Test`) share one JVM per module (Maven default, Spring contexts cached across classes), and every `*IT` class gets a fresh JVM, as in the project's own `it` / `coverage` profiles. `true` / `false` force one behaviour for every selected test. With `TEST_CLASSES`, `auto` means `true`. |
| `LOGEXTRACT_HARNESS_LEVEL` | `INFO` | Level of the Testcontainers and Spring Test loggers. |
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
| `2` | Bad selection (unknown `TEST_SCOPE` / `LOG_LEVEL` / `DOCKER_MODE`, a `MAX_STACK_DEPTH` that is not a number, a `TEST_CLASSES` name that matches no test) or no test ran. | true |
| `3` | Harness error: a test JVM ended without `plan_finished` (crash, kill), a Maven invocation failed, or the Docker daemon did not start. The output is incomplete; discard it. | false |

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
jq -c 'select(.test.method=="testSimpleOpenAPIImportYAML")' app-logs.jsonl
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
| `session.attribution` | `test_thread` keeps only what the test's own thread logged; `concurrent` records come from server, async and driver threads ([known gaps](SCHEMA.md#known-gaps)) |

## 7. How it works

```
docker run ──► run-tests.sh ──► (optional) dockerd ──► mvn -o surefire:test -pl <modules>   (per phase)
                                                         │  -Dmaven.test.additionalClasspath=logextract.jar
                                                         │  -DargLine="-Dlogback.configurationFile=… -Dlogging.config=…
                                                         │             -Djunit.jupiter.extensions.autodetection.enabled=true"
                                                         ▼
                  forked test JVM (one per module; one per class for *IT)
     ┌──────────────────────────────────────────────────────────────────────────────────────┐
     │ LogExtractListener (JUnit Platform, ServiceLoader) → current session + lifecycle     │
     │ PhaseExtension (Jupiter, auto-detected)            → phase_started test_body/after_each│
     │ JsonlAppender (Logback, all loggers; JUL bridged)  → log records                     │
     │ ConsoleCapture (System.out/err tee)                → stdout / stderr records         │
     │ Recorder: stack walk → origin category → app-logs.jsonl | harness-logs.jsonl         │
     └──────────────────────────────────────────────────────────────────────────────────────┘
                                                         │
                        after the last phase: RunManifest (java -cp logextract.jar) → run.json, exit code
```

- **No Microcks source or POM is modified.** The extractor jar is added only to the Surefire
  test classpath. The logging configuration is replaced only through system properties.
- `-Dlogging.config` makes Spring Boot apply the extraction Logback configuration (instead of
  `logback-test.xml`) when it re-initialises logging for each application context.
- The extractor's own state (open files, sequence counter, current session) is static, so it
  survives those Logback re-initialisations.
- `java.util.logging` is bridged to SLF4J (gRPC and the JDK HTTP client use it).

The extractor sources are in [extractor/](extractor/). It is a standalone Maven project, built
inside the image.

## 8. Differences from upstream's test command

Upstream's CI runs `mvn -B clean install`, then `mvn -Pit test` in `webapp`. The reasons for each
difference are in [SCHEMA.md](SCHEMA.md#differences-from-upstreams-test-command).

| Aspect | Upstream | Harness |
|---|---|---|
| Maven goal | `clean install` / `test` (compiles) | `surefire:test` on classes compiled in the image, offline (`-o`) |
| Modules | Every reactor module | `TEST_MODULES` |
| Test selection | `*Test` by default, `*IT` with `-Pit` | Unit phase, then `-Dtest=*IT` (`TEST_SCOPE=all`); `-Dtest=$TEST_CLASSES` for a selection |
| Fork reuse | Default `reuseForks=true`; `false` in the `it` profile | Same, through `-DreuseForks` (`REUSE_FORKS=auto`) |
| Test classpath | POM dependencies | Plus `logextract.jar` (`-Dmaven.test.additionalClasspath`) |
| Logging | `logback-test.xml` (root `ERROR`, `io.github.microcks` `INFO`) | [docker/logback-extract.xml](docker/logback-extract.xml) through `-DargLine` (`io.github.microcks` at `LOG_LEVEL`) |
| JUnit extensions | As declared | Auto-detection on, for `PhaseExtension` |
| Test failures | Fail the build | Ignored by Maven (`-Dmaven.test.failure.ignore=true`, `-fae`); the exit code comes from the records |
| Spotless, git hooks | Run | Skipped |
| Docker for Testcontainers | The host's daemon | A daemon inside the container, or the host's socket |
| Fuzz tests | `-Pfuzz` | Not run |

## 9. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 3, console shows `Docker-in-Docker daemon did not start` | The daemon inside the container could not start; the last lines of its log follow the message. Run with `--privileged` (see [Docker modes](#docker-modes)). |
| Warning `no Docker daemon; Testcontainers-based tests will fail`, and the `*IT` classes fail | `DOCKER_MODE` resolved to `none`: the container is neither privileged nor given the host's socket. |
| `TestControllerIT` fails with the host socket | Its tests hard-code `localhost:<mapped port>`, which the sibling containers do not serve. Use Docker-in-Docker. |
| The first Docker-in-Docker run is slow | It pulls the Testcontainers images; the named volume on `/var/lib/docker` keeps them for later runs. |
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A `TEST_CLASSES` name without wildcard matched no test class of `TEST_MODULES`. |
| Exit 2, `Unknown LOG_LEVEL` / `TEST_SCOPE` / `DOCKER_MODE` or `MAX_STACK_DEPTH must be a number` | Fix the variable ([section 3](#3-environment-variables)). |
| Warning `<NAME> is no longer read; use <NEW NAME>` | An old variable name; see the renamed variables in [section 3](#3-environment-variables). |
| Exit 3 with a non-zero `maven_exit_code` in `run.json` `ext.phases` | A build or fork error in that Surefire invocation; Maven's output is in `raw/console.log`. |
| Tests that download from `gitlab.com` or `raw.githubusercontent.com` fail | They need network access and the remote files ([SCHEMA.md](SCHEMA.md#known-gaps)). |
