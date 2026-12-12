# Documents

Part of the [harness procedure](../PROCEDURE.md). `DETERMINISM.md` is described with its step in
[determinism-study.md](determinism-study.md#determinismmd).

Every project has `SURVEY.md`, `FINDINGS.md`, `SCHEMA.md`, `USAGE.md`, `DETERMINISM.md` and
`README.md`. `SURVEY.md` and `FINDINGS.md` are written first, in the survey: the static measurement
of the sources, and what reading them showed. `SCHEMA.md` and `USAGE.md` are written right after the
implementation, before any run, so they hold no numbers from runs. `DETERMINISM.md` and `README.md`
are written at the end and hold the results.

Keep the section order below so readers find the same thing in the same place in every project.
Every number in `SURVEY.md` comes from `data/<project-id>/count-size.json`. Every number in
`DETERMINISM.md` and `README.md` comes from a real run (the reference run in
`data/<project-id>/output/sample/`, the checks of [verification](verification.md), or a report in
`data/<project-id>/`), and every command in any document was executed.

## `SURVEY.md`: size and module choice

Short: it reports what [`tools/count-size.py`](../tools/count-size.py) measured and what was decided
from it ([survey](survey-and-schema.md#2a-measure-and-choose-modules)). If the pinned commit
changes, run the tool again and rewrite the table and notes.

1. Measurement: the upstream commit measured and the exact command
2. Size per module: the tool's table in Markdown, same columns and `TOTAL` row; the column
   definitions are linked to the tool's header, not repeated
3. Notes: a few bullets on what bears on the choice of modules (where the log statements are,
   modules with logs but no tests, test-only modules, modules without logs, limits of the counts
   that matter here)
4. Decision: the modules chosen for the source reading, the modules left out and why, as decided by
   the human (the final modules in scope are decided in `FINDINGS.md`)

## `FINDINGS.md`: what the sources show

What reading the sources of the modules chosen in `SURVEY.md` showed, before any harness code was
written ([survey](survey-and-schema.md#2b-read-the-sources)), and which modules are finally in scope.
Every finding names the file in the sources that shows it. It holds no numbers from runs; if the
implementation later proves a finding wrong, correct it here and say so.

1. Scope: the upstream commit, the modules read (linked to `SURVEY.md`)
2. Concurrency: one row per module with its class (`none`, `direct`, `tests`, `indirect`,
   `unclear`), the evidence (file and construct) and the recommendation; parallel test execution set
   by the build ([concurrency check](survey-and-schema.md#concurrency-check))
3. Build and runtime: build tool, runtime version and the CI file it comes from
4. Tests: frameworks and engines, the test kinds that exist, Surefire / Failsafe settings, build
   extensions that change test execution, parameterised tests and data providers
5. Logging: APIs, backends and bindings on the test classpath, test logging configuration
6. External needs and timing-dependent logging
7. Pitfalls: each [pitfall](pitfalls.md) that applies, where it shows in the sources, and how the
   harness will handle it
8. Consequences: the build adjustments the image will need, the tests that cannot run reproducibly,
   the gaps already expected
9. Decision: the final modules in scope, the modules excluded and why, and anything else the human
   confirmed or changed when the findings were reported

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
7. Decisions: every way the run differs from upstream's own test command, and why (starting from
   the consequences in `FINDINGS.md`)
8. Known gaps: what the harness cannot capture or attribute exactly, and which tests the whole suite
   would include that cannot run reproducibly

## `USAGE.md`: building, running, reading

1. Build the image (command, what the image contains, network needs)
2. Run tests (selection, `Class#method`, the representative selection file, the whole suite)
3. Environment variables (the standard table, then the project-specific table)
4. Exit codes
5. Validate the output (the validator command with `uv run`, as in check V3 of
   [verification](verification.md#checks), and the expected warnings)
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
