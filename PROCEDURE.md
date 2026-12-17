# Building a log-extraction harness

How to add a project to this repository: build a Docker harness that runs the project's tests and
writes the logs they produce as JSON lines, following the
[log-record standard](log-record-standard/README.md). Then run it 3 times to see whether the
logs are the same each time.

The steps below are in order. Each one links to the page with its detail in [procedure/](procedure/).
Where an existing harness differs from these pages, follow the pages; copy from the closest existing
harness with the same stack.

## What you end up with

- A Docker image that runs the project's tests. `TEST_CLASSES` selects classes; empty means the
  whole suite.
- Two output files per run: `app-logs.jsonl` (log statements of the application) and
  `harness-logs.jsonl` (test classes and the harness itself).
- An extension schema, written before the implementation, that adds to the base standard the fields
  needed to group logs into test sessions and to link application logs to the test that caused them.
- Documents: `SURVEY.md` (size and log density per module, and the modules to read),
  `FINDINGS.md` (what the sources show, and the final modules), `SCHEMA.md` (the extension),
  `USAGE.md` (how to run), `DETERMINISM.md` (results of the repeated runs) and `README.md` (overview
  and results).

## Step 1: Set up the project

Every project lives in `projects/<project-id>/`. Its sources are never committed or changed: they
are a pinned upstream commit, checked out into `work/<project-id>/src` (git-ignored) and passed to
the Docker build as a second build context.

1. Write `projects/<project-id>/upstream.env` with the repository and the full commit hash to pin
   (normally the head of the default branch on the day you start):

   ```bash
   UPSTREAM_URL=https://github.com/<owner>/<repo>.git
   UPSTREAM_COMMIT=<full 40-character commit hash>
   ```

2. Check it out: `tools/fetch-upstream.sh <project-id>`.

## Step 2: Survey the project

First measure the project with `tools/count-size.py`: size, tests and log statements per module.
Write the output, with short notes, into `SURVEY.md`, then **stop**: the human decides from it
which modules are in scope, or drops the project.

Then read the sources of those modules. First check each one for concurrency or parallelism: the
research uses only deterministic code, so a module whose code is concurrent is excluded. For the
others, find the runtime version, which build changes the harness needs, which kinds of tests
exist, and each known problem in [pitfalls.md](procedure/pitfalls.md). Write the findings into
`FINDINGS.md`, report them, and **stop**: the human decides the final modules in scope, or drops
the project.

Detail: [survey-and-schema.md](procedure/survey-and-schema.md).

## Step 3: Define the schema

Before writing any code, write the extension schema and decide how origin is decided (application or
test), the process model, and how a test run maps to sessions. These decisions become `SCHEMA.md`
in step 5.

Detail: [survey-and-schema.md](procedure/survey-and-schema.md).

## Step 4: Implement the harness

Build the image, the entrypoint and the extractor. The container must honour the variables in the
[harness interface](log-record-standard/docs/harness-interface.md).

Detail: [implementation.md](procedure/implementation.md).

## Step 5: Write `SCHEMA.md` and `USAGE.md`

Write them as soon as the harness is implemented, before any verification run. `SCHEMA.md` documents
only the extension: the base record, files, routing, sessions and lifecycle events are documented
once, in the [log-record standard](log-record-standard/README.md), and are linked, not repeated.
`USAGE.md` is how to build, run and read the harness. Neither contains results of runs; if
verification shows that either is wrong, correct it then.

Detail: [documents.md](procedure/documents.md).

## Step 6: Verify the harness on a small selection

Choose a small set of test classes that covers every kind of test the project has, and run the
checks on it. Do not use the whole suite here; checks must stay quick to repeat. The results of the
checks go into `README.md` (step 9).

Detail and the list of checks: [verification.md](procedure/verification.md).

## Step 7: Decide what to run repeatedly

Estimate the cost of **one run of the whole suite without running it**, using the timings of the
verification runs. The method and the thresholds are in [cost-gate.md](procedure/cost-gate.md).

Then:

- **The whole suite is affordable** (fast enough, small enough output, no dependence on live
  external data): run the whole suite repeatedly. Go on to step 8.
- **It is not affordable:** step back and choose, based on what makes it costly:

  | Cause | Choice |
  |---|---|
  | Many tests, but the suite is uniform | Repeat the representative selection from step 6, plus the extra experiments for selections in [determinism-study.md](procedure/determinism-study.md) |
  | A few slow or non-reproducible tests (network, API keys, missing tools) | Run the whole suite with those tests excluded by `TEST_SCOPE` or an exclusion, and say what was left out |
  | Output volume is the problem | Compare a lower log level only if the document says what it hides |

  Report the estimate, the cause and the choice you recommend, and wait for confirmation before
  running. Record the choice in `projects/<project-id>/run.env`; the run scripts read it.

Whichever you choose, every document must state whether the whole suite was run.

## Step 8: Run repeatedly and analyse

Run the chosen tests 3 times back to back in one container, validate every run, and compare
them. Each run gets its own test JVM and output directory, but files a run leaves in the container
are seen by the next runs. Explain every difference down to its cause in the code. From the same
runs, record how many tests executed, how many produce logs, and how many of those have the same
logs in all 3 runs, raw and by template.

Detail: [determinism-study.md](procedure/determinism-study.md).

## Step 9: Write `DETERMINISM.md` and `README.md`

`DETERMINISM.md` reports the comparison; `README.md` is written last and gives the overview.

The per-test metrics of step 8 also go in the project's row of the cross-project table in
[projects/PROJECTS.md](projects/PROJECTS.md#5-per-test-determinism-metrics).

Detail: [documents.md](procedure/documents.md), [determinism-study.md](procedure/determinism-study.md#83-per-test-metrics).

## Before you call it done

- The image builds and every check of step 6 passed, or is reported as not run with the reason.
- The extension schema is in `projects/<project-id>/schema/` and registered in
  `log-record-standard/extensions/`.
- Every kept run validates `OK` and is `complete`.
- The project documents have the sections [documents.md](procedure/documents.md) lists.
- Every number in the documents can be traced to a `run.json` or report in `data/<project-id>/`
  (for `SURVEY.md`: `count-size.json`).
- Every command in the documents was run as written, from the directory the document names, and
  every relative link resolves.
- Nothing changed outside `projects/<project-id>/`, the extension copy and the project's row of
  [projects/PROJECTS.md](projects/PROJECTS.md); run output is only under `data/<project-id>/`
  (git-ignored, outside the Docker context).
