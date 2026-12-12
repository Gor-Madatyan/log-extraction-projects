# log-extraction-projects

Test-log extraction harnesses for open-source Java projects. Each harness is a Docker image that
runs a project's test suite and writes every log record produced during the run as JSON lines.
The records follow the [log-record standard](log-record-standard/README.md),
plus a small per-project extension. Each record says which test session it belongs to, so
application logs can be grouped by test and compared across runs.

Each project folder has its own `README.md`; see [Projects](#projects).

## Layout

```
log-extraction-projects/
  README.md                 this page
  PROCEDURE.md              how a new harness is built, checked and documented: overview of the steps
  procedure/                the detail of each step, the checks and the known pitfalls
  log-record-standard/      the record standard, its schemas, validator and extension registry
  tools/
    fetch-upstream.sh       check out a project's pinned upstream commit into work/<id>/src
    build.sh                build the image <id>-test-logs
    run.sh                  run a harness once, as projects/<id>/run.env specifies
    run-repeated.sh         run it N times in a row (determinism study), one directory per run
    count-size.py           size, test and log-statement counts per module (survey, step 2)
  projects/<id>/            one harness per project
    upstream.env            UPSTREAM_URL and UPSTREAM_COMMIT: the system under test
    run.env                 how tools/run.sh runs the harness: default selection, docker arguments, validator
    Dockerfile              build context = this folder; upstream sources = named context "upstream"
    extractor/ docker/ schema/ scripts/ analysis/
    SURVEY.md FINDINGS.md SCHEMA.md USAGE.md DETERMINISM.md README.md
  data/<id>/                git-ignored: run output (output/, runs/), count-size.json
  work/<id>/                git-ignored: upstream checkout, rebuilt at will
```

No upstream source is committed. Each project pins one upstream commit in `upstream.env`, and the
build fetches exactly that commit. The harness never changes upstream files; build adjustments are
made inside the image. `run.json` `git_commit` is always the pinned upstream commit.

## Build and run a project

Needs Docker with BuildKit (Docker Desktop, or `docker buildx`), git, Python 3 and, for validation,
[uv](https://docs.astral.sh/uv/): the validator's folder is a uv project that installs its own
dependencies.

```bash
tools/build.sh <id>
```

The first build fetches the pinned commit into `work/<id>/src`. Extra arguments are passed on
to `docker build`.

Run a few test classes and write the logs to `data/<id>/out`:

```bash
docker run --rm -v "$PWD/data/<id>/out:/output" -e TEST_CLASSES="<ClassA>,<ClassB>" <id>-test-logs
```

Or let the project's `run.env` decide the selection, the `docker run` arguments and the output folder
(`data/<id>/output/run`); container variables are passed as is, and `--validate` checks the output:

```bash
tools/run.sh <id>
tools/run.sh <id> LOG_LEVEL=INFO TEST_CLASSES=<ClassA> --validate -- --cpus=2
```

Leave `TEST_CLASSES` empty to run the whole suite. A project may provide a representative selection
in `projects/<id>/scripts/sample-classes.txt`. Check the output against the standard (`run.env`
names the validation command of a project that needs its own):

```bash
uv run --project log-record-standard/tools log-record-standard/tools/validate.py data/<id>/out --extension projects/<id>/schema/log-record.schema.json
```

Each project's `USAGE.md` lists its variables and exit codes, and `README.md` gives its results.
The environment variables and exit codes shared by all harnesses are in
[standard: harness interface](log-record-standard/docs/harness-interface.md).

## Projects

Each folder in [projects/](projects) is one harness. The upstream repository and the pinned
commit are in its `upstream.env`; its determinism study and results are in its `DETERMINISM.md` and
`README.md`.

## Adding a project

Follow [PROCEDURE.md](PROCEDURE.md). In short: write `projects/<id>/upstream.env` with the pinned
commit, run `tools/fetch-upstream.sh <id>`, then build and verify the harness and stop at the cost gate
before the repeated runs.
