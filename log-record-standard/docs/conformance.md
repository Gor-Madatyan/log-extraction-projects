# Conformance and versioning

## Invariants

Every complete run satisfies these. `tools/validate.py OUTPUT_DIR` checks all of them (check name in
brackets). Schema checks need `jsonschema`, which the tools folder declares in its
[pyproject.toml](../tools/pyproject.toml); run the validator with `uv run` in that folder so the
dependency is installed. Without `jsonschema` the schema checks are skipped and only the invariant
checks run.

1. Every record matches the extension schema (and so the base); `run.json` matches the manifest schema. [schema, manifest]
2. Each file holds only its own stream, and `stream = app` iff `origin.category ∈ {app, app_library}`. [routing]
3. `run_id`, `project`, `schema_extension` are the same on every record and in `run.json`. [run_identity]
4. Per process: `seq` is 1…n without gaps or repeats across both files; `record_id = <process.id>:<seq>`; `process` fields never change; no two processes share `started_at`. [seq, record_id, process]
5. Per process: `seq` 1 is `process_started`; exactly one `plan_finished`; only process-scope records after it. [process_bracketing]
6. A `session.id` always has the same key, scope, parent, class session and test; the process session has `id = process.id` and `key = process:<module or project>`. [session_identity]
7. Every non-process session's `parent_id` and `class_session_id` exist, and the class session is a top-level container of the same process. [session_tree]
8. Every container / test session has exactly one `*_started` first and one `*_finished`, or only a `skipped` record. Container events sit in container sessions, test events in test sessions, process events in the process session. [session_bracketing, lifecycle_scope]
9. A test session with records in `test_body` / `after_each` has the matching `phase_started`. [phase_events]
10. `statement_id` equals the [statement_id](record.md#statement_id) hash. [statement_id]
11. `run.json` counts and process list match the records. [manifest]

Warning only: `timestamp` going backwards in `seq` order (expected with concurrent threads). [timestamp_order]

## Versioning

- `schema_version` is the base version, semver. **Patch**: documentation only. **Minor**: a new
  optional enum value or `details` key that old readers can ignore. **Major**: anything else (field
  added, removed, renamed, or a meaning changed).
- The base schema's `$id` contains its version:
  `https://logextract.local/schemas/log-record/<version>/base.schema.json`.
- An extension has its own semver in `schema_extension` (`<project>/<version>`), bumped by the same
  rules for `ext` and project constraints.
- Datasets built from several projects should only mix records with the same base major version.
