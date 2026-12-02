# Determinism of the extracted logs

Question: when the same tests run several times in the same image, do the extracted logs come out
the same?

**Short answer: the event sequences are almost entirely stable; the message text is not, until
object hash codes are masked.**

- **Test outcomes and execution order were identical in all 5 runs**: the whole suite, 1,646 tests
  (1,639 passed, 5 skipped by `@Disabled`, 2 aborted by design), in the same order every time.
- **`app-logs.jsonl`: 99.06 % of sessions (737 of 744) have the same event sequence in all 5 runs.**
  The test thread emitted exactly 63,656 application records in every run; the total varied only
  between 64,465 and 64,474. Seven sessions vary: the embedded Kafka Connect test (rebalance
  timing), three sessions where a reflection-ordered list is logged, two order-only sessions
  (class-loading order, `HashSet` iteration) and Camel shutdown hooks at the end of one JVM.
- **`harness-logs.jsonl`: 99.79 % of sessions (1,876 of 1,880) have the same event sequence, and
  98.5 % are identical in raw, unmasked text.** The variation is the Kafka test again and three tests
  that print a reflection-ordered list to stdout.
- **Raw application message text varies a lot: only 48 % of application sessions are identical
  without masking.** Inside sessions with an identical event sequence, 8.8 % of application messages
  differ, 93 % of them because of a Java identity hash code (`io.atlasmap.v2.Mapping@9a2ec9b`) in
  AtlasMap's own debug messages. After the standard's masks, 99.06 % of sessions are identical
  message by message: no aligned record needs more than the standard masks plus two
  AtlasMap-specific Kafka id rules.
- **For sequence keys, use `ext.location_id`, not `statement_id`.** Per-session `location_id`
  sequences are identical in 99.6 % of application sessions (99.7 % of test sessions); `statement_id`
  sequences only in 90.6 %, because AtlasMap concatenates values (hash codes included) into its
  message templates (SCHEMA.md §8).

AtlasMap is the most deterministic LogPath project measured so far (application sessions with an
identical event sequence: AtlasMap 99.1 %, ai-git-bot 98.1 %, microcks 83.4 %). Its tests are
mostly single-threaded data-mapping tests: only 1.25 % of application records come from non-test
threads (ai-git-bot 2 %, microcks 54 %), and those are almost all in the one Kafka test.

## 1. Setup

| | |
|---|---|
| Image | `atlasmap-test-logs` (`sha256:7a1943a1…`), built once from commit `6c07fff6` (AtlasMap 2.6.0-SNAPSHOT), harness `logextract` 1.0.0. The same image was used for every run. |
| Selection | **The whole suite** (empty `TEST_CLASSES`, `TEST_SCOPE=all`): 207 test classes, 1,646 tests, in 27 modules, one test JVM per module (27 JVMs per run: 25 Log4j 2 modules, then 2 Logback / Spring Boot modules). |
| Execution | Surefire `forkCount=1` (SCHEMA.md §10.3), test JVMs one after another, tests sequential inside each, Maven offline, container with `--network none` |
| Host | Docker Desktop 29.9.3, Linux VM 7.0.14-linuxkit aarch64, 6 vCPU, 4 GB RAM |
| Runs | 5 runs back to back (`runs/determinism/run-1..5`), 2026-11-28 10:53–11:02 UTC, with `scripts/run-repeated.sh`; no warm-up run |
| Duration | 94–110 s per container run |
| Validation | Every run passes `log-record-standard/tools/validate.py` (`OK`; only the expected `timestamp_order` warning for the Kafka and Spring Boot JVMs) |
| Analysis | `python3 analysis/determinism.py runs/determinism/run-{1..5} --json runs/determinism/determinism-report.json` (about 2 minutes) |

## 2. Method

Same method and masks as the ai-git-bot, microcks and DependencyCheck studies, so the numbers can
be compared directly. Sessions are aligned across runs by `session.key`: the JUnit unique id for
test and class sessions (identical from run to run; `[engine:junit-vintage]/…/[test:…]` for the
JUnit 4 `camel` tests), and `process:<module>` for each JVM's process scope. Each session is compared
stream by stream across all 5 runs at increasingly strict levels:

| Level | "Same in all 5 runs" means… |
|---|---|
| count | same number of records |
| multiset | same bag of *event templates*, order ignored |
| template sequence | same ordered sequence of event templates |
| L4 … L0 | same ordered sequence of messages after masking (standard §13): L4 every number, L3 temp paths, host:port and IPs, L2 UUIDs, hex ids and object hashes, L1 timestamps, L0 raw text |

The event template is `logger | message_template`, with numbers and ids masked inside the template
too: AtlasMap's concatenated debug messages and Kafka's prefixed format strings put run-specific
values into the template itself (SCHEMA.md §11). Console lines use the fully masked line; lifecycle
records use `event:status`.

AtlasMap needs two masks beyond the standard's, both in the `ids` level of
[analysis/determinism.py](analysis/determinism.py) and both only for the `kafka-smt` test:

- the embedded Kafka Connect worker's random **7-hex-digit group id** (`groupId=5ed2b02`,
  `consumer-5ed2b02-1`, `group.id = 5ed2b02`), too short for the standard's `<HEX>` rule (16+
  digits). The test does not set a group id; kafka-junit's `EmbeddedConnectConfig` generates one.
- the embedded broker's random **cluster id and topic ids** (22-character base64, e.g.
  `Cluster ID: aKqgIlqCSuS…`).

Without them the Kafka templates differ in every run: with the standard masks alone, 316
application and 71 harness templates appear in only some of the runs; with the two rules, 5 and 1
(section 3.2). The session-level results are the same either way, because the Kafka session varies
structurally anyway.

Three extra views separate behaviour from attribution: `test_thread_only` (drop
`attribution = concurrent`), `by_test_class` (group by test class instead of by session), and both.
A record-level pass aligns records position by position inside sessions whose template sequence
is identical in every run, and finds the first mask level that equalises each differing message.
The event-key pass compares the per-session sequences of `statement_id` and `ext.location_id`, the
keys a sequence-based detector would consume. A per-module pass gives the same comparison for each
of the 27 JVMs.

## 3. Results

### 3.1 Tests and volume

| | run-1 | run-2 | run-3 | run-4 | run-5 |
|---|---|---|---|---|---|
| Tests passed / skipped / aborted / failed | 1,639 / 5 / 2 / 0 | same | same | same | same |
| `app-logs.jsonl` records | 64,474 | 64,465 | 64,471 | 64,466 | 64,465 |
| of which test thread / concurrent / process scope | 63,656 / 808 / 10 | 63,656 / 800 / 9 | 63,656 / 806 / 9 | 63,656 / 800 / 10 | 63,656 / 800 / 9 |
| `harness-logs.jsonl` records | 10,688 | 10,685 | 10,688 | 10,685 | 10,684 |
| of which lifecycle / stdout / log / stderr | 7,032 / 2,266 / 1,385 / 5 | 7,032 / 2,266 / 1,382 / 5 | 7,032 / 2,266 / 1,385 / 5 | 7,032 / 2,266 / 1,382 / 5 | 7,032 / 2,266 / 1,381 / 5 |
| Duration | 102 s | 109 s | 94 s | 110 s | 95 s |

- Identical in every run: test outcomes, test execution order, the set of sessions (no session is
  missing in any run), lifecycle records, stdout / stderr line counts, and the number of application
  records emitted on the test thread.
- The 5 skips are `@Disabled` tests (`AtlasValidationTestHelperTest.testHashCode`, two
  `JsonSchemaInspectorTest` and two `JavaJavaComplexListTest` methods, linked to AtlasMap issues
  3129 / 3130). The 2 aborts are the Selenium `E2ETest`s of `standalone` and `mock-embedded`, which
  need Chrome.
- The ±9 application records and ±4 harness records all come from the Kafka test and the Camel
  JVM's shutdown (section 4.1, 4.4).
- Application volume is concentrated in the integration tests: `atlas-itests-reference-mappings`
  (31,325 application records) and `atlas-itests-core` (19,713) are 79 % of each run.
- Event templates (masked, section 2): 5,229 distinct application templates over the 5 runs, of
  which 5,224 occur in every run and 5,213 with the same frequency in every run; harness 1,187,
  1,186 and 1,183. The templates seen in only some runs are the reordered `ActionDetails` document
  (section 4.2), one Kafka Connect message and the ZooKeeper shutdown exception (section 4.1).

### 3.2 Session-level determinism

| Level (share of sessions identical in all 5 runs) | app | harness |
|---|---|---|
| Sessions compared | 744 | 1,880 |
| Same record count | 99.73 % | 99.95 % |
| Same template multiset | 99.33 % | 99.95 % |
| **Same template sequence** | **99.06 %** | **99.79 %** |
| L4: messages identical after masking every number | 99.06 % | 99.79 % |
| L2 / L3: …after masking ids, object hashes, paths, ports | 95.03 % | 98.78 % |
| L1: …after masking timestamps only | 47.98 % | 98.56 % |
| **L0: raw text identical** | **47.98 %** | **98.51 %** |
| Records in template-stable sessions | 96.58 % | 85.80 % |

Masking every number (L4) equalises every session whose event sequence is stable: no session
varies in a value that the standard masks cannot remove. The low harness "records in stable
sessions" share is one session: the Kafka test holds 1,132–1,136 harness records (10.6 % of each
run), almost all broker / ZooKeeper logs on background threads.

Event keys (per-session key sequences, records with a caller only):

| Key | app sessions identical | app test sessions identical | distinct keys (5 runs) |
|---|---|---|---|
| `ext.location_id` | 99.60 % (741 / 744) | 99.72 % | 333 |
| `ext.location_id`, test thread only | 99.73 % | 99.86 % | 277 |
| `statement_id` | 90.59 % | 90.76 % | 10,259 |

`location_id` sequences ignore message content, so the three sessions whose only change is the
order of entries inside one logged JSON document (`AtlasServiceTest`, section 4.2) count as
identical. The 3 remaining sessions are the Kafka test, the Camel process scope and
`JavaServiceTest.testGetClass`. `statement_id` includes the message template, and for AtlasMap's
string-concatenated debug messages the template is the rendered text with its hash codes: 10,259
distinct statement ids for 333 code locations.

Alternative views (template sequence, app):

| View | Sessions | Same template sequence | Records in stable sessions |
|---|---|---|---|
| per session (default) | 744 | 99.06 % | 96.58 % |
| test thread only | 741 | 99.06 % | 97.76 % |
| per test class | 137 | 96.35 % | 94.74 % |
| per test class, test thread only | 136 | 96.32 % | 95.90 % |

Dropping concurrent records changes little because, apart from the Kafka test, the variation is on
the test thread itself (section 4.2, 4.3). Grouping per class does worse than per session: one
varying test makes its whole class vary.

Per module, sessions with an identical template sequence (only modules with variation listed; the
other 21 JVMs are identical in every session, in both files):

| Module | app | harness | Source |
|---|---|---|---|
| `atlasmap-kafka-smt` | 0 / 1 | 2 / 3 | Kafka Connect rebalances, teardown race (4.1) |
| `atlas-service` | 9 / 12 | — | reflection-ordered field-action list (4.2) |
| `atlas-itests-reference-mappings` | — | 274 / 277 | reflection-ordered field-action list on stdout (4.2) |
| `atlas-java-service` | 0 / 1 | — | class-loading order (4.3) |
| `atlasmap-mock-embedded` | 1 / 2 | — | `HashSet` iteration order (4.3) |
| `camel-atlasmap` | 30 / 31 | — | shutdown hooks of unclosed Camel contexts (4.4) |

### 3.3 Record-level variation (inside template-stable sessions)

62,265 application records per run lie in sessions whose template sequence is identical in all 5
runs and can be aligned position by position.

| | app | harness |
|---|---|---|
| Aligned records | 62,265 | 9,169 |
| Message identical in all 5 runs (raw) | 91.24 % | 99.74 % |
| Differing, equalised by the id / object-hash masks | 5,102 | 4 |
| Differing, equalised by the timestamp masks | 207 | 1 |
| Differing, equalised only by masking numbers | 144 | 19 |
| Differing beyond L4 | 0 | 0 |
| Same thread (pool) name | 100 % | 100 % |

## 4. Sources of non-determinism

### 4.1 Embedded Kafka Connect: rebalance rounds and teardown (structural)

`kafka-smt`'s single test, `AtlasMapSMTTest.test`, starts an embedded ZooKeeper, Kafka broker and
Kafka Connect worker (kafka-junit), runs a source and a sink connector with AtlasMap's SMT, and
shuts everything down. It is the only test with substantial background-thread logging (≈ 780
application and ≈ 985 harness records on Kafka threads per run), and the only session whose record
count varies:

- **Number of Connect group rebalance rounds**: the worker joined its group 5 times in runs 1 and 3
  and 4 times in runs 2, 4 and 5. Each round adds the same block of `WorkerCoordinator`,
  `DistributedHerder` and `GroupCoordinator` records (≈ 8 application, 3 harness). Rounds are
  triggered by connector / task configuration arriving while the worker is (re)joining, which is a
  timing race inside Kafka Connect.
- **Producer reconnect attempts** at shutdown: 2 or 3 `Connection to node … could not be
  established` / `Node … disconnected` pairs, depending on when the broker stops.
- **Teardown race**: ZooKeeper's server shutdown records (`ZooKeeperServer shutting down`,
  `RequestThrottler Shutting down`, …) are emitted by the test thread in runs 2 and 3 and by a
  ZooKeeper thread in the others, so they move between `test_thread` and `concurrent` attribution.
  `ClientCnxn: An exception was thrown while closing send thread` appears in 4 of 5 runs.
- **Run-specific ids** in nearly every Kafka message: the random group id and cluster / topic ids
  (masked, section 2), member ids (`connect-1-<UUID>`), ports.

The test itself passes in every run; only the amount of logging around it changes.

### 4.2 Reflection order: lists built from `Class.getMethods()` (order inside one message or on stdout)

`DefaultAtlasFieldActionService` discovers the field actions by iterating `clazz.getMethods()`
([DefaultAtlasFieldActionService.java:148](../lib/core/src/main/java/io/atlasmap/core/DefaultAtlasFieldActionService.java)).
The Java API does not define the order of `getMethods()`, and HotSpot's order is known to change
from one JVM launch to the next (it depends on where method-name symbols are allocated). The resulting action list is therefore ordered differently in some
JVMs. Two places log it:

- `AtlasService` logs the full `ActionDetails` JSON document as one record (1,610 lines) in
  `AtlasServiceTest.testJarUpload`, `testJarUploadNoProcessorLoader` and
  `testProcessMappingCustomAction`. In run 1, `Lowercase` sat after `UppercaseChar` instead of
  before `LowercaseChar`; runs 2–5 were identical. The event sequence is the same, but the record's
  text, and so its template, differs.
- `JavaJavaFieldActionsTest`, `JsonJsonFieldActionsTest` and `XmlXmlFieldActionsTest` (`testActions`,
  harness file) print every action name to stdout. The three tests share a JVM and show the same
  pattern: runs 1 and 3 one order, runs 2 and 5 another, run 4 a third (`UppercaseChar`,
  `GenerateUUID`, `CurrentDateTime` move).

This is genuine application-level variation: AtlasMap's field-action catalogue, as returned by its
REST API, has a JVM-dependent order.

### 4.3 Other iteration orders (order-only, test thread)

- **`HashSet` of service objects.** mock-embedded's `JaxrsApplication.getSingletons()`
  ([JaxrsApplication.java:43](../mock-embedded/src/main/java/io/atlasmap/mockembedded/JaxrsApplication.java))
  puts the six REST services into a `HashSet`. Their iteration order follows their identity hash
  codes, so RESTEasy's six `Adding singleton resource …` records came in 4 different orders in the
  5 runs (`E2ETest` class session, where the Spring Boot application starts).
- **Class-loading order.** In `JavaServiceTest.testGetClass`, `ClassInspectionService` inspects
  classes via `getDeclaredMethods()` / `getDeclaredFields()`, and `AtlasLibraryLoader` logs
  `Loading Class:…` for every class it resolves. `Loading Class:io.atlasmap.spi.AtlasPropertyStrategy`
  moved by ten positions between runs (runs 1, 2, 4 vs runs 3, 5), consistent with the same
  reflection-order effect as 4.2.

### 4.4 Process scope: Camel contexts closed by shutdown hooks

Three Spring `CamelContext`s created by the `camel` tests (`camel-11`, `camel-23`, `camel-25`) are
not closed by their tests. They are shut down by JVM shutdown hooks, which run concurrently on
separate threads (`Thread-5`, `Thread-10`, `Thread-11`) after the last test. Their `is shutting
down` / `Starting to graceful shutdown N routes` / `Route … shutdown complete` records interleave
differently in every run, and the final `Route … shutdown complete` record is sometimes not written
before the JVM exits (6 or 7 records). They are in the `process:camel-atlasmap` session
(`attribution = none`), outside every test session.

### 4.5 Run-specific values (equalised by masks)

Inside template-stable sessions, 5,453 aligned application records differ in at least one run.
By the kind of value that differs (each record counted once, by the first differing value class):

| Value | Records | Example |
|---|---|---|
| **Identity hash codes** (`Object.toString()` of objects without their own `toString`) | 5,046 | `Begin process io.atlasmap.core.DefaultAtlasSession@239b98cb`, `Parent object is currently: …TargetCollectionsClass@10a0fe30`, `childObject: [Lio.atlasmap.java.test.BaseOrder;@36a6bea6` |
| **Current date / time used as test data** | 353 | `type=DATE_TIME, value=2026-11-28T10:54:34.394+0000`, `GregorianCalendar[time=1795863286473,…`, `Sat Nov 28 10:54:46 UTC 2026`, `value=10:54:46.475349461` |
| Durations, PIDs, ports, a mock's hash code | 52 | `Apache Camel 2.25.4 (CamelContext: camel-1) started in 0.278 seconds`, `with PID 1758`, `Undertow started on port(s) 42991`, `Mock for DefaultAtlasSession, hashCode: 527556644` |
| UUIDs | 2 | Spring Security's generated password, the uploaded library jar name in `AtlasServiceTest` |

(Section 3.3 counts the same records by the mask *level* that equalises them; a record holding both
a timestamp and a hash code needs L2, a `GregorianCalendar` dump with millisecond fields needs L4.)

Identity hash codes deserve a note. 92 % of all differing records are three AtlasMap `DEBUG`
statement sites (`DefaultAtlasContext` 3,392, `JavaFieldWriterUtil` 1,021, `JavaFieldWriter` 623)
that concatenate an object into the message. HotSpot generates identity hashes from a per-thread pseudo-random sequence
with a fixed seed, so they are *partly* reproducible: of the 5,186 aligned records that contain one,
93 % are identical between run 4 and run 5, but only 1.6–1.8 % between run 3 and runs 4 / 5, and
1.3 % across all five runs. One extra hash request earlier in a JVM shifts every later hash. They
must be masked; their apparent stability in two runs is not a property to rely on.

Harness records vary much less (24 of 9,169 aligned): `Took: 0.817 seconds` lines of the Camel
tests, a Spring Boot error body with a timestamp, Jackson `executionTime` values, and the object
hashes in Spring's `Using TestExecutionListeners: […@7772ec28, …]`.

### 4.6 What is *not* a source of variation here

- **Test scheduling.** `forkCount=1` gives one JVM per module, the same classes in the same JVM
  and the same order in every run (with AtlasMap's own `forkCount=2`, test classes would be split
  randomly between two JVMs: SCHEMA.md §10.3).
- **Test outcomes.** No flaky test: the same 1,639 passed, 5 skipped and 2 aborted in every run.
- **Session attribution** outside the Kafka test: the test thread emitted exactly 63,656
  application records in every run.
- **Thread names**, after numbering is masked (`-<N>`): 100 % identical in aligned records.
- **Temp paths and IP addresses** (the L3 masks equalise nothing beyond L2).

## 5. Recommendations for using these logs

1. **Key sequences on `ext.location_id`.** It needs no masking and gives identical per-session
   sequences in 99.6 % of application sessions. Avoid `statement_id` as a sequence key for
   AtlasMap: its template part includes concatenated hash codes, giving ~31 distinct ids per code
   location and only 90.6 % stable sessions.
2. **When comparing message text, mask at least ids and timestamps (L2 + L1); mask numbers (L4) for
   exact equality.** Raw text is stable in only 48 % of application sessions; L2 brings that to
   95 %, L4 to 99.06 %. Add the two Kafka rules of `analysis/determinism.py` if `kafka-smt` is in
   the data.
3. **Treat `AtlasMapSMTTest.test` as noisy.** Its record count, rebalance logging and test-thread /
   concurrent split vary between runs although the test passes; exclude it, or keep only
   `attribution = "test_thread"` records and expect some variation still. It is also 1.8 % of
   application and 10.6 % of harness records.
4. **Do not treat field-action order or REST resource order as anomalies.** The order of the field
   action catalogue (`AtlasService`'s `ActionDetails`, the `*FieldActionsTest` stdout lists) and of
   mock-embedded's RESTEasy resources changes from JVM to JVM. Compare such lists as sets.
5. **Ignore process-scope records of `camel-atlasmap`** (Camel shutdown hooks), or compare them as a
   multiset: they are not part of any test and their order and count vary.
6. **Expect wall-clock values inside AtlasMap's data.** Several Java-module tests build their input
   with the current date / time, and AtlasMap logs the mapped values: those records differ in every
   run by construction.

## 6. Reproducing

From the repository root (`log-extraction-projects/`) (image built as in [USAGE.md §1](USAGE.md#1-build-the-image)):

```bash
projects/atlasmap/scripts/run-repeated.sh 5 data/atlasmap/runs/determinism
```

```bash
python3 projects/atlasmap/analysis/determinism.py data/atlasmap/runs/determinism/run-{1..5} --json data/atlasmap/runs/determinism/determinism-report.json
```

`run-repeated.sh` runs the whole suite by default (about 100 s per run on the host above); set
`CLASSES_FILE=projects/atlasmap/scripts/sample-classes.txt` or `TEST_CLASSES=…` for a selection, and
`WARMUP=true` for a discarded first run. The report (JSON) holds every number of section 3 plus
example sessions and messages for each kind of variation (`examples`, `top_varying_templates`,
`templates_only_in_some_runs`, `per_module`). The run directories and the report are git-ignored
(`runs/`).
