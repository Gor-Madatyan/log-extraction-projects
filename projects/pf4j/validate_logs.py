#!/usr/bin/env python3
"""Check a pf4j output directory against the standard and the pf4j extension.

Usage: validate_logs.py OUTPUT_DIR [--standard DIR]

OUTPUT_DIR holds app-logs.jsonl, harness-logs.jsonl and run.json. The standard's validator
(log-record-standard/tools/validate.py) checks the schemas and every invariant of the standard, using this
harness's extension schema (schema/log-record.schema.json). This script then adds the pf4j-specific checks of
EXTENSION.md:

- one process per run, module pf4j;
- app-logs.jsonl holds only pf4j's own code (category app, artifact classes or pf4j.jar) and its runtime
  libraries (app_library);
- every test of the plan has exactly one outcome (test_finished or skipped), and the counts in run.json agree;
- run.json says the run is complete.

The standard is looked up in --standard, then $LOG_RECORD_STANDARD, then ../../log-record-standard next to the
repository. Schema checks need `pip install jsonschema`. Exit code: 0 when every check passes, 1 otherwise.
"""
import argparse
import collections
import json
import os
import pathlib
import sys

HERE = pathlib.Path(__file__).resolve().parent
EXTENSION = HERE / "schema" / "log-record.schema.json"
APP_ARTIFACTS = {"classes", "pf4j.jar"}


def find_standard(explicit):
    candidates = [explicit, os.environ.get("LOG_RECORD_STANDARD"), HERE.parent.parent / "log-record-standard"]
    for c in candidates:
        if c and (pathlib.Path(c) / "tools" / "validate.py").exists():
            return pathlib.Path(c)
    sys.exit("log-record-standard not found: pass --standard DIR or set LOG_RECORD_STANDARD")


def pf4j_checks(files, manifest, report):
    records = files["app"] + files["harness"]
    processes = {r["process"]["id"] for r in records}
    if len(processes) != 1:
        report.error("pf4j_process", "expected one process, found %d" % len(processes))
    modules = {r["process"]["module"] for r in records}
    if modules != {"pf4j"}:
        report.error("pf4j_process", "process.module should be pf4j, found %s" % sorted(map(str, modules)))

    for r in files["app"]:
        o = r["origin"]
        if o["category"] == "app" and o["artifact"] not in APP_ARTIFACTS:
            report.error("pf4j_origin", "%s: app record from artifact %s" % (r["record_id"], o["artifact"]))

    outcomes = collections.Counter()
    for r in files["harness"]:
        lc = r["lifecycle"]
        if lc and r["session"]["scope"] == "test" and lc["event"] in ("test_finished", "skipped"):
            outcomes[r["session"]["key"]] += 1
    repeated = [k for k, n in outcomes.items() if n > 1]
    if repeated:
        report.error("pf4j_outcomes", "%d tests have more than one outcome, e.g. %s" % (len(repeated), repeated[0]))
    if manifest is not None:
        found = manifest["counts"]["tests_found"]
        if found != sum(outcomes.values()):
            report.error("pf4j_outcomes", "run.json tests_found = %d, outcomes recorded = %d" % (found, sum(outcomes.values())))
        if not manifest.get("complete"):
            report.error("pf4j_complete", "run.json complete = false (exit code %s)" % manifest.get("exit_code"))


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("output_dir", type=pathlib.Path)
    ap.add_argument("--standard", help="directory of log-record-standard")
    ap.add_argument("--max-examples", type=int, default=5)
    args = ap.parse_args(argv)

    sys.path.insert(0, str(find_standard(args.standard) / "tools"))
    import validate  # the standard's validator

    report = validate.Report(args.max_examples)
    files, manifest = validate.check(args.output_dir, EXTENSION, report)
    pf4j_checks(files, manifest, report)

    records = files["app"] + files["harness"]
    tests = {r["session"]["id"] for r in records if r["session"]["scope"] == "test"}
    app_tests = {r["session"]["id"] for r in files["app"] if r["session"]["scope"] == "test"}
    print("app records:     %d %s" % (len(files["app"]), dict(collections.Counter(r["origin"]["category"] for r in files["app"]))))
    print("harness records: %d %s" % (len(files["harness"]), dict(collections.Counter(
        "%s/%s" % (r["origin"]["category"], r["record_type"]) for r in files["harness"]))))
    print("test sessions:   %d (%d with app logs)" % (len(tests), len(app_tests)))
    print("app records by session scope: %s" % dict(collections.Counter(r["session"]["scope"] for r in files["app"])))
    print("app records by attribution:   %s" % dict(collections.Counter(r["session"]["attribution"] for r in files["app"])))
    print("distinct app statements:      %d" % len({r["statement_id"] for r in files["app"]}))
    if manifest:
        print("run.json: exit_code %s, complete %s, counts %s" % (manifest.get("exit_code"), manifest.get("complete"), manifest.get("counts")))
    report.print()
    if report.errors:
        print("FAILED: %d check(s) with errors" % len(report.errors))
        return 1
    print("OK: standard schema, invariants and pf4j checks hold")
    return 0


if __name__ == "__main__":
    sys.exit(main())
