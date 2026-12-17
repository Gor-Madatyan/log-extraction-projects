# Step 7: Cost gate (full suite or selection)

Part of the [harness procedure](../PROCEDURE.md).

Estimate one whole-suite run **without running it**, then stop and report.

1. Count the whole suite, per module in scope: start from `test_classes` and `test_methods` in
   `SURVEY.md`, and add parameterised rows / data-provider rows where they can be counted (the tool
   counts annotations, not rows).
2. From the reference run, take time per test and records / MB per test. The selection is biased
   towards heavy classes, so also time one ordinary class alone, and give a range rather than one
   number.
3. Extrapolate: duration and output size of one whole-suite run at `LOG_LEVEL=DEBUG` (and at `INFO`
   if much smaller), and of the Step 8 series (three times one run, plus experiments B and C of
   [the determinism study](determinism-study.md#81-runs) if Step 8 uses a selection).
4. List the tests the whole suite would include that cannot run reproducibly (live network data, API
   keys, missing browsers or tools) and the `TEST_SCOPE` or exclusion that leaves them out
   ([P11](pitfalls.md)).

**Default rule:** the whole suite is affordable when one run is estimated at **5 minutes or less and
1 GB of output or less**, and it needs no live external data. Otherwise Step 8 uses the
representative selection. Report the estimate and a recommendation; the human decides.

## After the decision: `run.env`

Write `projects/<project-id>/run.env` once the decision is made. `tools/run.sh` and
`tools/run-repeated.sh` read it (format in the header of [tools/run.sh](../tools/run.sh)):
`RUN_CLASSES_FILE` is the selection Step 8 runs on (empty for the whole suite), and `RUN_ENV`,
`RUN_DOCKER_ARGS` and `RUN_VALIDATE` carry the variables, Docker arguments and validator command.
There is no per-project run script.
