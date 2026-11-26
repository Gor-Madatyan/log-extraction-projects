# Using the test-log Docker image

The image runs pf4j's tests and writes the logs they produce to two JSONL files:

- `app-logs.jsonl`: logs from pf4j's own code.
- `harness-logs.jsonl`: test lifecycle events, plus output from test classes, JUnit and other libraries.

For the record format, see [`schema/log-record.md`](schema/log-record.md), which describes [`schema/log-record.schema.json`](schema/log-record.schema.json) in plain language. For how the capture works, see [README.md](README.md).

All commands below run from the **repository root**.

## Requirements

- Docker with BuildKit, which is the default in current Docker Desktop and Docker Engine.
- Network access during the build, to download Maven dependencies. Running the image needs no network.

## Build

```bash
docker build -f log-extraction/Dockerfile --build-arg GIT_COMMIT=$(git rev-parse HEAD) -t pf4j-test-logs .
```

- **`GIT_COMMIT` is optional.** It is recorded in the run's `run_started` record. Leave it out and that field is empty.
- **Rebuilds are fast.** Maven's downloads are kept in a BuildKit cache, so later builds download nothing.
- **Rebuild after every change.** The image holds the compiled code, so a change to pf4j or its tests needs a rebuild to show up.

## Run

Mount a host directory on `/logs`. The log files are written there.

### Entire test suite

```bash
docker run --rm -v "$PWD/test-logs:/logs" pf4j-test-logs
```

This runs every class that Maven would run in `mvn verify`, using Surefire's and Failsafe's default name patterns.

### Selected test classes

Through the environment variable:

```bash
docker run --rm -v "$PWD/test-logs:/logs" -e TEST_CLASSES="DefaultPluginManagerTest,LoadPluginsTest" pf4j-test-logs
```

Or as arguments. Arguments take precedence over `TEST_CLASSES`:

```bash
docker run --rm -v "$PWD/test-logs:/logs" pf4j-test-logs DefaultPluginManagerTest LoadPluginsTest
```

Each name can be:

| Form | Example |
|---|---|
| Simple class name | `LoadPluginsTest` |
| Fully qualified class name | `org.pf4j.util.StringUtilsTest` |
| A single test method | `DirectedGraphTest#topologicalSort` |

Separate names with commas or spaces. A name that matches no test class or method fails the run before any test starts (exit code 2), and no log files are written. The same happens with a simple name that matches more than one class.

### Settings

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty: whole suite | Tests to run (see above). |
| `LOG_LEVEL` | `DEBUG` | Lowest SLF4J level to record: `TRACE`, `DEBUG`, `INFO`, `WARN` or `ERROR`. |
| `RUN_ID` | random UUID | Run identifier put into every record. Set it to label or reproduce runs. |
| `LOG_ECHO` | `false` | `true` also prints captured `System.out`/`System.err` lines to the console. |
| `LOG_OUTPUT_DIR` | `/logs` | Output directory inside the container. |
| `JAVA_OPTS` | empty | Extra JVM options, e.g. `-Xmx1g`. |

Example, with every level captured and a fixed run id:

```bash
docker run --rm -v "$PWD/test-logs/trace-run:/logs" -e LOG_LEVEL=TRACE -e RUN_ID=trace-run pf4j-test-logs
```

## Output

After a run, the mounted directory contains:

```
test-logs/
├── app-logs.jsonl       # one JSON record per line
└── harness-logs.jsonl
```

- **Files are replaced on every run.** A new run overwrites the files in the directory. Use a separate directory per run to keep earlier results.
- **Linux hosts:** the container runs as root, so the files are owned by root. Run `sudo chown -R "$(id -u):$(id -g)" test-logs` if needed.

The console shows progress and a summary. Log records do not go to the console.

```
Run 6c1f…: entire test suite
[CLASS] org.pf4j.DefaultPluginManagerTest
  [PASS] validateOK() (1 ms)
  ...
Tests: 341 found, 339 passed, 0 failed, 0 aborted, 2 skipped
Logs:  /logs/app-logs.jsonl (3115 records)
       /logs/harness-logs.jsonl (1456 records)
```

The JVM may also print a line like `OpenJDK ... Sharing is only supported for boot loader classes`. It comes from Mockito loading its agent and is harmless.

### Exit codes

| Code | Meaning |
|---|---|
| `0` | All selected tests passed. |
| `1` | At least one test or test class failed. The logs are still complete. |
| `2` | Bad selection (unknown or ambiguous name), or no tests found. |

## Working with the files

Each record carries its test context, so the files can be used directly. These examples use `jq`.

Merge both files back into the original order:

```bash
cat test-logs/app-logs.jsonl test-logs/harness-logs.jsonl | jq -s -c 'sort_by(.seq)[]' > test-logs/all.jsonl
```

Get the outcome of every test, to label app sessions:

```bash
jq -r 'select(.lifecycle.event == "test_finished") | [.test.test_execution_id, .test.class, .test.method, .lifecycle.status] | @tsv' test-logs/harness-logs.jsonl
```

Count app sessions, one per test execution that logged anything:

```bash
jq -s 'group_by(.session.session_id) | length' test-logs/app-logs.jsonl
```

Get the app logs of one test's body only, without setup or teardown:

```bash
jq -c 'select(.test.method == "unloadPlugin" and .test.phase == "test_body")' test-logs/app-logs.jsonl
```

To check a run against the schema and the cross-file rules (the schema check needs `pip install jsonschema`):

```bash
python3 log-extraction/validate_logs.py test-logs
```

The schema also ships inside the image, at `/workspace/schema/log-record.schema.json`.

## Troubleshooting

| Symptom | Fix |
|---|---|
| `failed to connect to the docker API` | Start Docker Desktop or the Docker daemon. |
| `unknown test class 'X'` | Check the spelling. The name must match a compiled class in `pf4j/src/test/java`. Rebuild the image if the class is new. |
| `'X' is ambiguous` | Use the fully qualified name. |
| `has no method 'y'` | The method name after `#` must exist in the class or one of its superclasses. |
| Empty `app-logs.jsonl` | The selected tests exercise no pf4j code that logs at `LOG_LEVEL` or above. Try `LOG_LEVEL=TRACE` or other tests. |
| Code changes not reflected | Rebuild the image. |
