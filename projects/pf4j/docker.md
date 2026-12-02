# Using the test-log Docker image

The image runs pf4j's tests and writes the logs they produce in the LogPath log-record standard 1.0.0 format
(extension `pf4j/1.0.0`):

- `app-logs.jsonl`: logs from pf4j's own code and its runtime libraries.
- `harness-logs.jsonl`: test lifecycle events, plus output from test classes, JUnit and other libraries.
- `run.json`: what ran, with which settings, the counts and the exit code. Written last.

For the record format, see [`schema/log-record.md`](schema/log-record.md) and the standard
(`log-record-standard/README.md` in the LogPath workspace). What pf4j adds to the standard is in
[EXTENSION.md](EXTENSION.md). For how the capture works, see [README.md](README.md).

All commands below run from the **repository root**.

## Requirements

- Docker with BuildKit, which is the default in current Docker Desktop and Docker Engine.
- Network access during the build, to download Maven dependencies. Running the image needs no network.

## Build

```bash
tools/build.sh pf4j
```

- **`GIT_COMMIT` is optional.** It is recorded in `run.json` (`git_commit`). Leave it out and that field is `null`.
- **Rebuilds are fast.** Maven's downloads are kept in a BuildKit cache, so later builds download nothing.
- **Rebuild after every change.** The image holds the compiled code, so a change to pf4j or its tests needs a rebuild to show up.

## Run

Mount a host directory on `/output`. The log files are written there.

### Entire test suite

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" pf4j-test-logs
```

This runs every class that Maven would run in `mvn verify`, using Surefire's and Failsafe's default name patterns.
`-e TEST_SCOPE=unit` keeps only the Surefire patterns, `-e TEST_SCOPE=it` only the Failsafe ones.

### Selected test classes

Through the environment variable:

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" -e TEST_CLASSES="DefaultPluginManagerTest,LoadPluginsTest" pf4j-test-logs
```

Or as arguments. Arguments take precedence over `TEST_CLASSES`:

```bash
docker run --rm -v "$PWD/data/pf4j/out:/output" pf4j-test-logs DefaultPluginManagerTest LoadPluginsTest
```

Each name can be:

| Form | Example |
|---|---|
| Simple class name | `LoadPluginsTest` |
| Fully qualified class name | `org.pf4j.util.StringUtilsTest` |
| A single test method | `DirectedGraphTest#topologicalSort` |

Separate names with commas or spaces. A name that matches no test class or method fails the run before any test starts (exit code 2). The output then holds only the `process_started` and `plan_finished` records and a `run.json` with `exit_code: 2`. The same happens with a simple name that matches more than one class.

### Settings

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty: whole suite | Tests to run (see above). |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all`, `unit` or `it`. |
| `LOG_LEVEL` | `DEBUG` | Lowest SLF4J level to record: `TRACE`, `DEBUG`, `INFO`, `WARN` or `ERROR`. |
| `RUN_ID` | random UUID | Run identifier put into every record. Set it to label or reproduce runs. |
| `RUN_LABEL` | empty | Free-form label stored in `run.json`. |
| `CAPTURE_CONSOLE` | `true` | `false` stops recording `System.out`/`System.err` lines. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; the number dropped is in `exception.frames_omitted`. |
| `OUTPUT_DIR` | `/output` | Output directory inside the container. |
| `RUNTIME_OPTS` | empty | Extra JVM options, e.g. `-Xmx1g`. |
| `LOG_ECHO` | `false` | pf4j-specific: `true` also prints captured `System.out`/`System.err` lines to the console. |

`LOG_OUTPUT_DIR` and `JAVA_OPTS` of the pre-standard harness were renamed to `OUTPUT_DIR` and `RUNTIME_OPTS`.
An invalid value for `LOG_LEVEL`, `TEST_SCOPE`, `CAPTURE_CONSOLE` or `MAX_STACK_DEPTH` stops the run with exit
code 2 before anything is written.

Example, with every level captured, a fixed run id and a label:

```bash
docker run --rm -v "$PWD/data/pf4j/out/trace-run:/output" -e LOG_LEVEL=TRACE -e RUN_ID=trace-run -e RUN_LABEL=trace pf4j-test-logs
```

## Output

After a run, the mounted directory contains:

```
out/
├── app-logs.jsonl       # one JSON record per line
├── harness-logs.jsonl
└── run.json             # run manifest, written last
```

- **Files are replaced on every run.** A new run overwrites the files in the directory. Use a separate directory per run to keep earlier results.
- **`run.json` marks a finished run.** It is deleted when a run starts and written after both log files are closed. A run without `run.json`, or with `"complete": false`, is unusable.
- **Linux hosts:** the container runs as root, so the files are owned by root. Run `sudo chown -R "$(id -u):$(id -g)" out` if needed.

The console shows progress and a summary. Log records do not go to the console.

```
Run 6c1f…: entire test suite
[CLASS] org.pf4j.DefaultPluginManagerTest
  [PASS] validateOK() (1 ms)
  ...
Tests: 341 found, 339 passed, 0 failed, 0 aborted, 2 skipped
Logs:  /output/app-logs.jsonl (3115 records)
       /output/harness-logs.jsonl (1457 records)
       /output/run.json (exit code 0)
```

The JVM may also print a line like `OpenJDK ... Sharing is only supported for boot loader classes`. It comes from Mockito loading its agent and is harmless.

### Exit codes

| Code | Meaning |
|---|---|
| `0` | All selected tests passed. |
| `1` | At least one test or test class failed. The logs are still complete. |
| `2` | Bad selection (unknown or ambiguous name), no tests found, or an invalid setting. |
| `3` | Harness error: the output is incomplete (`run.json` has `"complete": false`, or is missing). |

## Working with the files

Each record carries its test context, so the files can be used directly. These examples use `jq`.

Merge both files back into the original order:

```bash
cat data/pf4j/out/app-logs.jsonl data/pf4j/out/harness-logs.jsonl | jq -s -c 'sort_by(.seq)[]' > data/pf4j/out/all.jsonl
```

Get the outcome of every test, to label app sessions:

```bash
jq -r 'select(.lifecycle.event == "test_finished") | [.session.id, .test.class, .test.method, .lifecycle.status] | @tsv' data/pf4j/out/harness-logs.jsonl
```

Count app sessions, one per test execution that logged anything:

```bash
jq -s 'group_by(.session.id) | length' data/pf4j/out/app-logs.jsonl
```

Get the app logs of one test's body only, without setup or teardown:

```bash
jq -c 'select(.test.method == "unloadPlugin" and .session.phase == "test_body")' data/pf4j/out/app-logs.jsonl
```

Get the event-key sequence (`statement_id`) of every test session, keyed by the stable JUnit id:

```bash
jq -s -c 'group_by(.session.key)[] | {key: .[0].session.key, events: map(.statement_id)}' data/pf4j/out/app-logs.jsonl
```

To check a run against the standard and the pf4j extension (the schema check needs `pip install jsonschema`):

```bash
python3 projects/pf4j/validate_logs.py data/pf4j/out
```

The extension schema also ships inside the image, at `/workspace/schema/log-record.schema.json`.

## Troubleshooting

| Symptom | Fix |
|---|---|
| `failed to connect to the docker API` | Start Docker Desktop or the Docker daemon. |
| `unknown test class 'X'` | Check the spelling. The name must match a compiled class in `pf4j/src/test/java`. Rebuild the image if the class is new. |
| `'X' is ambiguous` | Use the fully qualified name. |
| `has no method 'y'` | The method name after `#` must exist in the class or one of its superclasses. |
| Empty `app-logs.jsonl` | The selected tests exercise no pf4j code that logs at `LOG_LEVEL` or above. Try `LOG_LEVEL=TRACE` or other tests. |
| Code changes not reflected | Rebuild the image. |
