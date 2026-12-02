# Test-execution log extraction for pf4j

Runs pf4j's JUnit tests in a Docker container and writes every log record produced during the run in the
**LogPath log-record standard 1.0.0** format, extension `pf4j/1.0.0`:

| File | Contents |
|---|---|
| `app-logs.jsonl` | Records from pf4j's own log statements (SLF4J calls made by classes in `pf4j/src/main`) and from its runtime libraries. |
| `harness-logs.jsonl` | Everything else: lifecycle events (process, plan, container and test start/finish, phase changes, skips), `System.out`/`System.err` lines from test classes, and output from JUnit or other test libraries. |
| `run.json` | Run manifest, written last: selection, settings, environment, counts, exit code, `complete`. |

The standard, in `log-record-standard/` at the root of this repository, defines every field.
[EXTENSION.md](EXTENSION.md) lists what pf4j adds to it: origin rules, process model, known gaps.
[`schema/log-record.md`](schema/log-record.md) is a short guide to the output, and
[`schema/log-record.schema.json`](schema/log-record.schema.json) is the extension schema (it `$ref`s the base
schema). [docker.md](docker.md) is the usage guide for the image.

## Build and run

From the repository root:

```bash
tools/build.sh pf4j
```

Run the entire suite (Surefire's and Failsafe's default test classes):

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" pf4j-test-logs
```

Run selected test classes:

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" -e TEST_CLASSES="DefaultPluginManagerTest,org.pf4j.LoadPluginsTest" pf4j-test-logs
```

`TEST_CLASSES` takes comma- or space-separated names. Each name can be:

- a simple class name (`LoadPluginsTest`)
- a fully qualified class name
- a single method, as `Class#method`

Unknown or ambiguous names stop the run before any test starts. Names passed as container arguments override the variable.

### Variables

The standard variables (standard section 11):

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty (whole suite) | Tests to run. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all`, `unit` (Surefire patterns: `Test*`, `*Test`, `*Tests`, `*TestCase`) or `it` (Failsafe patterns: `IT*`, `*IT`, `*ITCase`). |
| `OUTPUT_DIR` | `/output` | Where the three files are written. Existing files are replaced. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json`, e.g. `det-run-3`. |
| `LOG_LEVEL` | `DEBUG` | Minimum SLF4J level. `DEBUG` matches the project's own test configuration (`simplelogger.properties`); set `TRACE` to capture everything. |
| `CAPTURE_CONSOLE` | `true` | Capture `System.out` / `System.err` lines as records. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable (and per cause); dropped frames are counted in `exception.frames_omitted`. With `0`, `stack_trace` is exactly `printStackTrace()`. |
| `RUNTIME_OPTS` | empty | Extra JVM options, e.g. `-Xmx1g`. |

pf4j-specific:

| Variable | Default | Meaning |
|---|---|---|
| `LOG_ECHO` | `false` | Also print captured stdout/stderr lines to the console. |
| `GIT_COMMIT` | build argument | Commit recorded in `run.json`. |
| `PROJECT_VERSION` | from the pom, at build time | Version recorded in `run.json`. |

Renamed from the pre-standard harness: `LOG_OUTPUT_DIR` (`/logs`) is now `OUTPUT_DIR` (`/output`), and
`JAVA_OPTS` is now `RUNTIME_OPTS`. The old names are ignored.

### Exit codes

| Code | Meaning | `run.json` |
|---|---|---|
| `0` | All tests passed. | `complete: true` |
| `1` | At least one test or container failed. The logs are complete. | `complete: true` |
| `2` | Bad selection (unknown or ambiguous name) or no tests found: no test ran. The output holds only `process_started` and `plan_finished`. An invalid setting (`LOG_LEVEL`, `TEST_SCOPE`, `CAPTURE_CONSOLE`, `MAX_STACK_DEPTH`) also exits with 2, before anything is written. | `complete: true` |
| `3` | Harness error: the JUnit launcher failed or a record could not be written. The output is incomplete. | `complete: false` (or missing if the output directory is unusable) |

Aborted tests (failed assumptions) do not change the exit code, as in Maven.

### Checking an output directory

```bash
pip install jsonschema
```

```bash
python3 projects/pf4j/validate_logs.py data/pf4j/out
```

`validate_logs.py` runs the standard's validator (`log-record-standard/tools/validate.py`, schema and every
invariant) with this extension schema, then the pf4j checks of [EXTENSION.md](EXTENSION.md). It finds the
standard next to the repository, or in `--standard DIR` / `$LOGPATH_STANDARD`. The standard's validator can also
be run on its own: `python3 log-record-standard/tools/validate.py data/pf4j/out`.

To check how repeatable the logs are, run the same selection several times and compare the runs with
`compare_runs.py`. [DETERMINISM.md](DETERMINISM.md) has the results for five full-suite runs.

The full run in `data/pf4j/output/std-full` recorded the fork's harness commit as `git_commit`
(`dc5808a225390e5e13d6140ce36dd12c32485753`), which disappeared with the fork. During the move to
this repository (2026-12-02) it was set to the upstream commit the run tested,
`beb598090b6f58ce78988cb781ee71c289131df1` (the pin in `upstream.env`).

## How it works

The code lives in [`capture/`](capture). It is a small library that is not part of the pf4j build.

- **SLF4J provider.** It replaces `slf4j-simple`, which is left off the classpath, and turns every logger call into a record. It keeps the pattern (`message_template`) and its arguments (`message_arguments`) separate.
- **Origin.** It is decided from the *code location* of the calling class. The image puts each kind of code in its own place (`target/classes`, `target/test-classes`, `lib/app`, `lib/test`, `lib/harness`), so the location gives the category directly. Package names are not used, because pf4j's main and test code share the `org.pf4j` packages. The table is in [EXTENSION.md](EXTENSION.md#origin-rules).
- **stdout/stderr.** These are replaced with line-buffering streams. Each line is attributed to the code that wrote it.
- **Test context.** A JUnit Platform `TestExecutionListener` maintains the active session (process, container, test) and writes the lifecycle records. An auto-detected Jupiter extension marks the `test_body` and `after_each` phases. Each record's `session.attribution` says whether it came from the thread running the node.
- **No Maven at run time.** The entrypoint runs the tests through the JUnit Platform Launcher API with Surefire's classpath order and working directory (`pf4j/`). Everything is compiled and resolved when the image is built, so the container needs no network access.
- **run.json.** Written by the runner after the plan finishes and both log files are closed. A stale `run.json` is deleted when a run starts, so a run that crashes leaves none.

## Limitations

See [EXTENSION.md, Known gaps](EXTENSION.md#known-gaps). In short: the context is global (correct for this
sequential suite), output the JVM writes natively to file descriptor 2 is not captured, and
`LoggingPluginStateListenerTest` mocks `LoggerFactory`, so its one statement produces no record.
