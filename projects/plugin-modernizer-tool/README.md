# Plugin Modernizer Tool

This harness captures tests of `plugin-modernizer-core` in [log-record standard 1.0.0](../../log-record-standard/README.md)
with the [Plugin Modernizer extension](schema/log-record.schema.json). The image builds from the
[pinned upstream commit](upstream.env) and runs the tests with external networking disabled.

## Output files

| File | Contents |
|---|---|
| `app-logs.jsonl` | Application and runtime library records. |
| `harness-logs.jsonl` | Test, test library, lifecycle and harness records. |
| `run.json` | Selected tests, execution outcomes, counts and offline exclusions. |
| `raw/` | Console transcript and Surefire reports by execution. |

## Quick start

Run from the repository root.

```bash
tools/build.sh plugin-modernizer-tool
tools/run.sh plugin-modernizer-tool --no-build --out data/plugin-modernizer-tool/output/sample-repeat \
  --classes-file projects/plugin-modernizer-tool/scripts/sample-classes.txt --validate
tools/run.sh plugin-modernizer-tool --no-build --suite --out data/plugin-modernizer-tool/output/unit \
  TEST_SCOPE=unit --validate
```

The representative selection contains 107 tests. The repeated study ran the full eligible core
selection of 187 out of 223 core test methods. See the [36 named exclusions with reasons](docker/offline-exclusions.txt)
and the [CLI scope decision](FINDINGS.md#9-decision).

## Documentation and layout

| Document | Contents |
|---|---|
| [USAGE.md](USAGE.md) | Docker commands, selectors, verification and example queries. |
| [SCHEMA.md](SCHEMA.md) | Record fields, process and session mapping, and capture limits. |
| [DETERMINISM.md](DETERMINISM.md) | Three-run comparison, per-test metrics and sources of variation. |
| [SURVEY.md](SURVEY.md) and [FINDINGS.md](FINDINGS.md) | Upstream measurements and the module and network decisions. |

`Dockerfile` builds the image. `docker/` contains the entrypoint and fixed fixture and exclusion
lists. `extractor/` holds the Jupiter and logging hooks, `schema/` holds the extension, and
`analysis/` holds the comparison script. The outputs are under `data/plugin-modernizer-tool/`.

## Verification results

| Run | Seconds | Tests passed | App records / sessions | Harness records / sessions | Validation |
|---|---:|---:|---:|---:|---|
| `output/sample` | 30.84 | 107 | 216 / 54 | 459 / 120 | OK |
| `output/sample-repeat` | 60.13 | 107 | 216 / 54 | 459 / 120 | OK |
| `output/recipe-checks` | 7.21 | 41 | 90 / 28 | 201 / 58 | OK |
| `output/unit` | 54.01 | 187 | 302 / 80 | 823 / 221 | OK |
| `output/cold-verified` | 44.68 | 187 | 302 / 80 | 823 / 221 | OK |

| Check | Result |
|---|---|
| V1 Image build | The final image built successfully. An independent build started from an empty Maven cache and, with the final fixture pins, passed the whole offline selection. |
| V2 Sample | Both streams contain records and all 107 tests passed in four Surefire executions. |
| V3 Validation | The reference and repeat logs validate. The failure-path runs with no test JVM produced empty streams and the expected manifests. |
| V4 Repeat | Both reference runs agree on outcomes, record counts and every event-key sequence. |
| V5 Routing | The routing checker found no unresolved origin or test-class records in the application stream. |
| V6 Capture | All 20 sampled application lines matched JSONL messages. The lifecycle probe also exercised JUL, stdout, stderr and an SLF4J marker. |
| V7 Phases | Temporary Jupiter probes exercised class and method hooks, failed setup, failures, skips, assumptions, nested and parameterized tests, and concurrent attribution. The probe exited 1 and validated. |
| V8 Outcomes | Reference lifecycle counts match Surefire XML. Plain Surefire reproduced the three residual failure modes used to choose the offline exclusions. |
| V9 Selectors and scopes | A single method and the eligible unit suite exited 0. Unknown and excluded selectors, invalid scope, and empty integration-test scope exited 2. |
| V10 Environment | `INFO` reduced the two-class selection from 29 application records to 9. The console switch suppressed stdout and stderr while preserving JUL. Stack depth dropped frames, identifiers propagated, and rerunning into an output directory replaced its records. |
| V11 Offline and crash | The offline reference passed. The constrained test JVM returned exit 3 with `complete: false`. |
| V12 Scope | Changes are confined to the project, its schema registration and its row in `PROJECTS.md`. The pinned checkout matches the upstream source. |
| V13 Schema registration | The standard validator finds the extension from the run's project ID. |

In the three-run study, 80 tests produced application logs on every run. Of those, 60 repeated the
same rendered messages and 78 repeated the same template sequence. [Study results](DETERMINISM.md)

## Requirements and limitations

Docker with BuildKit, Maven repository access during the build, and `uv` for validation. The
test container has no network access beyond loopback. Each selected Surefire execution uses its
own JDK 21 JVM. The documented exclusions apply to every selection, and the CLI's child-process
integration tests are outside the study scope.
