# Method: how mutants are made, run and added to the bank

The **mutant bank** is a collection of mutants that have been run and are explained well enough to be understood on
their own. Experiments take mutants from the bank to answer a question. This file describes how a mutant gets into
the bank. What the proof of concept wants to show is in [README.md](README.md).

Terms used throughout:

- A **case** is one test and the code it exercises. It is named `<n>-<project-id>-<class>`, where `<class>` is the class
  under test in lower case with hyphens.
- A **mutant** is the code under test with exactly one small change.
- The **baseline** of a case is the repeated run of its test on the unmutated code.

The steps, in order:

1. [Choose the code](#1-choose-the-code): an existing case, or a new one.
2. [Choose the mutants](#2-choose-the-mutants) by a rule fixed before the runs.
3. [Apply](#3-apply-a-mutant) and [run](#4-run) them, the baseline first.
4. [Compare](#5-compare-a-run-with-the-baseline) each run with the baseline, which gives the
   [outcome](#6-the-four-outcomes).
5. [Check the result of the code](#7-check-the-result-of-the-code).
6. [Add them to the bank](#8-the-bank): list all of them, then [explain](#9-explain-a-mutant) them.

## 1. Choose the code

The conditions for a test are in [README.md](README.md#how-tests-are-chosen). The project needs an extraction harness
whose image compiles the classes at build time.

A new case needs two files in `baselines/<case>/` before its mutants can be explained.

**`context.md`** explains the code to a reader who knows Java but not the project:

1. What the code is for: the purpose of the class, and each domain term of the code and the logs in one sentence.
2. What the test does: its input, the call and every assertion, in words, followed by the test source.
3. What happens in the call: the steps in execution order, each with the method, what it reads, what it writes and
   whether it logs. Mutant files refer to these steps.
4. The code: one subsection for every method that is mutated or needed to explain a mutant, with a sentence on what it
   does and its source with the original line numbers. Parts the test does not reach are left out, and the gap is
   marked. The section is extended when a new mutant needs more code.

**`baseline.md`** describes the unmutated run:

1. Which runs form the baseline, where their data is, and whether they were identical.
2. The records, numbered `R1…Rn`: level, call site, message, and origin (setup, entry method, helper, deeper call).
   Shortened messages are marked.
3. The log statements behind the records: call site, template, when it is written, and what its values are.
4. The steps of the call that write no record.

Line numbers are those of the source at the commit pinned in `projects/<project-id>/upstream.env`. Source links
point into `work/<project-id>/src`, the git-ignored checkout made by [fetch-upstream.sh](../tools/fetch-upstream.sh), so
they resolve only after the checkout exists.

## 2. Choose the mutants

[PIT](https://pitest.org) supplies the list of possible mutants. It mutates bytecode, so its mutants are not run
directly; each chosen one is repeated as a source edit ([section 3](#3-apply-a-mutant)).

1. **Run PIT** restricted to the class with the code under test (`targetClasses`) and to the test class (`targetTests`),
   with the default mutators and XML output. Run it in a throwaway container from the harness image, with network
   access, through its command-line entry point on the test runtime classpath. The project is not changed. How PIT is
   started depends on the build tool and the test framework, and is written into `mutants/<case>/README.md`.
2. **Keep the methods in scope**: the method under test, its lambdas, and the helpers that do its work. PIT
   reports a lambda under its own name (`lambda$<method>$<n>`), so a filter on the method name alone misses it.
3. **Find the mutants the test reaches.** Run PIT for the chosen test alone: with its option for single test methods
   if the plugin of the test framework supports it, otherwise with a throwaway class that holds only a copy of the
   test. Mutants with the status `NO_COVERAGE` are not reached. Where this is not possible, decide it by reading the
   code for the input of the test, and say so. A line can be reached although a condition on it is not, because
   short-circuit evaluation skips it.
4. **Fix the rule** that selects from the reached mutants, and write it into `mutants/<case>/README.md` before the first
   mutant runs. The default is all of them. A narrower rule uses properties known before the run, such as the method or
   the PIT mutator, never an expected or observed outcome.

The PIT status is not the result of a mutant. In a run with the whole test class, `KILLED` means that some
test of the class failed, and `killingTest` names only the first. `SURVIVED` holds for every single test of the class.

## 3. Apply a mutant

A mutant is a copy of the original source file with exactly one edit that does what the PIT mutant does at that line,
for example:

| PIT mutator | Source edit |
|---|---|
| `VoidMethodCall` | the call is removed |
| `NegateConditionals` | one comparison or boolean test is negated |
| return value mutators | the returned value is replaced by the one in the PIT description |

- The edit keeps the line numbering, so that call sites stay comparable. A removed call that spans several lines leaves
  empty lines.
- One line can hold several conditions. PIT reports one mutant for each, and the edit has to change the right one.
- The checkout in `work/` is never edited.
- The id is `m` and the line of the original file, padded to at least three digits, for example `m072`. If several
  mutants share the line, a letter follows, for example `m078a`. Ids are unique within a case; elsewhere a mutant is
  named `<case>/<mutant-id>`.
- The edit is recorded as a complete diff, together with the line and the mutator of the PIT mutant.

## 4. Run

### Where the data goes

Run data is generated and git-ignored. Each case has one folder, `data/poc-mutants/<case>/`:

| Path | Content |
|---|---|
| `pit/` | the PIT reports |
| `src-mutants/` | the unmutated file as `original.java`, and one `<mutant-id>.java` per mutant |
| `scripts/` | the scripts that make, run and compare the mutants |
| `baseline-<n>/`, `<mutant-id>/` | the output of one run |
| `results.json` | the facts of every mutant that was run |

If the data of a case is somewhere else, `mutants/<case>/README.md` says where. Because run data is not committed, everything
needed to repeat a mutant is also in its documentation.

### One run

The harness does not compile when it runs the tests, so a source file that is only mounted would have no effect. The
file is copied over the original inside the container and recompiled, then the unchanged harness entrypoint is started:

```bash
docker run --rm --entrypoint bash \
  -v "<case-data>/<run>:/output" -v "<case-data>/src-mutants:/mut:ro" \
  -e TEST_CLASSES="<fully.qualified.TestClass>#<method>" <project-id>-test-logs \
  -c "cp /mut/<file>.java <path-of-original-in-image> && { <recompile> || { echo COMPILE_FAILED; exit 9; }; } && \
      timeout <seconds> bash /opt/logextract/run-tests.sh"
```

- `<case-data>` is an absolute path. Mount the folder of the mutants, not the single file: a file mounted over a path inside
  the image can stay unseen.
- `<recompile>` is specific to the project and is written into `mutants/<case>/README.md`. It runs offline and compiles
  with the Java level, the classpath and the annotation processors of the project, with debug information (`-g`).
- The time limit ends a mutant that loops forever. Set it well above the duration of a baseline run.
- Use one image for all runs of a case, built from the current harness and the pinned commit.

### Baseline first

Run `original.java` at least three times through this same path. The records compared in
[section 5](#5-compare-a-run-with-the-baseline) have to be identical in all of these runs, down to the rendered messages.
Only then can a difference be blamed on a mutant. If they are not, the test cannot be used; the
[determinism study](../procedure/determinism-study.md) describes the usual causes.

### When a run is valid

- The mutant compiled. A compile error is not a failed test.
- The mutant was really applied: its class files differ from those compiled from `original.java`, and compiling
  `original.java` gives class files identical to those in the image. Compare all class files of the source file,
  including nested classes.
- The harness completed: [exit code](../log-record-standard/docs/harness-interface.md#exit-codes) `0` or `1`, and
  `"complete": true` in `run.json`.
- The test has a result: exactly one `test_finished` record for it in `harness-logs.jsonl`, with the status
  `SUCCESSFUL` or `FAILED`.

An invalid run is repeated once its cause is fixed. If a mutant has no valid run, for example because it
never ends, it is not added to the bank and is named with the reason in `mutants/<case>/README.md`.

## 5. Compare a run with the baseline

**Test:** `lifecycle.status` of the `test_finished` record. `SUCCESSFUL` is *passes*, `FAILED` is *fails*. The `exception`
of the record holds the assertion or the exception.

**Logs:** only the records that belong to the test are compared, in the order in which they were written. They are the
records of `app-logs.jsonl` with

- `record_type` = `log`,
- `session.key` = the key of the test,
- `session.phase` = `test_body`,
- `session.attribution` = `test_thread`.

The fields are described in the [log-record standard](../log-record-standard/docs/record.md). The records are compared at
three levels, and every level that differs is recorded:

| Level | What is compared |
|---|---|
| count | the number of records |
| templates | the sequence of level, class and method of the call site, and message template |
| messages | the sequence of level, class and line of the call site, and rendered message, without any mask |

**"Logs change" means that the messages level differs.** It is the strictest of the three, so a run that
is identical there is identical at all levels. The level is the same for every case. An experiment can use another
level, because all of them are recorded, and has to say so.

Records that setup writes before the mutated code runs have to be identical in every mutant run. If they are not,
find out why before using the run.

## 6. The four outcomes

The test and the logs each react or do not react, which gives the outcome of a mutant:

| Outcome | Test on the mutant | Messages level |
|---|---|---|
| test fails, logs change | `FAILED` | differs |
| test fails, logs do not change | `FAILED` | identical |
| test passes, logs change | `SUCCESSFUL` | differs |
| test passes, logs do not change | `SUCCESSFUL` | identical |

The outcome is a fact about one run, not a judgement of the test or the logging. It does not even say whether the
mutant did any damage: a mutant can make no difference for the input of the test, or reach the same correct result by
another route. This is why the result of the code is checked separately. Conclusions are drawn in experiments.

## 7. Check the result of the code

The result is everything the code under test hands on: return values, changed arguments and state, written files. It is
compared with the result of the unmutated code for the same input:

| Value | Meaning |
|---|---|
| correct | the same result as the unmutated code |
| wrong | the code ends normally with another result, whether or not the test notices |
| crash | an exception leaves the code under test |
| not yet checked | only for mutants that are not explained yet |

State how it is known. From strongest to weakest:

1. **Assertion or exception:** the failure of the test shows it. A passing assertion shows only that the part it checks is
   correct.
2. **Probe:** a small program that repeats the statements of the test on the mutant and prints the result, also the
   parts that the test does not check. Run it on `original.java` too, for comparison. Mask values that differ between
   runs, and say which.
3. **Reading the code** for the input of the test.

Use a probe when the test passes and its assertions do not cover the whole result.

## 8. The bank

### What may enter it

A mutant is added when all of these hold:

- it was run as described here, and the baseline runs of its case were identical;
- its run is [valid](#when-a-run-is-valid);
- its full edit is known.

The bank is independent of any experiment. The outcome is never a reason to leave a mutant out: one without any effect
and one that is similar to another also belong in it. Each experiment decides which mutants it uses.

### Listed and explained

- **Listed**: the mutant has a row in the index, `mutants/README.md`, with the facts of the run. Every mutant that
  was run and may enter the bank is listed.
- **Explained**: it also has its own file, `mutants/<case>/<mutant-id>.md`. An experiment that says something about a
  single mutant needs it explained; one that only counts or filters can also use listed ones.

### The index

`mutants/README.md` is one table over all cases:

| Column | Content |
|---|---|
| Mutant | `<case>/<mutant-id>`, linked if it is explained |
| Method | the mutated method |
| PIT mutator | its name |
| Change | the mutation in a few words |
| Test | passes, or fails with the assertion or exception |
| Logs change at | none, or the [levels](#5-compare-a-run-with-the-baseline) that differ |
| Result of the code | a value of [section 7](#7-check-the-result-of-the-code) |
| Outcome | one of the [four outcomes](#6-the-four-outcomes) |

### The README of a case

`mutants/<case>/README.md` holds what is specific to the case:

1. How its mutants were made and run: how PIT is started, the recompile step, and the probe if there is one.
2. The rule by which they were chosen, and what was left out.
3. Where the run data is, and which evidence is missing.

### Who links to whom

Experiments link to mutants and baselines, and mutants link to baselines. A mutant file never links to an experiment, so
it stays valid whatever is concluded from it. No file repeats what another one owns, except for the index and the
tables of an experiment, which summarise mutant files.

## 9. Explain a mutant

The same questions are answered for every mutant:

- What does the mutated statement do, and what was changed?
- What happens in the run, and is the result of the code wrong? How is that known?
- Why does the test fail or pass?
- Which log records are missing, changed or added, and why?
- Which of the four outcomes is this? Only its name, without interpreting it.

The explanation ends there. What the outcome says about the test or the logging, what should be improved, and how the
mutant compares with others belongs in an experiment.

Someone who reads only `context.md` and the mutant file must be able to follow it. Explain the code in words, and quote only
the lines that are needed. Use this template:

````markdown
# <mutant-id>: <what the mutation does, in plain words>

| | |
|---|---|
| Location | `<Class>.<method>`, line <n>, with a link to the source |
| PIT mutator | <name> |
| Test | passes / fails (<assertion or exception>) |
| Logs | change at <levels> / do not change; <baseline> → <mutant> records |
| Result of the code | correct / wrong / crash; known from <assertion, exception, probe, or reading the code> |
| Outcome | test <fails / passes>, logs <change / do not change> |

## The change

<The edit as a complete diff, with enough lines around it to be understood and repeated.>

## What this code does

<The role of the statement in this test. Link to the step in context.md, and quote the few lines that the
explanation needs.>

## What happens with the mutant

<The run step by step, from the mutated statement to the end: which path is taken, which values differ, and
what the code returns or writes in the end.>

## Why the test fails / passes

<Failing: the assertion or exception, and how the mutation leads to it. Passing: what each relevant assertion
checks, and why it still holds.>

## What changes in the logs

<Missing, changed and added records, before and after, side by side, each with the reason. Refer to records
as Rn. If nothing changes: why no log statement is affected.>
````

## 10. Limits

- A case is one test with one input. Its mutants are not a score or a rating of the method, the class or the project.
- A source edit approximates the PIT mutant. The compiled code of the two can differ.
- Records that other threads write while the test runs are not compared.
