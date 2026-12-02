# log-extraction-projects

Test-log extraction harnesses for open-source Java projects. Each harness is a Docker image that
runs a project's test suite and writes every log record produced during the run as JSON lines.
The records follow the [LogPath log-record standard](log-record-standard/README.md) (base 1.0.0),
plus a small per-project extension. Each record says which test session it belongs to, so
application logs can be grouped by test and compared across runs.

The first eleven projects come from the LogPath dataset. Later ones may come from other sources.

## Layout

```
log-extraction-projects/
  README.md                 this page
  PROCEDURE.md              how a new harness is built, checked and documented (phases 0–7)
  log-record-standard/      the record standard, its schemas, validator and extension registry
  tools/
    fetch-upstream.sh       check out a project's pinned upstream commit into work/<id>/src
    build.sh                build the image <id>-test-logs
  projects/<id>/            one harness per project
    upstream.env            UPSTREAM_URL and UPSTREAM_COMMIT: the system under test
    Dockerfile              build context = this folder; upstream sources = named context "upstream"
    extractor/ docker/ schema/ scripts/ analysis/
    SCHEMA.md USAGE.md DETERMINISM.md README.md
  data/<id>/                git-ignored: run output (output/, runs/)
  work/<id>/                git-ignored: upstream checkout, rebuilt at will
```

No upstream source is committed. Each project pins one upstream commit in `upstream.env`, and the
build fetches exactly that commit. The harness never changes upstream files; build adjustments are
made inside the image. `run.json` `git_commit` is always the pinned upstream commit.

## Build and run a project

Needs Docker with BuildKit (Docker Desktop, or `docker buildx`), git and, for validation, Python 3
with `pip install jsonschema referencing`.

```bash
tools/build.sh javarosa
```

The first build fetches the pinned commit into `work/javarosa/src`. Extra arguments are passed on
to `docker build`.

Run a few test classes and write the logs to `data/javarosa/out`:

```bash
docker run --rm -v "$PWD/data/javarosa/out:/output" -e TEST_CLASSES="XFormParserTest,TriggerableDagTest" javarosa-test-logs
```

Leave `TEST_CLASSES` empty to run the whole suite. Most projects have a representative selection
in `projects/<id>/scripts/sample-classes.txt`. Check the output against the standard:

```bash
python3 log-record-standard/tools/validate.py data/javarosa/out --extension projects/javarosa/schema/log-record.schema.json
```

Each project's `USAGE.md` lists its variables, exit codes and run times, and `README.md` gives its
results. The environment variables and exit codes shared by all harnesses are in
[standard §11](log-record-standard/README.md#11-harness-interface).

## Projects

| Id | Source | Upstream | Pin | Determinism study (Phase 6) |
|---|---|---|---|---|
| [ai-git-bot](projects/ai-git-bot) | LogPath | [tmseidel/ai-git-bot](https://github.com/tmseidel/ai-git-bot) | `a2f91a35` | 68-class selection |
| [atlasmap](projects/atlasmap) | LogPath | [atlasmap/atlasmap](https://github.com/atlasmap/atlasmap) | `6c07fff6` | whole suite |
| [bchemxtract](projects/bchemxtract) | LogPath | [Beilstein-Institut/BChemXtract](https://github.com/Beilstein-Institut/BChemXtract) | `eab10875` | 17-class selection |
| [dependency-check](projects/dependency-check) | LogPath | [dependency-check/DependencyCheck](https://github.com/dependency-check/DependencyCheck) | `d6c51356` | unit tests (`TEST_SCOPE=unit`) |
| [dm-ai](projects/dm-ai) | LogPath | [epam/dm.ai](https://github.com/epam/dm.ai) | `30e0bc11` | whole suite |
| [javarosa](projects/javarosa) | LogPath | [getodk/javarosa](https://github.com/getodk/javarosa) | `56a1a55f` | whole suite |
| [metastore2](projects/metastore2) | LogPath | [kit-data-manager/metastore2](https://github.com/kit-data-manager/metastore2) | `7c8dec28` | 17-class selection |
| [microcks](projects/microcks) | LogPath | [microcks/microcks](https://github.com/microcks/microcks) | `dada0b44` | whole suite (pre-standard harness) |
| [openapi-generator](projects/openapi-generator) | LogPath | [OpenAPITools/openapi-generator](https://github.com/OpenAPITools/openapi-generator) | `16ca4215` | 26-class selection |
| [pf4j](projects/pf4j) | LogPath | [pf4j/pf4j](https://github.com/pf4j/pf4j) | `beb59809` | whole suite (pre-standard harness) |
| [signservice](projects/signservice) | LogPath | [swedenconnect/signservice](https://github.com/swedenconnect/signservice) | `8b5d67a3` | whole suite |

The full pinned commit is in each project's `upstream.env`.

## Adding a project

Follow [PROCEDURE.md](PROCEDURE.md). In short: write `projects/<id>/upstream.env` with the pinned
commit, run `tools/fetch-upstream.sh <id>`, then build the harness in phases 0–5 and stop at the
cost gate before the determinism study.
