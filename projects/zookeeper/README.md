# zookeeper: test-log extraction harness

Runs the JUnit 5 tests of Apache ZooKeeper 3.9.7's `zookeeper-server` module (tag `release-3.9.7`,
commit `0cc8919035e246f6a6e3ebb4ef1df15c4243bce7`) in a Docker image and writes every log line
produced during the run as JSON lines, in the
[LogPath log-record standard 1.0.0](../../log-record-standard/README.md) with the
`zookeeper/1.0.0` extension (time since JVM start, a template-independent statement location id,
and the client session ids, zxids and quorum server ids each record mentions).

> **Status: built, not run.** The image builds and the harness paths that end before a test starts
> were checked. **No ZooKeeper test has been run with it yet**: the reference run, the verification
> checks that need a run and the determinism study are open, and every result below that needs a
> run says *not run yet*.

| File | Content |
|---|---|
| `app-logs.jsonl` | Logs of ZooKeeper's own code (`zookeeper-server`, `zookeeper-jute`; servers, quorum peers and clients started in-process by the tests) and of the libraries it runs with (Netty, Jetty…) |
| `harness-logs.jsonl` | Logs of test classes and test utilities (`ClientBase`, `QuorumBase`, `ZKTestCase`), test tooling (JUnit, Mockito, JMockit, Kerby…), JDK-only output, and the test lifecycle events |
| `run.json` | Run manifest: selection, versions, settings, test JVMs, counts, completeness, exit code |
| `raw/` | `console.log` (Maven's console) and `surefire-reports/` (each class's console in `<Class>-output.txt`) |

## Quick start

From the repository root (`log-extraction-projects/`). Build (the default build ends with a
warm-up run of two test classes; `--build-arg WARMUP=false` builds without running any test):

```bash
tools/build.sh zookeeper
```

Run a few classes:

```bash
mkdir -p data/zookeeper/out
docker run --rm -v "$PWD/data/zookeeper/out:/output" -e TEST_CLASSES="PathUtilsTest,SessionTest" zookeeper-test-logs
```

Run the representative selection (11 classes, 114 test methods by source count; duration and size
*not run yet*):

```bash
docker run --rm -v "$PWD/data/zookeeper/out:/output" -e TEST_CLASSES="$(grep -v '^#' projects/zookeeper/scripts/sample-classes.txt | paste -sd, -)" zookeeper-test-logs
```

The whole suite (empty `TEST_CLASSES`: about 335 runnable classes, ~1,700 test methods plus
parameter rows) was **not run**; it is estimated at about 1.5 to 4 hours and 2 to 40 GB
([USAGE.md §7](USAGE.md#7-how-it-works)).

Validate the output (`pip install jsonschema referencing` first):

```bash
python3 log-record-standard/tools/validate.py data/zookeeper/out --extension projects/zookeeper/schema/log-record.schema.json
```

## Documentation

| Document | Content |
|---|---|
| [USAGE.md](USAGE.md) | Building, running, variables, exit codes, validation, reading the logs, how it works, the checks made, the cost estimate, troubleshooting |
| [SCHEMA.md](SCHEMA.md) | The record: fields, which file a record goes to, sessions, lifecycle events, extension fields, `run.json`, decisions, known gaps |
| [DETERMINISM.md](DETERMINISM.md) | Repeat-run study: method, expected sources of variation and the commands; not run yet |
| [schema/log-record.schema.json](schema/log-record.schema.json) | Extension schema `zookeeper/1.0.0` (copy in [log-record-standard/extensions/zookeeper.schema.json](../../log-record-standard/extensions/zookeeper.schema.json)) |

## Layout

```
projects/zookeeper/
├── upstream.env                  UPSTREAM_URL, UPSTREAM_COMMIT (ZooKeeper 3.9.7)
├── Dockerfile                    image zookeeper-test-logs (JDK 11, Maven 3.9.11)
├── Dockerfile.dockerignore
├── docker/
│   ├── run-tests.sh              entrypoint: variables, mvn -o surefire:test, run.json, exit code
│   └── make-logback-config.sh    test logback.xml + JSONL appender + levels, guarded
├── extractor/                    logextract.jar (Java 11): listener, phase extension, Logback appender,
│                                 console capture, origin classifier, recorder, ZkIds, RunManifest
├── schema/log-record.schema.json extension schema zookeeper/1.0.0
├── scripts/
│   ├── sample-classes.txt        representative selection (11 classes)
│   ├── run-repeated.sh           repeated runs for the determinism study
│   └── run-isolated.sh           every class alone (experiment C)
├── analysis/
│   ├── determinism.py            run-to-run comparison per session
│   ├── isolation.py              combined vs isolated runs
│   └── per_class.py              location_id comparison per class
└── README.md  SCHEMA.md  USAGE.md  DETERMINISM.md
```

## Results

| | Reference run of the selection |
|---|---|
| Tests (passed / failed / aborted / skipped) | *not run yet* |
| Duration | *not run yet* |
| `app-logs.jsonl` records, sessions | *not run yet* |
| `harness-logs.jsonl` records, sessions | *not run yet* |
| Validation | *not run yet* |

What was checked without running a test (USAGE.md §7): the image builds from a clean state in
1 min 49 s (1.15 GB) with `WARMUP=false`; the extractor compiles for Java 11 and its 32 identifier
pattern checks pass; the classpath split, the `argLine` adjustment and the generated Logback
configuration are verified at build time; invalid variables, `TEST_SCOPE=it` and an unknown class
end with exit 2 and a complete `run.json` that validates against the run-manifest schema; Maven
starts offline (`--network none`); nothing outside `projects/zookeeper/` and the extension copy
changed.

Determinism highlights: *not run yet* ([DETERMINISM.md](DETERMINISM.md)).

## Requirements and limitations

- Docker with BuildKit; network access for the build only (Maven Central). Runs are offline
  (`mvn -o`). The output directory must be writable by uid 1000.
- One JVM per test class (ZooKeeper's `reuseForks=false`), one at a time by default (`FORK_COUNT=1`,
  as ZooKeeper's CI job for the Java tests).
- Failing tests are not re-run (CI re-runs them up to 5 times), so flaky tests can fail here.
- JUnit 4 test methods (11 classes, 5 of them JUnit 4 only) are not run, as upstream (no vintage
  engine).
- Volume: the default `LOG_LEVEL=DEBUG` captures ZooKeeper's debug statements; `LOG_LEVEL=INFO`
  is upstream's level and much smaller.
- Only `zookeeper-server`'s tests; the recipes, metrics, compatibility and contrib modules and the C
  client are out of scope.
- Known gaps: [SCHEMA.md §11](SCHEMA.md#11-known-gaps).
- **Not run:** the warm-up, the reference run of the selection, V2–V8, V10 and the test-running
  parts of V9 and V11, the whole suite, and the Phase 6 determinism study (5 runs, experiments B
  and C). The commands are in USAGE.md and DETERMINISM.md §7.
