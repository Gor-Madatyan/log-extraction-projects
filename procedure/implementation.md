# Step 4: Implement the harness

Part of the [harness procedure](../PROCEDURE.md).

## Naming and layout

These keep the projects comparable. Paths without a leading folder are relative to
`projects/<project-id>/`. The folder layout itself is in
[standard: layout](../log-record-standard/docs/harness-interface.md#layout-in-the-project-folder).

| Item | Convention |
|---|---|
| Harness folder | `projects/<project-id>/`. Nothing outside it is modified, except the copy of the extension schema in `log-record-standard/extensions/` (check V12) |
| Upstream | `upstream.env` (`UPSTREAM_URL`, `UPSTREAM_COMMIT`); checked out by `tools/fetch-upstream.sh` into `work/<project-id>/src`, never edited. Build adjustments happen inside the image only |
| Project id | Lower-case letters, digits and `-`. The same in `project`, the extension name and the image name |
| Image name | `<project-id>-test-logs` |
| Extension | `schema_extension = "<project-id>/<version>"`; schema in `schema/log-record.schema.json`, copied to `log-record-standard/extensions/<project-id>.schema.json` |
| Capture code | `extractor/` (Java package `logextract`, harness name `logextract`) |
| Container files | `docker/` (`run-tests.sh` entrypoint, logging configuration) |

## Start from an existing harness

Do not write the capture code from scratch: adapt the newest harness in `projects/*/` with the same
build tool, test framework and logging backend (for example, search `projects/*/extractor` for a
TestNG listener or a Log4j 2 appender). Each folder in [projects/](../projects) is one harness. The stack
recorded in `FINDINGS.md` (sections 4 and 5) tells you which one fits.

## 4.1 Docker image (`Dockerfile`)

Built with `tools/build.sh <project-id>` (from any folder). It fetches the pinned commit when needed
and runs `docker build` with the harness folder as the build context, the upstream checkout as a
second named context `upstream`, and `GIT_COMMIT` set to the pinned commit. In the Dockerfile,
harness files are copied from the main context (`COPY extractor/ …`) and upstream files with
`COPY --from=upstream …`.

- **Multi-stage:** (1) build the extractor jar; (2) copy the upstream sources with
  `COPY --from=upstream . .` (add `--exclude=` for large trees the tests do not read), so harness
  changes do not rebuild the slow layers, and compile main and test classes with all dependencies in
  the local repository; (3) add the extractor, `run-tests.sh`, logging configuration and extension
  schema.
- **Classpath split** recorded at build time into `/opt/logextract/` (`app-modules.txt`,
  `app-classpath.txt`, `test-classpath.txt`) for the origin classifier.
- **Build adjustments** (no re-runs, no build cache, harness `argLine`…) are made inside the image
  only, each with a `grep -q` guard so the build **fails** if the upstream line it edits has
  changed. Comment each one with its reason.
- `ARG GIT_COMMIT` → `ENV GIT_COMMIT` (into `run.json`), `VOLUME ["/output"]`,
  `ENTRYPOINT ["bash", "/opt/logextract/run-tests.sh"]`.
- `Dockerfile.dockerignore`: only the harness's own build outputs (`extractor/target`) and anything a
  script may write inside the folder. The upstream checkout is already clean (no `.git`, no build
  outputs).

## 4.2 Entrypoint (`docker/run-tests.sh`)

The variables, their defaults and the exit codes are fixed by the standard:
[environment variables](../log-record-standard/docs/harness-interface.md#environment-variables),
[exit codes](../log-record-standard/docs/harness-interface.md#exit-codes). On top of that:

- Validate the variables (bad value → exit 2). Project-specific variables never reuse a standard
  name.
- `TEST_CLASSES` accepts simple and fully-qualified names, `Class#method`, comma- or space-separated
  (Surefire patterns where the build tool supports them). **Empty → the whole suite within
  `TEST_SCOPE`, with exactly the upstream selection** (no `-Dtest` at all for Maven).
- A requested name that matches nothing → exit 2, listed in `run.json` `ext.unmatched_selection`.
- Run the tests offline without recompiling (`mvn -o surefire:test`), with the extractor added to
  the test classpath and the harness logging configuration.
- Tee the console to `raw/console.log`, copy Surefire reports to `raw/surefire-reports/`.
- Write `run.json` **last**. Compute the exit code from the records, never pass the build tool's
  exit code through ([P7](pitfalls.md)).
- Replace existing output files; hand them to the owner of the mounted directory.

## 4.3 Extractor (`extractor/`)

| Component | Job |
|---|---|
| `LogExtractListener` (JUnit Platform `TestExecutionListener`) | Lifecycle records, current session, `plan_finished` counts |
| `PhaseExtension` (Jupiter extension, auto-detected) / a TestNG listener | `phase_started` records for `test_body` and `after_each` |
| One appender per logging backend | Log records with template, arguments, MDC, exception |
| `ConsoleCapture` | `stdout` / `stderr` lines as records (`level` and `logger` null) |
| `OriginClassifier` | `origin` from the caller's code source, walking past platform frames |
| `Recorder` / `SessionTracker` | One `seq` counter per process for both files, session attribution, one line written and flushed per record |
| `StackTraces` | Native stack-trace rendering, `MAX_STACK_DEPTH`, `frames_omitted` |
| `RunManifest` | Reads both files and writes `run.json` |

Adapt these from the closest existing harness ([above](#start-from-an-existing-harness)) rather than
rewriting them.
