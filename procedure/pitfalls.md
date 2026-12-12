# Pitfalls

Part of the [harness procedure](../PROCEDURE.md).

Lessons about test-log extraction that hold across build tools, test frameworks and logging
libraries. Each describes a class of problem, why it arises and how to handle it; the concrete
form differs per project. Check each one in [Step 2](survey-and-schema.md) and handle it the same
way. The identifiers are stable because other documents cite them: new lessons are appended, not
inserted.

| # | Lesson | Handling |
|---|---|---|
| P1 | **Every test must run exactly once, for real.** Retry mechanisms re-run failures as a second plan in the same process (duplicate sessions, two plan-finished events); result caches replay outcomes without executing tests (no logs at all) | Disable retries and result caching in the image |
| P2 | **A harness setting can be overridden by the build.** Build files may fill a setting from a plugin or property in a way a command-line override cannot reach | Change the build file in the image instead of relying on the override, and verify the setting arrives in the test process |
| P3 | **The captured logging backend must win by construction.** When several bindings for one logging facade are present, the winner depends on classpath order | Exclude the unwanted binding so the captured one is the only candidate |
| P4 | **One capture hook per logging backend.** A build can mix backends across modules | One appender per backend, recorded in `ext.logging_backend` |
| P5 | **Identity must not depend on data.** Messages built by concatenation put values into `message_template`, so the template, and with it `statement_id`, changes between runs | Add `ext.location_id` (code location only) as the stable event key |
| P6 | **Sources have different clock resolutions.** The logging backend and the lifecycle events do not timestamp at the same precision, so timestamps can appear out of order | Expect the `timestamp_order` warning, explain it in the *Known gaps* of `SCHEMA.md`, order by `seq` |
| P7 | **The build tool's exit status is not the test outcome.** It can be 0 while tests fail | `run-tests.sh` derives the standard exit code from the records |
| P8 | **Not all output comes from the project's logging.** Runtime and tooling warnings are written by the platform itself | Route it to `harness-logs.jsonl` (`platform`), not to `app` |
| P9 | **Process and fork strategy shape the logs.** Sharing a JVM or a resource between test classes changes which records and outcomes appear | Keep the project's own strategy; compare only runs with the same setting |
| P10 | **Logging can happen outside the test that caused it.** Background threads, servers, brokers and finalizers log into whatever test is active; framework discovery (instantiation, data providers) logs before any test starts | Mark the first as `attribution = concurrent` and report `test_thread`-only views in `DETERMINISM.md`; treat the second as process scope and document it as a known gap |
| P11 | **Some tests cannot run in an isolated container.** They need live network data, credentials, a browser or native tools | Leave them out by `TEST_SCOPE` or let them abort; list them in the *Known gaps* of `SCHEMA.md` and in the cost gate |
| P12 | **Tests may need infrastructure of their own.** Tests that start containers need a container runtime from inside the harness container | Provide it through nested virtualisation or the host's socket, and document which |
| P13 | **Volume is dominated by a few sources.** A single class at a verbose level can outweigh the rest of the suite | Measure per class in Step 7; document a less verbose level as the smaller option |
| P14 | **Throttled logging depends on time and history.** Rate-limited loggers emit different records depending on timing and on the classes that ran before | Mark them (`ext.markers`), run experiments B and C, give a filtered view |
