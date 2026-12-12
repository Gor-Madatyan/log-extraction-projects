# Documents

Part of the [harness procedure](../PROCEDURE.md). `DETERMINISM.md` is described with its step in
[determinism-study.md](determinism-study.md#determinismmd).

Every project has `SCHEMA.md`, `USAGE.md`, `DETERMINISM.md` and `README.md`. `SCHEMA.md` and
`USAGE.md` are written right after the implementation, before any run, so they hold no numbers from
runs. `DETERMINISM.md` and `README.md` are written at the end and hold the results.

Keep the section order below so readers find the same thing in the same place in every project.
Every number in `DETERMINISM.md` and `README.md` comes from a real run (the reference run in
`data/<project-id>/output/sample/`, the checks of [verification](verification.md), or a report in
`data/<project-id>/`), and every command in any document was executed.

## `SCHEMA.md`: the extension

Documents only what the project adds to the standard. Everything else (the base fields, files,
routing, sessions, lifecycle events, `run.json`) is defined in the
[log-record standard](../log-record-standard/README.md) and is linked, not repeated. There is no
separate `EXTENSION.md`; this document contains the parts the standard requires of an extension
([standard: writing an extension](../log-record-standard/docs/harness-interface.md#writing-an-extension)).

1. Extension: name and version, link to the schema file, and what the extension adds and why
2. Origin rules: the production modules, and how runtime and test-only libraries are told apart
   (decided in [survey and schema](survey-and-schema.md)), with examples of each
3. Process model: how many test processes a run has and what `process.module` holds
4. Session mapping: how the test framework's containers, tests and hooks map to the standard's
   sessions and phases
5. `ext` fields of records: every field and its purpose
6. `run.json` `ext`: every field and its purpose
7. Decisions: every way the run differs from upstream's own test command, and why
8. Known gaps: what the harness cannot capture or attribute exactly, and which tests the whole suite
   would include that cannot run reproducibly

## `USAGE.md`: building, running, reading

1. Build the image (command, what the image contains, network needs)
2. Run tests (selection, `Class#method`, the representative selection file, the whole suite)
3. Environment variables (the standard table, then the project-specific table)
4. Exit codes
5. Validate the output (`pip install jsonschema referencing`, validator command, expected warnings)
6. Reading the logs: `jq` recipes for the outcome of every test, the application lines per test
   session, the event-key sequence of each test session, the application logs of failed tests, and
   both files merged in emission order; a pandas example joining outcomes; the *group by* table
7. How it works (diagram of entrypoint, test JVM(s) and extractor components)
8. Differences from upstream's test command (table)
9. Troubleshooting (symptom → cause / fix)

## `README.md`

Last, because it summarises everything else.

1. Title and one paragraph: what is tested (modules) and in which format (standard version,
   extension version)
2. Files table (`app-logs.jsonl`, `harness-logs.jsonl`, `run.json`, `raw/`)
3. Quick start: build; run a selection; run the representative selection; the whole suite with its
   size and whether it was run; validate
4. Documentation table (`USAGE.md`, `SCHEMA.md`, `DETERMINISM.md`, the schema file)
5. Layout tree of `projects/<project-id>/`
6. Results of the reference runs: table (tests, duration, records and sessions per file, validation),
   the results of the verification checks, and the determinism highlights
7. Requirements and limitations (Docker, network for the build only, process model, volume, known
   gaps, what was not run)

Before finishing any of these documents, apply the repository's documentation rules in
[CLAUDE.md](../CLAUDE.md): results of runs belong in the project's own documents, never in these
procedure pages.
