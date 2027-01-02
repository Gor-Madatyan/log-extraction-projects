# Plan: build a mutant bank, and base the experiments of the proof of concept on it

This plan describes the target and the way to it, not the current state of the files. It is deleted when it is no longer
needed (section 5). Nothing may link to it.

## 1. Goal

The goal is a **mutant bank**: a growing collection of mutants that have been run and are explained well enough to
be understood on their own. Experiments take mutants from the bank to answer a question, and observations are made
there.

- **The bank is independent of any experiment.** A mutant enters it because it was run and is understood, not because it
  shows a wanted outcome. The same mutant can be used in several experiments.
- **Bank files explain, in a fixed format.** A mutant file says what was changed, why the test failed or passed, which
  logs changed, and which of the four outcomes this is. It holds no observations.
- **Experiments are open.** An experiment can be about anything that can be answered with mutants from the bank. Its
  observations stay in its own files.
- **[README.md](README.md) is the main report.** It says what is to be proved and how, and after every experiment it is
  updated with a summary of what went right and what went wrong.
- **A reader can understand a mutant without opening the upstream project.** The code and the background it needs are
  in the documentation, explained in words and not only pasted.

The bank is never finished: new mutants and cases are added to it, and new experiments are based on it.

## 2. Target structure

```
proof-of-concept/
  README.md                     main report
  method.md                     how mutants are made, run and added to the bank; the four outcomes
  baselines/
    <case>/
      context.md                the code under test and the test, explained
      baseline.md               the unmutated run and its records
  mutants/                      the bank
    README.md                   index of the bank over all cases, for choosing mutants
    <case>/
      README.md                 how the mutants of this case were made and run
      <mutant-id>.md            one mutant, explained
  experiments/
    <n>-<question>/             one experiment = one question, answered with mutants from the bank
      README.md                 the question and the answer; everything else is up to the experiment
```

A `<case>` is one test and the code it exercises, named `<n>-<project-id>-<class>`. Mutant ids are unique only within a
case. Outside the folder of the case, a mutant is named `<case>/<mutant-id>`.

Experiments are named after their question, not after a case, because one experiment can use mutants of several cases.

Links go in one direction: experiments link to mutants and baselines, mutants link to baselines. A mutant file does not
link to an experiment, so it stays valid whatever is concluded from it.

### Explanations are fixed, experiments are open

**An explanation has a stable format**, because the same questions have to be answered for every mutant:

- What does the mutated statement do, and what was changed?
- What happens in the run, and is the result of the code wrong? How is that known?
- Why does the test fail or pass?
- Which log records are missing, changed or added, and why?
- Which of the four outcomes is this? Only the name of the outcome, without interpreting it.

The explanation ends there. What the outcome says about the test or the logging, what should be improved, and how the
mutant compares with others is not part of it.

**An experiment has no fixed set of questions and no fixed format.** It can look at one mutant or at the whole bank, at the
tests, the logs, the code, the kinds of mutation or the method itself. It can count, compare, try out a change or test an
idea that has nothing to do with the four outcomes. The only condition is that it is answered with mutants from the bank.

## 3. The bank

### What may enter it

A mutant is added when all of these hold:

- it was run with the procedure in `method.md`, and the baseline runs of its case were identical;
- the run is valid: the mutant compiled, was really applied, and the test has a result;
- its full edit is known.

The outcome is never a reason to leave a mutant out. A mutant without any effect, and one that is similar to another, also
belong in the bank: each experiment decides which mutants it uses.

### Two levels of entry

- **Listed**: one row in the index, with the facts that the run produced. Every mutant that was run is listed.
- **Explained**: it also has its own file, which says why the test passed or failed, which records changed and why, and
  whether the result of the code is wrong. An experiment that says something about a single mutant needs it explained; an
  experiment that only counts or filters can also use listed ones.

This keeps the whole bank visible while the explanations are written in batches.

### How a mutant is added

1. Choose the code: an existing case, or a new case. A new case first needs its `context.md` and `baseline.md`.
2. Choose the mutants from the PIT report by a rule that is fixed before the runs, for example all mutants that the test
   reaches. Write the rule into `mutants/<case>/README.md`.
3. Run them and compare them with the baseline.
4. List all of them in the index.
5. Explain them, one file each.

## 4. What each file contains

### 4.1 `README.md`, the main report

1. **What is to be proved**: the claim of the proof of concept.
2. **How it is tested**: the bank and the experiments in a few sentences, what makes a comparison valid, how tests are
   chosen, and a link to `method.md`.
3. **Results**: one short block per experiment, in this form:
   - the question, in one sentence, and a link to the experiment;
   - **what went right**: what was found;
   - **what went wrong**: what did not work, what stayed open, and what had to be corrected;
   - what this changes for the bank or the next experiment.
4. **Conclusion so far**: what the experiments together say about the claim.
5. **Contents**: links to `method.md`, `baselines/`, `mutants/` and `experiments/`.

Sections 3 and 4 are the only ones that report results, and they say so. The rest must stay true when a mutant or an
experiment is added (rule in [CLAUDE.md](../CLAUDE.md)).

### 4.2 `baselines/<case>/context.md`

For a reader who knows Java but not the project:

1. **What the code is for**: the purpose of the class in the project, and the domain terms used in the code and the
   logs, each explained in one sentence.
2. **What the test does**: its input, the call and every assertion, in words, followed by the test source.
3. **What happens in the call**: the steps in execution order, each with the method, what it reads, what it writes
   and whether it logs. This is the map to which the mutant files refer.
4. **The code**: every method that is mutated or needed to explain a mutant, one subsection each: a sentence on
   what it does, then the source with its original line numbers. Leave out parts that the test does not reach,
   and mark the gap.

It is extended when a new mutant needs code that is not there yet.

### 4.3 `baselines/<case>/baseline.md`

1. Which runs form the baseline, where their data is, and whether they were identical. The records come from these runs,
   which are also the ones the mutants are compared with.
2. The numbered records `R1…Rn`: level, call site, message, and origin (setup, entry method, helper, deeper call).
   Shortened messages are marked.
3. The log statements behind the records: call site, template, when it is written and what its values are.
4. The steps of the call that write no record.

### 4.4 `mutants/README.md`, the index

One table over all cases, so that mutants for an experiment can be found by their properties:

| Column | Content |
|---|---|
| Mutant | `<case>/<mutant-id>`, linked if it is explained |
| Method | the mutated method |
| PIT mutator | its name |
| Change | the mutation in a few words |
| Test | passes, or fails with the assertion or exception |
| Logs change at | none, or the levels: count, templates, messages |
| Result of the code | correct, wrong, crash, or not yet checked |
| Outcome | one of the four outcomes defined in `method.md` |

The outcome needs one fixed level for "logs change": rendered messages, stated in `method.md`. The changes are still
recorded at every level, so an experiment can use another level.

### 4.5 `mutants/<case>/README.md`

1. How the mutants of this case were made and run: PIT, recompiling, and the probe if there is one.
2. The rule by which they were chosen, and what was left out.
3. Where the run data is, and which evidence is missing.

### 4.6 `mutants/<case>/<mutant-id>.md`

Use this template for every mutant:

````markdown
# <mutant-id>: <what the mutation does, in plain words>

| | |
|---|---|
| Location | `<Class>.<method>`, line <n>, with a link to the source |
| PIT mutator | <name> |
| Test | passes / fails (<assertion or exception>) |
| Logs | change at <levels> / do not change; <baseline> → <mutant> records |
| Result of the code | correct / wrong / crash; known from <assertion, probe, or reading the code> |
| Outcome | test <fails / passes>, logs <change / do not change> |

## The change

<The edit as a complete diff, with enough lines around it to be understood. Run data is not committed, so the
mutant must be reproducible from this file.>

## What this code does

<The role of the statement in this test. Link to the step in context.md, and quote the few lines that
the explanation needs.>

## What happens with the mutant

<The run step by step, from the mutated statement to the end: which path is taken, which values differ,
and what the code returns or writes in the end.>

## Why the test fails / passes

<Failing: the assertion or exception, and how the mutation leads to it. Passing: what each relevant
assertion checks, and why it still holds.>

## What changes in the logs

<Missing, changed and added records, before and after, side by side, each with the reason. Refer to
records as Rn. If nothing changes: why no log statement is affected.>
````

### 4.7 `experiments/<n>-<question>/`

There is no template. The structure follows from the question, and an experiment can add files of its own. Its
`README.md` only has to let a reader follow it and the main report summarise it:

- what the experiment wants to find out;
- which mutants it uses and how they were chosen, with links;
- what was done, and what was found;
- what went right, what went wrong, and what the answer does not cover.

Mutants are linked, not explained again. If the evidence of an experiment does not fit into one readable file, split it.

## 5. Phases

Every phase leaves the documentation readable and without broken links.

| Phase | Work | Done when |
|---|---|---|
| 1. Method | Write `method.md`: how mutants are chosen, applied, run and compared, the four outcomes, the level for "logs change", the rules of the bank (section 3) and the fixed questions of an explanation (section 2) | it names no case or experiment, and a new mutant could be added from it |
| 2. Pilot | One case: baseline, mutants, index. **Stop for review** of the format by the user | the checks in section 6 pass and the format is approved |
| 3. Fill the bank | The other cases in the approved format, one session per case, in batches if a case has many mutants | every mutant that was run is listed and explained |
| 4. Experiments | Agree on a question with the user, choose mutants from the bank, carry out the experiment | the experiment answers its question, or says why it cannot |
| 5. Report | Update `README.md` after each experiment (section 4.1) | every statement in the results links to an experiment or a mutant |
| 6. Clean up | Remove documentation that is not part of the target structure, once its content is covered | no link to a deleted file is left in the repository |
| 7. Extend the bank | New mutants or new cases, as decided by the user; the steps are in section 3 | the new mutants are listed and explained |

Phases 4, 5 and 7 repeat. Once they work from `method.md` alone, this plan is no longer needed and is deleted.

## 6. Checks

For the bank:

- Every mutant file answers all the fixed questions of section 2. Baseline files, mutant files and the index contain no
  verdict, no improvement and no comparison with another mutant; mutant files and the index name the outcome only.
- The index and the mutant files agree with each other and with the run data.
- Source excerpts and line numbers match the files in `work/<project-id>/src`.
- Someone who reads only `context.md` and one mutant file can say what the code does, what was changed, and why the
  test and the logs reacted as they did.

For all files:

- Every relative link and every anchor resolves.
- No file repeats what another file owns (section 4). The exceptions are the index and tables in an
  experiment, which summarise the mutant files.

## 7. Rules for the sessions

- Running and documenting mutants and experiments can be done in one session. Changing the harness documentation, the
  pipeline or a workflow is a different work mode under [CLAUDE.md](../CLAUDE.md): stop and ask the user first.
- If evidence is missing and cannot be produced in the session, record it in `mutants/<case>/README.md`.
- Content that is already documented is reused: move each part to the file that owns it, and split explanation from
  observation (section 2). Do not change results while moving them. If a result looks wrong, report it to the user first.
- Explain a mutant before drawing a conclusion from it. An observation that comes up while explaining goes into an
  experiment, or is reported to the user if there is none for it yet.
