# Output files and run manifest

What a run writes, how fields and values are named, and what `run.json` holds.

## Output files

A run writes exactly these files into `OUTPUT_DIR`:

```
OUTPUT_DIR/
├── app-logs.jsonl       records with stream = app
├── harness-logs.jsonl   records with stream = harness
├── run.json             run manifest ([below](#runjson)), written last
└── raw/                 optional: anything else (console transcript, Surefire reports...)
```

- **Encoding.** UTF-8, one JSON object per line, `\n` line ends, no pretty printing, no blank lines.
- **Same schema in both files.** Both files share one `run_id` and, per process, one `seq` counter,
  so they can be merged back into the exact emission order at any time.
- **Order.** Lines are written in emission order. The total order of a run is
  `(process.started_at, seq)`. Never order by `timestamp`.
- **Every field is present on every record.** A value that does not apply is `null`. A map with no
  entries (`context`, `ext`, `lifecycle.details`) is `{}`, never `null`. No field is ever omitted.
- **Key order.** Writers should emit keys in the order of [record.md](record.md). Readers must not depend on it.
- **Existing files are replaced** at the start of a run.

## Naming conventions

These rules hold for the base standard and for every extension.

| Rule | Example |
|---|---|
| Field names are `snake_case`, full words, singular for objects, plural for arrays and counts. | `message_arguments`, `tests_failed` |
| `*_id` is a **random, run-unique** identifier. It joins records within one run. | `session.id`, `run_id`, `process.id` |
| `*_key` is a **stable, run-independent** identifier. It aligns the same thing across runs. | `session.key`, `test.class_key` |
| `*_at` is an instant: RFC 3339, UTC, trailing `Z`, 0–9 fraction digits. (`timestamp` is the record's own instant.) | `started_at` |
| `*_ms` is a duration in milliseconds, a JSON number. | `duration_ms` |
| Enum values are `lower_snake_case`. Two exceptions keep their established spelling: `level` (`INFO`...) and `lifecycle.status` (`SUCCESSFUL`...). | `test_body`, `app_library` |
| Booleans read as statements. | `complete`, `capture_console` |
| The project identifier is lower-case letters, digits and `-`, and is the same everywhere: `project`, extension name, image name. | `microcks`, `microcks-test-logs` |
| Logger name of lifecycle records: `logextract.lifecycle`. | |
| Extension fields live only under `ext`, and follow the same rules. | `ext.elapsed_ms` |

## run.json

Written once, after the last process ends. It holds what is true of the whole run so records do not
repeat it. Schema: [schema/run-manifest.schema.json](../schema/run-manifest.schema.json).

| Field | Purpose |
|---|---|
| `schema_version`, `schema_extension`, `run_id`, `project` | Same values as in the records. |
| `run_label` | `RUN_LABEL`, e.g. `det-run-3`. |
| `project_version`, `git_commit` | Exact version of the system under test. |
| `harness` | `{name, version}` of the capture code. |
| `selection` | `{mode: suite \| explicit, scope: all \| unit \| it, requested[], resolved[]}`: what ran. |
| `environment` | `{runtime, runtime_version, runtime_vendor, os, arch}`. |
| `config` | Effective settings that change what is captured: `log_level`, `capture_console`, `max_stack_depth`, plus harness-specific ones (fork strategy, Docker mode...). |
| `started_at`, `finished_at` | Run boundaries. |
| `complete` | `true` when every process reached `plan_finished` and both files were closed cleanly. **Discard incomplete runs from datasets.** |
| `exit_code` | Harness exit code ([exit codes](harness-interface.md#exit-codes)). |
| `processes[]` | `{id, pid, module, started_at, records}` for each process, in start order. |
| `counts` | `app_records`, `harness_records`, `tests_found`, `tests_successful`, `tests_failed`, `tests_aborted`, `tests_skipped`, `containers_found`, `containers_failed`. |
| `ext` | Project-specific run data. |
