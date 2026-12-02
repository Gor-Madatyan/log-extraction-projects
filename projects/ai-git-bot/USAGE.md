# ai-git-bot test-log extraction: usage

A self-contained Docker image that holds ai-git-bot, its compiled tests and every dependency. When
the container starts it runs the test classes named in `TEST_CLASSES` (or the whole suite when the
variable is empty) and writes every log line produced during the run as JSON lines:

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of **ai-git-bot application code** and the libraries it runs with (Spring, Hibernate, H2, Tomcat…) |
| `harness-logs.jsonl` | Logs of **test classes**, **test tooling** (JUnit, Spring Test, Mockito, Surefire…) and the JDK alone, plus **test lifecycle events** (start, phase, finish, status, duration, failure) |
| `run.json` | Run manifest: selection, versions, settings, counts, completeness, exit code |
| `raw/` | `console.log` (everything the container printed) and `surefire-reports/` |

The record format is described in [SCHEMA.md](SCHEMA.md). It is the LogPath log-record standard
1.0.0 (`log-record-standard/` at the root of this repository) with the `ai-git-bot/1.0.0` extension.
No ai-git-bot source file or POM is modified: the extractor is injected at test time.

Contents:
[1 Build](#1-build-the-image) ·
[2 Run](#2-run-tests) ·
[3 Variables](#3-environment-variables) ·
[4 Exit codes](#4-exit-codes) ·
[5 Validate](#5-validate-the-output) ·
[6 Reading the logs](#6-reading-the-logs) ·
[7 How it works](#7-how-it-works) ·
[8 Troubleshooting](#8-troubleshooting)

## 1. Build the image

From the **repository root** (`log-extraction-projects/`):

```bash
tools/build.sh ai-git-bot
```

`GIT_COMMIT` is optional and only ends up in `run.json`. The build needs network access (Maven
Central, Debian packages); the containers it produces do not. It takes a few minutes the first time.

The image (`maven:3.9.11-eclipse-temurin-21`, Ubuntu 24.04) contains:

- JDK 21 and Maven 3.9; `git`, `openssh-client`, `python3`, `universal-ctags` (tools the tests call)
- ai-git-bot sources in `/workspace`, compiled (main and test classes), and
  `target/runtime-classpath.txt` (used to tell runtime libraries from test-only ones)
- every Maven dependency and plugin in `/home/appuser/.m2`, so tests run with `mvn -o`
- `/opt/logextract/`: `logextract.jar`, `logback-extract.xml`, `run-tests.sh` (the entrypoint),
  `log-record.schema.json`
- an unprivileged user `appuser` (uid 1000) that runs the tests, as ai-git-bot runs in production

## 2. Run tests

Selected classes (recommended: the full suite has ~350 test classes):

```bash
docker run --rm -v "$PWD/data/ai-git-bot/out:/output" -e TEST_CLASSES="WebhookIntegrationTest,SshEndpointTest" ai-git-bot-test-logs
```

One method, a fully-qualified class, or a Surefire pattern:

```bash
docker run --rm -v "$PWD/data/ai-git-bot/out:/output" -e TEST_CLASSES="BotWebhookServiceTest#isReviewAgainRequest*" ai-git-bot-test-logs
```

```bash
docker run --rm -v "$PWD/data/ai-git-bot/out:/output" -e TEST_CLASSES="org.remus.giteabot.admin.*ControllerTest" ai-git-bot-test-logs
```

Whole suite (no `TEST_CLASSES`), optionally restricted with `TEST_SCOPE`:

```bash
docker run --rm -v "$PWD/data/ai-git-bot/out:/output" ai-git-bot-test-logs
```

```bash
docker run --rm -v "$PWD/data/ai-git-bot/out:/output" -e TEST_SCOPE=unit ai-git-bot-test-logs
```

On a **Linux** host, a bind-mounted directory must be writable by uid 1000, or run the container
as your own user (Docker Desktop on macOS / Windows needs neither):

```bash
docker run --rm --user "$(id -u):$(id -g)" -v "$PWD/data/ai-git-bot/out:/output" -e TEST_CLASSES=SshEndpointTest ai-git-bot-test-logs
```

Existing files in the output directory are replaced at the start of each run.

## 3. Environment variables

Standard variables (same names and meanings in every LogPath harness):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run, comma- or space-separated: simple or fully-qualified class names, `Class#method`, Surefire `-Dtest` patterns (`*`, `!Exclude`). **Empty = whole suite within `TEST_SCOPE`.** A plain class name that matches no test class gives exit code 2. |
| `TEST_SCOPE` | `all` | Only with empty `TEST_CLASSES`. `all`: Surefire's default includes (`Test*`, `*Test`, `*Tests`, `*TestCase`, i.e. what `mvn verify` runs) plus the two `*IT` classes. `unit`: the default includes without `*IntegrationTest` / `*EndToEndTest`. `it`: `*IT`, `*IntegrationTest`, `*EndToEndTest`. ai-git-bot has no formal unit / integration split; this one is by class name. |
| `OUTPUT_DIR` | `/output` | Where the files are written. Mount a volume here. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | Free label stored in `run.json` (e.g. `baseline-1`). |
| `LOG_LEVEL` | `DEBUG` | Level of the `org.remus.giteabot` loggers (`TRACE`, `DEBUG`, `INFO`, `WARN`, `ERROR`). `DEBUG` is what `application.properties` sets in production. |
| `CAPTURE_CONSOLE` | `true` | Record `System.out` / `System.err` lines as `stdout` / `stderr` records. |
| `MAX_STACK_DEPTH` | `0` | Frames kept per throwable in `exception.stack_trace`; 0 = no limit. Dropped frames are counted in `frames_omitted`. |
| `RUNTIME_OPTS` | `-Xmx1g` | Extra options for the test JVM. |

ai-git-bot-specific variables:

| Variable | Default | Meaning |
|---|---|---|
| `LOGEXTRACT_ROOT_LEVEL` | `INFO` | Level of every other logger (Spring, Hibernate, test tooling…). |
| `MAVEN_OFFLINE` | `true` | Run Maven with `-o`. The image already holds every dependency. |

Variables the tests themselves read can be passed the same way, e.g. `GITEA_E2E_URL` /
`GITEA_E2E_TOKEN` (enables `GiteaSshEndToEndTest`) or `TEST_POSTGRES_URL` / `TEST_POSTGRES_USER`
(PostgreSQL database contracts).

## 4. Exit codes

| Code | Meaning | `run.json` `complete` |
|---|---|---|
| `0` | All tests passed. | `true` |
| `1` | At least one test or class failed. The logs are complete. | `true` |
| `2` | Bad selection (unknown class name, bad variable value) or no test ran. | `true` |
| `3` | Harness error (Maven / fork failure, unreadable output, output dir not writable): output is incomplete. | `false` |

Skipped and aborted tests (failed assumptions) do not change the exit code.

## 5. Validate the output

The standard ships a validator that checks the schema and every invariant (sequence numbers,
session tree, lifecycle bracketing, `statement_id`, `run.json` counts):

```bash
pip install jsonschema
```

```bash
python3 log-record-standard/tools/validate.py data/ai-git-bot/out --extension projects/ai-git-bot/schema/log-record.schema.json
```

It prints `OK` (exit 0) or the failed checks. A `timestamp_order` warning is expected (§11 of
SCHEMA.md).

## 6. Reading the logs

`seq` is shared by both files, so the exact emission order is `seq` after merging them. Some
`jq` recipes (run inside the output directory):

```bash
# Outcome of every test: session id, JUnit key, status, duration
jq -c 'select(.lifecycle.event=="test_finished") | {id:.session.id, key:.session.key, status:.lifecycle.status, ms:.lifecycle.duration_ms}' harness-logs.jsonl
```

```bash
# Application log lines per test session (session id, count)
jq -r 'select(.session.scope=="test") | .session.id' app-logs.jsonl | sort | uniq -c
```

```bash
# statement_id sequence of each test session: the log-key sequences for sequence-based anomaly detection
jq -r 'select(.session.scope=="test") | [.session.id, .seq, .statement_id] | @tsv' app-logs.jsonl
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

In Python (pandas), labelling every application line with its test's outcome:

```python
import pandas as pd
app = pd.read_json("app-logs.jsonl", lines=True)
har = pd.read_json("harness-logs.jsonl", lines=True)
sid = lambda df: df["session"].str["id"]
outcome = har[har["lifecycle"].str["event"] == "test_finished"]
outcome = pd.DataFrame({"session_id": sid(outcome), "status": outcome["lifecycle"].str["status"]})
app["session_id"] = sid(app)
labelled = app.merge(outcome, on="session_id", how="left")  # status is NaN for class / process-scope lines
sessions = labelled.sort_values("seq").groupby("session_id")["statement_id"].apply(list)
```

Grouping choices:

| Group by | Gives |
|---|---|
| `session.id` | One batch per test execution (incl. its `@BeforeEach` / `@AfterEach`), one per class container (Spring context start-up, `@BeforeAll`, between tests), one for the process (JVM start, async work outliving the last test, context shutdown) |
| `session.class_session_id` | One batch per test class, including Spring context start-up and class-level set-up |
| `session.key` | The same test across runs |
| `session.id` + `attribution == "test_thread"` | Only what the test's own thread emitted (strict causality) |

## 7. How it works

```
docker run ─► run-tests.sh (entrypoint, as appuser)
                ├─ validates variables, prepares OUTPUT_DIR, tees console to raw/console.log
                ├─ mvn -o surefire:test -Dtest=<selection>
                │     -Dmaven.test.additionalClasspath=logextract.jar
                │     -DargLine="-Dlogging.config=logback-extract.xml -Djunit.jupiter.extensions.autodetection.enabled=true …"
                │        test JVM ─┬─ LogExtractListener  (JUnit Platform listener)  → lifecycle records, current session
                │                  ├─ PhaseExtension      (Jupiter extension)        → phase_started records
                │                  ├─ JsonlAppender       (only Logback appender)    → log records
                │                  └─ ConsoleCapture      (tees System.out / err)    → stdout / stderr records
                │                     every record: caller from the stack → origin from the class's code source
                │                                   → app-logs.jsonl or harness-logs.jsonl
                └─ RunManifest: reads both files, writes run.json, returns the exit code
```

- Main and test classes are compiled when the image is built; a run only executes
  `surefire:test`, so it starts quickly and nothing is downloaded.
- Spring Boot re-initialises Logback when a test context starts; `-Dlogging.config` makes it
  re-apply the extractor's configuration, and the output files survive the reset.
- `-Dlogging.level.org.remus.giteabot=$LOG_LEVEL` is passed as a system property so it wins over
  `application.properties`.
- Source layout: [extractor/](extractor) (Java, 10 classes), [docker/](docker)
  (`run-tests.sh`, `logback-extract.xml`), [schema/](schema), [Dockerfile](Dockerfile) and
  [Dockerfile.dockerignore](Dockerfile.dockerignore); repeated runs and their comparison:
  [scripts/run-repeated.sh](scripts/run-repeated.sh) and [analysis/determinism.py](analysis/determinism.py)
  (see [DETERMINISM.md](DETERMINISM.md)).

## 8. Troubleshooting

| Symptom | Cause / fix |
|---|---|
| Exit 3, `OUTPUT_DIR … is not writable by uid 1000` | Linux bind mount owned by another user: add `--user "$(id -u):$(id -g)"` or `chmod` the directory. |
| Exit 2, `run.json` `ext.unmatched_selection` not empty | A name in `TEST_CLASSES` matched no test class. Check spelling; simple names are matched against the class's simple name. |
| Exit 3 with `maven_exit_code` ≠ 0 in `run.json` | The test JVM crashed or Maven failed; see `raw/console.log` and `raw/surefire-reports/*.dump*`. Raise memory with `RUNTIME_OPTS=-Xmx2g`. |
| Few application records in a class | `LOG_LEVEL` too high, or the class reuses a Spring context started by an earlier class (SCHEMA.md §6). |
| Tests aborted with `no sandbox pool is provisioned for this run` | Expected: the image, like the project's CI, provisions no execute-code sandbox pool. |
