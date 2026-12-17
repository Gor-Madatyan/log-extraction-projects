# Run the Plugin Modernizer Tool harness

## Build the image

With Docker running, build the image from the repository root.

```bash
tools/build.sh plugin-modernizer-tool
```

The build uses the pinned upstream sources and downloads dependencies. The image holds JDK 21,
Maven, compiled core classes and tests, the local Maven repository and the extractor.

## Run the tests

Run the [representative selection](scripts/sample-classes.txt) from the repository root. Docker's
`none` network retains loopback for WireMock and prevents access to external repositories.

```bash
classes=$(awk 'NF && $1 !~ /^#/ { print $1 }' projects/plugin-modernizer-tool/scripts/sample-classes.txt | paste -sd, -)
mkdir -p data/plugin-modernizer-tool/output/sample
docker run --rm --network none -v "$PWD/data/plugin-modernizer-tool/output/sample:/output" \
  -e TEST_CLASSES="$classes" plugin-modernizer-tool-test-logs
```

Set `TEST_CLASSES` to a comma- or space-separated list of simple or fully qualified names. For
one method, use a selector such as `SettingsEnvTest#testCustomCache`. An empty `TEST_CLASSES` runs
the upstream core executions with the [offline exclusions](docker/offline-exclusions.txt) applied.
`TEST_SCOPE=unit` selects the same eligible suite as `all`. The core has no Failsafe tests, so
`TEST_SCOPE=it` with an empty selection exits 2.

## Environment variables

See the [standard environment variables](../../log-record-standard/docs/harness-interface.md#environment-variables).
The harness uses Maven's offline mode for every test invocation. The Docker commands in this guide
also disable external network access for libraries that resolve artifacts independently of Maven.

## Exit codes

The [standard exit codes](../../log-record-standard/docs/harness-interface.md#exit-codes) apply.
Unknown, ambiguous and offline-excluded explicit selectors exit 2, with the original selectors in
`run.json` under `ext.unmatched_selection`.

## Validate the output

Run the validator from the repository root.

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py \
  data/plugin-modernizer-tool/output/sample --extension projects/plugin-modernizer-tool/schema/log-record.schema.json
```

The validator prints `OK` for a valid run. The [schema notes](SCHEMA.md#known-gaps) explain the
possible `timestamp_order` warning.

## Read the logs

`app-logs.jsonl` holds application and runtime-library records. `harness-logs.jsonl` holds test,
platform and lifecycle records. Use `session.id` to join them within a run. Use `session.key` to
align test sessions across runs. Surefire XML and console output are under `raw/`.

| Group or sort by | Use |
|---|---|
| `session.id` | Join application records with the outcome of one test execution. |
| `session.key` | Compare executions of the same test across runs. |
| `process.id`, `seq` | Restore emission order within a test JVM. |
| `ext.surefire_execution` | Identify which upstream execution produced the record. |

Run these queries from the output directory.

```bash
jq -c 'select(.lifecycle.event == "test_finished" or (.lifecycle.event == "skipped" and .session.scope == "test")) | [.session.id, .test.class, .test.method, .lifecycle.status]' harness-logs.jsonl
jq -s 'map(select(.session.scope == "test")) | group_by(.session.id) | map(sort_by(.seq) | map(.message))' app-logs.jsonl
jq -s 'map(select(.session.scope == "test")) | group_by(.session.id) | map(sort_by(.seq) | map(.ext.location_id // .statement_id))' app-logs.jsonl
jq -c --slurpfile h harness-logs.jsonl 'select(.session.id as $id | any($h[]; .session.id == $id and .lifecycle.event == "test_finished" and .lifecycle.status == "FAILED"))' app-logs.jsonl
jq -s 'sort_by(.process.started_at, .process.id, .seq)[]' app-logs.jsonl harness-logs.jsonl
```

```python
import pandas as pd

app = pd.json_normalize(pd.read_json("app-logs.jsonl", lines=True).to_dict("records"))
harness = pd.json_normalize(pd.read_json("harness-logs.jsonl", lines=True).to_dict("records"))
outcomes = harness.loc[harness["lifecycle.event"] == "test_finished", ["session.id", "lifecycle.status"]]
app_with_outcomes = app.merge(outcomes, on="session.id", how="left")
```

## How it works

```text
run-tests.sh
  -> selected Surefire executions, one JVM at a time
      -> Jupiter listener and phase extension, Logback appender, JUL and console capture
      -> app-logs.jsonl and harness-logs.jsonl
  -> RunManifest -> run.json
```

## Differences from the upstream command

| Area | Harness behavior |
|---|---|
| Build | Compile core and prime the Maven repository during the image build. |
| Execution | Invoke the four upstream Surefire executions separately in offline mode. |
| Scope | Run the core module only. Skip the methods listed in the offline exclusion file. |
| Logging | Add Logback, JUL and console hooks and route each record by its emitting class. |

## Troubleshooting

| Symptom | What to check |
|---|---|
| Exit 2 | Check `run.json` for excluded or unmatched selectors and verify `TEST_SCOPE`. |
| Exit 3 | Inspect the raw console and Surefire dumps for Maven resolution errors or a JVM startup failure. |
| A record has `concurrent` attribution | The active JVM was executing a test, but another thread emitted the record. |
