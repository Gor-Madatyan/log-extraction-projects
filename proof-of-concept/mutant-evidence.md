# Mutant evidence: one test, six mutants, test result and logs compared

This file records how mutants of the code under a test were generated, applied and run through an
extraction harness, how the outcome of each run was classified with the
[four outcomes](README.md#the-four-outcomes), and the recorded evidence for one test. The test, its
method under test and the origin of every baseline record are in [test-evidence.md](test-evidence.md);
the recorded evidence below is for the first test described there.

The method sections hold for any harness whose image compiles its classes at build time. The
[recorded evidence](#recorded-evidence-one-test-six-mutants) is a set of examples from one run of the
procedure, not a rating of the project.

## 1. Procedure

### 1.1 Choose the mutants with PIT

PIT mutates bytecode, so its mutants cannot be applied to source directly. It is used as the source of
the mutant list:

1. Run PIT once, restricted to the class that contains the method under test (`targetClasses`) and to
   the test class (`targetTests`), with the default mutators and the XML report.
2. From `mutations.xml`, keep the mutants whose `mutatedMethod` is the method under test or one of its
   lambdas (`lambda$<method>$N`). A lambda is reported under its own synthetic name, so a filter on the
   method name alone misses it.
3. PIT runs the whole test class. `KILLED` means some test of the class caught the mutant, and the
   `killingTest` field names only the first one. `SURVIVED` therefore holds for every single test of
   the class; `KILLED` says nothing certain about one test.
4. Skip mutants the chosen test cannot reach (for example a branch for an argument value the test never
   passes) and mutants that only switch logging off (`if (logger != null)`), which change the logs
   trivially.

PIT runs in a throwaway container from the harness image, with network access, without any change to
the project: a Gradle init script adds a `JavaExec` task that runs PIT's command-line entry point on the
test runtime classpath.

```groovy
// pit.init.gradle, passed with -I; PIT_TARGET_CLASSES and PIT_TARGET_TESTS come from the environment
allprojects {
    if (project.path != ':dmtools-core') return
    plugins.withId('java') {
        def tool = configurations.create('pitestTool')
        repositories { mavenCentral() }
        dependencies {
            pitestTool 'org.pitest:pitest-command-line:1.31.0'
            pitestTool 'org.pitest:pitest-junit5-plugin:1.2.3'
        }
        tasks.register('pitRun', JavaExec) {
            dependsOn 'testClasses'
            classpath = tool
            mainClass = 'org.pitest.mutationtest.commandline.MutationCoverageReport'
            doFirst {
                def cp = sourceSets.test.runtimeClasspath.files.findAll { it.exists() }*.absolutePath.join(',')
                args '--reportDir', '/pit-out', '--targetClasses', System.getenv('PIT_TARGET_CLASSES'),
                     '--targetTests', System.getenv('PIT_TARGET_TESTS'),
                     '--sourceDirs', file('src/main/java').absolutePath, '--classPath', cp,
                     '--outputFormats', 'XML,HTML', '--threads', '2', '--timestampedReports', 'false'
            }
        }
    }
}
```

The module path (`:dmtools-core`) and the artifact versions belong to the example project and the PIT
release current at the time; adapt them.

### 1.2 Apply a mutant to the source

A mutant is applied by hand as a source edit that matches the PIT mutant at its line: a removed call
for `VoidMethodCallMutator`, a flipped comparison or boolean test for `NegateConditionalsMutator`.
Each mutant is a copy of the source file with exactly one edit, so the repository checkout (`work/`)
stays unmodified. The edit and its PIT line are recorded with the result, because the PIT mutant and
the source edit are not guaranteed to be identical (one line can hold several conditionals).

### 1.3 Run the single test on a mutant

The harness excludes the compile tasks from its Gradle run (the classes are compiled at image build
time), so a mutated source file that is merely mounted into the container is never compiled and the run
is a baseline run. Two further points were observed:

- A single file bind-mounted over a path inside the image was not seen by the container; mounting the
  folder of mutant files and copying the mutant over the original inside the container worked.
- Recompiling in the container needs no harness change: copy the mutant over the original, run the
  module's `compileJava` task offline, then start the harness entrypoint as usual.

```bash
docker run --rm --entrypoint bash \
  -v "$PWD/data/<out>/<mutant>:/output" -v "<mutant-dir>:/mut:ro" \
  -e TEST_CLASSES="<fully.qualified.TestClass>#<method>" <project>-test-logs \
  -c "cp /mut/<mutant>.java <path-of-original-in-image> && cd <workspace> \
      && ./gradlew --no-daemon --offline --console=plain :<module>:compileJava -q ; \
      bash /opt/logextract/run-tests.sh"
```

A run that does not compile produces no test result; it must not be read as a killed mutant. The
`test_finished` record of the test and the session of its records have to exist.

### 1.4 Baseline first

Run the unmutated test at least three times through the same container path and compare the records of
the test's session. The mutant results are valid only if the baselines are identical; see
[the determinism study](../procedure/determinism-study.md).

### 1.5 Classify a run

For each mutant run, compare against a baseline:

- **Test result:** the `lifecycle.status` of the `test_finished` record (`SUCCESSFUL` or `FAILED`).
- **Logs change** is decided at one level, fixed before the runs, from the strictness order of the
  determinism study. The levels used here are: record count, template sequence, rendered messages.
  A mutant that only changes a value inside a message changes the rendered messages but not the count or
  the templates, so the level has to be stated with every result.

The pair (test result, logs change) gives the row of the
[four outcomes](README.md#the-four-outcomes).

## 2. Recorded evidence: one test, six mutants

Test: `KBStructureManagerCoverageTest.testPersonWithoutContributions_WarnPathAndStillProcessed`
(dm-ai). Method under test: `KBStructureManager.buildStructure`, source and baseline records in
[test-evidence.md](test-evidence.md#1-dm-ai--kbstructuremanagercoveragetestpersonwithoutcontributions_warnpathandstillprocessed).
The baseline runs were identical at every level. Mutants were chosen from the PIT mutants of
`buildStructure` and its lambdas, for two outcome rows: three expected to pass with changed logs, three
expected to fail.

The runs, their records and the harness output are in `data/poc-mutants/` (generated, git-ignored):
`baseline-1`…`baseline-3` and one folder per mutant, named by the id in the table.

### 2.1 Mutants and results

Line numbers are those of the unmutated source file.

| Id | Line | PIT mutator | Source edit | Test | Records (baseline 21) | Logs change at | Outcome row |
|---|---|---|---|---|---|---|---|
| m315 | 315 | VoidMethodCall | `updateTopicStatistics(...)` removed | passes | 20 | count, templates, messages | passes / logs change |
| m134 | 134 | NegateConditionals | `if (author != null)` → `if (author == null)` | passes | 21 | messages only (`Q:1` → `Q:0`) | passes / logs change (messages level only) |
| m072 | 72 | VoidMethodCall | `structureBuilder.buildQuestionFile(...)` removed | passes | 19 | count, templates, messages | passes / logs change |
| m300 | 300 | VoidMethodCall | `structureBuilder.buildPersonProfile(...)` removed | fails (`Alice's profile should be built`) | 21 | none | fails / logs do not change |
| m282 | 282 | NegateConditionals | `inCurrentAnalysis ? sourceName : null` → `!inCurrentAnalysis ? …` | fails (`NullPointerException`) | 14 | count, templates, messages | fails / logs change |
| m088 | 88 | NegateConditionals | `q.getAuthor() != null` → `== null` in the lambda | fails (`NullPointerException`) | 13 | count, templates, messages | fails / logs change |

### 2.2 What each result shows

- **m315, m072 (passes, logs change):** the logs saw a change the test did not. The removed
  `updateTopicStatistics` call is the only writer of the last record. The test asserts only on the
  people profiles, so it cannot see the missing topic statistics. Removing `buildQuestionFile` removes
  the records of the question file and changes what is later loaded from disk, while the profile of
  the person is still built from the provided contributions.
- **m134 (passes, messages differ):** the statistic that is wrong (`Q:0`) is only visible in one
  rendered record; counts and templates are identical. Whether this counts as "logs change" depends on
  the level fixed for the study.
- **m300 (fails, logs identical):** the logs do not reflect what the mutated code does. All logging of
  the method happens before the removed call, and the removed method logs nothing, so a test failure
  leaves no trace in the logs.
- **m282, m088 (fails, logs change):** the mutant makes the code crash, which truncates the logs. The
  logs follow the behaviour here, and the test catches it.

### 2.3 Limits of this evidence

- One test and six mutants: it shows that all rows of the table are observable with the procedure, not
  a score for the method, the class or the project.
- Mutants were chosen to cover the two rows, not drawn at random from PIT's list.
- The source edits approximate the PIT mutants (section 1.2).
- Only the records of the test's own session were compared; records of other sessions in the same
  output were ignored.

## 3. The six cases at statement level

Line numbers are those of the source at the commit pinned for the project (`projects/dm-ai/upstream.env`); the links point into `work/`, the git-ignored checkout of that commit made by `tools/fetch-upstream.sh`, so they resolve only after the checkout exists;
`Test:n` is a line of the test file, `Rn` is the n-th baseline record in the numbered list of
[test-evidence.md](test-evidence.md). All `KBStructureManager` records carry the logger name of the test
class, because the test passes its own `Logger` to `buildStructure`; they are told apart by the call site
(`caller.class`, `caller.line`), not by the logger name.

Statements of the test that can fail:

| Statement | Checks |
|---|---|
| [`Test:288`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L288) `assertTrue(Files.exists(personDir.resolve("Ivan_Tarasevich.md")))` | the existing profile of Ivan is still there |
| [`Test:291`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L291) `assertTrue(Files.exists(aliceProfile))` | Alice's profile was built |
| [`Test:293`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L293) `assertTrue(aliceContent.contains("q_0001"))` | Alice's profile lists her question id |
| [`Test:297`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L297) `assertFalse(ivanContent.contains("session_2"))` | Ivan did not get the new source |

Log statements of `buildStructure` that run in this test, in execution order (call site, level, template):

| Records | Call site | Level | Template |
|---|---|---|---|
| R1 | [`KBContextLoader.loadKBContext:88`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBContextLoader.java#L88) | INFO | `Loaded KB context: {} people, {} topics, {} questions` |
| R2 | [`KBIdMapper.mapAndUpdateIds:35`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBIdMapper.java#L35) | INFO | `ID mapping completed: …` |
| R3 | [`KBStructureBuilder.collectFromExistingFiles:1052`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/KBStructureBuilder.java#L1052) | INFO | `Collecting Q/A/N from existing files...` |
| R4 | [`KBStructureBuilder.collectTopicsFromFile:1116`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/KBStructureBuilder.java#L1116) | DEBUG | `File {} ({}): id={}, topics={}` |
| R5 | [`KBStructureManager.buildStructure:109`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L109) | DEBUG | `People from current analysis ({}): {}` |
| R6 | [`KBContextLoader.loadKBContext:88`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBContextLoader.java#L88) | INFO | (as R1, second load) |
| R7, R8 | [`PersonStatsCollector.collectPersonContributionsFromFiles:159`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/PersonStatsCollector.java#L159), [`:162`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/PersonStatsCollector.java#L162) | INFO | `Collected contributions for {} people …`, ` {}: {} questions, …` |
| R9, R10 | [`buildStructure:203`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L203), [`:205`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L205) | DEBUG | `Merged contributions: …`, `  - {}: Q={}, A={}, N={}` |
| R11, R12 | [`buildStructure:258`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L258), [`:259`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L259) | DEBUG | `personStats keys: {}`, `contributions keys: {}` |
| R13 | [`buildStructure:268`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L268) | DEBUG | `Person '{}': contribution found - …` |
| R14 (Alice), R17 (Ivan) | [`buildStructure:285`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L285) | DEBUG | `Processing person '{}': inCurrentAnalysis={}, sourceToAdd={}, stats=[Q:{}, A:{}, N:{}], …` |
| R15, R16 | [`buildStructure:274`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L274), [`:276`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L276) | WARN, DEBUG | `No contribution found for person …`, `Available contribution keys: {}` |
| R18, R19 | [`buildStructure:295`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L295), [`:296`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L296) | DEBUG | `DEBUG: peopleFromCurrentAnalysis={}`, `DEBUG: Looking for key=…` |
| R20 | [`buildStructure:312`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L312) | INFO | `Built {} person profiles.` |
| R21 | [`KBStructureManager.updateTopicStatistics:433`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L433) | INFO | `Updated statistics for {} topics` |

Observations about the baseline that matter for several cases: `KBStructureBuilder.buildPersonProfile`,
`createPersonFile`, `updatePersonFile`, `buildQuestionFile` and `updateTopicWithStats` contain no log
statement at all; of `KBStructureBuilder` only `collectFromExistingFiles` and `collectTopicsFromFile` log.
Statements that write files are therefore visible in the logs only through the records of the statements
that surround them.

Each case below gives the mutated statement, the effect on the records, the effect on the test, the
reason, and what should be improved.

### 3.1 m315: `updateTopicStatistics(analysisResult, outputPath, logger);` removed ([`buildStructure:315`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L315))

- **Statement.** The last statement of `buildStructure`. It counts questions, answers and notes per topic
  and calls `structureBuilder.updateTopicWithStats(...)` for each topic, which rewrites the generated
  section of `topics/<topic>/<topic>.md`. At its end it logs R21 ([`updateTopicStatistics:433`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L433)).
- **Records.** R21 is missing; R1–R20 are identical. 21 → 20 records.
- **Test.** Passes. None of [[`Test:288`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L288)](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L288)/[291](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L291)/[293](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L293)/[297](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L297) reads a topic file.
- **Why.** The only effect of the statement is a change to a topic file, and no assertion looks at
  topic files. The log sees the change because R21 is emitted by the same method, but R21 is only a
  summary line: it prints the number of topics, not what was written, so it would also stay identical if
  `updateTopicWithStats` were mutated or removed inside the loop.
- **Verdict: improve the test.** The logs reacted, the test did not.
  - Test: after the call, read `topics/topic1/topic1.md` and assert that its generated section shows one
    question and Alice as contributor (the content `updateTopicWithStats` writes).
  - Logging: optional. A per-topic debug record (topic id and the three counts) in the loop would make a
    mutation inside the loop visible as well.

### 3.2 m134: `if (author != null)` → `if (author == null)` ([`buildStructure:134`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L134))

- **Statement.** In the loop over `context.getExistingQuestions()`, `author` is the author of an
  existing question file; the branch fills `questionsByPerson` with the questions of each normalized
  author. `questionsByPerson` is then used in the loop at lines [`141–148`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L141-L148) to set `stats.questions`, the
  question count that is passed to `buildPersonProfile` and written as `questionsAsked`.
- **Records.** R14 only: `stats=[Q:1, A:0, N:0]` becomes `stats=[Q:0, A:0, N:0]`. Count, level and
  template sequence are identical. 21 → 21 records.
- **Test.** Passes. [`Test:293`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L293) checks that Alice's profile contains `q_0001`, but that id comes from the
  contribution list, which is built from the provided contributions, not from `stats.questions`.
- **Why.** The wrong value reaches a log statement (R14 prints `stats.questions`) and the profile file
  (`questionsAsked`), but the test checks neither. The value is visible only if the rendered message is
  compared; a comparison on record counts or templates would call this run identical to the baseline.
- **Verdict: improve the test.**
  - Test: assert `questionsAsked: 1` in `aliceContent` (and `questionsAsked: 0` in Ivan's).
  - Logging: no change needed. R14 already prints the counts; the limit is the comparison level, not the
    log statement.

### 3.3 m072: `structureBuilder.buildQuestionFile(question, outputPath, sourceName, analysisResult);` removed ([`buildStructure:72`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L72))

- **Statement.** In the loop over the questions of the analysis. It writes `questions/<id>.md`. The
  statements that follow read the knowledge base back from disk: `buildTopicFiles` (R3, R4),
  `contextLoader.loadKBContext` (R6) and `statsCollector.collectPersonContributionsFromFiles` (R7, R8).
- **Records.**
  - Missing: R4 (`File q_0001.md …`) and R8 (` Alice: 1 questions …`).
  - Changed: R6 (`… 0 questions` instead of `1`), R7 (`for 0 people` instead of `1`) and R14
    (`stats=[Q:0 …]`).
  - Unchanged: R9, R10 (`Merged contributions … Q=1`), because the merge adds Alice's contributions from
    the `personContributions` argument, which the test provides.
  - 21 → 19 records.
- **Test.** Passes. Alice's profile is created from the provided contributions, so [`Test:291`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L291) and
  [`Test:293`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L293) hold without the question file.
- **Why.** After the mutation the profile of Alice lists a question (`q_0001`) for which no question file
  exists, and the test does not look at the `questions` folder. The inconsistency is visible in the logs
  in several places (the file read back is missing, the loader sees 0 questions).
- **Verdict: improve the test.** The logs are already sensitive to this change.
  - Test: assert that `questions/q_0001.md` exists, and that every question id in Alice's profile has a
    matching file.
  - Logging: no change needed.

### 3.4 m300: the `structureBuilder.buildPersonProfile(...)` call removed ([`buildStructure:300–308`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L300-L308))

- **Statement.** The call at the end of the per-person loop creates or updates the profile file of each
  person (`createPersonFile` if the file does not exist, `updatePersonFile` otherwise).
- **Records.** None changed or missing: all 21 are identical at every level.
- **Test.** Fails at [`Test:291`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L291): `Alice's profile should be built ==> expected: <true> but was: <false>`.
- **Why.** Everything the method logs about a person is written before the call:
  R13 (contribution found), R14 and R17 (`Processing person …`, written at [`:285`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L285), immediately before the
  call), R15 and R16 (warn path). After the call the loop logs nothing, and `buildPersonProfile` and the
  file writers it calls contain no log statement. R20 (`Built {} person profiles.`) prints
  `personStats.size()`, the number of people to process, not the number of profiles written, so it reads
  "Built 2 person profiles." even when none was built.
- **Verdict: improve the logging.** The test is strong enough; the logs do not reflect the outcome.
  - Log statement in `KBStructureBuilder.buildPersonProfile` (or `createPersonFile` / `updatePersonFile`)
    that says which branch ran and for whom, for example INFO `Created person profile {}` /
    `Updated person profile {}` with the person id and the source tag.
  - Make R20 count what was actually written (increment a counter after each successful
    `buildPersonProfile` call), or rename it to say what it counts.

### 3.5 m282: `inCurrentAnalysis ? sourceName : null` → `!inCurrentAnalysis ? sourceName : null` ([`buildStructure:282`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L282))

- **Statement.** Chooses the source tag to add to a person's profile: only people of the current analysis
  get the new source. R14 and R17 print the chosen value as `sourceToAdd`.
- **Records.** R14 changes (`sourceToAdd=null` for Alice instead of `session_2`); R1–R13 are identical;
  R15–R21 are missing (the run ends in the next statement). 21 → 14 records.
- **Test.** Fails with `NullPointerException: Cannot invoke "String.startsWith(String)" because "source"
  is null`, thrown at [`KBStructureBuilder.formatSourceTag:382`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/KBStructureBuilder.java#L382), called from [`createPersonFile:305`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/KBStructureBuilder.java#L305) and
  [`buildPersonProfile:171`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/KBStructureBuilder.java#L171), from [`buildStructure:300`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L300). Alice's profile does not exist yet, so the new-file
  branch needs a source and gets `null`.
- **Why.** The wrong value is logged at R14 just before the call that fails, and the crash cuts off every
  later record. The test fails because the exception propagates out of `buildStructure` ([`Test:285`](../work/dm-ai/src/dmtools-core/src/test/java/com/github/istin/dmtools/common/kb/utils/KBStructureManagerCoverageTest.java#L285)).
- **Verdict: no change needed.** Test and logs both reacted. The record that explains the failure (R14,
  `sourceToAdd=null` for a person of the current analysis) is the last one written. Only the stack trace
  names the cause; the logs show the wrong input.

### 3.6 m088: `if (q.getAuthor() != null)` → `if (q.getAuthor() == null)` in the lambda ([`buildStructure:88`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L88))

- **Statement.** In the lambda over the questions of the analysis ([`:87`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L87)): adds the normalized author to
  `peopleFromCurrentAnalysis`. The set is logged at R5 (guarded by `!peopleFromCurrentAnalysis.isEmpty()`
  at [`:108`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L108)) and decides `inCurrentAnalysis` at [`:281`](../work/dm-ai/src/dmtools-core/src/main/java/com/github/istin/dmtools/common/kb/utils/KBStructureManager.java#L281).
- **Records.** R5 is missing, because the set stays empty and the guard is false. R14 changes
  (`inCurrentAnalysis=false, sourceToAdd=null` for Alice instead of `true`, `session_2`). R15–R21 are
  missing. 21 → 13 records.
- **Test.** Fails with the same `NullPointerException` in `formatSourceTag` as m282: Alice is no longer in
  the set of current people, so her new profile gets a `null` source.
- **Why.** The mutant empties the set of people of the current analysis, which is what R5 would have
  printed; its absence and the wrong flag at R14 are both visible in the logs, followed by the crash.
- **Verdict: no change needed.** Test and logs both reacted. The two cases m282 and m088 end in the same
  exception from different causes; the records before the crash (R5 absent, `inCurrentAnalysis` value at
  R14) tell them apart.

### 3.7 Summary of what to improve

| Case | Reacted | Improve | What |
|---|---|---|---|
| m315 | logs | test | assert the content of the topic file; optionally log per-topic counts |
| m134 | logs (messages level) | test | assert `questionsAsked` in the profiles |
| m072 | logs | test | assert that `questions/q_0001.md` exists and matches the profile |
| m300 | test | logging | log which profile was created or updated; count the profiles actually written |
| m282 | both | none | none |
| m088 | both | none | none |

Statements that write files without any log statement of their own (`buildPersonProfile`,
`buildQuestionFile`, `updateTopicWithStats`) are visible only through surrounding records, and only the
one whose later statements read the file back (`buildQuestionFile`) changes the records strongly.
