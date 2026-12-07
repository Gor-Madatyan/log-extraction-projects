# Determinism of the extracted logs (preliminary)

Does running the same tests again produce the same logs? This page answers that for the
`hadoop-hdfs` module on the 13-class representative selection
([scripts/sample-classes.txt](scripts/sample-classes.txt), 58 tests, 13 JVMs). The whole suite
(791 classes) was **not run** ([USAGE.md §7](USAGE.md#7-how-it-works), *Cost of the whole suite*).

> **Status: preliminary.** PROCEDURE.md Phase 6 asks for one warm-up and 5 repeated runs, plus
> experiment B (2 runs with `--cpus=1`) and experiment C (each class alone). To keep test running
> time down, this study uses only the **two full runs that already existed** from Phase 3
> verification (V2 reference run `output/sample`, V4 second run `output/sample-2`). B and C were
> **not run**. Every number below is measured on those two runs. Statements about B, C and five
> repeats are expectations, marked as such. §7 lists the commands that complete the study.

**Short answer.**

- **Test outcomes: identical** in both runs: 58 tests, 56 passed, 1 aborted
  (`TestDatanodeConfig`, missing native code), 1 skipped (`@Disabled`). Class order and test order
  were the same.
- **`harness-logs.jsonl`:** 82.5 % of sessions have the identical template sequence, and 65.6 % of
  test sessions the identical `location_id` sequence. The rest comes from `MiniDFSCluster` polling
  (`Waiting for cluster to become active`, `dnInfo.length != numDataNodes`: count depends on timing)
  and random values concatenated into messages (seeds, temp-directory names, ports).
- **`app-logs.jsonl`:** application event-key (`ext.location_id`) sequences are identical in
  **56.9 %** of test sessions (29 of 51). With only the test thread's records, **70.8 %**. The split
  is sharp:
  - The **8 classes without a cluster** (29 sessions): **100 % identical**, including their pool
    threads.
  - The **5 classes with a `MiniDFSCluster` / journal cluster** (22 sessions): none fully identical.
    6 sessions differ only in order, because NameNode, DataNode, JournalNode and IPC threads
    interleave differently. 16 have records added or removed (§4).
- **What the variation depends on:** (1) thread interleaving of the in-process daemons (order);
  (2) timing of polling loops and heartbeats (record counts); (3) **test inputs that are random by
  design**: `AppendTestUtil` and `testAlgoSwitchRandomized` seed from the clock, so file sizes and
  the number of packet records change; (4) random values concatenated into messages (client ids,
  ports, temp dirs, durations), which makes **templates** vary even when the code location does not.
- **Whole suite (estimate, §5):** 548 of the 791 classes start a cluster. Expect roughly
  **30–45 %** of test sessions identical in full `location_id` sequence, 55–75 % on the test thread,
  and nearly 100 % identical outcomes (a few timing-sensitive cluster tests may be flaky).

Contents:
[1 Setup](#1-setup) ·
[2 Method](#2-method) ·
[3 Results](#3-results) ·
[4 Sources of non-determinism](#4-sources-of-non-determinism) ·
[5 Estimate for the whole suite](#5-estimate-for-the-whole-suite) ·
[6 Recommendations](#6-recommendations-for-using-these-logs) ·
[7 Reproducing and completing the study](#7-reproducing-and-completing-the-study)

## 1. Setup

| | |
|---|---|
| System under test | Apache Hadoop 3.5.0, tag `rel/release-3.5.0`, commit `dbcc7cd7`, module `hadoop-hdfs-project/hadoop-hdfs` |
| Image | `hadoop-test-logs` ([Dockerfile](Dockerfile)), `sha256:a767c077…`, JDK 17.0.17 (Eclipse Temurin), Maven 3.9.11 offline |
| Host | Linux 12 cores, Docker, no CPU limit |
| Selection | the 13 classes of `scripts/sample-classes.txt`: plain unit tests, executors with mocks, `@ParameterizedTest`, `@ParameterizedClass`, timing-dependent `FSNamesystemLock` warnings, per-test and shared `MiniDFSCluster`, journal nodes, HA, an assumption |
| Variables | defaults (`LOG_LEVEL=DEBUG`, `LOGEXTRACT_ROOT_LEVEL=INFO`, console capture on, templates on) |
| Runs | **2** (of the 5 the procedure asks for), on 2026-12-07, fresh container each, about 4 minutes apart. Run 1 = `output/sample` (11:25:49–11:27:17 UTC, 88 s), run 2 = `output/sample-2` (11:31:45–11:33:10 UTC, 85 s). No separate warm-up run (the image build already runs one) |
| Validation | Validator `OK` on both, `complete: true`, exit code 0 (only warning: `timestamp_order`, SCHEMA.md §11) |
| Not run | Runs 3–5, experiment B (`--cpus=1`), experiment C (isolated classes) |

| Experiment | Status |
|---|---|
| **A. Repeat** (5 runs back to back) | **2 runs**: measured below |
| **B. Slowed down** (2 runs, `--cpus=1`) | Not run. Expected to change the cluster classes more (polling counts, heartbeats) and not the non-cluster classes. One exception is `TestFSNamesystemLock`, whose long-hold warnings are driven by a fake timer, not wall-clock time (§4.5) |
| **C. Isolated** (each class alone) | Not run. Little effect expected: the harness already runs **one JVM per class** (Hadoop's `reuseForks=false`), so classes never share a JVM. Running a class alone only removes Maven's own preceding work. The JVM state a test starts from is the same |

## 2. Method

[analysis/determinism.py](analysis/determinism.py) (from the openapi-generator harness) aligns the
sessions of the runs on `session.key` (the JUnit Platform unique id, stable across runs, including
`[class-template-invocation:#n]` of `@ParameterizedClass`) and checks, per session and stream, in
increasing strictness:

| Check | Same in both runs… |
|---|---|
| count | number of records |
| multiset | multiset of event templates (`logger` + `message_template`, order ignored) |
| template sequence | ordered sequence of event templates |
| event keys | ordered sequence of `statement_id` / `ext.location_id` (no masking) |
| L0 … L4 | ordered sequence of rendered messages: raw, then masking timestamps (L1), ids (L2), temp paths / ports / IPs (L3), all numbers (L4) |

Filtered views: test-thread records only (`attribution = test_thread`), by test class, and
`origin.category = app` only (without `app_library`). The procedure's `ONCE` marker view does not
apply: Hadoop has no `OnceLogger`-style marker, and its rate limiting (`LogThrottlingHelper`) leaves
no trace in the record.

[analysis/per_class.py](analysis/per_class.py) (new) breaks the `location_id` comparison down per
test class and classifies each test session as *equal*, *order-only* or *structural*.

**Why `location_id` and not templates:** Hadoop builds many messages by concatenation
(`LOG.info("seed=" + seed)`), so the "template" is the rendered text and holds data: 2,962 distinct
templates and **50,753 distinct `statement_id`s** in the two runs, against **626 `location_id`s**.
Template-level checks therefore report differences where only a value changed. `location_id` is the
check that matters for sequence-based analysis (SCHEMA.md §8).

## 3. Results

### 3.1 Tests and volume

| Run | Exit | Tests (passed / aborted / skipped) | JVMs | `app-logs.jsonl` | `harness-logs.jsonl` | Duration |
|---|---|---|---|---|---|---|
| 1 (`sample`) | 0 | 58 (56 / 1 / 1) | 13 | 181,479 records, 336 MB | 1,246 records, 2.0 MB | 88 s |
| 2 (`sample-2`) | 0 | 58 (56 / 1 / 1) | 13 | 183,996 records, 340 MB | 1,214 records, 2.0 MB | 85 s |

The two runs had the same tests, outcomes and execution order. Application records differ by
**+1.4 %**, almost entirely in `TestAppendDifferentChecksum` (+1,595) and `TestFileAppend` (+921).

### 3.2 Session level, `app-logs.jsonl`

All 57 sessions (51 test, 6 class / process) are present in both runs.

| Check | All records | Test thread only |
|---|---|---|
| same record count | 71.9 % | 79.6 % |
| same template multiset | 70.2 % | 70.4 % |
| same template sequence | 50.9 % | 51.9 % |
| messages identical at L0 / L3 / L4 | 36.8 % / 36.8 % / 50.9 % | 38.9 % / 38.9 % / 51.9 % |
| **`location_id` sequence, test sessions** | **56.9 %** (29 / 51) | **70.8 %** (34 / 48) |
| `statement_id` sequence, test sessions | 47.1 % | 45.8 % |

Of the sessions that are not identical in template sequence, 11 differ only in order and 17 have
records added or removed. In the varying sessions, record counts differ by 1.2 % on average
(coefficient of variation), and the template sets overlap 80 % (median).

Per test class (`per_class.py`, test sessions, `location_id` sequence):

| Class | Cluster | Sessions | Equal | Order only | Structural | Test thread equal | Records (run 1 / 2) | Off test thread |
|---|---|---|---|---|---|---|---|---|
| TestHost2NodesMap | – | 3 | 3 | 0 | 0 | 3 | 28 / 28 | 0 % |
| TestEditsDoubleBuffer | – | 2 | 2 | 0 | 0 | 2 | 7 / 7 | 0 % |
| TestThrottledAsyncCheckerTimeout | – | 3 | 3 | 0 | 0 | 3 | 4 / 4 | 0 % |
| TestQuorumCall | – | 3 | 3 | 0 | 0 | 3 | 4 / 4 | 0 % |
| TestDatasetVolumeChecker | – | 8 | 8 | 0 | 0 | 8 | 21 / 21 | 19 % |
| TestNameNodeHttpServer | – (HTTP server) | 3 | 3 | 0 | 0 | 3 | 236 / 236 | 14 % |
| TestFSNamesystemLock | – | 7 | 7 | 0 | 0 | 7 | 23 / 23 | 4 % |
| TestDatanodeConfig | MiniDFSCluster | 1 | 0 | 1 | 0 | 1 | 3,844 / 3,844 | 91 % |
| TestListFilesInDFS | shared MiniDFSCluster | 2 | 0 | 2 | 0 | 2 | 738 / 738 | 94 % |
| TestMiniJournalCluster | journal nodes | 2 | 0 | 2 | 0 | 2 | 2,384 / 2,384 | 42 % |
| TestHAFsck | HA MiniDFSCluster | 2 | 0 | 1 | 1 | 2 | 5,334 / 5,335 | 43 % |
| TestAppendDifferentChecksum | MiniDFSCluster | 2 | 0 | 0 | 2 | 0 | 6,203 / 7,798 | 92 % |
| TestFileAppend | MiniDFSCluster per test | 13 | 0 | 0 | 13 | 1 | 153,489 / 154,410 | 86 % |
| **Total** | | **51** | **29** | **6** | **16** | **37** | 172,315 / 174,832 | 84 % |

(The test-thread column counts sessions with no test-thread record as equal. `determinism.py`
leaves those out, hence 37 / 51 here and 34 / 48 above.)

Without a cluster, every session was identical. With a cluster, the test thread's own sequence was
identical everywhere except in the two append classes, whose tests write random data (§4.3).

### 3.3 Record level

Of the 118 application records that `determinism.py` could align one-to-one at the same position
(only in sessions with the same template sequence), 81.4 % have the identical message. The rest
become equal once numbers are masked: Mockito's object `hashCode` in `DatasetVolumeChecker`
messages (`Mock for FsVolumeSpi, hashCode: 2109615807`). Every aligned record came from the same
thread pool in both runs.

### 3.4 `harness-logs.jsonl`

| Check | Sessions (80) |
|---|---|
| same record count | 86.3 % |
| same template sequence | 82.5 % |
| messages identical L0 / L2 / L3 / L4 | 75.0 % / 76.3 % / 78.8 % / 82.5 % |
| `location_id` sequence, test sessions | 65.6 % |

Of the 592 aligned harness records, 95.6 % have identical messages; the rest are ports chosen by
`MiniJournalCluster`, timestamps in `FSCK ended at …`, and temp paths. Lifecycle records (start,
phase, finish, status) were identical in both runs.

## 4. Sources of non-determinism

### 4.1 Thread interleaving of in-process daemons (order)

**Kind:** order. **Where:** every cluster class. `MiniDFSCluster` and `MiniJournalCluster` start
NameNode, DataNodes and JournalNodes **in the test JVM**. Their IPC handlers, heartbeat threads,
`BPServiceActor`, `DataXceiver` and metrics threads log concurrently: 84 % of all application
records come from threads other than the test thread. Their relative order follows the scheduler.
Seen as *order-only* sessions in `TestDatanodeConfig`, `TestListFilesInDFS`, `TestMiniJournalCluster`
(3 JournalNodes started together) and `TestHAFsck`. The loggers involved most are metrics
registration (`MutableMetricsFactory`, `MutableRatesWithAggregation`, `MetricsSourceAdapter`,
`MBeans`), `ipc.Server` / `ipc.Client` and `DataNode`. **Removed by:** the test-thread view (all 4
classes identical there), or comparing per thread (`thread.name` with digits masked) or as a
multiset.

### 4.2 Timing-driven loops: polling, heartbeats, block reports (records appear / disappear)

**Kind:** structural. **Where:** cluster classes. Examples from the code:

- `MiniDFSCluster.waitActive()` / `waitClusterUp()` poll `getDatanodeReport` and log
  `Waiting for cluster to become active` / `dnInfo.length != numDataNodes` until the DataNodes have
  registered (`MiniDFSCluster.java` around lines 2866 and 2945). The count differed in 12 harness
  sessions (for example 6 vs 4 in `TestFileAppend.testFailedAppendBlockRejection`). Each poll also
  adds `ProtobufRpcEngine2` / `ipc.Client` records on the test thread.
- DataNode heartbeats, incremental block reports and `BlockManager` replication-monitor rounds
  happen on timers, so their number within a test depends on how long it ran.
- The loggers with the largest count differences in structural sessions: `DataNode` (706),
  `ipc.Server` (384), `FSEditLog` (258), `DataStreamer` (256), `ipc.Client` (192), `BlockManager`
  (132).

**Removed by:** nothing short of filtering these loggers. The test-thread view removes the daemon
side but keeps the polling RPCs. Experiment B (not run) would show how strongly these counts depend
on CPU speed.

### 4.3 Random test inputs (records appear / disappear, by design)

**Kind:** structural, **caused by the tests**, not by timing.

- `TestAppendDifferentChecksum.testAlgoSwitchRandomized` seeds `java.util.Random` with
  `Time.now()` (and prints `seed: …`). Append lengths, and with them the number of packets, change
  every run: 5,826 vs 7,389 records; on the test thread `DataStreamer` `Queued` 102 vs 130,
  `WriteChunk allocating new packet` 60 vs 76, `computePacketChunkSize` 65 vs 83.
- `AppendTestUtil` (used by `TestFileAppend`) seeds from a fresh `Random` (the constant
  `RANDOM_NUMBER_GENERATOR_SEED` is `null`), and logs `seed=…`. `testMultipleAppends` chooses random
  lengths (4,385 vs 4,412 test-thread records).

This is the only reason the **test thread** differs in these classes; the other 11 append tests
differ on the test thread only by polling records (§4.2) and in values (§4.4). **Removed by:**
nothing in the logs. The seed is in the log (`seed=…`), so runs can be reproduced by setting it
in the test; the harness does not change test code.

### 4.4 Values concatenated into messages (value; looks structural at template level)

**Kind:** value. Hadoop concatenates many messages, so run-specific values end up in
`message_template` and `statement_id`:

| Value | Example | Masked at |
|---|---|---|
| DFS client name with a random int, **including its sign** | `DFSClient_NONMAPREDUCE_-1234_1` vs `DFSClient_NONMAPREDUCE_5678_1` | L4 masks the digits, **not the `-`**: the two remain different templates |
| IPC client cache key (UUID) | `getting client out of cache: Client-96657c49…` | L2 |
| RPC duration | `Call: complete took 9ms` | L4 |
| Ports | `RpcDetailedActivityForPort34003`, `Free socket ports: [38417, …]` | L3 / L4 |
| Temp directory names | `…/target/test/data/SzWcK…UL…/data/data1/…` | not by L3 (random letters in the directory name) |
| Seeds, Mockito hash codes, timestamps | `seed=-<N>`, `hashCode: 2109615807`, `FSCK ended at Mon Dec 07 …` | L1 / L4 |

As a result, 1,139 of the 2,962 templates appear in only one run (for example 898 vs 0 for one
`BlockReceiver` template whose text holds a temp path) when the code location is the same.
**Removed by:** using `ext.location_id` as the event key (§2). For text, apply L4 plus a mask for
`DFSClient_NONMAPREDUCE_-?\d+_\d+` and for the random directory names under `target/test/data/`.

### 4.5 What is *not* a source of variation here

- **Test outcomes and order:** identical; no test changed outcome in the two runs.
- **Non-cluster tests:** all 29 sessions identical, including the executor-based checker tests,
  whose pool threads made 19 % of `TestDatasetVolumeChecker`'s records, and the Jetty start-up of
  `TestNameNodeHttpServer`.
- **`FSNamesystemLock` long-hold warnings** (`LogThrottlingHelper`): identical, because the test
  drives them with a `FakeTimer`, not wall-clock time.
- **JVM sharing between classes:** none; one JVM per class (`reuseForks=false`), so no static state,
  one-time warnings or caches carry over from earlier classes. This is why experiment C is
  expected to show little.
- **Harness:** no session was missing in either run. Every record's `session`, `origin` and
  routing were consistent (validator `OK`). Lifecycle records were identical.

## 5. Estimate for the whole suite

| Aspect | Measured (selection, 2 runs) | Estimate for the 791 classes | Reason |
|---|---|---|---|
| Outcomes | 100 % identical | ~99 %+; some flaky tests likely | Cluster tests depend on timeouts and free ports, so a few may fail intermittently over many runs. 2 runs on 58 tests cannot show this |
| `location_id` sequence, test sessions | 56.9 % (non-cluster 100 %, cluster 0 %) | **30–45 %** | 548 of 791 classes (69 %) start a cluster; their tests vary as in §4.1–4.2. The non-cluster share of *test sessions* is higher than 31 %, because unit-test classes have more methods |
| Test thread only | 70.8 % (cluster classes: 7 / 7 sessions without random inputs, 1 / 15 in the two append classes) | **55–75 %** | Depends on how many cluster tests poll on the test thread and use random data |
| Record count per session | ±1.2 % (CV) in varying sessions | similar, more on slower machines | Timer-driven daemon logging |
| Volume per run | +1.4 % between runs | ±5 % | Random-input tests dominate the difference |

Unmeasured, therefore not estimated with any confidence: the effect of a slower machine (B), and
whether a few cluster tests become flaky over 5 runs.

## 6. Recommendations for using these logs

1. **Align** sessions on `session.key`. It is stable across runs, including `@ParameterizedClass`
   invocations (`[class-template-invocation:#n]`).
2. **Event key:** use `ext.location_id` (626 values in both runs), not `statement_id` (50,753) or
   `message_template`.
3. **For causal sequences** take `session.attribution = test_thread`. For daemon behaviour, group
   per thread (`thread.name` with digits masked) before comparing order. Across threads the order
   is scheduler noise.
4. **Separate test kinds:** label sessions by whether their class starts a cluster (records from
   `org.apache.hadoop.hdfs.server.namenode` / `datanode` / `qjournal.server` on non-test threads).
   Non-cluster sessions can be compared exactly; cluster sessions need count-tolerant or set-based
   comparison.
5. **Known noisy loggers** for count comparisons: `MiniDFSCluster` polling, `ProtobufRpcEngine2`
   `Call: … took`, `ipc.Client` cache messages, `DataNode` heartbeats / block reports, metrics
   registration.
6. **Random-input tests:** treat `TestAppendDifferentChecksum.testAlgoSwitchRandomized` and the
   `AppendTestUtil`-based tests as non-deterministic by design; their `seed=` record tells why.
7. **Text masks:** L4 plus `DFSClient_NONMAPREDUCE_-?\d+_\d+` → `DFSClient_NONMAPREDUCE_<ID>` and
   random temp-directory names under `target/test/data/`.

## 7. Reproducing and completing the study

The two runs used here (already in `data/hadoop/output/`):

```bash
mkdir -p data/hadoop/output/sample data/hadoop/output/sample-2
SEL="$(grep -v '^#' projects/hadoop/scripts/sample-classes.txt | paste -sd, -)"
docker run --rm -v "$PWD/data/hadoop/output/sample:/output" -e RUN_LABEL=sample -e TEST_CLASSES="$SEL" hadoop-test-logs
docker run --rm -v "$PWD/data/hadoop/output/sample-2:/output" -e RUN_LABEL=sample-2 -e TEST_CLASSES="$SEL" hadoop-test-logs
```

Analysis (no test runs; about 5 minutes and a few GB of memory for the two runs):

```bash
python3 projects/hadoop/analysis/determinism.py data/hadoop/output/sample data/hadoop/output/sample-2 --json data/hadoop/output/v4-determinism.json
python3 projects/hadoop/analysis/per_class.py data/hadoop/output/sample data/hadoop/output/sample-2
```

**To complete Phase 6 as the procedure asks** (about 90 s and 340 MB per run; roughly 30 minutes
and 6 GB in all):

```bash
WARMUP=true CLASSES_FILE=projects/hadoop/scripts/sample-classes.txt projects/hadoop/scripts/run-repeated.sh 5 data/hadoop/runs
PREFIX=slow CLASSES_FILE=projects/hadoop/scripts/sample-classes.txt projects/hadoop/scripts/run-repeated.sh 2 data/hadoop/runs -- --cpus=1
projects/hadoop/scripts/run-isolated.sh data/hadoop/runs/isolated
python3 projects/hadoop/analysis/determinism.py data/hadoop/runs/run-{1,2,3,4,5} --json data/hadoop/runs/determinism-report.json
python3 projects/hadoop/analysis/determinism.py data/hadoop/runs/run-1 data/hadoop/runs/run-2 data/hadoop/runs/slow-1 data/hadoop/runs/slow-2 --json data/hadoop/runs/determinism-report-slow.json
python3 projects/hadoop/analysis/isolation.py data/hadoop/runs/run-1 data/hadoop/runs/isolated --json data/hadoop/runs/isolation-report.json
```

Then replace §3 with five-run figures, add §3.5 / §3.6 for B and C, and remove "preliminary".
