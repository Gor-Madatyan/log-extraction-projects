# Log-record standard 1.0.0

Every extraction harness runs a project's test suite in a container and writes the logs
produced during the run as JSON lines. This standard fixes **what those files are called, what each
record contains, what every field is for, and how the harness is driven**, so logs from any project
can be loaded, joined and compared with the same code.

Each project's harness **extends** the standard: it uses the base record unchanged and puts anything
project-specific under one field, `ext`, described by a small extension schema.

| File | Content |
|---|---|
| [schema/log-record.base.schema.json](schema/log-record.base.schema.json) | JSON Schema 2020-12 of one record. **Authoritative** where it and these pages disagree. |
| [schema/run-manifest.schema.json](schema/run-manifest.schema.json) | JSON Schema of `run.json`. |
| [schema/extension.template.schema.json](schema/extension.template.schema.json) | Starting point for a project's extension schema. |
| [extensions/](extensions) | Extension schemas of the harnesses, one `<project>.schema.json` per project; the validator finds a run's extension here by `project`. |
| [tools/validate.py](tools/validate.py) | Checks an output directory against the schemas and every [invariant](docs/conformance.md#invariants). |
| [tools/check_routing.py](tools/check_routing.py) | Checks that the app / harness [routing](docs/record.md#routing-app-vs-harness) is plausible and reports how records were classified. |

## Documentation

| Page | Read it to learn | Audience |
|---|---|---|
| [docs/output-files.md](docs/output-files.md) | The files a run writes, naming conventions, `run.json` | everyone |
| [docs/record.md](docs/record.md) | Every record field, app/harness routing, `statement_id` | people reading the logs |
| [docs/sessions-and-lifecycle.md](docs/sessions-and-lifecycle.md) | Sessions, phases, lifecycle events, joining logs with test outcomes | people reading the logs |
| [docs/comparing-runs.md](docs/comparing-runs.md) | Normalisation masks for comparing runs and mining templates | people analysing logs |
| [docs/harness-interface.md](docs/harness-interface.md) | Project layout, build and run, environment variables, exit codes, writing an extension | harness authors |
| [docs/conformance.md](docs/conformance.md) | Invariants checked by the validator, versioning rules | harness authors, dataset builders |

**Reading order.** To use the logs: Terms below, then `output-files`, `record`, `sessions-and-lifecycle`.
To build a harness: also `harness-interface` and `conformance`.

## Terms

| Term | Meaning |
|---|---|
| **run** | One execution of the harness container. Identified by `run_id`. |
| **process** | One OS process of the run that executes tests (a JVM fork, a Python interpreter). A run has one or more; they run **one after another**. Identified by `process.id`. |
| **record** | One JSON object, one line. Everything the harness captures is a record: a logger call, one line of stdout / stderr, or a lifecycle event. |
| **stream** | Which of the two files a record is in: `app` (the system under test) or `harness` (everything else). |
| **session** | The test-execution node that was active when a record was emitted: a test, a container (class, nested class, parameterised template), or the process itself outside any test. |
| **statement** | One log / print statement in the source code. Identified across runs by `statement_id`. |
