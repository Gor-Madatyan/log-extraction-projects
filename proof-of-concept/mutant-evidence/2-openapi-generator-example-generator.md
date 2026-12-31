# Mutant evidence: ExampleGenerator (openapi-generator), one test, eight mutants

This file records the project-specific steps and the evidence for one test. The general procedure, the
notation and the limits common to all cases are in [procedure.md](procedure.md).

## 1. Procedure: specific to this project

### 1.1 Choose the mutants with PIT

- The project is built with Maven and the test is a TestNG test. PIT is started through its command-line
  entry point with the `pitest-testng-plugin`, in a throwaway container from the harness image, on the
  test classpath the image records in `/opt/logextract/test-classpath.txt`. `slf4j-simple` is left out of
  that classpath, as the harness does. The working directory is the module folder, because the test reads
  its specification from a relative path.
- The test calls one entry method, but the work and all logging happen in private helpers of the same
  class. The mutants therefore come from the entry method **and** the helpers it reaches, not from the
  entry method alone.
- All mutants the test reaches were run, and two per outcome row are documented here. A mutant was left out of the runs only if the test does
  not execute it: its line is not on the path of the test, or it is a condition that short-circuit
  evaluation skips (for example the third condition at [`:78`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L78)). Reachability was decided by reading
  the code for the input of the test.

### 1.2 Recompile a mutant

- Only the mutated file is recompiled, with `javac -g` for the project's Java level, against the application
  classpath recorded in the image. The harness entrypoint runs `surefire:test`, which does not compile.
- Compiling the **unmutated** source this way has to give a class file that is byte-identical to the one
  in the image, and a mutant one that differs. This rules out that a difference comes from the
  recompilation, or that a mutant was silently not applied.

### 1.3 Classify a run

"Logs change" is decided at the level of rendered messages, compared together with level and call site.
Record count and template sequence are reported next to it.

## 2. Recorded evidence: one test, two mutants per outcome

Test: `ExampleGeneratorTest.generateFromResponseSchemaWithAllOfCircularSchema`. Code under test:
`ExampleGenerator.generateFromResponseSchema` and its helpers. Source and baseline records are in
[test-evidence.md](../test-evidence.md#2-openapi-generator--examplegeneratortestgeneratefromresponseschemawithallofcircularschema).

The baseline runs were identical at every level, and identical to the recorded run used in
[test-evidence.md](../test-evidence.md). The setup records R1–R17 were identical in every mutant run,
as expected for records written before the mutated code runs.

Run data: `data/poc-mutants/openapi-generator/`. Its `results.json` holds the result of every mutant that
was run, including those not described here.

### 2.1 Mutants and results

| Id | Line | PIT mutator | Source edit | Test | Records (baseline 22) | Logs change at | Outcome row |
|---|---|---|---|---|---|---|---|
| m236 | 236 | NegateConditionals | `property.getExample() != null` → `== null` | fails (wrong value) | 23 | count, templates, messages | fails / logs change |
| m424 | 424 | NegateConditionals | `processedModels.contains(ref)` → `!processedModels.contains(ref)` | fails (`StackOverflowError`) | 19 | count, templates, messages | fails / logs change |
| m240 | 240 | NegateConditionals | `… instanceof Date` → `!(… instanceof Date)` | fails (`IllegalArgumentException`) | 22 | none | fails / logs do not change |
| m368 | 368 | VoidMethodCall | `schema.setExample(values)` removed | fails (example is `null`) | 22 | none | fails / logs do not change |
| m095 | 95 | NegateConditionals | `isEmpty($ref)` → `!isEmpty($ref)` | passes | 24 | count, templates, messages | passes / logs change |
| m360 | 360 | NegateConditionals | `schema.getProperties() != null` → `== null` | passes | 22 | templates, messages | passes / logs change |
| m078a | 78 | NegateConditionals | `getExample() == null` → `!= null` | passes | 22 | none | passes / logs do not change |
| m153 | 153 | NegateConditionals | `mediaTypes == null` → `!= null` | passes | 22 | none | passes / logs do not change |

### 2.2 What the results show

- **m236, m424 (fails, logs change):** the mutant changes the path through the code, and the logs report the
  path. Test and logs both react.
- **m240, m368 (fails, logs identical):** the path stays intact and the result is damaged after the last log
  statement. The logs still end with "returning example".
- **m095, m360 (passes, logs change):** the code reaches the same result by another route. The logs see the
  route, and there is no wrong result for the test to catch.
- **m078a, m153 (passes, logs identical):** the mutated condition makes no difference for this input, so
  the mutants say nothing about the test or the logging.

### 2.3 Limits of this evidence

In addition to the [common limits](procedure.md#3-limits-that-apply-to-every-case):

- The examples were chosen for what they show, so they say nothing about how often each outcome occurs.
- Reachability was decided by reading the code, not measured with a coverage tool.
- That a passing mutant returns a correct result was concluded from the assertions and from reading the
  code; the returned objects were not recorded.

## 3. The cases at statement level

The input is a schema whose `allOf` holds two entries: a reference to the schema itself, and an inline
object with one string property that has an example value.

Statements of the test that can fail:

| Statement | Checks |
|---|---|
| [`Test:424`](../../work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/ExampleGeneratorTest.java#L424) `assertEquals(1, examples.size())` | exactly one example is returned |
| [`Test:425`](../../work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/ExampleGeneratorTest.java#L425) `assertEquals("application/json", …get("contentType"))` | the example has the requested media type |
| [`Test:426`](../../work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/ExampleGeneratorTest.java#L426) `assertEquals(mapper.readTree(…), mapper.readTree(…get("example")))` | the example is the complete expected JSON |
| [`Test:427`](../../work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/ExampleGeneratorTest.java#L427) `assertEquals("200", …get("statusCode"))` | the status code is attached |

Log statements that run in the code under test, in execution order:

| Record | Call site | Level | Template |
|---|---|---|---|
| R18 | `resolveModelToExample` [`:356`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L356) | DEBUG | `Resolving model '{}' to example` |
| R19 | `resolveModelToExample` [`:366`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L366) | DEBUG | `Resolving allOf model '{}' to example` |
| R20 | `resolveAllOfSchemaProperties` [`:425`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L425) | WARN | `Circular reference detected in allOf for $ref: {}. Skipping.` |
| R21 | `resolvePropertyToExample` [`:235`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L235) | DEBUG | `Resolving example for property {}...` |
| R22 | `resolvePropertyToExample` [`:237`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L237) | DEBUG | `Example set in openapi spec, returning example: '{}'` |

After R22 the value is returned, stored in the model example, turned into JSON, put into the output list
and given a status code. None of these steps logs anything.

### 3.1 m236: `if (property.getExample() != null)` → `== null` ([`:236`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L236))

- **Statement.** Decides whether the example given in the specification is used for a property.
- **Records.** R22 is replaced by two records: `String property` ([`:302`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L302)) and `No values found, using
  property name … as example` ([`:315`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L315)). R18–R21 are identical. 22 → 23 records.
- **Test.** Fails at [`Test:426`](../../work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/ExampleGeneratorTest.java#L426): the value in the JSON is the name of the property instead of its example.
- **Why.** The example is ignored, so the code falls through to the branch for strings, which has its own
  log statements.
- **Verdict: no change needed.** Test and logs both reacted, and the new records name the wrong decision:
  no value was found although the specification has one.

### 3.2 m424: `if (processedModels.contains(ref))` → `if (!processedModels.contains(ref))` ([`:424`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L424))

- **Statement.** The guard against circular references: a model that is already being processed is skipped.
- **Records.** R20 (the circular-reference WARN), R21 and R22 are missing. 22 → 19 records.
- **Test.** Fails with `StackOverflowError`: `resolveAllOfSchemaProperties` ([`:432`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L432)) and
  `traverseSchemaProperties` ([`:402`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L402)) call each other without end.
- **Why.** The self-reference is followed instead of skipped. R20 is written only when the guard works, so
  its absence is the trace of the broken guard. The recursion passes no other log statement.
- **Verdict: no change needed.** Test and logs both reacted. The logs show the failure only by what is
  missing, so it is visible in a comparison with the baseline but hard to see in one log alone.

### 3.3 m240: `property.getExample() instanceof Date` → `!(… instanceof Date)` ([`:240`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L240))

- **Statement.** Formats the example as a date if it is a `Date`; any other value is returned as it is.
- **Records.** None changed or missing: all 22 are identical at every level.
- **Test.** Fails with `IllegalArgumentException: Cannot format given Object as a Date`, thrown at
  [`:241`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L241). The exception leaves the method under test, so no assertion is reached.
- **Why.** R22 (`returning example: …`) is written at [`:237`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L237), before the value is returned. Here nothing
  is returned, and no application record mentions the exception.
- **Verdict: improve the logging.** The test is strong enough; the logs report a success that did not
  happen.
  - Write R22 after the value has been formatted, immediately before each return. It would then be missing
    in this case.

### 3.4 m368: `schema.setExample(values);` removed ([`:368`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L368))

- **Statement.** Stores the values collected from the `allOf` entries as the example of the model. The next
  statement reads them back and returns them.
- **Records.** None changed or missing: all 22 are identical at every level.
- **Test.** Fails at [`Test:426`](../../work/openapi-generator/src/modules/openapi-generator/src/test/java/org/openapitools/codegen/ExampleGeneratorTest.java#L426): the example is `null` instead of the expected JSON.
- **Why.** The values are collected and logged correctly, then lost. No statement logs the finished example
  of a model or the final output.
- **Verdict: improve the logging.** The test is strong enough; the logs do not reflect the outcome.
  - Add one record at the end of `generateFromResponseSchema`, before [`:74`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L74), with the status code, the
    number of examples and their content. It would show the `null` example.

### 3.5 m095: `StringUtils.isEmpty(responseSchema.get$ref())` → `!StringUtils.isEmpty(…)` ([`:95`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L95))

- **Statement.** Separates primitive types from references to a model and chooses the `generate` overload.
- **Records.** Two records are added before R18: `debugging generate in ExampleGenerator` ([`:105`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L105)) and
  `Resolving example for property …` ([`:235`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L235)). R18–R22 are identical. 22 → 24 records.
- **Test.** Passes.
- **Why.** The reference is handled as a property. That overload follows the reference ([`:323`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L323)) into the same
  `resolveModelToExample` call, so the returned example is the same.
- **Verdict: no change needed.** The result is correct, so there is nothing the test could assert on for this
  input.

### 3.6 m360: `schema.getProperties() != null` → `== null` ([`:360`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L360))

- **Statement.** Chooses the branch for models with properties of their own.
- **Records.** R19 is replaced by `Creating example from model values` ([`:361`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L361)); all others are identical.
  22 → 22 records, so a comparison of record counts alone would miss the change.
- **Test.** Passes.
- **Why.** The model has no properties of its own, so `traverseSchemaProperties` falls through to
  `resolveAllOfSchemaProperties` ([`:402`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L402)), the call the original branch makes.
- **Verdict: no change needed for this test.** The result is correct. In the PIT run, another test of the
  class kills this mutant with an input for which the branches differ.

### 3.7 m078a: `responseSchema.getExample() == null` → `!= null` ([`:78`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L78))

- **Statement.** First part of the condition for "no example provided", which ends the method early.
- **Records.** None changed or missing.
- **Test.** Passes.
- **Why.** The condition also requires that the schema has no reference. This schema has one, so the whole
  condition is false with and without the mutation.
- **Verdict: excluded.** The mutant changes neither behaviour nor logs for this input. It is not equivalent
  in general: another test of the class kills it in the PIT run.

### 3.8 m153: `if (mediaTypes == null)` → `!= null` ([`:153`](../../work/openapi-generator/src/modules/openapi-generator/src/main/java/org/openapitools/codegen/examples/ExampleGenerator.java#L153))

- **Statement.** Sets `application/json` as the default if no media type is given.
- **Records.** None changed or missing.
- **Test.** Passes.
- **Why.** The mutant overwrites the given media types with the default, and the test passes exactly that
  value.
- **Verdict: excluded**, for the same reason as m078a. Another test of the class kills it in the PIT run.

### 3.9 Summary of what to improve

| Case | Reacted | Improve | What |
|---|---|---|---|
| m236 | both | none | none |
| m424 | both | none | none |
| m240 | test | logging | write "returning example" only after the value is ready |
| m368 | test | logging | log the final result of `generateFromResponseSchema` |
| m095 | logs | none | same result by another route |
| m360 | logs | none | same result by another route |
| m078a | neither | none | excluded, no effect for this input |
| m153 | neither | none | excluded, no effect for this input |
