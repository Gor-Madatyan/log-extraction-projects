# Test-execution log extraction for pf4j

Runs pf4j's JUnit tests in a Docker container and writes every log record produced during the run to two JSONL files:

| File | Contents |
|---|---|
| `app-logs.jsonl` | Records from pf4j's own log statements: SLF4J calls made by classes in `pf4j/src/main`. |
| `harness-logs.jsonl` | Everything else: test lifecycle events (run, class and test start/finish, phase changes, skips), `System.out`/`System.err` lines from test classes, and output from JUnit or other libraries. |

Both files follow [`schema/log-record.schema.json`](schema/log-record.schema.json), which [`schema/log-record.md`](schema/log-record.md) explains field by field. [docker.md](docker.md) is the usage guide for the image.

## Build and run

From the repository root:

```bash
docker build -f log-extraction/Dockerfile --build-arg GIT_COMMIT=$(git rev-parse HEAD) -t pf4j-test-logs .
```

Run the entire suite (Surefire's and Failsafe's default test classes):

```bash
docker run --rm -v "$PWD/test-logs:/logs" pf4j-test-logs
```

Run selected test classes:

```bash
docker run --rm -v "$PWD/test-logs:/logs" -e TEST_CLASSES="DefaultPluginManagerTest,org.pf4j.LoadPluginsTest" pf4j-test-logs
```

`TEST_CLASSES` takes comma- or space-separated names. Each name can be:

- a simple class name (`LoadPluginsTest`)
- a fully qualified class name
- a single method, as `Class#method`

Unknown or ambiguous names stop the run before any test starts. Names passed as container arguments override the variable.

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty (whole suite) | Tests to run. |
| `LOG_OUTPUT_DIR` | `/logs` | Where the two files are written. Existing files are overwritten. |
| `LOG_LEVEL` | `DEBUG` | Minimum SLF4J level. `DEBUG` matches the project's own test configuration (`simplelogger.properties`); set `TRACE` to capture everything. |
| `LOG_ECHO` | `false` | Also print captured stdout/stderr lines to the console. |
| `RUN_ID` | random UUID | Run identifier written into every record. |
| `JAVA_OPTS` | empty | Extra JVM options. |

Exit codes:

- `0`: all tests passed.
- `1`: a test or test class failed. The logs are still complete.
- `2`: a bad selection, or no tests were found.

To check an output directory against the schema and the cross-file rules:

```bash
python3 log-extraction/validate_logs.py test-logs
```

Schema validation needs `pip install jsonschema`. The cross-file checks run without it.

To check how repeatable the logs are, run the same selection several times and compare the runs with `compare_runs.py`. [DETERMINISM.md](DETERMINISM.md) has the results for five full-suite runs.

## Record schema in brief

Each line is one record. The fields fall into five groups:

- **What was logged.** `level`, `logger` and `message` (the rendered text). `template` is the unrendered SLF4J pattern, such as `Plugin '{}' is disabled`, and `params` holds its arguments as strings. Together they are the parsing ground truth. `exception` holds the class, message and full stack trace.
- **Where it was logged.** `caller` gives the class, method, file and line of the log statement. `statement_id` is a stable hash of that location plus the template, so it is the same across runs while the source line is unchanged. `thread` and `mdc` are also recorded.
- **Classification.** `stream` names the file the record is in. `origin` is `app`, `test`, `harness`, `third_party` or `jvm`. `source_type` is `slf4j`, `stdout`, `stderr` or `lifecycle`.
- **Ordering.** `seq` is a single counter shared by both files, so `cat` plus a sort on `seq` reconstructs the exact interleaving. `timestamp` and `record_id` (`run_id:seq`) are also present.
- **Correlation.** These fields let records be grouped into sessions:
  - `run_id`: one container run.
  - `test.class_execution_id`: one execution of a test class.
  - `test.test_execution_id`: one execution of a test method, including its `@BeforeEach` and `@AfterEach`.
  - `session.session_id` and `session.scope`: the innermost of the three that applies, which is the default session key.
  - `test.phase`: `before_all`, `before_each`, `test_body`, `after_each` or `after_all`. It separates fixture setup from the code a test actually exercises.
  - `test.unique_id` and `test.class_unique_id`: JUnit ids that stay stable across runs, for comparing the same test between runs.

The lifecycle records in `harness-logs.jsonl` carry each test's outcome (`lifecycle.status`, `duration_ms`, `exception`) under the same `test_execution_id`. Joining on that id labels every app session with the result of its test. `run_started` records what was run: the selection, project version, git commit, JDK and log level.

## How it works

The code lives in [`capture/`](capture). It is a small library that is not part of the pf4j build.

- **SLF4J provider.** It replaces `slf4j-simple`, which is left off the classpath, and turns every logger call into a record. It keeps the pattern and its arguments separate.
- **Origin.** It is decided from the *code location* of the calling class: `target/classes` or the pf4j jar means `app`, and `target/test-classes` means `test`. Package names are not used, because pf4j's main and test code share the `org.pf4j` packages.
- **stdout/stderr.** These are replaced with line-buffering streams. Each line is attributed to the code that wrote it.
- **Test context.** A JUnit Platform `TestExecutionListener` maintains it and writes the lifecycle records. An auto-detected Jupiter extension marks the `test_body` and `after_each` phases.
- **No Maven at run time.** The entrypoint runs the tests through the JUnit Platform Launcher API with Surefire's classpath order and working directory (`pf4j/`). Everything is compiled and resolved when the image is built, so the container needs no network access.

## Limitations

- The context is global, not per thread. That is correct here because the suite runs sequentially. Records from background threads are attributed to whichever test is running at the time.
- Output the JVM writes natively to file descriptor 2 is not captured, because it bypasses `System.err`. One example is the CDS warning printed when Mockito attaches its agent.
- `LoggingPluginStateListenerTest` replaces `LoggerFactory` with a mock, so the one statement it exercises produces no record.
