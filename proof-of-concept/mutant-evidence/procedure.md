# Mutant evidence: common procedure and conventions

This file holds what all cases in this folder share: how mutants of the code under a test are chosen,
applied, run through an extraction harness and classified, how the case files are to be read, and which
limits apply to all of them. A case file states only what is specific to its project, and its recorded
evidence.

The procedure holds for any harness whose image compiles its classes at build time.

## 1. Procedure

### 1.1 Choose the mutants with PIT

PIT mutates bytecode, so its mutants cannot be applied to source directly. It is used as the source of
the mutant list:

1. Run PIT once, restricted to the class that contains the code under test (`targetClasses`) and to
   the test class (`targetTests`), with the default mutators and the XML report.
2. From `mutations.xml`, keep the mutants whose `mutatedMethod` is the method under test, one of its
   lambdas (`lambda$<method>$N`), or a helper of the class if the work happens there. A lambda is reported
   under its own synthetic name, so a filter on the method name alone misses it.
3. PIT runs the whole test class. `KILLED` means some test of the class caught the mutant, and the
   `killingTest` field names only the first one. `SURVIVED` therefore holds for every single test of
   the class; `KILLED` says nothing certain about one test.
4. Skip mutants the chosen test cannot reach (for example a branch for an argument value the test never
   passes, or a condition that short-circuit evaluation skips) and mutants that only switch logging off
   (`if (logger != null)`), which change the logs trivially.
5. Run either all remaining mutants or a selection. The case file states which, and how a selection was
   made.

PIT runs in a throwaway container from the harness image, with network access, through its command-line
entry point on the test runtime classpath, without any change to the project. How it is started depends
on the build tool and the test framework, and is described in the case file.

### 1.2 Apply a mutant to the source

A mutant is applied as a source edit that matches the PIT mutant at its line: a removed call for
`VoidMethodCallMutator`, a flipped comparison or boolean test for `NegateConditionalsMutator`, a replaced
return value for the return-value mutators. Each mutant is a copy of the source file with exactly one
edit, so the repository checkout (`work/`) stays unmodified. An edit that keeps the line numbering keeps
the call sites comparable. The edit and its PIT line are recorded with the result, because the PIT mutant
and the source edit are not guaranteed to be identical (one line can hold several conditionals).

### 1.3 Run the single test on a mutant

The harness does not compile when it runs the tests, so a mutated source file that is merely mounted into
the container is never compiled and the run is a baseline run. No harness change is needed: mount the
folder of mutant files, copy the mutant over the original inside the container, recompile, then start the
harness entrypoint as usual. A single file bind-mounted over a path inside the image can remain unseen by
the container, which is why the file is copied.

```bash
docker run --rm --entrypoint bash \
  -v "<output-dir>/<mutant>:/output" -v "<mutant-dir>:/mut:ro" \
  -e TEST_CLASSES="<fully.qualified.TestClass>#<method>" <project>-test-logs \
  -c "cp /mut/<mutant>.java <path-of-original-in-image> && <recompile> && \
      bash /opt/logextract/run-tests.sh"
```

The recompile step is specific to the project. A run that does not compile produces no test result; it must
not be read as a killed mutant. The `test_finished` record of the test and the session of its records have
to exist.

### 1.4 Baseline first

Run the unmutated test at least three times through the same container path and compare the records of
the test's session. The mutant results are valid only if the baselines are identical; see
[the determinism study](../../procedure/determinism-study.md).

### 1.5 Classify a run

For each mutant run, compare against a baseline:

- **Test result:** the `lifecycle.status` of the `test_finished` record (`SUCCESSFUL` or `FAILED`).
- **Logs change** is decided at one level, fixed before the runs, from the strictness order of the
  determinism study. The levels used here are: record count, template sequence, rendered messages.
  A mutant that only changes a value inside a message changes the rendered messages but not the count or
  the templates, so the level has to be stated with every result.

The pair (test result, logs change) gives the row of the
[four outcomes](../README.md#the-four-outcomes).

## 2. How to read a case file

- **Mutant ids** are `m` followed by the line of the unmutated source file, with a letter if several
  mutants share the line.
- **Line numbers** are those of the source at the commit pinned for the project
  (`projects/<project-id>/upstream.env`).
- **Source links** point into `work/`, the git-ignored checkout of that commit made by
  `tools/fetch-upstream.sh`, so they resolve only after the checkout exists.
- **`Test:n`** is a line of the test file.
- **`Rn`** is the n-th baseline record in the numbered list of the test in
  [test-evidence.md](../test-evidence.md), which also holds the test, the code under test and the origin of
  every baseline record.
- **Run data** (runs, records, harness output) is in the folder under `data/poc-mutants/` named in the case
  file (generated, git-ignored): one folder per baseline run and one per mutant, named by its id.
- **A verdict** says what the case suggests improving: the test, the logging, or nothing.

## 3. Limits that apply to every case

- A case is one test with one input. It shows that the outcomes are observable with the procedure; it is
  not a score or a rating of the method, the class or the project.
- The source edits approximate the PIT mutants (section 1.2).
- Only the records of the test's own session are compared; records of other sessions in the same output
  are ignored.
