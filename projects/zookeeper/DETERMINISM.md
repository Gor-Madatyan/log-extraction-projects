# Determinism of the extracted logs (not run yet)

Does running the same tests again produce the same logs? This page is meant to answer that for the
`zookeeper-server` module on the 11-class representative selection
([scripts/sample-classes.txt](scripts/sample-classes.txt), 114 test methods by source count, 11
JVMs). The whole suite (about 335 runnable classes) is **not** to be run for this study
([USAGE.md §7](USAGE.md#7-how-it-works), *Cost of the whole suite*).

> **Status: no run has been made.** PROCEDURE.md Phase 6 needs one warm-up and 5 repeated runs,
> plus experiment B (2 runs with `--cpus=1`) and experiment C (each class alone). None of them has
> been run, so this page has **no measurements**. Sections 3 and 5 are left to be filled in; section
> 4 lists the sources of variation expected from reading ZooKeeper's code, marked as expectations.
> Section 7 has every command needed to complete the study.

**Short answer.**

- **Test outcomes:** *not run yet.*
- **`harness-logs.jsonl`:** *not run yet.*
- **`app-logs.jsonl`:** *not run yet* (share of test sessions with identical `ext.location_id`
  sequence, all records and test thread only).
- **What the variation is expected to depend on (not measured):** (1) thread interleaving of the
  in-process servers, quorum peers and clients (order); (2) timing of session ticks, pings, election
  rounds and reconnects (record counts); (3) values that change per run: session ids, temp
  directories, ephemeral client ports, durations (values; masked at L2–L4).
- **Whole suite:** not run and not estimated for determinism yet (section 5).

Contents:
[1 Setup](#1-setup) ·
[2 Method](#2-method) ·
[3 Results](#3-results) ·
[4 Sources of non-determinism](#4-sources-of-non-determinism) ·
[5 Estimate for the whole suite](#5-estimate-for-the-whole-suite) ·
[6 Recommendations](#6-recommendations-for-using-these-logs) ·
[7 Reproducing](#7-reproducing)

## 1. Setup

| | |
|---|---|
| System under test | Apache ZooKeeper 3.9.7, tag `release-3.9.7`, commit `0cc89190`, module `zookeeper-server` |
| Image | `zookeeper-test-logs` ([Dockerfile](Dockerfile)), JDK 11.0.29 (Eclipse Temurin), Maven 3.9.11 offline. Digest of the image used: *not run yet* (record `docker image inspect --format '{{.Id}}' zookeeper-test-logs`) |
| Host | *not run yet* |
| Selection | the 11 classes of `scripts/sample-classes.txt`: plain unit tests, JMockit, `@ParameterizedTest`, an assumption, `@Disabled`, standalone server and clients with session expiry, Netty, Jetty admin server, audit log with `LoggerTestTool`, SASL, an in-process quorum |
| Variables | defaults (`LOG_LEVEL=DEBUG`, `LOGEXTRACT_ROOT_LEVEL=INFO`, `FORK_COUNT=1`, console capture on) |
| Runs | *not run yet* (warm-up + `run-1` … `run-5`, dates, durations) |
| Validation | *not run yet* (validator result and `complete` of every run) |
| Analysis | `analysis/determinism.py` on runs 1–5; with B and C, `determinism.py` on run-1, run-2, slow-1, slow-2 and `isolation.py` on run-1 and the isolated runs |

| Experiment | Status |
|---|---|
| **A. Repeat** (5 runs back to back) | Not run |
| **B. Slowed down** (2 runs, `--cpus=1`) | Not run. Expected to matter: session expiry, pings, election and sync are timer-driven |
| **C. Isolated** (each class alone) | Not run. Little effect expected: the harness already runs one JVM per class (ZooKeeper's `reuseForks=false`). What a class can inherit from earlier classes in the same container is files under `target/surefire` and ports still in `TIME_WAIT` |

## 2. Method

[analysis/determinism.py](analysis/determinism.py) (from the openapi-generator and hadoop
harnesses) aligns the sessions of the runs on `session.key` (the JUnit Platform unique id, stable
across runs, including `[test-template-invocation:#n]` of `@ParameterizedTest`) and checks, per
session and stream, in increasing strictness:

| Check | Same in all runs… |
|---|---|
| count | number of records |
| multiset | multiset of event templates (`logger` + `message_template`, order ignored) |
| template sequence | ordered sequence of event templates |
| event keys | ordered sequence of `statement_id` / `ext.location_id` (no masking) |
| L0 … L4 | ordered sequence of rendered messages: raw, then masking timestamps (L1), ids (L2, including `0x…` session ids and zxids), temp paths / ports / IPs (L3), all numbers (L4) |

Filtered views: test-thread records only (`attribution = test_thread`) and
`origin.category = app` only (without `app_library`, i.e. without Netty and Jetty).
[analysis/per_class.py](analysis/per_class.py) breaks the `location_id` comparison down per test
class and classifies each test session as *equal*, *order-only* or *structural*.
[analysis/isolation.py](analysis/isolation.py) compares each class run alone with the same class in
run 1, for all records and for test-thread records only. The procedure's `ONCE` marker view does not
apply: ZooKeeper uses no SLF4J markers.

## 3. Results

*Not run yet.* To be filled in from `data/zookeeper/runs/determinism-report.json` (and
`determinism-report-slow.json`, `isolation-report.json`):

- 3.1 Tests and volume per run (exit code, tests passed / failed / aborted / skipped, JVMs, records
  and MB per file, duration);
- 3.2 Session level, `app-logs.jsonl`: share of sessions equal at each check, all records and test
  thread only;
- 3.3 Session level, `harness-logs.jsonl`;
- 3.4 Record level (templates in all runs, templates with identical frequency);
- 3.5 Per class (`per_class.py`);
- 3.6 Experiments B and C.

## 4. Sources of non-determinism

**Expected, from reading the code; none of this has been measured.** Each source must be confirmed
or removed, with the sessions and records it affects, once the runs exist.

| Source (expected) | Where in ZooKeeper | Kind | Mask or filter expected to remove it |
|---|---|---|---|
| Interleaving of server, peer and client threads | NIO / Netty selector and worker threads, `SyncThread`, `CommitProcessor`, `QuorumPeer`, `LearnerHandler`, client `SendThread` / `EventThread` | Order | `attribution = test_thread`; multiset instead of sequence |
| Timer-driven loops | `SessionTrackerImpl` expiry ticks, client pings (`ClientCnxn.SendThread`), `ClientBase.waitForServerUp` / `waitForServerDown` polling, leader election rounds (`FastLeaderElection`), learner sync | Structural (record counts) | Experiment B shows how much; `test_thread` view reduces it |
| Threads that outlive their test | peers and clients still shutting down when the next test starts | Attribution | `test_thread` view |
| Session ids | `SessionTrackerImpl.initializeNextSessionId` builds the first id from `Time.currentElapsedTime()` and the server id | Value | L2 (hex ids) |
| Temp directories | `ClientBase.createTmpDir` (`File.createTempFile` names under `build.test.dir`) | Value | L3 (temp paths) |
| Ports | `PortAssignment` starts at the same port for a given fork number and `FORK_COUNT`, but skips ports that are still in use, so a busy port shifts the rest; client-side ephemeral ports are random | Value | L3 (ports) |
| Durations and timestamps in messages | election time, sync time, `timeout of {}ms exceeded` | Value | L1, L4 |
| Flaky tests | timing-sensitive quorum and session tests (CI re-runs failures up to 5 times; the harness does not) | Outcome | Compare outcomes first; drop sessions of tests whose outcome differs |

Expected not to vary: the test plan and class order (Surefire's directory scan, one JVM per class,
`FORK_COUNT=1`), the JUnit unique ids (`session.key`), code locations (`ext.location_id`) of a
given statement, the logging configuration.

## 5. Estimate for the whole suite

*Not run yet.* Needs the measured values of section 3 per kind of class (no server, standalone
server, quorum). The whole suite is dominated by server and quorum tests (130 classes in
`org.apache.zookeeper.test`, 59 in `server.quorum`), so expect the share of identical sessions to be
lower than in plain unit tests.

## 6. Recommendations for using these logs

To be confirmed by the measurements; from the design of the records:

- Align runs on `session.key`; group a test's records by `session.id`.
- Use `ext.location_id` as the event key (concatenated messages make `statement_id` carry data).
- Compare `attribution = test_thread` records when causality matters; server and peer threads
  interleave.
- Mask messages at L2–L3 before comparing text (session ids, temp paths, ports).
- Follow one ZooKeeper client session or quorum member with `ext.zk_ids` rather than thread names.
- Compare only runs with the same `FORK_COUNT` (it changes ports and timing).

## 7. Reproducing

All commands from the repository root (`log-extraction-projects/`). Build first
(`tools/build.sh zookeeper`, which also runs the warm-up classes) and record the image digest:

```bash
docker image inspect --format '{{.Id}}' zookeeper-test-logs
```

Experiment A: warm-up + 5 runs of the selection:

```bash
WARMUP=true CLASSES_FILE=projects/zookeeper/scripts/sample-classes.txt projects/zookeeper/scripts/run-repeated.sh 5 data/zookeeper/runs
```

Validate every run (each must print `OK`, and `run.json` must say `complete: true`):

```bash
for r in data/zookeeper/runs/run-*; do python3 log-record-standard/tools/validate.py "$r" --extension projects/zookeeper/schema/log-record.schema.json; done
```

Experiment B: 2 slowed-down runs:

```bash
PREFIX=slow CLASSES_FILE=projects/zookeeper/scripts/sample-classes.txt projects/zookeeper/scripts/run-repeated.sh 2 data/zookeeper/runs -- --cpus=1
```

Experiment C: every class alone:

```bash
projects/zookeeper/scripts/run-isolated.sh data/zookeeper/runs/isolated
```

Analysis:

```bash
python3 projects/zookeeper/analysis/determinism.py data/zookeeper/runs/run-{1,2,3,4,5} --json data/zookeeper/runs/determinism-report.json
```

```bash
python3 projects/zookeeper/analysis/determinism.py data/zookeeper/runs/run-1 data/zookeeper/runs/run-2 data/zookeeper/runs/slow-1 data/zookeeper/runs/slow-2 --json data/zookeeper/runs/determinism-report-slow.json
```

```bash
python3 projects/zookeeper/analysis/isolation.py data/zookeeper/runs/run-1 data/zookeeper/runs/isolated --json data/zookeeper/runs/isolation-report.json
```

```bash
python3 projects/zookeeper/analysis/per_class.py data/zookeeper/runs/run-1 data/zookeeper/runs/run-2
```

Run times and output sizes: *not run yet*. Runs and reports go to `data/zookeeper/runs/`
(git-ignored).
