# Selected modules

Modules of signservice chosen for the LogPath harness and test extraction. Ranked by log
statements in `src/main` (these become `app-logs` records), then by test volume. Counts are a
static grep, not a runtime measurement.

## Selected

| Module | Log calls in main | `@Test` methods | Why |
|---|---|---|---|
| `engine` | 47 | 44 | Best ratio, nearly one log call per test. Orchestrator for request handling and the signing flow, so logs show realistic end-to-end behavior. Few classes, so runs are cheap. |
| `protocol/dss-ext11` | 49 | 71 | Most log calls, in DSS request and response processing. Many tests, and logs follow protocol steps. |
| `authn/saml` | 41 | 85 | Rich logging on authentication paths, including failure and validation branches that make good anomaly candidates. |
| `signhandler` | 41 | 47 | Logs cover the signing steps and error cases. Mid-sized and self-contained. |

Together: about 180 log calls and about 250 tests. Phase 5 will probably land on a representative
`TEST_CLASSES` selection rather than the whole suite.

## Optional

| Module | Log calls in main | `@Test` methods | Note |
|---|---|---|---|
| `core` | 23 | 117 | Most tests, but sparse logging for 148 classes of model and utility code. Dilutes the log-to-test ratio and is the most expensive to run. Add only for a whole-suite route. |
| `keycert/base` | 16 | 47 | Moderate. Add for more key and certificate coverage. |
| `keycert/simple` | 11 | 34 | Moderate. Same reason as `keycert/base`. |

## Skipped

| Module | Reason |
|---|---|
| `audit/actuator`, `config/spring` | No log statements in main. |
| `keycert/cmc`, `authn/base`, `audit/base` | Too few log calls (3, 3 and 5). |
| `demo-apps/*`, `spring-boot-starter` | No tests. |
| `config/base`, `bom`, parent poms | No tests or no code. |

## Caveat

Counts are static. Whether a log call fires depends on the configured log level, so Phase 0 of
`../PROCEDURE.md` should confirm which modules emit logs at runtime before the selection is final.
