# Proof of concept: do logs reveal what a test misses?

## Claim

A test and the logs its code writes are two independent observations of the same behaviour. When
the code under test is changed (mutated), the test may notice (it fails), the logs may notice (they
differ from the unmutated run), both, or neither. Comparing the two answers a question that neither
the test result nor the log alone can answer: **is the logging of this code worth anything, and is
the test strong enough?**

The proof of concept shows that this comparison can be made on real projects with the existing
extraction harnesses, and that each of the four outcomes below is observable and means something.

## The four outcomes

One mutant of the method a test exercises, one run of that test, compared against the unmutated run:

| Test on the mutant | Logs of the test | Reading | Action |
|---|---|---|---|
| fails | change | the logging follows the behaviour, and the test catches the change | none: robust logging, the mutant is killed |
| fails | do not change | the logs do not reflect what the mutated code does | improve the logging |
| passes | change | the logs saw a change the test did not | improve the test |
| passes | do not change | neither observed the change | improve both |

The last row holds only for a mutant that really changes behaviour. A mutant that changes neither
behaviour nor logs is an equivalent mutant and says nothing about the test or the logging; it has to be
excluded, not counted.

The third row has a similar condition. Logs can also change because the mutated code reaches the same
correct result by another route. The action "improve the test" applies only if the mutant makes something
wrong that the test could assert on; otherwise the row shows only that the logs are sensitive to the path,
and no action follows. Every mutant in this row has to be checked for this before it is counted against
the test.

## What has to hold for the comparison to be valid

- **The unmutated logs are reproducible.** A difference between the unmutated and the mutated run
  can be blamed on the mutant only if repeating the unmutated run gives identical logs. This is what
  the [determinism study](../procedure/determinism-study.md) establishes per test; a test that is not
  deterministic cannot be used.
- **"Logs change" is defined once, before any mutant runs.** The comparison uses the mask levels of
  [comparing runs](../log-record-standard/docs/comparing-runs.md) and the strictness order of the
  determinism study (record count, multiset of templates, template sequence, rendered messages), so a
  changed value, a removed record and an added record are told apart and reported separately.
- **Only records that belong to the test are compared:** the test's own session, test thread, test
  body phase. Records written by setup that the test runs before the code under test are part of the
  baseline but cannot react to a mutant of that code.

## How tests are chosen

A test is a candidate when all of these hold:

- it is in a module classified SPARSE in [PROJECTS.md](../projects/PROJECTS.md): the question matters
  most where logging is scarce, so the logs that do exist must carry weight;
- its logs are identical across repeated runs;
- it writes enough records, from enough distinct logger call sites, for a mutant to be able to change
  them in more than one way, so a single statement cannot make the experiment trivial;
- the logs of interest are written by the code that gets mutated, or by calls beneath it, and not only
  by setup;
- its assertions are specific enough that a mutant of the code under test can plausibly make it fail,
  and it does not depend on the network, the clock or the machine.

Where the logs of a test come from (setup, the entry method, helpers of its class, deeper calls) decides
which mutation targets can change them, so the origin of every record is part of the evidence.

## What the proof of concept does not try to show

- It does not rate logging quality in general, or compare projects with each other.
- It does not claim a mutation score for a project; a handful of tests shows that the method works,
  not how a whole module scores.
- It does not decide whether a surviving mutant is worth killing; it only reports which observer, test
  or log, saw it.

## Contents

- [test-evidence.md](test-evidence.md): for each candidate test, its source, the source of the code
  under test, and the records the test wrote in a recorded run with the origin of every record. The
  record references point into `data/<project-id>/runs/`, which is generated and git-ignored.
- [mutant-evidence/](mutant-evidence/): how mutants are chosen (PIT), applied, run through a harness and
  classified into the four outcomes, in [procedure.md](mutant-evidence/procedure.md), and one file per case
  with its project-specific steps and recorded evidence, numbered as in test-evidence.md.
