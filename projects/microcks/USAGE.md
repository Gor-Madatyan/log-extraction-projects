# Usage

How to build the image, run tests, and read the extracted logs. The record format is described in
[SCHEMA.md](SCHEMA.md).

## 1. Build the image

Run from the **repository root**. The build context is the whole repository, and
`log-extraction/Dockerfile.dockerignore` trims it.

```bash
docker build -f log-extraction/Dockerfile -t microcks-test-logs .
```

The image contains:

- JDK 25 and Maven 3.9 (`maven:3.9.11-eclipse-temurin-25`), plus a Docker engine for
  Docker-in-Docker
- the Microcks sources (`commons/*`, `webapp`, `samples`), already compiled (main and test classes)
- every Maven dependency and plugin in `/root/.m2`, so tests run with `mvn -o` and nothing is
  downloaded at test time
- the protoc binary cache used by `ProtobufImporter`
- `/opt/logextract/`: `logextract.jar`, `logback-extract.xml`, `run-tests.sh` (the entrypoint) and
  the JSON Schema

The first build takes a few minutes, mostly downloading dependencies. Rebuilds after a source
change reuse the dependency layers.

## 2. Run

### Recommended: full fidelity (Docker-in-Docker)

```bash
docker run --rm --privileged \
  -v microcks-test-logs-docker:/var/lib/docker \
  -v "$PWD/out:/output" \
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
  -v "$PWD/out:/output" \
  microcks-test-logs
```

No privileges are needed, but Testcontainers' containers become siblings of the test container, so
their mapped ports are reached through `host.docker.internal`. The four tests of `TestControllerIT`
that hard-code `localhost:<mapped port>` fail in this mode. Their logs are still captured.

### Without Docker

```bash
docker run --rm -v "$PWD/out:/output" -e TEST_SCOPE=unit microcks-test-logs
```

Unit tests run fine. Tests that need Testcontainers fail.

### Selecting tests

`TEST_CLASSES` takes Surefire `-Dtest` syntax: comma-separated simple or fully-qualified class
names, wildcards, and `Class#method`.

```bash
# Two classes
docker run --rm -v "$PWD/out:/output" -e TEST_CLASSES=URIBuilderTest,OpenAPIImporterTest microcks-test-logs

# One method, plus every class of a package
docker run --rm -v "$PWD/out:/output" \
  -e TEST_CLASSES='ServiceServiceTest#testImportServiceDefinition,io/github/microcks/util/graphql/*' \
  microcks-test-logs
```

When `TEST_CLASSES` is empty, the **entire test suite** runs: all `*Test` and `*IT` classes of
`commons/util`, `commons/model`, `commons/util-el` and `webapp` (744 tests). It runs in two
Surefire phases. First the unit tests, one JVM per module. Then the integration tests, one fresh
JVM per `*IT` class, as the project's `it` profile does.

### Environment variables

| Variable | Default | Effect |
|---|---|---|
| `TEST_CLASSES` | *(empty)* | Tests to run (Surefire `-Dtest` syntax). Empty means the whole suite. |
| `TEST_SCOPE` | `all` | When `TEST_CLASSES` is empty: `all` (`*Test` + `*IT`), `unit` (`*Test`, the default Maven suite), `it` (`*IT`). |
| `TEST_MODULES` | `commons/util,commons/model,commons/util-el,webapp` | Maven modules whose tests run. |
| `RUN_ID` | random UUID | `run_id` written in every record. |
| `RUN_LABEL` | *(empty)* | `run_label` written in every record. |
| `OUTPUT_DIR` | `/output` | Output directory inside the container. |
| `DOCKER_MODE` | `auto` | `dind`, `socket` or `none`. `auto` picks `socket` if the socket is mounted, else `dind` if privileged, else `none`. |
| `REUSE_FORKS` | `auto` | `auto`: unit tests (`*Test`) share one JVM per module (Maven default, Spring contexts cached across classes), and every `*IT` class gets a fresh JVM, as in the project's own `it`/`coverage` profiles. ITs share a static MongoDB container and leak state into each other otherwise. `true`/`false` force one behaviour for every selected test. With `TEST_CLASSES`, `auto` means `true`. |
| `TEST_JVM_OPTS` | `-Xmx1g` | Extra options for the test JVMs. |
| `LOGEXTRACT_APP_LEVEL` | `DEBUG` | Level of the `io.github.microcks` loggers. |
| `LOGEXTRACT_HARNESS_LEVEL` | `INFO` | Level of Testcontainers and Spring Test loggers. |
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Root level. Other third-party levels follow the production `logback.xml`. |
| `LOGEXTRACT_MAX_STACK_DEPTH` | `64` | Frames kept per exception in `throwable.stack`. |
| `LOGEXTRACT_CAPTURE_CONSOLE` | `true` | Capture `System.out`/`System.err` lines as `stdout`/`stderr` records. |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. |

## 3. Output

```
out/
├── app-logs.jsonl        # application log statements (see SCHEMA.md)
├── harness-logs.jsonl    # test classes, test libraries, lifecycle events
├── run-info.json         # run id, selection, phases, timings, record counts, test outcome counts
└── surefire-reports/     # Surefire XML/TXT reports per module, for cross-checking
```

Both JSONL files are recreated on every run. Use a different output directory for each run, or the
helper script below.

The container's exit code is Maven's, which is `0` even when tests fail
(`-Dmaven.test.failure.ignore=true`). Test outcomes are in `run-info.json` and in the `lifecycle`
records.

## 4. Repeated runs

```bash
WARMUP=true log-extraction/scripts/run-repeated.sh 5 log-extraction/runs
```

This runs the container (Docker-in-Docker mode) 5 times into `log-extraction/runs/run-1` ..
`run-5`, each with `RUN_LABEL=run-N`. `WARMUP=true` adds one discarded run first, so that image
pulls do not appear only in the first measured run. `START=N` resumes an interrupted series at run N. Arguments after `--` go to `docker run`, for
example `-- -e TEST_SCOPE=unit`.

## 5. Analysis helpers

```bash
# Validate records against the JSON Schema and check file routing (pip install jsonschema)
python3 log-extraction/analysis/validate.py out/app-logs.jsonl out/harness-logs.jsonl

# Compare runs and measure determinism (see DETERMINISM.md)
python3 log-extraction/analysis/determinism.py log-extraction/runs/run-{1..5} --json report.json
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
    recs.sort(key=lambda r: (r["jvm"]["started_at"], r["seq"]))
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
     │ PhaseExtension (Jupiter, auto-detected)            → before_each / test / after_each │
     │ JsonlAppender (Logback, all loggers; JUL bridged)  → log records                     │
     │ ConsoleCapture (System.out/err tee)                → stdout / stderr records         │
     │ Recorder: stack walk → origin category → app-logs.jsonl | harness-logs.jsonl         │
     └──────────────────────────────────────────────────────────────────────────────────────┘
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
