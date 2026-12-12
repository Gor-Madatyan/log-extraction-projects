# Harness interface

## Layout in the project folder

Each harness lives in `projects/<project>/` of the log-extraction-projects repository. The
project's own sources are not committed: `upstream.env` names the upstream repository and the pinned
commit, and the build fetches that commit.

```
projects/<project>/
├── upstream.env                  UPSTREAM_URL, UPSTREAM_COMMIT (the pinned system under test)
├── README.md                     overview, quick start, results of the reference runs, limitations
├── SURVEY.md                     size and log density per module, and the modules to read
├── FINDINGS.md                   what the sources show (concurrency, build, tests, logging, pitfalls), the final modules
├── SCHEMA.md                     what the project adds to the standard: the extension (see below)
├── USAGE.md                      build, run, variables, exit codes, validation, reading the logs
├── DETERMINISM.md                repeat-run study
├── Dockerfile                    image <project>-test-logs; context = this folder, upstream = named context
├── Dockerfile.dockerignore
├── run.env                       how tools/run.sh runs the harness: default selection, docker arguments, validator
├── docker/                       container entrypoint and logging configuration
├── schema/log-record.schema.json extension schema, $ref to the base
├── scripts/                      sample-classes.txt (representative selection)
├── analysis/                     determinism.py, isolation.py (comparison of runs)
└── <capture code>/
```

[PROCEDURE.md](../../PROCEDURE.md) describes how a harness is built, checked and documented, including
the sections each of these documents must have.

## Build and run

```bash
tools/build.sh <project>
```

```bash
docker run --rm -v "$PWD/data/<project>/out:/output" <project>-test-logs
```

The image must contain everything the tests need (dependencies, compiled classes) so that the run
itself needs no network access beyond what the tests themselves do.

## Environment variables

Every harness accepts these names with these meanings. Harness-specific variables are documented in
its `USAGE.md` and must not reuse a standard name with another meaning.

| Variable | Default | Meaning |
|---|---|---|
| `TEST_CLASSES` | empty | Tests to run, comma- or space-separated: simple or fully-qualified class names, `Class#method`. Empty = whole suite within `TEST_SCOPE`. Unknown names fail the run with exit 2. |
| `TEST_SCOPE` | `all` | With empty `TEST_CLASSES`: `all`, `unit` or `it` (integration tests). |
| `OUTPUT_DIR` | `/output` | Where the [output files](output-files.md) are written. |
| `RUN_ID` | random UUID | `run_id` of every record. |
| `RUN_LABEL` | empty | `run_label` in `run.json`. |
| `LOG_LEVEL` | `DEBUG` | Minimum level captured from the project's own loggers. |
| `CAPTURE_CONSOLE` | `true` | Capture stdout / stderr lines as records. |
| `MAX_STACK_DEPTH` | `0` (no limit) | Frames kept per throwable; dropped frames are counted in `frames_omitted`. |
| `RUNTIME_OPTS` | empty | Extra options for the test runtime (JVM options for Java projects). |

## Exit codes

| Code | Meaning | `run.json.complete` |
|---|---|---|
| `0` | All tests passed. | true |
| `1` | At least one test or container failed. The logs are complete. | true |
| `2` | Bad selection or no tests found. No test ran. | true |
| `3` | Harness error: output is incomplete. | false |

## Writing an extension

1. Copy [schema/extension.template.schema.json](../schema/extension.template.schema.json) to
   `projects/<project>/schema/log-record.schema.json` and replace `PROJECT`.
2. An extension may only:
   - fix `project` and `schema_extension` (`const`);
   - define the content of `ext` (with `additionalProperties: false`, every key required, same
     naming rules: values that do not apply are `null`, empty maps `{}`, empty lists `[]`);
   - narrow base enums or add constraints (e.g. the allowed `process.module` values).

   It never adds a top-level field, never widens a base constraint and never changes a field's
   meaning. Data that some projects have and others do not (tracing ids, SLF4J markers,
   elapsed time) belongs in `ext`.
3. Write `projects/<project>/SCHEMA.md` (full section list in [procedure/documents.md](../../procedure/documents.md#schemamd-the-extension)).
   It documents only the extension; the base record is defined by the standard. Its sections
   include:
   - **Origin rules**: which code locations are `app`; how runtime and test-only libraries are told apart.
   - **Process model**: how many processes a run has and what `process.module` holds.
   - **Extension fields**: each `ext` field and its purpose.
   - **Known gaps**: anything the harness cannot capture (output written natively by the JVM, mocked loggers...).
4. Run `uv run --project <standard>/tools <standard>/tools/validate.py OUTPUT_DIR --extension projects/<project>/schema/log-record.schema.json`
   on every reference run; it must print `OK`. A reference run covers the whole suite, or a
   representative selection when the whole suite is too large to run. The documents say which.
5. Copy the extension schema into [extensions/](../extensions) as `<project>.schema.json`, so the
   validator finds it by `project`.

Extension versions follow [versioning](conformance.md#versioning). A new base version requires every extension to declare which base it
references (`$ref` URL contains the base version).
