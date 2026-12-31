# Mutant evidence: DefaultGenerator (openapi-generator), one test, eight mutants

This file records the project-specific steps and the evidence for one test. The general procedure, the
notation and the limits common to all cases are in [procedure.md](procedure.md).

## 1. Procedure: specific to this project

### 1.1 Choose the mutants with PIT

- PIT is started as for the [other test of this project](2-openapi-generator-example-generator.md#11-choose-the-mutants-with-pit):
  command-line entry point, `pitest-testng-plugin`, throwaway container from the harness image.
- The TestNG plugin treats a test class as one unit, so a run with the whole class does not show what a
  single test reaches. PIT was therefore run twice: with the whole test class, and with a throwaway class
  that holds only a copy of this test. In the second run, a mutant without the status `NO_COVERAGE` is
  reached by the test, and `KILLED` means killed by this test.
- The mutants come from `generateModels` and the methods of the class beneath it: `modelKeys`,
  `getPropertyAsSet`, `getGeneratorPropertyDefaultSwitch` and `processModels`. Mutants of `opts` and
  `configureGeneratorProperties` were left out, because the test calls these as setup.
- All mutants of these methods that the test reaches were run, and two per outcome row are documented here.

### 1.2 Recompile a mutant

- Only the mutated file is recompiled, with `javac -g`, as for the other test of this project. The class uses
  Lombok, so the Lombok jar has to be on the annotation processor path.
- Compiling the **unmutated** source this way gave class files that are byte-identical to those in the image,
  and every mutant gave one that differs.

### 1.3 Classify a run

"Logs change" is decided at the level of rendered messages, compared together with level and call site.
Record count and template sequence are reported next to it.

### 1.4 Check what a passing mutant damages

The test has no assertion, so a passing test says nothing about the result. A probe program repeats the
statements of the test on each mutant and prints what the test could have looked at: the lists `files`,
`allModels` and `aliasModels`. It also prints the processed models that are handed to the templates. The
result decides whether a passing mutant did damage or has to be excluded.

## 2. Recorded evidence: one test, two mutants per outcome

Test: `DefaultGeneratorTest.testRecursionBug4650`. Code under test: `DefaultGenerator.generateModels` and its
helpers. Source and baseline records are in
[test-evidence.md](../test-evidence.md#3-openapi-generator--defaultgeneratortesttestrecursionbug4650).

The baseline runs were identical at every level. They hold two setup records more than the recorded run used
in [test-evidence.md](../test-evidence.md): an INFO of `URLPathUtils.sanitizeUrl` and a WARN of
`DefaultCodegen.escapeUnsafeCharacters` ([`DefaultCodegen:1586`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultCodegen.java#L1586)), between R12 and R13. Both are written through `once(LOGGER)`,
which logs a message only the first time. In the recorded run, earlier tests had already triggered them; here
the test runs alone. All other records are identical to R1–R73, so the numbering is kept and the two are
called S1 and S2. All setup records were identical in every mutant run.

Run data: `data/poc-mutants/openapi-generator-default-generator/`. Its `results.json` holds the result of every
mutant that was run, and `probe.txt` the output of the probe.

### 2.1 Mutants and results

| Id | Line | PIT mutator | Source edit | Test | Records (baseline 75) | Logs change at | Outcome row |
|---|---|---|---|---|---|---|---|
| m480 | 480 | NegateConditionals | `schema.getExtensions() != null` → `== null` | fails (`NullPointerException`, wrapped) | 14 | count, templates, messages | fails / logs change |
| m1770 | 1770 | NullReturnVals | `return objs` → `return null` | fails (`NullPointerException`, wrapped) | 39 | count, templates, messages | fails / logs change |
| m1738 | 1738 | VoidMethodCall | `mo.setModel(cm)` removed | fails (`NullPointerException`) | 75 | none | fails / logs do not change |
| m1746 | 1746 | VoidMethodCall | `objs.setModels(modelMaps)` removed | fails (`NullPointerException`) | 75 | none | fails / logs do not change |
| m434 | 434 | VoidMethodCall | call of the `generateModels` overload removed | passes | 14 | count, templates, messages | passes / logs change |
| m494 | 494 | NegateConditionals | `isArraySchema(schema)` → `!isArraySchema(schema)` | passes | 35 | count, templates, messages | passes / logs change |
| m450 | 450 | PrimitiveReturns | comparator of the model map returns `0` | passes | 75 | none | passes / logs do not change |
| m553 | 553 | NegateConditionals | `m.isAlias` → `!m.isAlias` | passes | 75 | none | passes / logs do not change |

### 2.2 What the results show

- **m480, m1770 (fails, logs change):** the exception stops the loop over the models, which cuts off the logs.
- **m1738, m1746 (fails, logs identical):** the damage is done after the last log statement. The logs look like
  a complete run.
- **m434, m494 (passes, logs change):** models are missing from the result. The logs show it, the test does not.
- **m450, m553 (passes, logs identical):** models are missing from the result, and neither observer shows it.

The test fails only if an exception is thrown. The mutants that made it fail are exactly those that PIT reports
as killed when it runs this test alone.

The passing mutants, grouped by what the probe shows:

| Effect on the result | Logs change | Logs do not change |
|---|---|---|
| `allModels` or `aliasModels` is wrong | m193, m196a, m434, m438, m445, m461, m467, m494, m652, m659b, m669, m1732 | m450, m543, m549a, m549b, m553 |
| only the data for the templates differs | m196b | m506, m1742, m1750, m1753a, m1753b, m1768 |
| no difference | m519, m590 | m190, m452, m483, m488, m551a, m551b, m569, m578, m581, m584, m659a |

Only the first row counts against the test. The configuration of the test has no model templates, so no file is
written and the data in the second row is never used. The mutants in the last row that do not change the logs
either are excluded.

### 2.3 Limits of this evidence

In addition to the [common limits](procedure.md#3-limits-that-apply-to-every-case):

- The examples were chosen for what they show. The table above covers every mutant that was run, but only for
  this test and its input.
- The test is a regression test: it exists to show that `generateModels` ends without a `StackOverflowError`. That
  it misses wrong results follows from this purpose.
- The probe compares models by their text form, with the generation date masked. A difference that this form
  does not show stays unseen.

## 3. The cases at statement level

The input is a specification with three schemas that refer to each other: `Filter` is a `oneOf` of `AndFilter`
and `OrFilter`, and each of these has an `allOf` that refers back to `Filter`. In the baseline, `allModels` holds
these three models, and `aliasModels` and `files` are empty.

Statements of the test that can fail:

| Statement | Checks |
|---|---|
| [`Test:906`](../../work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/DefaultGeneratorTest.java#L906) `generator.generateModels(files, allModels, filteredSchemas, aliasModels)` | no exception is thrown |

The test has no assertion. The lists it passes in are not read after the call.

Log records of the code under test, in execution order. `DefaultGenerator` itself writes none of them; all come
from `DefaultCodegen`, called through `config.fromModel` ([`:1736`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L1736)):

| Records | Model | Content |
|---|---|---|
| R13–R37 | `AndFilter` | its properties are resolved (`fromProperty`), then merged (`addVars`) |
| R38–R54 | `Filter` | the same, with a WARN about `oneOf` (R44) |
| R55–R73 | `OrFilter` | the same as `AndFilter`, partly from the cache |

After R73 the models are stored, updated ([`:514`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L514)), post-processed ([`:517`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L517)) and sorted into `allModels` or
`aliasModels` ([`:538–589`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L538-L589)). None of these steps logs anything in this run.

### 3.1 m480: `if (schema.getExtensions() != null && …)` → `== null` ([`:480`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L480))

- **Statement.** Skips models that the specification marks as internal.
- **Records.** R13–R73 are missing; only setup records are left. 75 → 14 records.
- **Test.** Fails with `RuntimeException: Could not process model 'AndFilter'`, thrown at [`:509`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L509). Its cause is a
  `NullPointerException`: the schema has no extensions, and the mutant reads them.
- **Why.** The exception is thrown for the first model, before anything is logged about it.
- **Verdict: no change needed.** Test and logs both reacted. The exception names the model; no log record
  mentions the failure.

### 3.2 m1770: `return objs;` → `return null;` ([`:1770`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L1770))

- **Statement.** Returns the processed model to the loop in `generateModels`.
- **Records.** R1–R37 are identical, R38–R73 are missing. 75 → 39 records.
- **Test.** Fails with the same `RuntimeException` as m480. Its cause is a `NullPointerException` at [`:505`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L505), where
  the returned value is used.
- **Why.** The first model is resolved and logged in full, then its result is lost and the loop ends.
- **Verdict: no change needed.** Test and logs both reacted. m480 and m1770 end in the same message for the same
  model; the records tell them apart. In m480 the work on `AndFilter` never started, here it was finished.

### 3.3 m1738: `mo.setModel(cm);` removed ([`:1738`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L1738))

- **Statement.** Puts the model that `fromModel` built into the object that is passed on.
- **Records.** None changed or missing: all 75 are identical at every level.
- **Test.** Fails with `NullPointerException: … because "cm" is null`, thrown in `updateAllModels` ([`DefaultCodegen:721`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultCodegen.java#L721)).
- **Why.** All records are written while `fromModel` builds the models. The built models are then dropped, and the
  exception comes after the loop, when the last record has been written.
- **Verdict: improve the logging.** The test is strong enough; the logs look like a successful run.
  - Log the result at the end of `generateModels` ([`:594`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L594)): the names of the models in `allModels` and in
    `aliasModels`. The record would be missing in this case.

### 3.4 m1746: `objs.setModels(modelMaps);` removed ([`:1746`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L1746))

- **Statement.** Stores the list of built models in the result of `processModels`.
- **Records.** None changed or missing: all 75 are identical at every level.
- **Test.** Fails with `NullPointerException: … because "models" is null`, thrown in `getAllModels` ([`DefaultCodegen:700`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultCodegen.java#L700)), called
  from `updateAllModels`.
- **Why.** As in m1738: the models are built and logged, then lost before the next step.
- **Verdict: improve the logging**, with the same record as for m1738.

### 3.5 m434: the call of the `generateModels` overload removed ([`:434`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L434))

- **Statement.** The only statement of the method the test calls. It passes the work to the overload at
  [`:437`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L437).
- **Records.** R13–R73 are missing; only setup records are left. 75 → 14 records.
- **Test.** Passes.
- **Why.** Nothing is generated and `allModels` stays empty. Code that does nothing throws no exception, which is
  all the test checks.
- **Verdict: improve the test.** The logs reacted strongly, the test did not.
  - Test: after the call, assert that `allModels` holds exactly `AndFilter`, `Filter` and `OrFilter`, and that
    `aliasModels` is empty.
  - Logging: optional. The change is visible only as missing records; the record proposed for m1738 would make
    it explicit.

### 3.6 m494: `if (ModelUtils.isArraySchema(schema))` → `!isArraySchema(schema)` ([`:494`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L494))

- **Statement.** Array schemas without properties are treated as aliases and not generated as models.
- **Records.** The records of `AndFilter` and of `OrFilter` are each replaced by one INFO: `Model … not generated since
  it's an alias to array …` ([`:497`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L497)). In the part of `Filter`, R52 (`Cached fromProperty …`) is replaced by three
  records. 75 → 35 records.
- **Test.** Passes.
- **Why.** Only `Filter` is generated. It has properties of its own, so `shouldGenerateArrayModel` ([`ModelUtils:1276`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/utils/ModelUtils.java#L1276)) lets it
  through; the other two have none. R52 changes because the property is no longer in the cache that `AndFilter`
  had filled.
- **Verdict: improve the test.** The logs name the missing models and the wrong reason: neither is an array.
  - Test: the assertion proposed for m434 fails here too, because `allModels` holds only `Filter`.
  - Logging: no change needed.

### 3.7 m450: the comparator `ObjectUtils.compare(…)` → `0` ([`:450`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L450))

- **Statement.** Orders the map of processed models by model name.
- **Records.** None changed or missing: all 75 are identical at every level.
- **Test.** Passes.
- **Why.** To the map, all names are now equal. Each model overwrites the one before, and only the last one,
  `OrFilter`, is left, stored under the name `AndFilter`. Every model has been built and logged by then.
- **Verdict: improve both.**
  - Test: the assertion proposed for m434 fails here, because `allModels` holds only `OrFilter`.
  - Logging: the record proposed for m1738 would list one model instead of three.

### 3.8 m553: `if (m.isAlias)` → `if (!m.isAlias)` ([`:553`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L553))

- **Statement.** Separates aliases, which are only collected, from models, which are generated.
- **Records.** None changed or missing: all 75 are identical at every level.
- **Test.** Passes.
- **Why.** All three models are put into `aliasModels` and skipped, so `allModels` stays empty. The skip at [`:557`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L557)
  is not logged, unlike the skips in the first loop ([`:462`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L462), [`:497`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L497)).
- **Verdict: improve both.**
  - Test: the assertion proposed for m434 fails here on both lists.
  - Logging: log the skip at [`:557`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/DefaultGenerator.java#L557) with the model name, as the first loop does. The record proposed for m1738
    would show the change as well.

### 3.9 Summary of what to improve

| Case | Reacted | Improve | What |
|---|---|---|---|
| m480 | both | none | none |
| m1770 | both | none | none |
| m1738 | test | logging | log the names of the generated models at the end of `generateModels` |
| m1746 | test | logging | as m1738 |
| m434 | logs | test | assert the content of `allModels` and `aliasModels` |
| m494 | logs | test | as m434 |
| m450 | neither | both | assertion as m434, record as m1738 |
| m553 | neither | both | as m450; also log the skip of an alias |

One assertion and one log record cover all six cases that need an improvement. The logs of this code describe
how each model is built, but not which models come out. The test checks neither.
