# signservice test-log extraction: determinism study

**Short answer.** Running the whole suite (96 classes, 468 tests) again gives the same logs, apart
from timestamps, UUIDs and random signature values.

- **Outcomes.** All 468 tests pass in all 5 runs, in the same execution order. No test changes outcome.
- **Volume.** Every run has exactly 1,485 application records and 2,525 harness records, in 217
  application sessions and 571 harness sessions. Record counts are equal in 100 % of the sessions
  of both streams.
- **Application stream (`app-logs.jsonl`).** In 100 % of the sessions the record count, the multiset
  of templates and the template sequence are equal in all 5 runs. Rendered messages are identical
  in 78.8 % of the sessions as they are (L0), 92.6 % after masking timestamps (L1) and 100 % after
  masking UUIDs too (L2). The 21.2 % that differ at L0 differ only in timestamps (30 sessions) or
  UUIDs (16 sessions).
- **Harness stream (`harness-logs.jsonl`).** Record counts are equal in all sessions. In 96.7 % of
  the sessions the messages are identical at every mask level. The other 19 sessions log
  random or time-dependent cryptographic output (signature values, a CMS signing time) from test
  code; 18 differ only in that value, and 1 (`PDFTBSDataProcessorTest#getTBSData`) has a different
  `statement_id` because the value sits in the message template.
- **What the variation depends on.** The wall clock and random number generators (UUIDs,
  signatures). Nothing else: no background threads, no network (the runs use `--network none`), no
  test ordering effects. A slowed-down series (`--cpus=1`) adds one more value-only source, Mockito
  mock `hashCode` values, and nothing structural.
- **The whole suite was run** (it is small: about 25 s and 7.7 MB of JSON lines per run), so no
  estimate is needed.

## 1. Setup

| Item | Value |
|---|---|
| System under test | Sweden Connect SignService 1.2.0, commit `8b5d67a3526379b9bc762965eadb9455ef680e8c`, seven modules in scope (core, authn/saml, protocol/dss-ext11, signhandler, keycert/base, keycert/simple, engine) |
| Image | `signservice-test-logs`, digest `sha256:b59735a36981c5461a65c9cd5ae345348b87fac962d1d0abda77f83afb72e7ba` (JDK 17, built once) |
| Host | Docker Desktop 29.9.3 on macOS (Apple silicon), 6 vCPU / 4 GB, `linux/arm64`, JDK 17.0.17 |
| Selection | The whole suite (empty `TEST_CLASSES`, `TEST_SCOPE=all`): 96 classes, 468 tests |
| Docker arguments | `--network none` (so `SamlAuthenticationHandlerFactoryTest#testSeveralMetadataProviders` does not download live metadata, SCHEMA.md §11) |
| Runs | 1 discarded warm-up, then `run-1` … `run-5` back to back on 2026-12-02 (06:17–06:20 UTC), a fresh container each, default variables (`LOG_LEVEL=DEBUG`) |
| Duration | 24.2, 24.9, 24.7, 25.8, 25.3 s (`run.json` `started_at` to `finished_at`) |
| Slowed-down series | `slow-1`, `slow-2` with `--cpus=1`, about 48 s each |
| Validation | Validator `OK` on all 8 runs (warm-up, run-1..5, slow-1..2), `complete: true`, exit code 0 |
| Analysis | `analysis/determinism.py` (reports `runs/determinism-report.json`, `runs/determinism-report-slow.json`) |

## 2. Method

`analysis/determinism.py` aligns sessions across runs on `session.key` and compares, per session
and per stream, in increasing strictness: record count; multiset of templates; template sequence;
rendered messages at the mask levels L0 (none) to L4 of the standard (§13). L1 masks timestamps, L2
UUIDs and other identifiers, L3 temp paths, ports and IPs, L4 all numbers. Differences that survive
L4 are listed as `beyond_L4`. Every difference was then traced to the code that produces it. Filtered views (only
`test_thread` records, without timing-dependent records) are not needed: all 1,485 application
records are attributed to `test_thread`, and the suite has no rate-limited logger.

## 3. Results

### Tests and volume per run

| Run | Tests (passed) | Application records | Harness records | Sessions app / harness | Size app / harness | Exit |
|---|---|---|---|---|---|---|
| run-1 … run-5 | 468 (468) | 1,485 | 2,525 | 217 / 571 | 3.0 MB / 4.7 MB (run-1) | 0 |
| slow-1, slow-2 | 468 (468) | 1,485 | 2,525 | 217 / 571 | same | 0 |

The application stream holds 1,483 `app` + 2 console records; the harness stream holds 2,085
lifecycle + 440 `test` log records. By level the application records are 1,304 DEBUG, 160 INFO, 7 WARN, 12
ERROR (run-1).

### Session level (5 runs)

| Check | Application (217 sessions) | Harness (571 sessions) |
|---|---|---|
| Same record count | 100 % | 100 % |
| Same template multiset | 100 % | 99.8 % |
| Same template sequence | 100 % | 99.8 % |
| Identical messages, L0 (as logged) | 78.8 % | 96.7 % |
| Identical messages, L1 (timestamps masked) | 92.6 % | 96.7 % |
| Identical messages, L2 – L4 | 100 % | 96.7 % |
| Sessions missing in some run | 0 | 0 |

Value-only variation: application 30 sessions by timestamps, 16 by ids; harness 18 sessions beyond L4.
Structural variation: application 0 sessions; harness 1 session. Order-only variation: 0 in both.

### Slowed-down runs (`--cpus=1`, runs 1 and 2 compared with slow-1 and slow-2)

Outcomes, execution order and record counts are the same. The application stream is identical in
97.7 % of the sessions after L2 and L3, and 100 % after L4 (the five normal runs reach 100 % at L2): 5 more
sessions differ by a number (Mockito mock `hashCode`, below). The harness stream is unchanged
(96.7 %). So timing does not change which records are written.

## 4. Sources of non-determinism

**1. Reload time of a SAML metadata resolver (application, timestamps).** OpenSAML's
`AbstractReloadingMetadataResolver` logs `Next refresh cycle for metadata provider … will occur on
'<timestamp>'` when a `FilesystemMetadataResolver` for `idp-metadata.xml` is created
(`SamlAuthenticationHandlerFactoryTest`, 14 records in the first two runs). Kind: value. Removed by mask L1.

**2. Certificate validity metadata (application, timestamps).** `AbstractPkiCredential` logs
`Assigned metadata property 'issued-at' / 'expires-at' with value '<timestamp>'` while the key and
certificate handler tests create credentials (`AbstractKeyAndCertificateHandler*` tests, 48
records). Kind: value. Removed by mask L1.

**3. Random context ids (application, UUIDs).** `EngineContext` logs `A SignServiceContext with ID
'<uuid>' was created` and `DefaultSignServiceEngine` repeats the id in about 51 messages
(`DefaultSignServiceEngineTest`, 17 + 51 records). Kind: value. Removed by mask L2.

**4. Random and time-dependent signature output (harness, test logs).** Test classes print
signature values and signed documents with `log.info`: `SignServiceECSignerTest#signWithEcdsa`
(ECDSA is randomised), `SignServiceRSAPSSSignerTest#signRsaPss` (random salt),
`DefaultSignatureHandlerTest` (`signTest`, `xmlIntegrationTest`, `pdfIntegrationTest`, signing time and
signature in the output). 18 sessions differ by such a value, beyond mask L4. These records are in
`harness-logs.jsonl` (origin `test`), not in the application stream. `PDFTBSDataProcessorTest#getTBSData`
logs a Base64-printed CMS structure that contains the signing time
(`log.info("Processing input data:\n{}", …)` at line 286 of the test); the harness builds the
`message_template` from the call's format string, so the template itself varies and `statement_id`
changes (the 1 structural session; `ext.location_id` stays the same). Kind: value, once structural.

**5. Mockito mock `hashCode` (application, slowed-down runs only).** `DefaultSignServiceEngineManager`
and `DefaultSignServiceEngine` log `Mock for SignServiceProcessingResult, hashCode: <n>` and
`Mock for AuthenticationResult, hashCode: <n>`. The identity hash codes were equal in the five normal
runs on this host and differ when the CPU count changes (5 sessions). Kind: value. Removed by mask L4.

**Not sources.** Test order (identical in all runs); test outcomes; threads (all records are
`test_thread`: the suite has no background thread logging, SCHEMA.md §11); network (runs are
offline, and the only network-dependent test passes offline); rate-limited loggers (none); retries
(`rerunFailingTestsCount` is removed in the image); the harness itself (record counts and orders are
equal across 8 runs).

## 5. Recommendations for using these logs

- **Align runs on `session.key`.** It is the same in every run; `session.id` is a new UUID per run.
- **Event key:** `statement_id` for the application stream. In the harness stream use
  `ext.location_id` (stable even for `PDFTBSDataProcessorTest#getTBSData`).
- **Rendered messages:** mask timestamps and UUIDs (L2) to get 100 % identical application sessions;
  add numbers (L4) when comparing runs on different CPU counts.
- **Harness stream:** do not compare the message text of the 19 sessions above; compare
  `location_id` sequences.
- Run offline (`--network none`) so the one metadata-download test does not add records.

## 6. Reproducing

From the project folder (`signservice-test-extraction/`), after building the image
(USAGE.md §1):

```bash
WARMUP=true log-extraction/scripts/run-repeated.sh 5 log-extraction/runs -- --network none
```

About 2.5 min (26 s per run). Series for the slowed-down comparison (about 1.7 min):

```bash
PREFIX=slow log-extraction/scripts/run-repeated.sh 2 log-extraction/runs -- --network none --cpus=1
```

Validate every run from `log-extraction-projects/` (needs `pip install jsonschema referencing`):

```bash
for r in warmup run-1 run-2 run-3 run-4 run-5 slow-1 slow-2; do python3 log-record-standard/tools/validate.py signservice-test-extraction/log-extraction/runs/$r --extension signservice-test-extraction/log-extraction/schema/log-record.schema.json | tail -1; done
```

Analysis, from the project folder:

```bash
python3 log-extraction/analysis/determinism.py log-extraction/runs/run-{1,2,3,4,5} --json log-extraction/runs/determinism-report.json > /dev/null
```

```bash
python3 log-extraction/analysis/determinism.py log-extraction/runs/run-1 log-extraction/runs/run-2 log-extraction/runs/slow-1 log-extraction/runs/slow-2 --json log-extraction/runs/determinism-report-slow.json > /dev/null
```

Runs are in `log-extraction/runs/` (git-ignored); the two reports are
`runs/determinism-report.json` and `runs/determinism-report-slow.json`. Experiment C (isolated
classes) was not run: the whole suite was used, which is the case it would approximate.
