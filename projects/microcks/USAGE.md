# Usage

How to build the image, run tests, and read the extracted logs. The output follows the LogPath
log-record standard 1.0.0 (`log-record-standard/README.md`, at the root of this repository); the record
format as microcks writes it is summarised in [SCHEMA.md](SCHEMA.md), and what microcks adds to the
standard in [EXTENSION.md](EXTENSION.md).

## 1. Build the image

Run from the **repository root**. The build context is the whole repository, and
`projects/microcks/Dockerfile.dockerignore` trims it.

```bash
tools/build.sh microcks
```

`GIT_COMMIT` is optional; it ends up in `run.json` (`git_commit`), since `.git` is not part of the
build context.

The image contains:

- JDK 25 and Maven 3.9 (`maven:3.9.11-eclipse-temurin-25`), plus a Docker engine for
  Docker-in-Docker
- the Microcks sources (`commons/*`, `webapp`, `samples`), already compiled (main and test classes)
- every Maven dependency and plugin in `/root/.m2`, so tests run with `mvn -o` and nothing is
  downloaded at test time
- the protoc binary cache used by `ProtobufImporter`
- `/opt/logextract/`: `logextract.jar`, `logback-extract.xml`, `run-tests.sh` (the entrypoint) and
  the extension schema `log-record.schema.json`

The first build takes a few minutes, mostly downloading dependencies. Rebuilds after a source
change reuse the dependency layers.

## 2. Run

### Recommended: full fidelity (Docker-in-Docker)

```bash
docker run --rm --privileged \
  -v microcks-test-logs-docker:/var/lib/docker \
  -v "$PWD/data/microcks/out:/output" \
  microcks-test-logs
```

- `--privileged` lets the container run its own Docker daemon. Testcontainers-based tests (every
  `*IT` class, `OAuth2AuthorizeClientProviderTest`) start MongoDB, Keycloak, Postman runtime, gRPC
  and contract-testing demo containers inside it. Their ports are published on the container's
  own `localhost`, as on a developer workstation. Some tests hard-code `http://localhost:<port>`.
- The named volume `microcks-test-logs-docker` caches pulled images between runs. The first run
  pulls them and is slower.
- Output lands in `./out`.

### Alternative: host Docker socket

```bash
docker run --rm \
  -v /var/run/docker.sock:/var/run/docker.sock \
  -v "$PWD/data/microcks/out:/output" \
  microcks-test-logs
```

No privileges are needed, but Testcontainers' containers become siblings of the test container, so
their mapped ports are reached through `host.docker.internal`. The four tests of `TestControllerIT`
that hard-code `localhost:<mapped port>` fail in this mode. Their logs are still captured.

### Without Docker

```bash
docker run --rm -v "$PWD/data/microcks/out:/output" -e TEST_SCOPE=unit microcks-test-logs
```

Unit tests run fine. Tests that need Testcontainers fail (`OAuth2AuthorizeClientProviderTest` is
the one unit test that does).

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

When `TEST_CLASSES` is empty, the **entire test suite** runs: all `*Test` and `*IT` classes of
`commons/util`, `commons/model`, `commons/util-el` and `webapp` (744 tests). It runs in two
Surefire phases. First the unit tests, one JVM per module. Then the integration tests, one fresh
JVM per `*IT` class, as the project's `it` profile does.

### Environment variables

The first block is the standard set every LogPath harness accepts; the second is microcks-specific.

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
| `TEST_MODULES` | `commons/util,commons/model,commons/util-el,webapp` | Maven modules whose tests run. |
| `DOCKER_MODE` | `auto` | `dind`, `socket` or `none`. `auto` picks `socket` if the socket is mounted, else `dind` if privileged, else `none`. |
| `REUSE_FORKS` | `auto` | `auto`: unit tests (`*Test`) share one JVM per module (Maven default, Spring contexts cached across classes), and every `*IT` class gets a fresh JVM, as in the project's own `it`/`coverage` profiles. ITs share a static MongoDB container and leak state into each other otherwise. `true`/`false` force one behaviour for every selected test. With `TEST_CLASSES`, `auto` means `true`. |
| `LOGEXTRACT_HARNESS_LEVEL` | `INFO` | Level of Testcontainers and Spring Test loggers. |
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Root level. Other third-party levels follow the production `logback.xml`. |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

Renamed for the standard (the old names are ignored, with a warning): `LOGEXTRACT_APP_LEVEL` →
`LOG_LEVEL`, `LOGEXTRACT_CAPTURE_CONSOLE` → `CAPTURE_CONSOLE`, `LOGEXTRACT_MAX_STACK_DEPTH` →
`MAX_STACK_DEPTH` (whose default changed from 64 to 0), `TEST_JVM_OPTS` → `RUNTIME_OPTS`.

## 3. Output

```
out/
├── app-logs.jsonl        # application: Microcks code and its runtime libraries (see SCHEMA.md)
├── harness-logs.jsonl    # test classes, test libraries, JDK-only output, lifecycle events
├── run.json              # run manifest: selection, environment, config, processes, counts, exit code
└── raw/
    ├── console.log       # the container's own output (Maven, Surefire, run-tests.sh)
    └── surefire-reports/ # Surefire XML/TXT reports per module, for cross-checking
```

All of it is replaced on every run. Use a different output directory for each run, or the helper
script below.

### Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All tests passed. | true |
| `1` | At least one test or container failed. The logs are complete. | true |
| `2` | Bad selection (unknown `TEST_SCOPE` / `LOG_LEVEL` / `DOCKER_MODE`, a `TEST_CLASSES` name that matches no test) or no test ran. | true |
| `3` | Harness error: a test JVM ended without `plan_finished` (crash, kill), a Maven invocation failed, or the Docker daemon did not start. The output is incomplete; discard it. | false |

## 4. Repeated runs

```bash
WARMUP=true projects/microcks/scripts/run-repeated.sh 5 data/microcks/runs
```

This runs the container (Docker-in-Docker mode) 5 times into `data/microcks/runs/run-1` ..
`run-5`, each with `RUN_LABEL=run-N`, and prints the counts and `complete` flag of each `run.json`. `WARMUP=true` adds one discarded run first, so that image
pulls do not appear only in the first measured run. `START=N` resumes an interrupted series at run N. Arguments after `--` go to `docker run`, for
example `-- -e TEST_SCOPE=unit`.

## 5. Analysis helpers

```bash
# Check an output directory against the standard, the microcks extension and every run invariant
# (pip install jsonschema; runs log-record-standard/tools/validate.py, found at the root of this repository
# or in $LOGPATH_STANDARD)
python3 projects/microcks/analysis/validate.py data/microcks/out

# Compare runs and measure determinism (see DETERMINISM.md)
python3 projects/microcks/analysis/determinism.py data/microcks/runs/run-{1..5} --json report.json
```

Rebuild sessions in Python:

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

## How it works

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
